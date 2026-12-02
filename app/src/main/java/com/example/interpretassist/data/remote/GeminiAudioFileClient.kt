package com.example.interpretassist.data.remote

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Base64
import com.example.interpretassist.core.model.AppLanguage
import com.example.interpretassist.core.model.InterpretationOutputMode
import com.example.interpretassist.data.security.ApiKeyStore
import com.example.interpretassist.data.security.Base64Codec
import com.example.interpretassist.domain.model.GlossaryEntry
import com.example.interpretassist.domain.prompt.TranslationPromptBuilder
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okio.BufferedSink
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.concurrent.TimeUnit

data class AudioFileMetadata(
    val uri: Uri,
    val fileName: String,
    val mimeType: String,
    val sizeBytes: Long?
)

data class AudioInputSource(
    val fileName: String,
    val mimeType: String,
    val sizeBytes: Long?,
    val openStream: () -> InputStream?
)

enum class AudioAnalysisStage(val label: String) {
    PREPARING("Preparing audio..."),
    UPLOADING("Uploading..."),
    PROCESSING("Processing uploaded audio..."),
    ANALYZING("Analyzing audio...")
}

data class AudioFileAnalysisResult(
    val fileName: String,
    val mimeType: String,
    val fileSizeBytes: Long,
    val usedFilesApi: Boolean,
    val outputMode: InterpretationOutputMode,
    val transcript: String,
    val outputText: String,
    val rawResponse: String
)

fun interface AudioStreamOpener {
    fun openInputStream(uri: Uri): InputStream?
}

private object AndroidAudioBase64Codec : Base64Codec {
    override fun encode(bytes: ByteArray): String = Base64.encodeToString(bytes, Base64.NO_WRAP)
    override fun decode(encoded: String): ByteArray = Base64.decode(encoded, Base64.NO_WRAP)
}

/**
 * BYOK Gemini REST / Files API client for importing recorded audio files in any common format.
 *
 * - Files <= [INLINE_THRESHOLD_BYTES] (20 MB) are sent as Base64 `inlineData` to
 *   `POST /v1beta/models/{model}:generateContent`.
 * - Files > [INLINE_THRESHOLD_BYTES] are streamed via the Gemini Files API resumable upload
 *   (`POST /upload/v1beta/files?uploadType=resumable`), polled until `ACTIVE`, and passed via
 *   `fileData` to `generateContent`.
 */
class GeminiAudioFileClient(
    private val apiKeyStore: ApiKeyStore,
    private val contentResolver: ContentResolver? = null,
    private val streamOpener: AudioStreamOpener = AudioStreamOpener { uri ->
        contentResolver?.openInputStream(uri)
    },
    private val promptBuilder: TranslationPromptBuilder = TranslationPromptBuilder(),
    private val modelName: String = DEFAULT_MODEL_NAME,
    private val httpClient: OkHttpClient = defaultHttpClient(),
    private val restBaseUrl: String = DEFAULT_REST_BASE_URL,
    private val base64Codec: Base64Codec = AndroidAudioBase64Codec,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val inlineThresholdBytes: Long = INLINE_THRESHOLD_BYTES,
    private val pollIntervalMs: Long = DEFAULT_POLL_INTERVAL_MS,
    private val maxPollAttempts: Int = DEFAULT_MAX_POLL_ATTEMPTS
) {

    suspend fun inspectAudioFile(uri: Uri): AudioFileMetadata = withContext(ioDispatcher) {
        var displayName: String? = null
        var sizeBytes: Long? = null
        val resolver = contentResolver
        if (resolver != null) {
            runCatching {
                resolver.query(
                    uri,
                    arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                    null,
                    null,
                    null
                )?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (nameIdx >= 0 && !cursor.isNull(nameIdx)) {
                            displayName = cursor.getString(nameIdx)
                        }
                        val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                        if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) {
                            val rawSize = cursor.getLong(sizeIdx)
                            if (rawSize > 0L) sizeBytes = rawSize
                        }
                    }
                }
            }
            if (sizeBytes == null) {
                runCatching {
                    resolver.openAssetFileDescriptor(uri, "r")?.use { afd ->
                        if (afd.length > 0L) sizeBytes = afd.length
                    }
                }
            }
        }

        val resolvedName = displayName?.trim()?.takeIf { it.isNotEmpty() }
            ?: uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotEmpty() }
            ?: "recording.audio"
        val resolverMime = resolver?.let { runCatching { it.getType(uri) }.getOrNull() }
        val resolvedMime = resolveAudioMimeType(resolverMime = resolverMime, fileName = resolvedName)

        AudioFileMetadata(
            uri = uri,
            fileName = resolvedName,
            mimeType = resolvedMime,
            sizeBytes = sizeBytes
        )
    }

    suspend fun analyzeAudioFile(
        metadata: AudioFileMetadata,
        targetLanguage: AppLanguage,
        outputMode: InterpretationOutputMode,
        activeGlossaryEntries: List<GlossaryEntry>,
        onStageChanged: (AudioAnalysisStage) -> Unit = {}
    ): AudioFileAnalysisResult = analyzeAudioSource(
        source = AudioInputSource(
            fileName = metadata.fileName,
            mimeType = metadata.mimeType,
            sizeBytes = metadata.sizeBytes,
            openStream = { streamOpener.openInputStream(metadata.uri) }
        ),
        targetLanguage = targetLanguage,
        outputMode = outputMode,
        activeGlossaryEntries = activeGlossaryEntries,
        onStageChanged = onStageChanged
    )

    suspend fun analyzeAudioSource(
        source: AudioInputSource,
        targetLanguage: AppLanguage,
        outputMode: InterpretationOutputMode,
        activeGlossaryEntries: List<GlossaryEntry>,
        onStageChanged: (AudioAnalysisStage) -> Unit = {}
    ): AudioFileAnalysisResult = withContext(ioDispatcher) {
        val apiKey = apiKeyStore.getApiKey()?.trim().orEmpty()
        check(apiKey.isNotEmpty()) {
            "Gemini API key missing. Add your key in Settings to analyze imported audio."
        }

        onStageChanged(AudioAnalysisStage.PREPARING)
        val systemInstruction = promptBuilder.buildAudioFileSystemInstruction(
            targetLanguage = targetLanguage,
            glossaryEntries = activeGlossaryEntries,
            outputMode = outputMode
        )
        val userPrompt = buildAudioUserPrompt(
            targetLanguage = targetLanguage,
            outputMode = outputMode
        )

        val knownSize = source.sizeBytes
        val useFilesApiDirectly = knownSize != null && knownSize > inlineThresholdBytes

        val rawText: String
        val resolvedSizeBytes: Long
        val usedFilesApi: Boolean

        if (useFilesApiDirectly) {
            usedFilesApi = true
            resolvedSizeBytes = knownSize
            rawText = analyzeViaFilesApi(
                apiKey = apiKey,
                source = source,
                totalSizeBytes = knownSize,
                systemInstruction = systemInstruction,
                userPrompt = userPrompt,
                onStageChanged = onStageChanged
            )
        } else {
            val inlineRead = readUpToThreshold(source.openStream, inlineThresholdBytes)
            if (inlineRead.exceededThreshold) {
                usedFilesApi = true
                val measuredSize = knownSize ?: computeExactStreamSize(source.openStream)
                resolvedSizeBytes = measuredSize
                rawText = analyzeViaFilesApi(
                    apiKey = apiKey,
                    source = source,
                    totalSizeBytes = measuredSize,
                    systemInstruction = systemInstruction,
                    userPrompt = userPrompt,
                    onStageChanged = onStageChanged
                )
            } else {
                usedFilesApi = false
                resolvedSizeBytes = inlineRead.bytes.size.toLong()
                if (resolvedSizeBytes <= 0L) {
                    error("Selected audio file appears to be empty.")
                }
                onStageChanged(AudioAnalysisStage.ANALYZING)
                val encodedAudio = base64Codec.encode(inlineRead.bytes)
                rawText = generateContentWithInlineData(
                    apiKey = apiKey,
                    mimeType = source.mimeType,
                    base64Audio = encodedAudio,
                    systemInstruction = systemInstruction,
                    userPrompt = userPrompt
                )
            }
        }

        val (transcript, outputText) = parseStructuredSections(
            rawResponse = rawText,
            outputMode = outputMode
        )

        AudioFileAnalysisResult(
            fileName = source.fileName,
            mimeType = source.mimeType,
            fileSizeBytes = resolvedSizeBytes,
            usedFilesApi = usedFilesApi,
            outputMode = outputMode,
            transcript = transcript,
            outputText = outputText,
            rawResponse = rawText
        )
    }

    private suspend fun analyzeViaFilesApi(
        apiKey: String,
        source: AudioInputSource,
        totalSizeBytes: Long,
        systemInstruction: String,
        userPrompt: String,
        onStageChanged: (AudioAnalysisStage) -> Unit
    ): String {
        onStageChanged(AudioAnalysisStage.UPLOADING)
        val uploadUrl = startResumableUpload(
            apiKey = apiKey,
            fileName = source.fileName,
            mimeType = source.mimeType,
            totalSizeBytes = totalSizeBytes
        )
        val uploadedFile = uploadFileBytes(
            uploadUrl = uploadUrl,
            openStream = source.openStream,
            mimeType = source.mimeType,
            totalSizeBytes = totalSizeBytes
        )

        var activeUri = uploadedFile.uri
        var currentState = uploadedFile.state
        if (currentState != "ACTIVE") {
            onStageChanged(AudioAnalysisStage.PROCESSING)
            var attempts = 0
            while (currentState != "ACTIVE") {
                if (currentState == "FAILED") {
                    error("Gemini Files API failed to process \"${source.fileName}\".")
                }
                if (attempts >= maxPollAttempts) {
                    error("Timed out waiting for Gemini Files API to finish processing audio.")
                }
                attempts++
                delay(pollIntervalMs)
                val polled = getFileStatus(apiKey = apiKey, resourceName = uploadedFile.name)
                currentState = polled.state
                if (polled.uri.isNotBlank()) {
                    activeUri = polled.uri
                }
            }
        }

        onStageChanged(AudioAnalysisStage.ANALYZING)
        return generateContentWithFileUri(
            apiKey = apiKey,
            mimeType = source.mimeType,
            fileUri = activeUri,
            systemInstruction = systemInstruction,
            userPrompt = userPrompt
        )
    }

    private fun startResumableUpload(
        apiKey: String,
        fileName: String,
        mimeType: String,
        totalSizeBytes: Long
    ): String {
        val startUrl = "${restBaseUrl.trimEnd('/')}/upload/v1beta/files?uploadType=resumable"
        val metadataJson = """{"file":{"display_name":${MiniJson.quote(fileName)}}}"""
        val request = Request.Builder()
            .url(startUrl)
            .header("x-goog-api-key", apiKey)
            .header("X-Goog-Upload-Protocol", "resumable")
            .header("X-Goog-Upload-Command", "start")
            .header("X-Goog-Upload-Header-Content-Length", totalSizeBytes.toString())
            .header("X-Goog-Upload-Header-Content-Type", mimeType)
            .post(metadataJson.toRequestBody(JSON_MEDIA_TYPE))
            .build()

        httpClient.newCall(request).execute().use { response ->
            val code = response.code
            val body = response.body.string()
            if (!response.isSuccessful) {
                throw IllegalStateException(mapHttpError(code, body))
            }
            val uploadUrl = response.header("X-Goog-Upload-URL")
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?: throw IllegalStateException("Gemini Files API did not return an upload URL.")
            return uploadUrl
        }
    }

    private fun uploadFileBytes(
        uploadUrl: String,
        openStream: () -> InputStream?,
        mimeType: String,
        totalSizeBytes: Long
    ): GeminiUploadedFile {
        val mediaType = mimeType.toMediaType()
        val streamingBody = object : RequestBody() {
            override fun contentType() = mediaType
            override fun contentLength(): Long = totalSizeBytes
            override fun writeTo(sink: BufferedSink) {
                val stream = openStream()
                    ?: error("Unable to open audio stream for upload.")
                stream.use { input ->
                    val buffer = ByteArray(STREAM_BUFFER_BYTES)
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        sink.write(buffer, 0, read)
                    }
                }
            }
        }

        val request = Request.Builder()
            .url(uploadUrl)
            .header("X-Goog-Upload-Offset", "0")
            .header("X-Goog-Upload-Command", "upload, finalize")
            .post(streamingBody)
            .build()

        httpClient.newCall(request).execute().use { response ->
            val code = response.code
            val bodyString = response.body.string()
            if (!response.isSuccessful) {
                throw IllegalStateException(mapHttpError(code, bodyString))
            }
            return parseUploadedFileResponse(bodyString)
        }
    }

    private fun getFileStatus(apiKey: String, resourceName: String): GeminiUploadedFile {
        val normalizedPath = if (resourceName.startsWith("files/")) {
            resourceName
        } else {
            "files/$resourceName"
        }
        val url = "${restBaseUrl.trimEnd('/')}/v1beta/$normalizedPath"
        val request = Request.Builder()
            .url(url)
            .header("x-goog-api-key", apiKey)
            .get()
            .build()

        httpClient.newCall(request).execute().use { response ->
            val code = response.code
            val bodyString = response.body.string()
            if (!response.isSuccessful) {
                throw IllegalStateException(mapHttpError(code, bodyString))
            }
            return parseUploadedFileResponse(bodyString)
        }
    }

    private fun generateContentWithInlineData(
        apiKey: String,
        mimeType: String,
        base64Audio: String,
        systemInstruction: String,
        userPrompt: String
    ): String {
        val bodyJson = buildString {
            append('{')
            append(""""systemInstruction":{"parts":[{"text":${MiniJson.quote(systemInstruction)}}]},""")
            append(""""contents":[{"role":"user","parts":[""")
            append("""{"inlineData":{"mimeType":${MiniJson.quote(mimeType)},"data":${MiniJson.quote(base64Audio)}}},""")
            append("""{"text":${MiniJson.quote(userPrompt)}}""")
            append("]}],")
            append(""""generationConfig":{"temperature":0.2,"topP":0.9}""")
            append('}')
        }
        return executeGenerateContent(apiKey = apiKey, bodyJson = bodyJson)
    }

    private fun generateContentWithFileUri(
        apiKey: String,
        mimeType: String,
        fileUri: String,
        systemInstruction: String,
        userPrompt: String
    ): String {
        val bodyJson = buildString {
            append('{')
            append(""""systemInstruction":{"parts":[{"text":${MiniJson.quote(systemInstruction)}}]},""")
            append(""""contents":[{"role":"user","parts":[""")
            append("""{"fileData":{"mimeType":${MiniJson.quote(mimeType)},"fileUri":${MiniJson.quote(fileUri)}}},""")
            append("""{"text":${MiniJson.quote(userPrompt)}}""")
            append("]}],")
            append(""""generationConfig":{"temperature":0.2,"topP":0.9}""")
            append('}')
        }
        return executeGenerateContent(apiKey = apiKey, bodyJson = bodyJson)
    }

    private fun executeGenerateContent(apiKey: String, bodyJson: String): String {
        val url = "${restBaseUrl.trimEnd('/')}/v1beta/models/$modelName:generateContent"
        val request = Request.Builder()
            .url(url)
            .header("x-goog-api-key", apiKey)
            .post(bodyJson.toRequestBody(JSON_MEDIA_TYPE))
            .build()

        httpClient.newCall(request).execute().use { response ->
            val code = response.code
            val bodyString = response.body.string()
            if (!response.isSuccessful) {
                throw IllegalStateException(mapHttpError(code, bodyString))
            }
            val text = extractCandidateText(bodyString).trim()
            if (text.isEmpty()) {
                throw IllegalStateException("Gemini returned an empty response for the audio file.")
            }
            return text
        }
    }

    private fun parseUploadedFileResponse(json: String): GeminiUploadedFile {
        val root = MiniJson.parseObject(json)
            ?: throw IllegalStateException("Invalid Gemini Files API response.")
        val fileObj = MiniJson.asObject(root["file"]) ?: root
        val name = MiniJson.asString(fileObj["name"]).orEmpty()
        val uri = MiniJson.asString(fileObj["uri"]).orEmpty()
        val state = MiniJson.asString(fileObj["state"]).orEmpty().uppercase().ifEmpty { "ACTIVE" }
        if (uri.isBlank() && name.isBlank()) {
            throw IllegalStateException("Gemini Files API response missing file URI.")
        }
        return GeminiUploadedFile(name = name, uri = uri, state = state)
    }

    private fun extractCandidateText(jsonPayload: String): String {
        val root = MiniJson.parseObject(jsonPayload) ?: return ""
        val candidates = MiniJson.asArray(root["candidates"]) ?: return ""
        val firstCandidate = MiniJson.asObject(candidates.firstOrNull()) ?: return ""
        val content = MiniJson.asObject(firstCandidate["content"]) ?: return ""
        val parts = MiniJson.asArray(content["parts"]) ?: return ""
        return buildString {
            parts.forEach { item ->
                val part = MiniJson.asObject(item) ?: return@forEach
                if (MiniJson.asBoolean(part["thought"]) == true) return@forEach
                append(MiniJson.asString(part["text"]).orEmpty())
            }
        }
    }

    private data class ThresholdReadResult(
        val bytes: ByteArray,
        val exceededThreshold: Boolean
    )

    private fun readUpToThreshold(
        openStream: () -> InputStream?,
        thresholdBytes: Long
    ): ThresholdReadResult {
        val stream = openStream()
            ?: error("Unable to open selected audio file.")
        return stream.use { input ->
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(STREAM_BUFFER_BYTES)
            var totalRead = 0L
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                totalRead += read
                if (totalRead > thresholdBytes) {
                    return@use ThresholdReadResult(
                        bytes = ByteArray(0),
                        exceededThreshold = true
                    )
                }
                out.write(buffer, 0, read)
            }
            ThresholdReadResult(
                bytes = out.toByteArray(),
                exceededThreshold = false
            )
        }
    }

    private fun computeExactStreamSize(openStream: () -> InputStream?): Long {
        val stream = openStream()
            ?: error("Unable to open selected audio file.")
        return stream.use { input ->
            val buffer = ByteArray(STREAM_BUFFER_BYTES)
            var total = 0L
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                total += read
            }
            total
        }
    }

    private fun buildAudioUserPrompt(
        targetLanguage: AppLanguage,
        outputMode: InterpretationOutputMode
    ): String {
        return if (outputMode == InterpretationOutputMode.ASSISTANT_NOTES) {
            "Listen carefully to this recording. Provide:\n" +
                "## Transcript\n" +
                "(verbatim transcript in the original spoken language)\n\n" +
                "## Assistant Notes\n" +
                "(concise consecutive memory-aid bullet points of max 6–10 words each in " +
                "${targetLanguage.displayName}, wrapping ALL numbers, dates, percentages, amounts, " +
                "and proper nouns in **bold**)"
        } else {
            "Listen carefully to this recording. Provide:\n" +
                "## Transcript\n" +
                "(verbatim transcript in the original spoken language)\n\n" +
                "## Translation\n" +
                "(natural spoken-register translation in ${targetLanguage.displayName})"
        }
    }

    private fun mapHttpError(code: Int, errorBody: String): String {
        if (code == 401 || code == 403) {
            return "Gemini API key rejected (HTTP $code). Verify your key in Settings."
        }
        if (code == 429) {
            return "Gemini API quota/rate limit reached (HTTP 429)."
        }
        val parsedError = MiniJson.parseObject(errorBody)
            ?.let { MiniJson.asObject(it["error"]) }
            ?.let { MiniJson.asString(it["message"]) }
            ?.take(180)
        return if (!parsedError.isNullOrBlank()) {
            "Gemini API error (HTTP $code): $parsedError"
        } else {
            "Gemini API returned HTTP $code."
        }
    }

    private data class GeminiUploadedFile(
        val name: String,
        val uri: String,
        val state: String
    )

    companion object {
        const val DEFAULT_MODEL_NAME = "gemini-3.5-flash-lite"
        const val DEFAULT_REST_BASE_URL = "https://generativelanguage.googleapis.com"
        const val INLINE_THRESHOLD_BYTES = 20L * 1024L * 1024L
        private const val STREAM_BUFFER_BYTES = 16 * 1024
        private const val DEFAULT_POLL_INTERVAL_MS = 1_500L
        private const val DEFAULT_MAX_POLL_ATTEMPTS = 60
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        private val EXTENSION_TO_MIME = mapOf(
            "wav" to "audio/wav",
            "wave" to "audio/wav",
            "mp3" to "audio/mp3",
            "mpeg" to "audio/mpeg",
            "mpga" to "audio/mpeg",
            "m4a" to "audio/m4a",
            "mp4" to "audio/m4a",
            "aac" to "audio/aac",
            "ogg" to "audio/ogg",
            "oga" to "audio/ogg",
            "flac" to "audio/flac",
            "opus" to "audio/opus",
            "aiff" to "audio/aiff",
            "aif" to "audio/aiff"
        )

        fun resolveAudioMimeType(resolverMime: String?, fileName: String?): String {
            val normalizedResolver = resolverMime?.trim()?.lowercase().orEmpty()
            val normalizedExt = fileName?.substringAfterLast('.', "")?.trim()?.lowercase().orEmpty()

            if (normalizedResolver.isNotEmpty() &&
                normalizedResolver != "application/octet-stream" &&
                normalizedResolver != "audio/*"
            ) {
                return when (normalizedResolver) {
                    "audio/x-wav", "audio/vnd.wave" -> "audio/wav"
                    "audio/x-m4a", "audio/mp4" -> "audio/m4a"
                    "audio/x-aac" -> "audio/aac"
                    "audio/x-flac" -> "audio/flac"
                    "audio/x-aiff" -> "audio/aiff"
                    else -> if (normalizedResolver.startsWith("audio/")) {
                        normalizedResolver
                    } else {
                        EXTENSION_TO_MIME[normalizedExt] ?: "audio/mpeg"
                    }
                }
            }

            return EXTENSION_TO_MIME[normalizedExt] ?: "audio/mpeg"
        }

        fun parseStructuredSections(
            rawResponse: String,
            outputMode: InterpretationOutputMode
        ): Pair<String, String> {
            val trimmed = rawResponse.trim()
            if (trimmed.isEmpty()) return "" to ""

            val lines = trimmed.lines()
            val transcriptBuilder = StringBuilder()
            val outputBuilder = StringBuilder()
            var currentSection: String? = null

            for (line in lines) {
                val normalizedHeader = line.trim()
                    .trimStart('#')
                    .trim()
                    .trim('*')
                    .trimEnd(':')
                    .trim()
                    .lowercase()

                when (normalizedHeader) {
                    "transcript", "original transcript" -> {
                        currentSection = "transcript"
                        continue
                    }
                    "translation", "assistant notes", "notes", "interpretation" -> {
                        currentSection = "output"
                        continue
                    }
                }

                when (currentSection) {
                    "transcript" -> {
                        if (transcriptBuilder.isNotEmpty()) transcriptBuilder.append('\n')
                        transcriptBuilder.append(line)
                    }
                    "output" -> {
                        if (outputBuilder.isNotEmpty()) outputBuilder.append('\n')
                        outputBuilder.append(line)
                    }
                }
            }

            val parsedTranscript = transcriptBuilder.toString().trim()
            val parsedOutput = outputBuilder.toString().trim()
            if (parsedTranscript.isNotEmpty() || parsedOutput.isNotEmpty()) {
                val safeTranscript = parsedTranscript.ifEmpty { "(Audio recording)" }
                val safeOutput = parsedOutput.ifEmpty {
                    if (outputMode == InterpretationOutputMode.ASSISTANT_NOTES) {
                        "- $parsedTranscript"
                    } else {
                        parsedTranscript
                    }
                }
                return safeTranscript to safeOutput
            }

            return "(Audio recording)" to trimmed
        }

        fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(120, TimeUnit.SECONDS)
            .readTimeout(120, TimeUnit.SECONDS)
            .build()
    }
}

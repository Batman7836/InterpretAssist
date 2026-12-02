package com.example.interpretassist.data.download

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.example.interpretassist.InterpretAssistApp
import com.example.interpretassist.domain.model.ModelArchiveFormat
import com.example.interpretassist.domain.model.ModelInstallStatus
import com.example.interpretassist.domain.model.ModelPackId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

class ModelDownloadWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val packId = ModelPackId.fromName(inputData.getString(KEY_PACK_ID))
            ?: return@withContext Result.failure(workDataOf(KEY_ERROR to "Unknown model pack"))

        val appContainer = (applicationContext as InterpretAssistApp).container
        val storageManager = appContainer.modelStorageManager
        val spec = storageManager.specFor(packId)

        if (!spec.isDownloadSupportedNow || spec.downloadUrl.isBlank()) {
            return@withContext Result.failure(
                workDataOf(KEY_ERROR to "Download URL not configured for ${spec.displayName}")
            )
        }

        val packDir = storageManager.packDirectory(packId)
        val partFile = storageManager.partialDownloadFile(packId)

        try {
            val combinedExpectedBytes =
                spec.expectedBytes + spec.companionFiles.sumOf { it.expectedBytes }
            val primaryFinalFile = File(packDir, spec.fileName)
            val primaryAlreadyComplete = spec.archiveFormat == ModelArchiveFormat.MULTI_FILE &&
                primaryFinalFile.isFile &&
                primaryFinalFile.length() > 0L &&
                !partFile.exists()

            val downloadedFile = if (primaryAlreadyComplete) {
                primaryFinalFile
            } else {
                downloadWithResume(
                    url = spec.downloadUrl,
                    targetPartFile = partFile,
                    expectedBytes = spec.expectedBytes,
                    progressOffsetBytes = 0L,
                    combinedTotalBytes = combinedExpectedBytes
                )
            }

            setProgress(
                workDataOf(
                    KEY_STAGE to ModelInstallStatus.VERIFYING.name,
                    KEY_DOWNLOADED_BYTES to downloadedFile.length(),
                    KEY_TOTAL_BYTES to maxOf(combinedExpectedBytes, downloadedFile.length())
                )
            )

            val expectedSha = spec.sha256
            if (expectedSha != null) {
                val actualSha = storageManager.sha256(downloadedFile)
                if (!actualSha.equals(expectedSha, ignoreCase = true)) {
                    downloadedFile.delete()
                    return@withContext Result.failure(
                        workDataOf(KEY_ERROR to "Checksum verification failed for ${spec.displayName}")
                    )
                }
            }

            when (spec.archiveFormat) {
                ModelArchiveFormat.SINGLE_FILE -> {
                    moveToTarget(downloadedFile, primaryFinalFile)
                }

                ModelArchiveFormat.MULTI_FILE -> {
                    if (downloadedFile != primaryFinalFile) {
                        moveToTarget(downloadedFile, primaryFinalFile)
                    }
                    var cumulativeOffset = primaryFinalFile.length()
                    for (companion in spec.companionFiles) {
                        val companionTarget = File(packDir, companion.fileName)
                        val companionPart = File(packDir, "${companion.fileName}.part")
                        val companionAlreadyComplete = companionTarget.isFile &&
                            companionTarget.length() > 0L &&
                            !companionPart.exists()
                        if (!companionAlreadyComplete) {
                            val downloadedCompanion = downloadWithResume(
                                url = companion.downloadUrl,
                                targetPartFile = companionPart,
                                expectedBytes = companion.expectedBytes,
                                progressOffsetBytes = cumulativeOffset,
                                combinedTotalBytes = combinedExpectedBytes
                            )
                            moveToTarget(downloadedCompanion, companionTarget)
                        }
                        cumulativeOffset += companionTarget.length()
                    }
                }

                ModelArchiveFormat.TAR_BZ2 -> {
                    setProgress(
                        workDataOf(
                            KEY_STAGE to ModelInstallStatus.EXTRACTING.name,
                            KEY_DOWNLOADED_BYTES to downloadedFile.length(),
                            KEY_TOTAL_BYTES to downloadedFile.length()
                        )
                    )
                    extractTarBz2(archiveFile = downloadedFile, destDir = packDir)
                    downloadedFile.delete()
                }
            }

            val verified = storageManager.verifyPack(packId)
            if (!verified) {
                return@withContext Result.failure(
                    workDataOf(KEY_ERROR to "Model files incomplete after installation")
                )
            }

            Result.success()
        } catch (t: Throwable) {
            Result.retry().takeIf { runAttemptCount < 2 && t is java.io.IOException }
                ?: Result.failure(workDataOf(KEY_ERROR to (t.message ?: "Download failed")))
        }
    }

    private fun moveToTarget(sourceFile: File, targetFile: File) {
        targetFile.parentFile?.mkdirs()
        if (targetFile.exists()) targetFile.delete()
        if (!sourceFile.renameTo(targetFile)) {
            sourceFile.copyTo(targetFile, overwrite = true)
            sourceFile.delete()
        }
    }

    private suspend fun downloadWithResume(
        url: String,
        targetPartFile: File,
        expectedBytes: Long,
        progressOffsetBytes: Long = 0L,
        combinedTotalBytes: Long = expectedBytes
    ): File {
        val existingBytes = if (targetPartFile.exists()) targetPartFile.length() else 0L
        val client = OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()

        val requestBuilder = Request.Builder().url(url)
        if (existingBytes > 0L) {
            requestBuilder.header("Range", "bytes=$existingBytes-")
        }

        client.newCall(requestBuilder.build()).execute().use { response ->
            if (response.code == 416 && existingBytes > 0L) {
                if (expectedBytes in 1..existingBytes) {
                    return targetPartFile
                }
                targetPartFile.delete()
                return downloadWithResume(
                    url = url,
                    targetPartFile = targetPartFile,
                    expectedBytes = expectedBytes,
                    progressOffsetBytes = progressOffsetBytes,
                    combinedTotalBytes = combinedTotalBytes
                )
            }

            if (!response.isSuccessful) {
                throw java.io.IOException("HTTP ${response.code} downloading model")
            }

            val body = response.body
            val isAppend = response.code == 206 && existingBytes > 0L
            val startingBytes = if (isAppend) existingBytes else 0L
            val contentLength = body.contentLength()
            val fileTotalBytes = if (contentLength > 0L) startingBytes + contentLength else expectedBytes
            val reportedTotalBytes = maxOf(combinedTotalBytes, progressOffsetBytes + fileTotalBytes)

            var writtenBytes = startingBytes
            var lastProgressBytes = 0L

            setProgress(
                workDataOf(
                    KEY_STAGE to ModelInstallStatus.DOWNLOADING.name,
                    KEY_DOWNLOADED_BYTES to (progressOffsetBytes + writtenBytes),
                    KEY_TOTAL_BYTES to reportedTotalBytes
                )
            )

            FileOutputStream(targetPartFile, isAppend).use { output ->
                body.byteStream().use { input ->
                    val buffer = ByteArray(16 * 1024)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val read = input.read(buffer)
                        if (read == -1) break
                        output.write(buffer, 0, read)
                        writtenBytes += read
                        if (writtenBytes - lastProgressBytes >= 256 * 1024) {
                            lastProgressBytes = writtenBytes
                            setProgress(
                                workDataOf(
                                    KEY_STAGE to ModelInstallStatus.DOWNLOADING.name,
                                    KEY_DOWNLOADED_BYTES to (progressOffsetBytes + writtenBytes),
                                    KEY_TOTAL_BYTES to reportedTotalBytes
                                )
                            )
                        }
                    }
                    output.flush()
                }
            }
        }
        return targetPartFile
    }

    private suspend fun extractTarBz2(archiveFile: File, destDir: File) {
        val canonicalDest = destDir.canonicalFile
        BufferedInputStream(FileInputStream(archiveFile)).use { fileIn ->
            BZip2CompressorInputStream(fileIn).use { bzIn ->
                TarArchiveInputStream(bzIn).use { tarIn ->
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val entry = tarIn.nextEntry ?: break
                        val outFile = File(canonicalDest, entry.name)
                        val canonicalOut = outFile.canonicalFile
                        if (!canonicalOut.path.startsWith(canonicalDest.path + File.separator) &&
                            canonicalOut != canonicalDest
                        ) {
                            throw SecurityException("Blocked unsafe tar entry: ${entry.name}")
                        }
                        if (entry.isDirectory) {
                            canonicalOut.mkdirs()
                        } else {
                            canonicalOut.parentFile?.mkdirs()
                            FileOutputStream(canonicalOut).use { out ->
                                val buffer = ByteArray(16 * 1024)
                                while (true) {
                                    val read = tarIn.read(buffer)
                                    if (read <= 0) break
                                    out.write(buffer, 0, read)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    companion object {
        const val KEY_PACK_ID = "pack_id"
        const val KEY_STAGE = "stage"
        const val KEY_DOWNLOADED_BYTES = "downloaded_bytes"
        const val KEY_TOTAL_BYTES = "total_bytes"
        const val KEY_ERROR = "error"
        const val WORK_TAG_MODELS = "model_downloads"

        fun uniqueWorkName(id: ModelPackId): String = "download_${id.name.lowercase()}"
    }
}

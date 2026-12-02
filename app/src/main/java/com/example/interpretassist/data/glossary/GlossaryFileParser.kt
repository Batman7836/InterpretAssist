package com.example.interpretassist.data.glossary

import android.util.Xml
import com.example.interpretassist.domain.repository.ImportedGlossaryTerm
import org.w3c.dom.Element
import org.w3c.dom.Node
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.io.InputStreamReader
import java.io.Reader
import java.nio.charset.StandardCharsets
import java.util.zip.ZipInputStream
import javax.xml.parsers.DocumentBuilderFactory

enum class GlossaryFileFormat {
    PLAIN_TEXT,
    DOCX,
    XLSX
}

data class GlossaryParseResult(
    val format: GlossaryFileFormat,
    val terms: List<ImportedGlossaryTerm>
)

/**
 * Lightweight, Apache-POI-free glossary importer supporting `.txt`/`.csv`, `.docx`, and `.xlsx`
 * using Kotlin + Android's built-in [ZipInputStream] and [XmlPullParser].
 */
class GlossaryFileParser(
    private val pullParserFactory: () -> XmlPullParser = ::defaultXmlPullParser
) {

    fun parse(
        inputStream: InputStream,
        mimeType: String? = null,
        fileName: String? = null
    ): GlossaryParseResult {
        val format = detectFormat(mimeType = mimeType, fileName = fileName)
        val terms = when (format) {
            GlossaryFileFormat.PLAIN_TEXT -> parsePlainText(inputStream)
            GlossaryFileFormat.DOCX -> parseDocx(inputStream)
            GlossaryFileFormat.XLSX -> parseXlsx(inputStream)
        }
        return GlossaryParseResult(format = format, terms = terms)
    }

    fun detectFormat(mimeType: String?, fileName: String?): GlossaryFileFormat {
        val normalizedExt = fileName?.substringAfterLast('.', "")?.lowercase().orEmpty()
        val normalizedMime = mimeType?.lowercase().orEmpty()
        return when {
            normalizedExt == "docx" ||
                normalizedMime.contains("wordprocessingml.document") -> GlossaryFileFormat.DOCX
            normalizedExt == "xlsx" ||
                normalizedMime.contains("spreadsheetml.sheet") -> GlossaryFileFormat.XLSX
            else -> GlossaryFileFormat.PLAIN_TEXT
        }
    }

    fun parsePlainText(inputStream: InputStream): List<ImportedGlossaryTerm> {
        val rawText = inputStream.bufferedReader(StandardCharsets.UTF_8).use { it.readText() }
        if (rawText.isBlank()) return emptyList()

        val cleanedText = rawText.removePrefix("\uFEFF")
        val results = mutableListOf<ImportedGlossaryTerm>()
        var isFirstNonEmptyLine = true

        cleanedText.lineSequence().forEach { rawLine ->
            val line = rawLine.trim()
            if (line.isEmpty()) return@forEach

            val parsed = parseLineToTerm(line)
            if (parsed != null) {
                if (isFirstNonEmptyLine && isHeaderPair(parsed.sourceTerm, parsed.targetTerm)) {
                    isFirstNonEmptyLine = false
                    return@forEach
                }
                isFirstNonEmptyLine = false
                results += parsed
            } else {
                isFirstNonEmptyLine = false
            }
        }
        return results
    }

    fun parseDocx(inputStream: InputStream): List<ImportedGlossaryTerm> {
        var documentXmlBytes: ByteArray? = null
        ZipInputStream(inputStream).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                val normalizedName = entry.name.replace('\\', '/')
                if (!entry.isDirectory && normalizedName.equals("word/document.xml", ignoreCase = true)) {
                    documentXmlBytes = zip.readBytes()
                    break
                }
                zip.closeEntry()
            }
        }

        val xmlBytes = documentXmlBytes ?: return emptyList()
        val parser = createConfiguredParser(xmlBytes)
        val results = mutableListOf<ImportedGlossaryTerm>()

        var tableDepth = 0
        var tableCellDepth = 0
        var inParagraph = false
        var currentParagraphText = StringBuilder()
        var currentCellParagraphs = mutableListOf<String>()
        var currentRowCells = mutableListOf<String>()
        var sawFirstRowInCurrentTable = false

        var eventType = parser.eventType
        while (eventType != XmlPullParser.END_DOCUMENT) {
            when (eventType) {
                XmlPullParser.START_TAG -> {
                    when (localTagName(parser.name)) {
                        "tbl" -> {
                            tableDepth++
                            sawFirstRowInCurrentTable = false
                        }
                        "tr" -> {
                            currentRowCells = mutableListOf()
                        }
                        "tc" -> {
                            tableCellDepth++
                            currentCellParagraphs = mutableListOf()
                        }
                        "p" -> {
                            inParagraph = true
                            currentParagraphText = StringBuilder()
                        }
                        "tab" -> if (inParagraph) currentParagraphText.append('\t')
                        "br" -> if (inParagraph) currentParagraphText.append('\n')
                    }
                }

                XmlPullParser.TEXT -> {
                    if (inParagraph) {
                        val text = parser.text
                        if (!text.isNullOrEmpty()) {
                            currentParagraphText.append(text)
                        }
                    }
                }

                XmlPullParser.END_TAG -> {
                    when (localTagName(parser.name)) {
                        "p" -> {
                            val paragraph = currentParagraphText.toString().trim()
                            inParagraph = false
                            if (tableCellDepth > 0) {
                                if (paragraph.isNotEmpty()) {
                                    currentCellParagraphs += paragraph
                                }
                            } else if (paragraph.isNotEmpty()) {
                                paragraph.lineSequence().forEach { subLine ->
                                    val trimmed = subLine.trim()
                                    if (trimmed.isNotEmpty()) {
                                        parseLineToTerm(trimmed)?.let { parsed ->
                                            if (!isHeaderPair(parsed.sourceTerm, parsed.targetTerm)) {
                                                results += parsed
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        "tc" -> {
                            if (tableCellDepth > 0) {
                                tableCellDepth--
                            }
                            currentRowCells += currentCellParagraphs.joinToString(" ").trim()
                        }
                        "tr" -> {
                            if (currentRowCells.size >= 2) {
                                val src = currentRowCells[0].trim()
                                val tgt = currentRowCells[1].trim()
                                if (src.isNotEmpty() && tgt.isNotEmpty()) {
                                    val isHeader = !sawFirstRowInCurrentTable && isHeaderPair(src, tgt)
                                    sawFirstRowInCurrentTable = true
                                    if (!isHeader) {
                                        val notes = currentRowCells.getOrNull(2)?.trim()?.takeIf { it.isNotEmpty() }
                                        results += ImportedGlossaryTerm(
                                            sourceTerm = src,
                                            targetTerm = tgt,
                                            notes = notes
                                        )
                                    }
                                }
                            }
                        }
                        "tbl" -> {
                            if (tableDepth > 0) tableDepth--
                            sawFirstRowInCurrentTable = false
                        }
                    }
                }
            }
            eventType = parser.next()
        }
        return results
    }

    fun parseXlsx(inputStream: InputStream): List<ImportedGlossaryTerm> {
        var sharedStringsBytes: ByteArray? = null
        var sheet1Bytes: ByteArray? = null
        var fallbackSheetBytes: ByteArray? = null

        ZipInputStream(inputStream).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                if (!entry.isDirectory) {
                    val normalizedName = entry.name.replace('\\', '/')
                    when {
                        normalizedName.equals("xl/sharedStrings.xml", ignoreCase = true) -> {
                            sharedStringsBytes = zip.readBytes()
                        }
                        normalizedName.equals("xl/worksheets/sheet1.xml", ignoreCase = true) -> {
                            sheet1Bytes = zip.readBytes()
                        }
                        fallbackSheetBytes == null &&
                            normalizedName.startsWith("xl/worksheets/sheet", ignoreCase = true) &&
                            normalizedName.endsWith(".xml", ignoreCase = true) -> {
                            fallbackSheetBytes = zip.readBytes()
                        }
                    }
                }
                zip.closeEntry()
            }
        }

        val worksheetBytes = sheet1Bytes ?: fallbackSheetBytes ?: return emptyList()
        val sharedStrings = sharedStringsBytes?.let(::parseSharedStringsXml).orEmpty()
        return parseWorksheetXml(worksheetBytes, sharedStrings)
    }

    private fun parseSharedStringsXml(bytes: ByteArray): List<String> {
        val parser = createConfiguredParser(bytes)
        val strings = mutableListOf<String>()
        var inSharedItem = false
        var inPhoneticRun = false
        var inText = false
        var current = StringBuilder()

        var eventType = parser.eventType
        while (eventType != XmlPullParser.END_DOCUMENT) {
            when (eventType) {
                XmlPullParser.START_TAG -> {
                    when (localTagName(parser.name)) {
                        "si" -> {
                            inSharedItem = true
                            current = StringBuilder()
                        }
                        "rPh" -> inPhoneticRun = true
                        "t" -> if (inSharedItem && !inPhoneticRun) inText = true
                    }
                }
                XmlPullParser.TEXT -> {
                    if (inText && !inPhoneticRun) {
                        val text = parser.text
                        if (text != null) current.append(text)
                    }
                }
                XmlPullParser.END_TAG -> {
                    when (localTagName(parser.name)) {
                        "t" -> inText = false
                        "rPh" -> inPhoneticRun = false
                        "si" -> {
                            inSharedItem = false
                            strings += current.toString()
                        }
                    }
                }
            }
            eventType = parser.next()
        }
        return strings
    }

    private fun parseWorksheetXml(
        bytes: ByteArray,
        sharedStrings: List<String>
    ): List<ImportedGlossaryTerm> {
        val parser = createConfiguredParser(bytes)
        val results = mutableListOf<ImportedGlossaryTerm>()

        var inRow = false
        var inCell = false
        var inValue = false
        var inInlineText = false
        var currentCellType: String? = null
        var currentCellCol: String = ""
        var sequentialColIndex = 0
        var currentValueBuffer = StringBuilder()
        var currentRowCells = mutableMapOf<String, String>()
        var sawFirstNonEmptyRow = false

        var eventType = parser.eventType
        while (eventType != XmlPullParser.END_DOCUMENT) {
            when (eventType) {
                XmlPullParser.START_TAG -> {
                    when (localTagName(parser.name)) {
                        "row" -> {
                            inRow = true
                            currentRowCells = mutableMapOf()
                            sequentialColIndex = 0
                        }
                        "c" -> if (inRow) {
                            inCell = true
                            currentCellType = parser.getAttributeValue(null, "t")
                            val ref = parser.getAttributeValue(null, "r")
                            currentCellCol = extractColumnLetters(ref)
                                ?: indexToColumnLetters(sequentialColIndex)
                            sequentialColIndex++
                            currentValueBuffer = StringBuilder()
                        }
                        "v" -> if (inCell) {
                            inValue = true
                            currentValueBuffer = StringBuilder()
                        }
                        "t" -> if (inCell && currentCellType == "inlineStr") {
                            inInlineText = true
                        }
                    }
                }
                XmlPullParser.TEXT -> {
                    if (inValue || inInlineText) {
                        val text = parser.text
                        if (text != null) currentValueBuffer.append(text)
                    }
                }
                XmlPullParser.END_TAG -> {
                    when (localTagName(parser.name)) {
                        "v" -> inValue = false
                        "t" -> inInlineText = false
                        "c" -> if (inCell) {
                            inCell = false
                            inValue = false
                            inInlineText = false
                            val rawValue = currentValueBuffer.toString()
                            val resolved = when (currentCellType) {
                                "s" -> {
                                    val idx = rawValue.trim().toIntOrNull()
                                    if (idx != null && idx in sharedStrings.indices) {
                                        sharedStrings[idx]
                                    } else {
                                        ""
                                    }
                                }
                                else -> rawValue
                            }.trim()
                            if (resolved.isNotEmpty()) {
                                currentRowCells[currentCellCol] = resolved
                            }
                        }
                        "row" -> if (inRow) {
                            inRow = false
                            val source = currentRowCells["A"].orEmpty().trim()
                            val target = currentRowCells["B"].orEmpty().trim()
                            if (source.isNotEmpty() && target.isNotEmpty()) {
                                val isHeader = !sawFirstNonEmptyRow && isHeaderPair(source, target)
                                sawFirstNonEmptyRow = true
                                if (!isHeader) {
                                    val notes = currentRowCells["C"]?.trim()?.takeIf { it.isNotEmpty() }
                                    results += ImportedGlossaryTerm(
                                        sourceTerm = source,
                                        targetTerm = target,
                                        notes = notes
                                    )
                                }
                            }
                        }
                    }
                }
            }
            eventType = parser.next()
        }
        return results
    }

    internal fun parseLineToTerm(line: String): ImportedGlossaryTerm? {
        val trimmed = line.trim()
        if (trimmed.isEmpty()) return null

        // If the line uses quoted CSV columns (e.g. from InterpretAssist CSV export), parse CSV columns.
        if (trimmed.startsWith("\"") && trimmed.contains(',')) {
            val cols = parseCsvRow(trimmed)
            if (cols.size >= 2) {
                val src = cols[0].trim()
                val tgt = cols[1].trim()
                if (src.isNotEmpty() && tgt.isNotEmpty()) {
                    return ImportedGlossaryTerm(
                        sourceTerm = src,
                        targetTerm = tgt,
                        sourceLanguageCode = cols.getOrNull(2)?.trim()?.takeIf { isValidLangCode(it) },
                        targetLanguageCode = cols.getOrNull(3)?.trim()?.takeIf { isValidLangCode(it) },
                        notes = cols.getOrNull(4)?.trim()?.takeIf { it.isNotEmpty() }
                    )
                }
            }
        }

        val candidates = listOf("\t", ":", "=", " - ", ",")
        var bestIndex = Int.MAX_VALUE
        var bestDelimiter: String? = null
        for (delimiter in candidates) {
            val idx = trimmed.indexOf(delimiter)
            if (idx > 0 && idx < bestIndex) {
                bestIndex = idx
                bestDelimiter = delimiter
            }
        }
        if (bestDelimiter == null) return null

        if (bestDelimiter == ",") {
            val cols = parseCsvRow(trimmed)
            if (cols.size >= 2 && isHeaderPair(cols[0], cols[1])) {
                return ImportedGlossaryTerm(
                    sourceTerm = cols[0].trim(),
                    targetTerm = cols[1].trim()
                )
            }
            if (cols.size >= 3 && isValidLangCode(cols.getOrNull(2).orEmpty())) {
                val src = cols[0].trim()
                val tgt = cols[1].trim()
                if (src.isNotEmpty() && tgt.isNotEmpty()) {
                    return ImportedGlossaryTerm(
                        sourceTerm = src,
                        targetTerm = tgt,
                        sourceLanguageCode = cols[2].trim().lowercase(),
                        targetLanguageCode = cols.getOrNull(3)?.trim()?.takeIf { isValidLangCode(it) }?.lowercase(),
                        notes = cols.getOrNull(4)?.trim()?.takeIf { it.isNotEmpty() }
                    )
                }
            }
        }

        val source = stripSurroundingQuotes(trimmed.substring(0, bestIndex).trim())
        val target = stripSurroundingQuotes(trimmed.substring(bestIndex + bestDelimiter.length).trim())
        if (source.isEmpty() || target.isEmpty()) return null

        return ImportedGlossaryTerm(
            sourceTerm = source,
            targetTerm = target
        )
    }

    private fun isHeaderPair(source: String, target: String): Boolean {
        val s = source.trim().lowercase()
        val t = target.trim().lowercase()
        val sourceHeaders = setOf("source", "source_term", "source term", "term", "key", "english", "original")
        val targetHeaders = setOf("target", "target_term", "target term", "translation", "value", "persian", "spanish", "meaning")
        return s in sourceHeaders && t in targetHeaders
    }

    private fun isValidLangCode(code: String): Boolean {
        val trimmed = code.trim()
        return trimmed.length == 2 && trimmed.all { it.isLetter() }
    }

    private fun stripSurroundingQuotes(value: String): String {
        return if (value.length >= 2 && value.startsWith('"') && value.endsWith('"')) {
            value.substring(1, value.length - 1).replace("\"\"", "\"").trim()
        } else {
            value
        }
    }

    private fun parseCsvRow(line: String): List<String> {
        val result = mutableListOf<String>()
        val current = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < line.length) {
            val ch = line[i]
            when {
                ch == '"' -> {
                    if (inQuotes && i + 1 < line.length && line[i + 1] == '"') {
                        current.append('"')
                        i++
                    } else {
                        inQuotes = !inQuotes
                    }
                }
                ch == ',' && !inQuotes -> {
                    result += current.toString()
                    current.clear()
                }
                else -> current.append(ch)
            }
            i++
        }
        result += current.toString()
        return result
    }

    private fun createConfiguredParser(xmlBytes: ByteArray): XmlPullParser {
        val parser = pullParserFactory()
        parser.setInput(InputStreamReader(ByteArrayInputStream(xmlBytes), StandardCharsets.UTF_8))
        return parser
    }

    private fun localTagName(rawName: String?): String {
        if (rawName.isNullOrEmpty()) return ""
        val colonIndex = rawName.indexOf(':')
        return if (colonIndex >= 0 && colonIndex + 1 < rawName.length) {
            rawName.substring(colonIndex + 1)
        } else {
            rawName
        }
    }

    private fun extractColumnLetters(cellRef: String?): String? {
        if (cellRef.isNullOrBlank()) return null
        val letters = buildString {
            for (ch in cellRef) {
                if (ch.isLetter()) append(ch.uppercaseChar()) else break
            }
        }
        return letters.ifEmpty { null }
    }

    private fun indexToColumnLetters(index: Int): String {
        var n = index
        val sb = StringBuilder()
        do {
            sb.append(('A' + (n % 26)))
            n = (n / 26) - 1
        } while (n >= 0)
        return sb.reverse().toString()
    }

    companion object {
        fun defaultXmlPullParser(): XmlPullParser {
            return runCatching { Xml.newPullParser() }
                .recoverCatching {
                    XmlPullParserFactory.newInstance().apply {
                        isNamespaceAware = false
                    }.newPullParser()
                }
                .getOrElse { JvmDomXmlPullParser() }
        }
    }
}

/**
 * Lightweight JDK [DocumentBuilderFactory]-backed [XmlPullParser] fallback used only when
 * Android's `android.jar` unit-test stubs throw on `Xml.newPullParser()` / `XmlPullParserFactory`.
 * On Android devices, [Xml.newPullParser] is always used directly.
 */
private class JvmDomXmlPullParser : XmlPullParser {
    private data class Event(
        val type: Int,
        val name: String? = null,
        val text: String? = null,
        val attributes: Map<String, String> = emptyMap()
    )

    private var events: List<Event> = listOf(Event(XmlPullParser.START_DOCUMENT))
    private var cursor: Int = 0

    override fun setInput(input: Reader?) {
        requireNotNull(input) { "Reader cannot be null" }
        val xmlContent = input.readText()
        setInput(ByteArrayInputStream(xmlContent.toByteArray(StandardCharsets.UTF_8)), "UTF-8")
    }

    override fun setInput(inputStream: InputStream?, inputEncoding: String?) {
        requireNotNull(inputStream) { "InputStream cannot be null" }
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = false
        }
        val document = factory.newDocumentBuilder().parse(inputStream)
        val built = mutableListOf<Event>()
        built += Event(XmlPullParser.START_DOCUMENT)
        document.documentElement?.let { appendNodeEvents(it, built) }
        built += Event(XmlPullParser.END_DOCUMENT)
        events = built
        cursor = 0
    }

    private fun appendNodeEvents(node: Node, out: MutableList<Event>) {
        when (node.nodeType) {
            Node.ELEMENT_NODE -> {
                val elem = node as Element
                val attrs = mutableMapOf<String, String>()
                val namedNodeMap = elem.attributes
                for (i in 0 until namedNodeMap.length) {
                    val attr = namedNodeMap.item(i)
                    attrs[attr.nodeName] = attr.nodeValue.orEmpty()
                }
                out += Event(type = XmlPullParser.START_TAG, name = elem.tagName, attributes = attrs)
                val children = elem.childNodes
                for (i in 0 until children.length) {
                    appendNodeEvents(children.item(i), out)
                }
                out += Event(type = XmlPullParser.END_TAG, name = elem.tagName)
            }
            Node.TEXT_NODE, Node.CDATA_SECTION_NODE -> {
                val value = node.nodeValue
                if (!value.isNullOrEmpty()) {
                    out += Event(type = XmlPullParser.TEXT, text = value)
                }
            }
        }
    }

    override fun next(): Int {
        if (cursor < events.lastIndex) cursor++
        return events[cursor].type
    }

    override fun getEventType(): Int = events[cursor].type
    override fun getName(): String? = events[cursor].name
    override fun getText(): String? = events[cursor].text
    override fun getAttributeValue(namespace: String?, name: String?): String? {
        if (name == null) return null
        val attrs = events[cursor].attributes
        return attrs[name] ?: attrs.entries.firstOrNull { (k, _) ->
            k.substringAfter(':') == name
        }?.value
    }

    override fun setFeature(name: String?, state: Boolean) = Unit
    override fun getFeature(name: String?): Boolean = false
    override fun setProperty(name: String?, value: Any?) = Unit
    override fun getProperty(name: String?): Any? = null
    override fun getInputEncoding(): String? = "UTF-8"
    override fun defineEntityReplacementText(entityName: String?, replacementText: String?) = Unit
    override fun getNamespaceCount(depth: Int): Int = 0
    override fun getNamespacePrefix(pos: Int): String? = null
    override fun getNamespaceUri(pos: Int): String? = null
    override fun getNamespace(prefix: String?): String? = null
    override fun getDepth(): Int = 0
    override fun getPositionDescription(): String = "JvmDomXmlPullParser"
    override fun getLineNumber(): Int = -1
    override fun getColumnNumber(): Int = -1
    override fun isWhitespace(): Boolean = text.orEmpty().isBlank()
    override fun getTextCharacters(holderForStartAndLength: IntArray?): CharArray =
        text.orEmpty().toCharArray()
    override fun getNamespace(): String = ""
    override fun getPrefix(): String? = null
    override fun isEmptyElementTag(): Boolean = false
    override fun getAttributeCount(): Int = events[cursor].attributes.size
    override fun getAttributeNamespace(index: Int): String = ""
    override fun getAttributeName(index: Int): String =
        events[cursor].attributes.keys.elementAt(index)
    override fun getAttributePrefix(index: Int): String? = null
    override fun getAttributeType(index: Int): String = "CDATA"
    override fun isAttributeDefault(index: Int): Boolean = false
    override fun getAttributeValue(index: Int): String =
        events[cursor].attributes.values.elementAt(index)
    override fun nextToken(): Int = next()
    override fun require(type: Int, namespace: String?, name: String?) = Unit
    override fun nextText(): String = ""
    override fun nextTag(): Int = next()
}

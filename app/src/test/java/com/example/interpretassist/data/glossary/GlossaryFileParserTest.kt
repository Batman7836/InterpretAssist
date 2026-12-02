package com.example.interpretassist.data.glossary

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class GlossaryFileParserTest {

    private val parser = GlossaryFileParser()

    @Test
    fun `parsePlainText parses colon equals tab comma and spaced-hyphen delimiters while skipping malformed lines`() {
        val text = """
            Car: خودرو
            Blood pressure = فشار خون
            Informed consent${'\t'}رضایت آگاهانه
            Follow-up appointment - نوبت پیگیری
            Anesthesia, بیهوشی
            Malformed line without delimiter
            : missing source
            missing target = 
               
        """.trimIndent()

        val terms = parser.parsePlainText(ByteArrayInputStream(text.toByteArray(StandardCharsets.UTF_8)))

        assertEquals(5, terms.size)
        assertEquals("Car", terms[0].sourceTerm)
        assertEquals("خودرو", terms[0].targetTerm)

        assertEquals("Blood pressure", terms[1].sourceTerm)
        assertEquals("فشار خون", terms[1].targetTerm)

        assertEquals("Informed consent", terms[2].sourceTerm)
        assertEquals("رضایت آگاهانه", terms[2].targetTerm)

        assertEquals("Follow-up appointment", terms[3].sourceTerm)
        assertEquals("نوبت پیگیری", terms[3].targetTerm)

        assertEquals("Anesthesia", terms[4].sourceTerm)
        assertEquals("بیهوشی", terms[4].targetTerm)
    }

    @Test
    fun `parsePlainText skips CSV header and handles exported 5-column quoted rows`() {
        val csv = """
            \uFEFFsource_term,target_term,source_lang,target_lang,notes
            "Hypertension, Stage 1","فشار خون بالا",en,fa,"Cardiology, Adult"
            Tachycardia,تاکی‌کاردی,en,fa,Cardiac
        """.trimIndent().replace("\\uFEFF", "\uFEFF")

        val result = parser.parse(
            inputStream = ByteArrayInputStream(csv.toByteArray(StandardCharsets.UTF_8)),
            mimeType = "text/csv",
            fileName = "cardiology.csv"
        )

        assertEquals(GlossaryFileFormat.PLAIN_TEXT, result.format)
        assertEquals(2, result.terms.size)
        assertEquals("Hypertension, Stage 1", result.terms[0].sourceTerm)
        assertEquals("فشار خون بالا", result.terms[0].targetTerm)
        assertEquals("en", result.terms[0].sourceLanguageCode)
        assertEquals("fa", result.terms[0].targetLanguageCode)
        assertEquals("Cardiology, Adult", result.terms[0].notes)
    }

    @Test
    fun `parseDocx extracts 2-column table rows and delimiter-separated paragraphs`() {
        val documentXml = """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
              <w:body>
                <w:tbl>
                  <w:tr>
                    <w:tc><w:p><w:r><w:t>Source</w:t></w:r></w:p></w:tc>
                    <w:tc><w:p><w:r><w:t>Target</w:t></w:r></w:p></w:tc>
                  </w:tr>
                  <w:tr>
                    <w:tc><w:p><w:r><w:t>Antibiotic</w:t></w:r></w:p></w:tc>
                    <w:tc><w:p><w:r><w:t>آنتی‌بیوتیک</w:t></w:r></w:p></w:tc>
                  </w:tr>
                  <w:tr>
                    <w:tc><w:p><w:r><w:t>Blood </w:t></w:r><w:r><w:t>Test</w:t></w:r></w:p></w:tc>
                    <w:tc><w:p><w:r><w:t>آزمایش خون</w:t></w:r></w:p></w:tc>
                  </w:tr>
                </w:tbl>
                <w:p><w:r><w:t>Dosage: دوز دارو</w:t></w:r></w:p>
                <w:p><w:r><w:t>Just a plain note without delimiter</w:t></w:r></w:p>
              </w:body>
            </w:document>
        """.trimIndent()

        val docxBytes = buildZipBytes(
            mapOf("word/document.xml" to documentXml)
        )

        val result = parser.parse(
            inputStream = ByteArrayInputStream(docxBytes),
            mimeType = "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
            fileName = "clinic_terms.docx"
        )

        assertEquals(GlossaryFileFormat.DOCX, result.format)
        assertEquals(3, result.terms.size)
        assertEquals("Antibiotic", result.terms[0].sourceTerm)
        assertEquals("آنتی‌بیوتیک", result.terms[0].targetTerm)
        assertEquals("Blood Test", result.terms[1].sourceTerm)
        assertEquals("آزمایش خون", result.terms[1].targetTerm)
        assertEquals("Dosage", result.terms[2].sourceTerm)
        assertEquals("دوز دارو", result.terms[2].targetTerm)
    }

    @Test
    fun `parseXlsx maps column A and B using sharedStrings and inlineStr even when sheet appears before sharedStrings`() {
        val sheet1Xml = """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
              <sheetData>
                <row r="1">
                  <c r="A1" t="s"><v>0</v></c>
                  <c r="B1" t="s"><v>1</v></c>
                </row>
                <row r="2">
                  <c r="A2" t="s"><v>2</v></c>
                  <c r="B2" t="s"><v>3</v></c>
                </row>
                <row r="3">
                  <c r="A3" t="inlineStr"><is><t>MRI Scan</t></is></c>
                  <c r="B3" t="inlineStr"><is><t>ام‌آرآی</t></is></c>
                </row>
                <row r="4">
                  <c r="A4" t="s"><v>4</v></c>
                </row>
              </sheetData>
            </worksheet>
        """.trimIndent()

        val sharedStringsXml = """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <sst xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" count="5" uniqueCount="5">
              <si><t>Term</t></si>
              <si><t>Translation</t></si>
              <si><r><t>Insulin </t></r><r><t>Pen</t></r></si>
              <si><t>قلم انسولین</t></si>
              <si><t>Orphan term without target</t></si>
            </sst>
        """.trimIndent()

        // Put sheet1.xml BEFORE sharedStrings.xml to ensure zip order independence.
        val xlsxBytes = buildZipBytes(
            linkedMapOf(
                "xl/worksheets/sheet1.xml" to sheet1Xml,
                "xl/sharedStrings.xml" to sharedStringsXml
            )
        )

        val result = parser.parse(
            inputStream = ByteArrayInputStream(xlsxBytes),
            mimeType = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
            fileName = "pharma.xlsx"
        )

        assertEquals(GlossaryFileFormat.XLSX, result.format)
        assertEquals(2, result.terms.size)
        assertEquals("Insulin Pen", result.terms[0].sourceTerm)
        assertEquals("قلم انسولین", result.terms[0].targetTerm)
        assertEquals("MRI Scan", result.terms[1].sourceTerm)
        assertEquals("ام‌آرآی", result.terms[1].targetTerm)
    }

    @Test
    fun `detectFormat falls back to filename extension when mimeType is generic`() {
        assertEquals(
            GlossaryFileFormat.DOCX,
            parser.detectFormat("application/octet-stream", "Legal_Glossary.DOCX")
        )
        assertEquals(
            GlossaryFileFormat.XLSX,
            parser.detectFormat(null, "terminology.xlsx")
        )
        assertTrue(
            parser.detectFormat("text/plain", "notes.txt") == GlossaryFileFormat.PLAIN_TEXT
        )
    }

    private fun buildZipBytes(entries: Map<String, String>): ByteArray {
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zip ->
            entries.forEach { (path, xml) ->
                zip.putNextEntry(ZipEntry(path))
                zip.write(xml.toByteArray(StandardCharsets.UTF_8))
                zip.closeEntry()
            }
        }
        return baos.toByteArray()
    }
}

package com.example.interpretassist.core.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontWeight
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AssistantNotesTextTest {

    private val boldStyle = SpanStyle(
        fontWeight = FontWeight.ExtraBold,
        color = Color(0xFFB45309)
    )

    @Test
    fun `parseBoldMarkdownToAnnotatedString extracts multiple bold spans with ExtraBold accent style`() {
        val input = "• Meeting with **Dr. Sarah** on **Tuesday** for **\$1,250**"
        val annotated = parseBoldMarkdownToAnnotatedString(
            text = input,
            boldStyle = boldStyle
        )

        assertEquals("• Meeting with Dr. Sarah on Tuesday for \$1,250", annotated.text)
        assertEquals(3, annotated.spanStyles.size)

        val boldTexts = annotated.spanStyles.map { span ->
            annotated.text.substring(span.start, span.end)
        }
        assertEquals(listOf("Dr. Sarah", "Tuesday", "\$1,250"), boldTexts)
        assertTrue(annotated.spanStyles.all { it.item == boldStyle })
    }

    @Test
    fun `parseBoldMarkdownToAnnotatedString handles Persian mixed-script bold spans and RTL isolation`() {
        val input = "• فشار خون **135/85** در **بیمارستان امام**"
        val annotated = parseBoldMarkdownToAnnotatedString(
            text = input,
            boldStyle = boldStyle,
            isolateDirectionRtl = true
        )

        assertTrue(annotated.text.startsWith("\u2067"))
        assertTrue(annotated.text.endsWith("\u2069"))
        assertEquals(2, annotated.spanStyles.size)
        val boldTexts = annotated.spanStyles.map { span ->
            annotated.text.substring(span.start, span.end)
        }
        assertEquals(listOf("135/85", "بیمارستان امام"), boldTexts)
    }

    @Test
    fun `parseBoldMarkdownToAnnotatedString keeps unclosed streaming bold markers intact`() {
        val partialStream = "• مبلغ **500"
        val annotated = parseBoldMarkdownToAnnotatedString(
            text = partialStream,
            boldStyle = boldStyle
        )

        assertEquals("• مبلغ **500", annotated.text)
        assertEquals(0, annotated.spanStyles.size)
    }

    @Test
    fun `splitAssistantNoteLines and normalizeBulletLine normalize dash and asterisk bullets`() {
        val raw = """
            - First point **10%**
            * Second point **WHO**
            
            • Third point **2026**
        """.trimIndent()

        val lines = splitAssistantNoteLines(raw).map(::normalizeBulletLine)

        assertEquals(
            listOf(
                "• First point **10%**",
                "• Second point **WHO**",
                "• Third point **2026**"
            ),
            lines
        )
    }
}

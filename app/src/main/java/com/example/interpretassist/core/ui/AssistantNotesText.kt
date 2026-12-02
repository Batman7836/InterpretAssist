package com.example.interpretassist.core.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.example.interpretassist.core.model.AppLanguage
import com.example.interpretassist.ui.theme.SoftAmber

private val AssistantBoldLightAccent = Color(0xFFB45309)
private const val RLI = "\u2067"
private const val LRI = "\u2066"
private const val PDI = "\u2069"

/**
 * High-visibility Markdown `**bold**` renderer for consecutive interpreting Assistant Mode notes.
 * Bolded terms (numbers, dates, amounts, proper nouns) are emphasized with [FontWeight.ExtraBold]
 * and a high-contrast accent color, with per-bullet RTL/LTR BiDi isolation.
 */
@Composable
fun AssistantNotesText(
    text: String,
    language: AppLanguage,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    style: TextStyle = LocalTextStyle.current,
    accentColor: Color = if (isSystemInDarkTheme()) SoftAmber else AssistantBoldLightAccent
) {
    val lines = remember(text) { splitAssistantNoteLines(text) }
    val boldStyle = remember(accentColor) {
        SpanStyle(
            fontWeight = FontWeight.ExtraBold,
            color = accentColor
        )
    }

    CompositionLocalProvider(LocalLayoutDirection provides language.layoutDirection) {
        Column(
            modifier = modifier,
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            lines.forEach { rawLine ->
                val normalized = remember(rawLine) { normalizeBulletLine(rawLine) }
                val annotated = remember(normalized, boldStyle, language.isRtl) {
                    parseBoldMarkdownToAnnotatedString(
                        text = normalized,
                        boldStyle = boldStyle,
                        isolateDirectionRtl = language.isRtl
                    )
                }
                Text(
                    text = annotated,
                    modifier = Modifier.fillMaxWidth(),
                    color = color,
                    style = style.copy(textDirection = language.textDirection)
                )
            }
        }
    }
}

fun splitAssistantNoteLines(text: String): List<String> {
    if (text.isBlank()) return emptyList()
    return text.lineSequence()
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .toList()
}

fun normalizeBulletLine(line: String): String {
    val trimmed = line.trim()
    return when {
        trimmed.startsWith("- ") -> "• ${trimmed.removePrefix("- ").trimStart()}"
        trimmed.startsWith("* ") -> "• ${trimmed.removePrefix("* ").trimStart()}"
        else -> trimmed
    }
}

/**
 * Parses `**bold**` Markdown spans into a Compose [AnnotatedString].
 * Handles multiple spans per line, streaming/unclosed `**` markers gracefully, and optional
 * Unicode directional isolation (`RLI`/`LRI` + `PDI`) so mixed-script bullets preserve BiDi order.
 */
fun parseBoldMarkdownToAnnotatedString(
    text: String,
    boldStyle: SpanStyle,
    isolateDirectionRtl: Boolean? = null
): AnnotatedString {
    return buildAnnotatedString {
        when (isolateDirectionRtl) {
            true -> append(RLI)
            false -> append(LRI)
            null -> Unit
        }

        var cursor = 0
        while (cursor < text.length) {
            val openIndex = text.indexOf("**", cursor)
            if (openIndex < 0) {
                append(text.substring(cursor))
                break
            }
            if (openIndex > cursor) {
                append(text.substring(cursor, openIndex))
            }
            val closeIndex = text.indexOf("**", openIndex + 2)
            if (closeIndex < 0) {
                // Unclosed marker (e.g., mid-stream): keep remainder literally without crashing.
                append(text.substring(openIndex))
                break
            }
            if (closeIndex == openIndex + 2) {
                // Empty `****` literal.
                append("****")
                cursor = closeIndex + 2
                continue
            }
            val highlighted = text.substring(openIndex + 2, closeIndex)
            withStyle(boldStyle) {
                append(highlighted)
            }
            cursor = closeIndex + 2
        }

        if (isolateDirectionRtl != null) {
            append(PDI)
        }
    }
}

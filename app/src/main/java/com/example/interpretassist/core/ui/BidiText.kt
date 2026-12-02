package com.example.interpretassist.core.ui

import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.core.text.BidiFormatter
import androidx.core.text.TextDirectionHeuristicsCompat
import com.example.interpretassist.core.model.AppLanguage

/**
 * Isolates a panel's layout direction (RTL/LTR) independently of the system locale so
 * source transcripts and target translations maintain proper alignment, scrolling, and BiDi order.
 */
@Composable
fun LanguageIsolatedPanel(
    language: AppLanguage,
    content: @Composable () -> Unit
) {
    CompositionLocalProvider(
        LocalLayoutDirection provides language.layoutDirection,
        content = content
    )
}

/**
 * Formats and renders text with explicit Unicode BiDi isolation (FSI/PDI) and explicit
 * Compose TextDirection so mixed-script phrases (e.g. Persian with English terms or numbers)
 * do not scramble punctuation or word order.
 */
@Composable
fun BidiIsolatedText(
    text: String,
    language: AppLanguage,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    style: TextStyle = LocalTextStyle.current,
    maxLines: Int = Int.MAX_VALUE,
    overflow: TextOverflow = TextOverflow.Clip
) {
    val isolatedText = remember(text, language.isRtl) {
        isolateBidiText(text = text, isRtl = language.isRtl)
    }

    Text(
        text = isolatedText,
        modifier = modifier,
        color = color,
        style = style.copy(textDirection = language.textDirection),
        maxLines = maxLines,
        overflow = overflow
    )
}

fun isolateBidiText(text: String, isRtl: Boolean): String {
    if (text.isEmpty()) return text
    val formatter = BidiFormatter.getInstance(isRtl)
    val heuristic = if (isRtl) {
        TextDirectionHeuristicsCompat.RTL
    } else {
        TextDirectionHeuristicsCompat.LTR
    }
    return formatter.unicodeWrap(text, heuristic, true)
}

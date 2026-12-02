package com.example.interpretassist.core.model

import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.text.style.TextDirection

enum class AppLanguage(
    val code: String,
    val displayName: String,
    val nativeName: String,
    val isRtl: Boolean
) {
    ENGLISH(
        code = "en",
        displayName = "English",
        nativeName = "English",
        isRtl = false
    ),
    PERSIAN(
        code = "fa",
        displayName = "Persian",
        nativeName = "فارسی",
        isRtl = true
    ),
    SPANISH(
        code = "es",
        displayName = "Spanish",
        nativeName = "Español",
        isRtl = false
    );

    val layoutDirection: LayoutDirection
        get() = if (isRtl) LayoutDirection.Rtl else LayoutDirection.Ltr

    val textDirection: TextDirection
        get() = if (isRtl) TextDirection.Rtl else TextDirection.Ltr

    companion object {
        fun fromCode(code: String): AppLanguage =
            entries.firstOrNull { it.code.equals(code, ignoreCase = true) } ?: ENGLISH
    }
}

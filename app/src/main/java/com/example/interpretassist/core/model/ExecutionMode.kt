package com.example.interpretassist.core.model

enum class ExecutionMode(
    val prefValue: String,
    val label: String,
    val subtitle: String
) {
    OFFLINE(
        prefValue = "offline",
        label = "Offline",
        subtitle = "On-device STT (Shenava / Whisper) + LiteRT-LM"
    ),
    ONLINE_LIVE(
        prefValue = "online_live",
        label = "Online Live",
        subtitle = "Real-time Gemini Live API streaming using your API key"
    );

    companion object {
        fun fromPrefValue(value: String?): ExecutionMode {
            return entries.firstOrNull { it.prefValue == value } ?: OFFLINE
        }
    }
}

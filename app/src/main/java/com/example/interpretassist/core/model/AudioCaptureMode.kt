package com.example.interpretassist.core.model

enum class AudioCaptureMode(
    val prefValue: String,
    val label: String,
    val subtitle: String
) {
    CLOSE_TALK(
        prefValue = "close_talk",
        label = "Close-Talk",
        subtitle = "Standard handheld / near-mic capture (VOICE_RECOGNITION)"
    ),
    MEETING_ROOM(
        prefValue = "meeting_room",
        label = "Meeting Room",
        subtitle = "Far-field table pickup with CAMCORDER AGC, noise suppressor & Smart Gain DSP"
    );

    companion object {
        fun fromPrefValue(value: String?): AudioCaptureMode {
            return entries.firstOrNull { it.prefValue == value } ?: CLOSE_TALK
        }
    }
}

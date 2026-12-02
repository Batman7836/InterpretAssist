package com.example.interpretassist.domain.model

data class GlossaryCollection(
    val id: Long,
    val name: String,
    val isActive: Boolean,
    val createdAt: Long,
    val entryCount: Int = 0
)

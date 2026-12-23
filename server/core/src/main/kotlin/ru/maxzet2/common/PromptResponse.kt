package ru.maxzet2.common

import kotlinx.serialization.Serializable

@Serializable
data class PromptResponse(
    val text: String,
)

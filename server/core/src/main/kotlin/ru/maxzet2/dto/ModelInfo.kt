package ru.maxzet2.dto

import kotlinx.serialization.Serializable

@Serializable
data class ModelInfo(
    val id: String,
    val name: String,
    val status: String,
    val type: String,
)

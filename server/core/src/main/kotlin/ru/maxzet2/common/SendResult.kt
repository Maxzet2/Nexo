package ru.maxzet2.common

import kotlinx.serialization.Serializable
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

@Serializable
data class SendResult
    @OptIn(ExperimentalUuidApi::class)
    constructor(
        val chatId: Uuid,
        val userNodeId: Uuid,
        val assistantNodeId: Uuid,
        val text: String,
    )

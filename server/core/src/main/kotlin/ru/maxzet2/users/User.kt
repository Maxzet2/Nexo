package ru.maxzet2.users

import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

data class User
    @OptIn(ExperimentalUuidApi::class)
    constructor(
        val id: Uuid,
        val name: String,
    )

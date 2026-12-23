package ru.maxzet2.client

import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.header
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.URLProtocol
import io.ktor.http.Url
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import io.ktor.serialization.kotlinx.json.json
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

@Serializable
internal data class Model(val id: String, val state: String)

@Serializable
internal data class Message(
    val id: String,
    val parentId: String? = null,
    val role: String,
    val content: String,
    val status: String,
    val modelName: String? = null,
)

@Serializable
internal data class Reply(
    val chatId: String,
    val userNodeId: String,
    val assistantNodeId: String,
    val text: String,
)

@Serializable
internal class Session(val userId: String, val username: String, val token: String)

@Serializable
internal data class ChatSummary(val chatId: String, val title: String)

@Serializable
private class Credentials(val username: String, val password: String)

@Serializable
private data class ApiError(val code: String)

internal class Failure(val code: String, val status: Int) : Exception(code)

internal data class Prompt(
    val chat: String?,
    val parent: String?,
    val edit: String?,
    val model: String,
    val text: String,
)

internal fun validServerAddress(address: String): Boolean = runCatching {
    val parsed = Url(address)
    address.startsWith(parsed.protocol.name + "://") && parsed.host.isNotBlank() &&
        address.none { it.isWhitespace() || it in "?#@" } && allowsCredentials(address)
}.getOrDefault(false)

internal fun allowsCredentials(address: String): Boolean =
    runCatching {
        val url = Url(address)
        url.protocol == URLProtocol.HTTPS ||
            url.protocol == URLProtocol.HTTP &&
            url.host.lowercase() in setOf("localhost", "127.0.0.1", "::1", "[::1]", "10.0.2.2")
    }.getOrDefault(false)

internal class NexoApi {
    private val format = Json { ignoreUnknownKeys = true }
    private val client = HttpClient {
        followRedirects = false
        install(ContentNegotiation) { json(format) }
        install(HttpTimeout) {
            connectTimeoutMillis = 6_000
            requestTimeoutMillis = 45_000
            socketTimeoutMillis = 45_000
        }
    }
    private suspend fun call(
        url: String,
        token: String? = null,
        configure: HttpRequestBuilder.() -> Unit = {},
    ): HttpResponse {
        if (token != null && !allowsCredentials(url)) throw Failure("insecure_server", 0)
        val response = client.request(url) {
            if (token != null) header(HttpHeaders.Authorization, "Bearer $token")
            configure()
        }
        if (!response.status.isSuccess()) {
            val body = response.bodyAsText()
            val code = runCatching { format.decodeFromString<ApiError>(body).code }.getOrDefault("http")
            throw Failure(code, response.status.value)
        }
        return response
    }

    suspend fun authenticate(server: String, username: String, password: String, register: Boolean): Session {
        if (!allowsCredentials(server)) throw Failure("insecure_server", 0)
        val action = if (register) "register" else "login"
        return call("$server/auth/$action") {
            method = HttpMethod.Post
            contentType(ContentType.Application.Json)
            setBody(Credentials(username, password))
        }.body()
    }

    suspend fun logout(server: String, token: String) {
        call("$server/auth/logout", token) { method = HttpMethod.Post }
    }

    suspend fun probe(server: String): Boolean {
        if (!validServerAddress(server)) return false
        val response = client.request("$server/model/get-available")
        return response.status.isSuccess() || response.status.value in listOf(401, 403)
    }

    suspend fun models(server: String, token: String) =
        call("$server/model/get-available", token).body<List<Model>>()

    suspend fun recent(server: String, token: String) =
        call("$server/chat", token).body<List<ChatSummary>>()

    suspend fun tree(server: String, token: String, chat: String) =
        call("$server/chat/$chat/messages", token).body<List<Message>>()

    suspend fun send(server: String, token: String, prompt: Prompt, key: String): Reply {
        val route = when {
            prompt.edit != null -> "/chat/messages/${prompt.edit}"
            prompt.chat != null -> "/chat/chat/message"
            else -> "/chat/chat/message-in-new-chat"
        }
        return call(server + route, token) {
            method = if (prompt.edit == null) HttpMethod.Post else HttpMethod.Patch
            header("Idempotency-Key", key)
            contentType(ContentType.Application.Json)
            setBody(
                buildJsonObject {
                    put("model", prompt.model)
                    put("message", prompt.text)
                    if (prompt.chat != null && prompt.edit == null) {
                        put("chatId", prompt.chat)
                        put("parentId", requireNotNull(prompt.parent))
                    }
                },
            )
        }.body()
    }

    fun close() = client.close()
}

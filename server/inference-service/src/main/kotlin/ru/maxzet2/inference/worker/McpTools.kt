package ru.maxzet2.inference.worker

import io.modelcontextprotocol.client.McpClient
import io.modelcontextprotocol.client.McpSyncClient
import io.modelcontextprotocol.client.transport.HttpClientStreamableHttpTransport
import io.modelcontextprotocol.json.McpJsonDefaults
import io.modelcontextprotocol.spec.McpSchema
import java.net.URI
import java.net.http.HttpClient
import java.time.Duration

internal fun runToolCommand(
    args: List<String>,
    env: Map<String, String> = System.getenv(),
): Int {
    require(args == listOf("list") || args.firstOrNull() == "call" && args.size in 2..3) {
        "Usage: inference-service tools list | tools call <name> [json-object]"
    }
    check(env["NEXO_MCP_ENABLED"] == "true") { "MCP is disabled" }
    val endpoint = URI(requireNotNull(env["NEXO_MCP_URL"]) { "Set NEXO_MCP_URL" })
    val token = env["NEXO_MCP_TOKEN"]?.takeIf(String::isNotBlank)
    val loopback = endpoint.host in setOf("127.0.0.1", "localhost", "[::1]")
    require(endpoint.scheme == "https" || endpoint.scheme == "http" && loopback && token == null) {
        "Use HTTPS for remote or authenticated MCP endpoints"
    }
    require(endpoint.host != null && endpoint.userInfo == null && endpoint.fragment == null && endpoint.query == null) {
        "Use a fixed MCP endpoint without credentials, a query or fragment"
    }
    val allowed =
        env["NEXO_MCP_TOOLS"]
            .orEmpty()
            .split(',')
            .map(String::trim)
            .filter(String::isNotEmpty)
            .toSet()
    require(allowed.isNotEmpty() && allowed.all { it.matches(Regex("[A-Za-z0-9_.-]{1,128}")) }) {
        "Set an explicit NEXO_MCP_TOOLS allowlist"
    }
    val name = args.getOrNull(1)
    require(name == null || name in allowed) { "The MCP tool is not allowed" }

    val transport =
        HttpClientStreamableHttpTransport
            .builder("${endpoint.scheme}://${endpoint.rawAuthority}")
            .endpoint(endpoint.rawPath.ifEmpty { "/" })
            .connectTimeout(Duration.ofSeconds(3))
            .customizeClient { it.followRedirects(HttpClient.Redirect.NEVER) }
            .customizeRequest { request ->
                request.timeout(Duration.ofSeconds(5))
                if (token != null) request.header("Authorization", "Bearer $token")
            }.build()
    val mapper = McpJsonDefaults.getMapper()
    return McpClient
        .sync(transport)
        .requestTimeout(Duration.ofSeconds(5))
        .initializationTimeout(Duration.ofSeconds(5))
        .build()
        .use { client ->
            client.initialize()
            val tools = client.allowedTools(allowed)
            if (name == null) {
                println(mapper.writeValueAsString(tools))
                0
            } else {
                require(tools.any { it.name() == name }) { "The MCP server did not advertise the tool" }
                val arguments = args.getOrNull(2) ?: "{}"
                require(arguments.length <= 16_384 && arguments.trimStart().startsWith("{")) {
                    "Tool arguments must be a JSON object with at most 16384 characters"
                }
                val result = client.callTool(McpSchema.CallToolRequest(mapper, name, arguments))
                println(mapper.writeValueAsString(result))
                if (result.isError() == true) 1 else 0
            }
        }
}

private fun McpSyncClient.allowedTools(allowed: Set<String>): List<McpSchema.Tool> =
    buildList {
        var cursor: String? = null
        repeat(10) {
            val page = listTools(cursor)
            addAll(page.tools().filter { it.name() in allowed })
            cursor = page.nextCursor()?.takeIf(String::isNotEmpty) ?: return@buildList
        }
        error("MCP tool listing exceeded the pagination limit")
    }

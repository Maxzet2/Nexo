package ru.maxzet2.routing.routings

import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCall
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.post
import io.ktor.server.routing.route
import io.ktor.server.routing.routing
import kotlinx.serialization.Serializable
import org.koin.ktor.ext.inject
import ru.maxzet2.error.AuthenticationRequiredException
import ru.maxzet2.service.AccountService

private val authorizationPattern = Regex("Bearer ([A-Za-z0-9_-]{43})", RegexOption.IGNORE_CASE)

internal fun ApplicationCall.bearerToken(): String =
    request.headers[HttpHeaders.Authorization]
        ?.let(authorizationPattern::matchEntire)
        ?.groupValues
        ?.get(1)
        ?: throw AuthenticationRequiredException()

@Serializable
private data class CredentialsRequest(
    val username: String,
    val password: String,
)

fun Application.configureAuthRouting() {
    val accounts: AccountService by inject()
    routing {
        route("/auth") {
            post("/register") {
                val input = call.receive<CredentialsRequest>()
                call.response.headers.append(HttpHeaders.CacheControl, "no-store")
                call.respond(HttpStatusCode.Created, accounts.register(input.username, input.password))
            }
            post("/login") {
                val input = call.receive<CredentialsRequest>()
                call.response.headers.append(HttpHeaders.CacheControl, "no-store")
                call.respond(accounts.login(input.username, input.password))
            }
            post("/logout") {
                accounts.logout(call.bearerToken())
                call.respond(HttpStatusCode.NoContent)
            }
        }
    }
}

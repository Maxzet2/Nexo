package ru.maxzet2.plugins

import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.Application
import io.ktor.server.application.install
import io.ktor.server.application.log
import io.ktor.server.plugins.BadRequestException
import io.ktor.server.plugins.statuspages.StatusPages
import io.ktor.server.response.respond
import kotlinx.coroutines.CancellationException
import ru.maxzet2.dto.ApiError
import ru.maxzet2.error.AuthenticationBusyException
import ru.maxzet2.error.AuthenticationRequiredException
import ru.maxzet2.error.ChatBusyException
import ru.maxzet2.error.ChatNotFoundException
import ru.maxzet2.error.InferenceFailedException
import ru.maxzet2.error.InferenceTimeoutException
import ru.maxzet2.error.InferenceUnavailableException
import ru.maxzet2.error.InvalidCredentialsException
import ru.maxzet2.error.InvalidRequestException
import ru.maxzet2.error.MessageNotFoundException
import ru.maxzet2.error.ModelNotFoundException
import ru.maxzet2.error.NotificationNotFoundException
import ru.maxzet2.error.NotificationsUnavailableException
import ru.maxzet2.error.PersistenceUnavailableException
import ru.maxzet2.error.ServiceException
import ru.maxzet2.error.UserNotFoundException
import ru.maxzet2.error.UsernameTakenException
import ru.maxzet2.error.WorkflowTimeoutException
import ru.maxzet2.error.WorkflowUnavailableException

fun Application.configureErrorHandling() {
    install(StatusPages) {
        exception<ServiceException> { call, error ->
            val status =
                when (error) {
                    is InvalidRequestException -> HttpStatusCode.BadRequest
                    is ChatBusyException, is UsernameTakenException -> HttpStatusCode.Conflict
                    is AuthenticationRequiredException, is InvalidCredentialsException -> HttpStatusCode.Unauthorized
                    is AuthenticationBusyException -> HttpStatusCode.TooManyRequests
                    is ChatNotFoundException,
                    is MessageNotFoundException,
                    is ModelNotFoundException,
                    is NotificationNotFoundException,
                    is UserNotFoundException,
                    -> HttpStatusCode.NotFound
                    is InferenceUnavailableException, is PersistenceUnavailableException, is WorkflowUnavailableException,
                    is NotificationsUnavailableException,
                    -> HttpStatusCode.ServiceUnavailable
                    is InferenceTimeoutException, is WorkflowTimeoutException -> HttpStatusCode.GatewayTimeout
                    is InferenceFailedException -> HttpStatusCode.BadGateway
                }
            if (error is AuthenticationRequiredException) {
                call.response.headers.append(HttpHeaders.WWWAuthenticate, "Bearer")
            }
            if (status.value >= 500) call.application.log.error(error.code, error)
            call.respond(status, ApiError(error.code, error.message!!))
        }
        exception<BadRequestException> { call, _ ->
            call.respond(HttpStatusCode.BadRequest, ApiError("invalid_request", "Invalid request body"))
        }
        exception<IllegalArgumentException> { call, error ->
            call.respond(HttpStatusCode.BadRequest, ApiError("invalid_request", error.message ?: "Invalid request"))
        }
        exception<Throwable> { call, error ->
            if (error is CancellationException) throw error
            call.application.log.error("Unhandled error", error)
            call.respond(HttpStatusCode.InternalServerError, ApiError("internal_error", "Internal server error"))
        }
    }
}

package ru.maxzet2.error

sealed class ServiceException(
    val code: String,
    message: String,
    cause: Throwable? = null,
) : RuntimeException(message, cause)

class InvalidRequestException(
    message: String,
) : ServiceException("invalid_request", message)

class ChatBusyException : ServiceException("chat_busy", "В этом чате уже идёт генерация")

class UserNotFoundException(
    id: String,
) : ServiceException("user_not_found", "Пользователь $id не найден")

class ChatNotFoundException(
    id: String,
) : ServiceException("chat_not_found", "Чат $id не найден")

class MessageNotFoundException(
    id: String,
) : ServiceException("message_not_found", "Сообщение $id не найдено")

class ModelNotFoundException(
    name: String,
) : ServiceException("model_not_found", "Модель '$name' не найдена")

class InferenceUnavailableException(
    cause: Throwable,
) : ServiceException("inference_unavailable", "Inference service is unavailable", cause)

class InferenceTimeoutException(
    cause: Throwable,
) : ServiceException("inference_timeout", "Inference service timed out", cause)

class InferenceFailedException(
    cause: Throwable,
) : ServiceException("inference_failed", "Inference service failed", cause)

class PersistenceUnavailableException(
    cause: Throwable,
) : ServiceException("persistence_unavailable", "Chat storage is unavailable", cause)

class WorkflowUnavailableException(
    cause: Throwable,
) : ServiceException("workflow_unavailable", "Generation workflow is unavailable", cause)

class WorkflowTimeoutException : ServiceException("workflow_timeout", "Generation workflow is still pending or timed out")

class NotificationNotFoundException : ServiceException("notification_not_found", "Notification not found")

class NotificationsUnavailableException(
    cause: Throwable,
) : ServiceException("notifications_unavailable", "Notifications are unavailable", cause)

class AuthenticationRequiredException : ServiceException("unauthorized", "Sign in to continue")

class InvalidCredentialsException : ServiceException("invalid_credentials", "Incorrect username or password")

class UsernameTakenException : ServiceException("username_taken", "This username is already taken")

class AuthenticationBusyException : ServiceException("auth_busy", "Too many sign-in requests")

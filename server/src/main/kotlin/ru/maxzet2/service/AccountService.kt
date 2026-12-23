package ru.maxzet2.service

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import ru.maxzet2.error.AuthenticationBusyException
import ru.maxzet2.error.AuthenticationRequiredException
import ru.maxzet2.error.InvalidCredentialsException
import ru.maxzet2.error.InvalidRequestException
import ru.maxzet2.error.PersistenceUnavailableException
import ru.maxzet2.error.UsernameTakenException
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import java.sql.Connection
import java.sql.SQLException
import java.util.Base64
import java.util.Locale
import java.util.UUID
import java.util.concurrent.Semaphore
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import javax.sql.DataSource

@Serializable
data class AuthSession(
    val userId: String,
    val username: String,
    val token: String,
)

@Serializable
data class AccountChat(
    val chatId: String,
    val title: String,
)

class AccountService(
    private val source: DataSource,
) {
    private val random = SecureRandom()
    private val tokenEncoder = Base64.getUrlEncoder().withoutPadding()
    private val usernamePattern = Regex("[a-z0-9._-]{3,64}")
    private val work = Semaphore(2)
    private val dummySalt = ByteArray(16).also(random::nextBytes)

    suspend fun register(
        username: String,
        password: String,
    ): AuthSession {
        val name = normalize(username)
        validatePassword(password)
        val salt = ByteArray(16).also(random::nextBytes)
        val derived = derive(password, salt)
        return sql { connection ->
            connection.autoCommit = false
            val id = UUID.randomUUID()
            try {
                connection
                    .prepareStatement(
                        "INSERT INTO users (id, name, username, password_salt, password_hash) VALUES (?, ?, ?, ?, ?)",
                    ).use { statement ->
                        statement.setObject(1, id)
                        statement.setString(2, name)
                        statement.setString(3, name)
                        statement.setBytes(4, salt)
                        statement.setBytes(5, derived)
                        statement.executeUpdate()
                    }
                val session = openSession(connection, id, name)
                connection.commit()
                session
            } catch (e: SQLException) {
                connection.rollback()
                if (e.sqlState == "23505") throw UsernameTakenException()
                throw e
            }
        }
    }

    suspend fun login(
        username: String,
        password: String,
    ): AuthSession {
        val name = normalize(username)
        validatePassword(password)
        val stored =
            sql { connection ->
                connection.prepareStatement("SELECT id, password_salt, password_hash FROM users WHERE username = ?").use { statement ->
                    statement.setString(1, name)
                    statement.executeQuery().use { result ->
                        if (!result.next()) {
                            null
                        } else {
                            Credentials(
                                result.getObject("id", UUID::class.java),
                                result.getBytes("password_salt"),
                                result.getBytes("password_hash"),
                            )
                        }
                    }
                }
            }
        val derived = derive(password, stored?.salt ?: dummySalt)
        if (stored == null || !MessageDigest.isEqual(stored.hash, derived)) throw InvalidCredentialsException()
        return sql { openSession(it, stored.id, name) }
    }

    suspend fun principal(token: String): String =
        sql { connection ->
            connection
                .prepareStatement(
                    "SELECT user_id FROM user_sessions WHERE token_hash = ? AND expires_at > CURRENT_TIMESTAMP",
                ).use { statement ->
                    statement.setBytes(1, tokenHash(token))
                    statement.executeQuery().use { result ->
                        if (!result.next()) throw AuthenticationRequiredException()
                        result.getObject("user_id", UUID::class.java).toString()
                    }
                }
        }

    suspend fun logout(token: String) {
        sql { connection ->
            connection
                .prepareStatement(
                    "DELETE FROM user_sessions WHERE token_hash = ? AND expires_at > CURRENT_TIMESTAMP",
                ).use { statement ->
                    statement.setBytes(1, tokenHash(token))
                    if (statement.executeUpdate() == 0) throw AuthenticationRequiredException()
                }
        }
    }

    suspend fun listChats(userId: String): List<AccountChat> =
        sql { connection ->
            connection
                .prepareStatement(
                    """
                    SELECT id, title FROM chats WHERE creator_id = ? AND deleted_at IS NULL
                    ORDER BY updated_at DESC, id DESC
                    """.trimIndent(),
                ).use { statement ->
                    statement.setObject(1, UUID.fromString(userId))
                    statement.executeQuery().use { result ->
                        buildList {
                            while (result.next()) {
                                add(AccountChat(result.getObject("id", UUID::class.java).toString(), result.getString("title")))
                            }
                        }
                    }
                }
        }

    private fun openSession(
        connection: Connection,
        user: UUID,
        username: String,
    ): AuthSession {
        val token = tokenEncoder.encodeToString(ByteArray(32).also(random::nextBytes))
        connection
            .prepareStatement(
                "INSERT INTO user_sessions (token_hash, user_id, expires_at) VALUES (?, ?, CURRENT_TIMESTAMP + INTERVAL '7 days')",
            ).use { statement ->
                statement.setBytes(1, tokenHash(token))
                statement.setObject(2, user)
                statement.executeUpdate()
            }
        return AuthSession(user.toString(), username, token)
    }

    private fun normalize(username: String): String =
        username.trim().lowercase(Locale.ROOT).also {
            if (!usernamePattern.matches(it)) {
                throw InvalidRequestException("Username must have 3–64 letters, digits, dots, underscores or dashes")
            }
        }

    private fun validatePassword(password: String) {
        if (password.length !in 8..128) throw InvalidRequestException("Password must have 8–128 characters")
    }

    private fun tokenHash(token: String) = MessageDigest.getInstance("SHA-256").digest(token.toByteArray(StandardCharsets.US_ASCII))

    private suspend fun derive(
        password: String,
        salt: ByteArray,
    ): ByteArray =
        withContext(Dispatchers.Default) {
            if (!work.tryAcquire()) throw AuthenticationBusyException()
            val spec = PBEKeySpec(password.toCharArray(), salt, 600_000, 256)
            try {
                SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
            } finally {
                spec.clearPassword()
                work.release()
            }
        }

    private suspend fun <T> sql(block: (Connection) -> T): T =
        withContext(Dispatchers.IO) {
            try {
                source.connection.use(block)
            } catch (e: SQLException) {
                throw PersistenceUnavailableException(e)
            }
        }

    private data class Credentials(
        val id: UUID,
        val salt: ByteArray,
        val hash: ByteArray,
    )
}

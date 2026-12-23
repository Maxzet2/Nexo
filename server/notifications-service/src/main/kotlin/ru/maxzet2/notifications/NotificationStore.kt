package ru.maxzet2.notifications

import ru.maxzet2.notifications.rpc.GenerationStatus
import ru.maxzet2.notifications.rpc.Notification
import java.sql.Connection
import java.sql.DriverManager
import java.sql.PreparedStatement
import java.sql.ResultSet
import java.sql.SQLException

internal data class NotificationCursor(
    val timestamp: Long,
    val id: String,
)

internal class NotificationStore(
    private val url: String,
) : AutoCloseable {
    private val lifetime =
        DriverManager.getConnection(url).also { connection ->
            try {
                connection.createStatement().use {
                    it.executeUpdate(
                        """
                        CREATE TABLE IF NOT EXISTS notifications (
                            operation_id VARCHAR(36) PRIMARY KEY,
                            user_id VARCHAR(36) NOT NULL,
                            chat_id VARCHAR(36) NOT NULL,
                            generation_status VARCHAR(30) NOT NULL,
                            created_at_ms BIGINT NOT NULL,
                            read_at_ms BIGINT
                        )
                        """.trimIndent(),
                    )
                    it.executeUpdate(
                        """
                        CREATE INDEX IF NOT EXISTS notification_feed
                        ON notifications (user_id, created_at_ms DESC, operation_id DESC)
                        """.trimIndent(),
                    )
                }
            } catch (e: SQLException) {
                connection.close()
                throw e
            }
        }

    fun record(notification: Notification): Notification =
        DriverManager.getConnection(url).use { connection ->
            try {
                connection
                    .statement(
                        """
                        INSERT INTO notifications (operation_id, user_id, chat_id, generation_status, created_at_ms)
                        VALUES (?, ?, ?, ?, ?)
                        """.trimIndent(),
                    ).use {
                        it.setString(1, notification.operationId)
                        it.setString(2, notification.userId)
                        it.setString(3, notification.chatId)
                        it.setString(4, notification.status.name)
                        it.setLong(5, System.currentTimeMillis())
                        it.executeUpdate()
                    }
            } catch (e: SQLException) {
                if (e.sqlState != "23505") throw e
            }
            requireNotNull(find(connection, notification.operationId))
        }

    fun list(
        userId: String,
        limit: Int,
        cursor: NotificationCursor?,
    ): List<Notification> =
        DriverManager.getConnection(url).use { connection ->
            val after = if (cursor == null) "" else " AND (created_at_ms < ? OR (created_at_ms = ? AND operation_id < ?))"
            val ordering = " ORDER BY created_at_ms DESC, operation_id DESC LIMIT ?"
            connection.statement("SELECT * FROM notifications WHERE user_id = ?$after$ordering").use {
                it.setString(1, userId)
                if (cursor == null) {
                    it.setInt(2, limit)
                } else {
                    it.setLong(2, cursor.timestamp)
                    it.setLong(3, cursor.timestamp)
                    it.setString(4, cursor.id)
                    it.setInt(5, limit)
                }
                it.executeQuery().use { rows -> buildList { while (rows.next()) add(rows.notification()) } }
            }
        }

    fun markRead(
        userId: String,
        operationId: String,
    ): Notification? =
        DriverManager.getConnection(url).use { connection ->
            connection
                .statement(
                    """
                    UPDATE notifications SET read_at_ms = COALESCE(read_at_ms, ?)
                    WHERE operation_id = ? AND user_id = ?
                    """.trimIndent(),
                ).use {
                    it.setLong(1, System.currentTimeMillis())
                    it.setString(2, operationId)
                    it.setString(3, userId)
                    if (it.executeUpdate() == 0) return@use null
                    find(connection, operationId)
                }
        }

    private fun find(
        connection: Connection,
        operationId: String,
    ): Notification? =
        connection.statement("SELECT * FROM notifications WHERE operation_id = ?").use { query ->
            query.setString(1, operationId)
            query.executeQuery().use { if (it.next()) it.notification() else null }
        }

    private fun Connection.statement(sql: String): PreparedStatement = prepareStatement(sql).also { it.queryTimeout = 2 }

    private fun ResultSet.notification(): Notification {
        val builder =
            Notification
                .newBuilder()
                .setOperationId(getString("operation_id"))
                .setUserId(getString("user_id"))
                .setChatId(getString("chat_id"))
                .setStatus(GenerationStatus.valueOf(getString("generation_status")))
                .setCreatedAtMs(getLong("created_at_ms"))
        val readAt = getLong("read_at_ms")
        if (!wasNull()) builder.readAtMs = readAt
        return builder.build()
    }

    override fun close() = lifetime.close()
}

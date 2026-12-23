package ru.maxzet2.notifications

import ru.maxzet2.notifications.rpc.GenerationStatus
import ru.maxzet2.notifications.rpc.Notification
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NotificationStoreTest {
    @Test
    fun `duplicate delivery retains the first row and its read timestamp`() {
        NotificationStore("jdbc:h2:mem:${UUID.randomUUID()}").use { store ->
            val user = UUID.randomUUID().toString()
            val operation = UUID.randomUUID().toString()
            val request =
                Notification
                    .newBuilder()
                    .setUserId(user)
                    .setOperationId(operation)
                    .setChatId(UUID.randomUUID().toString())
                    .setStatus(GenerationStatus.ANSWER_READY)
                    .build()
            val first = store.record(request)
            assertEquals(first, store.record(request))
            assertNull(store.markRead(UUID.randomUUID().toString(), operation))
            val read = assertNotNull(store.markRead(user, operation))
            assertTrue(read.hasReadAtMs())
            assertEquals(read, store.markRead(user, operation))
            assertEquals(read, store.record(request))
            assertEquals(listOf(read), store.list(user, 10, null))
        }
    }
}

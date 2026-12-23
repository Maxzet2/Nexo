package ru.maxzet2.client

import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.snapshots.SnapshotStateObserver
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class BranchSelectionTest {
    @Test
    fun selectingEitherBranchInvalidatesTheDisplayedConversation() {
        val state = ChatState(CoroutineScope(Dispatchers.Unconfined), "http://localhost:8080") {}
        val first = Message("first", null, "USER", "Original question", "DONE")
        val edited = Message("edited", null, "USER", "Edited question", "DONE")
        val observer = SnapshotStateObserver { it() }
        val screen = Any()
        var invalidated = false
        observer.start()
        try {
            state.chat = "chat"
            state.tree = listOf(
                first,
                Message("answer1", first.id, "ASSISTANT", "Original answer", "DONE"),
                Message("next", "answer1", "USER", "Follow-up", "DONE"),
                Message("answer2", "next", "ASSISTANT", "Follow-up answer", "DONE"),
                edited,
                Message("answer3", edited.id, "ASSISTANT", "Edited answer", "DONE"),
            )
            Snapshot.sendApplyNotifications()

            fun observeBranch(expected: List<String>) {
                invalidated = false
                observer.observeReads(screen, { invalidated = true }) {
                    assertEquals(expected, state.branch.map { it.id })
                }
            }

            val original = listOf("first", "answer1", "next", "answer2")
            val revised = listOf("edited", "answer3")
            observeBranch(revised)
            state.switchBranch(first)
            Snapshot.sendApplyNotifications()
            assertTrue(invalidated, "Changing the selected branch must invalidate the screen")
            observeBranch(original)
            state.switchBranch(edited)
            Snapshot.sendApplyNotifications()
            assertTrue(invalidated, "Switching back must invalidate the screen")
            observeBranch(revised)
        } finally {
            observer.stop()
            observer.clear()
            state.close()
        }
    }
}

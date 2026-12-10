package net.neet.zoom.core.wearsync

import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SessionSyncRepliesTest {

    @Test
    fun `等到对应手表的回执`() = runTest {
        val replies = SessionSyncReplies()
        replies.arm("watch-1")

        val waiter = async { replies.await("watch-1") }
        replies.offer("watch-1", SessionSyncReply(ok = true, plate = "苏A12345"))

        assertEquals("苏A12345", waiter.await()?.plate)
    }

    @Test
    fun `没有回执时超时返回空`() = runTest {
        val replies = SessionSyncReplies()
        replies.arm("watch-1")

        assertNull(withTimeoutOrNull(1_000L) { replies.await("watch-1") })
    }

    @Test
    fun `别的手表的回执不会串到这一块`() = runTest {
        val replies = SessionSyncReplies()
        replies.arm("watch-1")

        replies.offer("watch-2", SessionSyncReply(ok = true))

        assertNull(withTimeoutOrNull(1_000L) { replies.await("watch-1") })
    }
}

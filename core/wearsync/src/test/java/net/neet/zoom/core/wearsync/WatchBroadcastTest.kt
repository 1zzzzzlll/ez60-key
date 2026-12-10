package net.neet.zoom.core.wearsync

import com.google.android.gms.wearable.Node
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class WatchBroadcastTest {

    @Test
    fun `查找手表失败时提示本机不支持同步`() = runTest {
        val result = sendToWatches(
            connectedNodes = { throw IllegalStateException("no google services") },
            queue = {},
            onQueued = { WatchSessionSync.Result.Success(it.displayName) },
        )

        assertEquals(listOf(WatchSessionSync.Result.NoGoogleServices), result)
    }

    @Test
    fun `没有连接的手表时提示未找到手表`() = runTest {
        val result = sendToWatches(
            connectedNodes = { emptyList() },
            queue = {},
            onQueued = { WatchSessionSync.Result.Success(it.displayName) },
        )

        assertEquals(listOf(WatchSessionSync.Result.NoWatch), result)
    }

    @Test
    fun `消息入队失败的手表记为发送失败 其余手表照常`() = runTest {
        val result = sendToWatches(
            connectedNodes = { listOf(node("watch-1"), node("watch-2")) },
            queue = { if (it.id == "watch-1") throw IllegalStateException("offline") },
            onQueued = { WatchSessionSync.Result.Success(it.displayName) },
        )

        assertEquals(
            listOf(
                WatchSessionSync.Result.Failed("watch-1", "发送失败"),
                WatchSessionSync.Result.Success("watch-2"),
            ),
            result,
        )
    }

    @Test
    fun `入队成功后结果由调用方给出`() = runTest {
        val result = sendToWatches(
            connectedNodes = { listOf(node("watch-1")) },
            queue = {},
            onQueued = { WatchSessionSync.Result.Failed(it.displayName, "登录态写入本机失败") },
        )

        assertEquals(listOf(WatchSessionSync.Result.Failed("watch-1", "登录态写入本机失败")), result)
    }

    @Test
    fun `查找手表时被取消会向上抛出取消`() = runTest {
        assertFailsWith<CancellationException> {
            sendToWatches(
                connectedNodes = { throw CancellationException("cancelled") },
                queue = {},
                onQueued = { WatchSessionSync.Result.NoWatch },
            )
        }
    }

    @Test
    fun `发送消息时被取消会向上抛出取消`() = runTest {
        assertFailsWith<CancellationException> {
            sendToWatches(
                connectedNodes = { listOf(node("watch-1")) },
                queue = { throw CancellationException("cancelled") },
                onQueued = { WatchSessionSync.Result.NoWatch },
            )
        }
    }

    private fun node(id: String): Node = object : Node {
        override fun getId(): String = id

        override fun getDisplayName(): String = id

        override fun isNearby(): Boolean = false
    }
}

package net.neet.zoom.core.wearsync

import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

@Singleton
class SessionSyncReplies @Inject constructor() {
    private val lock = Mutex()
    private val pending = mutableMapOf<String, CompletableDeferred<SessionSyncReply>>()

    /** 发送前登记。同一块手表上一次没等到的回执随之作废。 */
    suspend fun arm(nodeId: String) {
        lock.withLock { pending[nodeId] = CompletableDeferred() }
    }

    suspend fun await(nodeId: String): SessionSyncReply? {
        val waiter = lock.withLock { pending[nodeId] } ?: return null
        return waiter.await()
    }

    suspend fun offer(nodeId: String, reply: SessionSyncReply) {
        // 不移除登记：回执可能比发送方开始等待更早到达，下一次登记会替换它。
        lock.withLock { pending[nodeId] }?.complete(reply)
    }
}

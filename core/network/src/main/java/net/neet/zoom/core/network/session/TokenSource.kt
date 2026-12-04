package net.neet.zoom.core.network.session

fun interface TokenSource {
    fun token(): String
}

fun interface CommunityTokenSource {
    fun authorization(): String
}

fun interface TokenRefresher {
    suspend fun refresh(): String?
}

fun interface SessionInvalidator {
    /** [reason] 只进诊断日志，不能带 token。 */
    fun onExpired(reason: String)
}

package net.neet.zoom.core.sign

/**
 * 社区网关请求签名。
 *
 * `X-Signature = MD5(X-Sign-time + X-Nonce + SIGN_SALT)`
 */
object CommunitySigner {
    const val CLIENT_ID = "app"
    const val CLIENT_SECRET = "app"
    const val SIGN_SALT =
        "PmBabqXi8dUgYOh7cR1TGCpWiLvcKMQKbs4kEMhbqUWInsv1uh4W+PkNQTVs1P4yhCJubzUw2OG5TjvjyMQIDAQAB"

    private const val NONCE_CHARS =
        "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789"

    fun signTime(): String = System.currentTimeMillis().toString()

    fun nonce(length: Int = 16): String {
        val rnd = java.security.SecureRandom()
        return buildString(length) {
            repeat(length) { append(NONCE_CHARS[rnd.nextInt(NONCE_CHARS.length)]) }
        }
    }

    fun signature(signTime: String, nonce: String): String =
        Hashing.md5Hex(signTime + nonce + SIGN_SALT)

    fun bearer(token: String): String {
        val raw = token.trim()
        if (raw.isBlank()) return ""
        return if (raw.startsWith("Bearer ", ignoreCase = true)) raw else "Bearer $raw"
    }
}

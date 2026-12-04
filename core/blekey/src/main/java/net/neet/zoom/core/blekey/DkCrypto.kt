package net.neet.zoom.core.blekey

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.io.ByteArrayOutputStream
import java.math.BigInteger
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.Signature
import java.security.interfaces.RSAPublicKey
import java.security.spec.RSAKeyGenParameterSpec
import java.security.spec.X509EncodedKeySpec
import java.util.Calendar
import java.util.TreeMap
import javax.crypto.Cipher
import javax.security.auth.x500.X500Principal

/**
 * 数字钥匙请求签名与加密：
 * TreeMap 加 nonce → 值拼接 SHA-256 → Keystore `NONEwithRSA` →
 * compact JSON 再用服务端公钥 `RSA/None/PKCS1Padding` 分块加密。
 */
internal object DkCrypto {
    const val ALIAS = "net.neet.zoom.blekey2048"

    /** 2048 位密钥的单块密文长度。 */
    private const val RSA_DECRYPT_BLOCK = 256

    fun ensureKey(@Suppress("UNUSED_PARAMETER") context: Context) {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        if (ks.containsAlias(ALIAS)) return
        val start = Calendar.getInstance().time
        val end = Calendar.getInstance().apply { add(Calendar.YEAR, 100) }.time
        val spec = KeyGenParameterSpec.Builder(
            ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT or KeyProperties.PURPOSE_SIGN,
        )
            .setKeySize(2048)
            .setDigests(KeyProperties.DIGEST_SHA256, KeyProperties.DIGEST_NONE)
            .setUserAuthenticationRequired(false)
            .setCertificateSubject(X500Principal("CN=zoom"))
            .setCertificateSerialNumber(BigInteger.ONE)
            .setCertificateNotBefore(start)
            .setCertificateNotAfter(end)
            .setSignaturePaddings(KeyProperties.SIGNATURE_PADDING_RSA_PKCS1)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_RSA_PKCS1)
            .setAlgorithmParameterSpec(RSAKeyGenParameterSpec(2048, RSAKeyGenParameterSpec.F4))
            .build()
        KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_RSA, "AndroidKeyStore").apply {
            initialize(spec)
            generateKeyPair()
        }
    }

    fun publicKeyBytes(): ByteArray {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        return ks.getCertificate(ALIAS)?.publicKey?.encoded
            ?: error("数字钥匙公钥不存在")
    }

    fun publicKeyBase64(): String = Base64.encodeToString(publicKeyBytes(), Base64.NO_WRAP)

    fun publicKeyFingerprint(): String {
        val hex = MessageDigest.getInstance("MD5").digest(publicKeyBytes())
            .joinToString("") { "%02x".format(it) }
        return hex.substring(8, 24)
    }

    fun signedParams(params: Map<String, String>): Map<String, String> {
        val tree = TreeMap(params)
        tree["nonce"] = hexNonce(16)
        val concat = tree.values.joinToString("")
        val sha = MessageDigest.getInstance("SHA-256").digest(concat.toByteArray(Charsets.UTF_8))
        val sig = signNoneWithRsa(sha) ?: error("数字钥匙签名失败")
        tree["privateKeySign"] = Base64.encodeToString(sig, Base64.NO_WRAP)
        return tree
    }

    fun compactJson(params: Map<String, String>): String {
        val tree = if (params is TreeMap) params else TreeMap(params)
        return buildString {
            append('{')
            tree.entries.forEachIndexed { i, (k, v) ->
                if (i > 0) append(',')
                append('"').append(gsonEscape(k)).append('"').append(':')
                append('"').append(gsonEscape(v)).append('"')
            }
            append('}')
        }
    }

    fun encryptPkcs1(plain: String, serverPublicKey: String): String {
        val keyBytes = Base64.decode(
            serverPublicKey.replace("\r", "").replace("\n", "")
                .replace("-----BEGIN PUBLIC KEY-----", "")
                .replace("-----END PUBLIC KEY-----", "")
                .replace(" ", ""),
            Base64.DEFAULT,
        )
        val publicKey = KeyFactory.getInstance("RSA").generatePublic(X509EncodedKeySpec(keyBytes)) as RSAPublicKey
        val block = (publicKey.modulus.toString(2).length / 8) - 11
        val cipher = Cipher.getInstance("RSA/None/PKCS1Padding")
        cipher.init(Cipher.ENCRYPT_MODE, publicKey)
        val input = plain.toByteArray(Charsets.UTF_8)
        val out = ByteArrayOutputStream()
        var offset = 0
        while (offset < input.size) {
            val len = minOf(block, input.size - offset)
            out.write(cipher.doFinal(input, offset, len))
            offset += len
        }
        return Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
    }

    /**
     * 解密云端下发的钥匙材料：
     * `cardInfoEnc` / `dkeyEnc` 是 **hex 串**，用注册时那把 Keystore 私钥
     * `RSA/ECB/PKCS1Padding` 按 256 字节分块解密。
     */
    fun decryptKeyMaterial(hex: String): ByteArray? {
        if (hex.isBlank()) return null
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val key = ks.getKey(ALIAS, null) as? PrivateKey ?: return null
        return runCatching {
            val input = BleFrame.bytes(hex)
            val cipher = Cipher.getInstance("RSA/ECB/PKCS1Padding")
            cipher.init(Cipher.DECRYPT_MODE, key)
            val out = ByteArrayOutputStream()
            var offset = 0
            while (offset < input.size) {
                val len = minOf(RSA_DECRYPT_BLOCK, input.size - offset)
                out.write(cipher.doFinal(input, offset, len))
                offset += len
            }
            out.toByteArray()
        }.getOrNull()
    }

    private fun signNoneWithRsa(digest: ByteArray): ByteArray? {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val key = ks.getKey(ALIAS, null) as? PrivateKey ?: return null
        return runCatching {
            val sig = Signature.getInstance("NONEwithRSA")
            sig.initSign(key)
            sig.update(digest)
            sig.sign()
        }.getOrNull()
    }

    private fun hexNonce(chars: Int): String {
        val alphabet = "0123456789ABCDEF"
        val rnd = SecureRandom()
        return CharArray(chars) { alphabet[rnd.nextInt(16)] }.concatToString()
    }

    private fun gsonEscape(raw: String): String = buildString(raw.length) {
        raw.forEach { c ->
            when (c) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                '<' -> append("\\u003c")
                '>' -> append("\\u003e")
                '&' -> append("\\u0026")
                '=' -> append("\\u003d")
                '\'' -> append("\\u0027")
                else -> append(c)
            }
        }
    }
}

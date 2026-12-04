package net.neet.zoom.core.network.crypto

import android.util.Base64
import java.security.KeyFactory
import java.security.interfaces.RSAPublicKey
import java.security.spec.X509EncodedKeySpec
import javax.crypto.Cipher

object RsaSafe {
    fun encrypt(plain: String, publicKeyPem: String): String {
        val keyBytes = Base64.decode(publicKeyPem.replace("\r", "").replace("\n", ""), Base64.DEFAULT)
        val publicKey = KeyFactory.getInstance("RSA").generatePublic(X509EncodedKeySpec(keyBytes)) as RSAPublicKey
        val cipher = Cipher.getInstance("RSA/ECB/OAEPWithSHA256AndMGF1Padding")
        cipher.init(Cipher.ENCRYPT_MODE, publicKey)
        val out = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(out, Base64.NO_WRAP)
    }
}

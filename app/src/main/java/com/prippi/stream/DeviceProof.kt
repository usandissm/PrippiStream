package com.prippi.stream

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.net.HttpURLConnection
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.Signature
import java.util.UUID

/** Never export the signing key. Both the Kotlin and Python clients use this provider. */
object DeviceProof {
    private const val alias = "prippi.access.v2"
    private val key by lazy {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        if (!ks.containsAlias(alias)) {
            KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_RSA, "AndroidKeyStore").apply {
                initialize(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_SIGN)
                    .setKeySize(2048).setDigests(KeyProperties.DIGEST_SHA256)
                    .setSignaturePaddings(KeyProperties.SIGNATURE_PADDING_RSA_PKCS1).build())
                generateKeyPair()
            }
        }
        ks.getEntry(alias, null) as KeyStore.PrivateKeyEntry
    }
    private fun hex(bytes:ByteArray) = buildString {
        val digits="0123456789abcdef"
        for(b in bytes){append(digits[(b.toInt() ushr 4) and 15]);append(digits[b.toInt() and 15])}
    }
    private fun digest(text:String)=hex(MessageDigest.getInstance("SHA-256").digest(text.toByteArray()))
    @JvmStatic fun enrollment()="rsa:"+hex(key.certificate.publicKey.encoded)
    @JvmStatic fun proof(message:String):String = Signature.getInstance("SHA256withRSA").run {
        initSign(key.privateKey)
        update(message.toByteArray())
        hex(sign())
    }
    fun sign(conn:HttpURLConnection, token:String, body:String) {
        require(conn.url.protocol=="https" && conn.url.host=="prippistream-live.prippistream-profiles.workers.dev")
        val ts=(System.currentTimeMillis()/1000).toString()
        val nonce=UUID.randomUUID().toString().replace("-","")
        val msg=listOf("POST",conn.url.path,digest(token),ts,nonce,digest(body)).joinToString("\n")
        conn.instanceFollowRedirects=false
        conn.setRequestProperty("Authorization","Bearer $token")
        conn.setRequestProperty("X-Prippi-Time",ts)
        conn.setRequestProperty("X-Prippi-Nonce",nonce)
        conn.setRequestProperty("X-Prippi-Enroll",enrollment())
        conn.setRequestProperty("X-Prippi-Proof",proof(msg))
    }
}

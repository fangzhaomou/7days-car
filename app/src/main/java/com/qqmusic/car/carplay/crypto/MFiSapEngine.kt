package com.qqmusic.car.carplay.crypto

import com.qqmusic.car.carplay.mfi.MfiCoprocessor
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Apple MFi-SAP v1 (`POST /auth-setup`, 33-byte request = `[flag(1B), clientCurve25519Pub(32B)]`).
 *
 * Strictly matches Apple CoreUtils `MFiSAP_Exchange` for Auth Coprocessor 3.0:
 *  - ECDH: sharedSecret = X25519(serverPriv, clientPub)
 *  - AES-128-CTR Key = SHA-1("AES-KEY" || sharedSecret)[0..16]
 *  - AES-128-CTR IV  = SHA-1("AES-IV"  || sharedSecret)[0..16]
 *  - CP 3.0 digest   = SHA-256(serverPub || clientPub) (32 bytes) -> hardware ECDSA sign -> 64B sig
 *  - Encrypt signature with AES-128-CTR(aesKey, aesIV)
 *  - Response = serverPub(32B) || certLen(4B BE) || cert || sigLen(4B BE) || encSig
 */
class MFiSapEngine(
    private val mfi: MfiHardwareProvider = OnboardMfiProvider,
    private val log: (String) -> Unit = {},
) {
    var aesKey16: ByteArray? = null
        private set
    var aesIv16: ByteArray? = null
        private set
    private var streamCipher: Cipher? = null

    fun exchange(requestBody: ByteArray): ByteArray? {
        if (requestBody.size < 33) {
            log("[MFiSAP] ❌ /auth-setup 请求长度不足: ${requestBody.size}B (需要 33B)")
            return null
        }
        val flag = requestBody[0].toInt() and 0xFF
        val clientPub = requestBody.copyOfRange(1, 33)
        log("[MFiSAP] /auth-setup flag=0x${flag.toString(16)}, clientPub=32B")

        val (serverPriv, serverPub) = CarPlayCrypto.generateX25519KeyPair()
        val shared = CarPlayCrypto.x25519SharedSecret(serverPriv, clientPub)

        val key = sha1("AES-KEY".toByteArray(StandardCharsets.US_ASCII), shared).copyOfRange(0, 16)
        val iv = sha1("AES-IV".toByteArray(StandardCharsets.US_ASCII), shared).copyOfRange(0, 16)
        aesKey16 = key
        aesIv16 = iv

        val cipher = Cipher.getInstance("AES/CTR/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
        streamCipher = cipher

        // CP 3.0 (Auth 3.0 ECDSA P-256) signs 32-byte SHA-256(serverPub || clientPub)
        val digest32 = sha256(serverPub, clientPub)
        val cert = mfi.readCertificate()
        val sig = mfi.signChallenge(digest32)
        if (cert == null || sig == null) {
            log("[MFiSAP] ❌ 领克硬件 MFi 3.0 读证/签名失败 (cert=${cert?.size}, sig=${sig?.size})")
            return null
        }

        val encSig = cipher.update(sig) ?: sig

        val out = ByteArrayOutputStream(32 + 4 + cert.size + 4 + encSig.size)
        out.write(serverPub)
        writeU32Be(out, cert.size)
        out.write(cert)
        writeU32Be(out, encSig.size)
        out.write(encSig)

        val resp = out.toByteArray()
        log("[MFiSAP] ✅ /auth-setup 响应已生成 (${resp.size}B: pub=32B, cert=${cert.size}B, encSig=${encSig.size}B)")
        return resp
    }

    fun decryptWithSessionCipher(encrypted: ByteArray): ByteArray? {
        val c = streamCipher ?: return null
        return runCatching { c.update(encrypted) }.getOrNull()
    }

    private fun sha1(vararg chunks: ByteArray): ByteArray {
        val md = MessageDigest.getInstance("SHA-1")
        for (c in chunks) md.update(c)
        return md.digest()
    }

    private fun sha256(vararg chunks: ByteArray): ByteArray {
        val md = MessageDigest.getInstance("SHA-256")
        for (c in chunks) md.update(c)
        return md.digest()
    }

    private fun writeU32Be(out: ByteArrayOutputStream, v: Int) {
        out.write((v ushr 24) and 0xFF)
        out.write((v ushr 16) and 0xFF)
        out.write((v ushr 8) and 0xFF)
        out.write(v and 0xFF)
    }
}

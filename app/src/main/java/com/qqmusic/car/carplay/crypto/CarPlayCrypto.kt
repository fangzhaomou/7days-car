package com.qqmusic.car.carplay.crypto

import org.bouncycastle.crypto.digests.SHA512Digest
import org.bouncycastle.crypto.generators.HKDFBytesGenerator
import org.bouncycastle.crypto.modes.ChaCha20Poly1305
import org.bouncycastle.crypto.params.AEADParameters
import org.bouncycastle.crypto.params.Ed25519PrivateKeyParameters
import org.bouncycastle.crypto.params.Ed25519PublicKeyParameters
import org.bouncycastle.crypto.params.HKDFParameters
import org.bouncycastle.crypto.params.KeyParameter
import org.bouncycastle.crypto.params.X25519PrivateKeyParameters
import org.bouncycastle.crypto.params.X25519PublicKeyParameters
import org.bouncycastle.crypto.signers.Ed25519Signer
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.InputStream
import java.io.OutputStream
import java.math.BigInteger
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Cryptographic primitives for Apple HAP / Wireless CarPlay:
 *  - HKDF-SHA-512
 *  - IETF ChaCha20-Poly1305 AEAD (RFC 7539 / HAP 12-byte nonce):
 *    API 28+ / JDK 11+ 优先走原生 BoringSSL/JCA `Cipher.getInstance("ChaCha20-Poly1305")`（ThreadLocal 复用），
 *    极低 CPU 占用且兼容零拷贝偏移量；旧环境自动回落 BouncyCastle 轻量实现。
 *  - X25519 ECDH / Ed25519 Sign & Verify / SRP-6a 3072-bit
 */
object CarPlayCrypto {
    private val rng = SecureRandom()

    private val nativeChaChaAvailable: Boolean by lazy {
        runCatching {
            val c = Cipher.getInstance("ChaCha20-Poly1305")
            val k = SecretKeySpec(ByteArray(32), "ChaCha20")
            c.init(Cipher.ENCRYPT_MODE, k, IvParameterSpec(ByteArray(12)))
            c.doFinal(ByteArray(4)).size == 20
        }.getOrDefault(false)
    }

    private val nativeChaChaCipherTl = ThreadLocal.withInitial {
        Cipher.getInstance("ChaCha20-Poly1305")
    }

    private val bcChaChaCipherTl = ThreadLocal.withInitial {
        ChaCha20Poly1305()
    }

    // RFC 5054 3072-bit safe prime N used by Apple HAP / HomeKit / CarPlay
    val SRP_N: BigInteger = BigInteger(
        "FFFFFFFFFFFFFFFFC90FDAA22168C234C4C6628B80DC1CD129024E08" +
            "8A67CC74020BBEA63B139B22514A08798E3404DDEF9519B3CD3A431B" +
            "302B0A6DF25F14374FE1356D6D51C245E485B576625E7EC6F44C42E9" +
            "A637ED6B0BFF5CB6F406B7EDEE386BFB5A899FA5AE9F24117C4B1FE6" +
            "49286651ECE45B3DC2007CB8A163BF0598DA48361C55D39A69163FA8" +
            "FD24CF5F83655D23DCA3AD961C62F356208552BB9ED529077096966D" +
            "670C354E4ABC9804F1746C08CA18217C32905E462E36CE3BE39E772C" +
            "180E86039B2783A2EC07A28FB5C55DF06F4C52C9DE2BCBF695581718" +
            "3995497CEA956AE515D2261898FA051015728E5A8AAAC42DAD33170D" +
            "04507A33A85521ABDF1CBA64ECFB850458DBEF0A8AEA71575D060C7D" +
            "B3970F85A6E1E4C7ABF5AE8CDB0933D71E8C94E04A25619DCEE3D226" +
            "1AD2EE6BF12FFA06D98A0864D87602733EC86A64521F2B18177B200C" +
            "BBE117577A615D6C770988C0BAD946E208E24FA074E5AB3143DB5BFC" +
            "E0FD108E4B82D120A93AD2CAFFFFFFFFFFFFFFFF",
        16,
    )
    val SRP_G: BigInteger = BigInteger.valueOf(5)
    const val SRP_BYTES = 384

    fun randomBytes(len: Int): ByteArray = ByteArray(len).also { rng.nextBytes(it) }

    fun sha512(vararg chunks: ByteArray): ByteArray {
        val md = MessageDigest.getInstance("SHA-512")
        for (c in chunks) md.update(c)
        return md.digest()
    }

    fun hkdfSha512(ikm: ByteArray, salt: String, info: String, length: Int = 32): ByteArray {
        val gen = HKDFBytesGenerator(SHA512Digest())
        gen.init(
            HKDFParameters(
                ikm,
                salt.toByteArray(StandardCharsets.UTF_8),
                info.toByteArray(StandardCharsets.UTF_8),
            ),
        )
        val out = ByteArray(length)
        gen.generateBytes(out, 0, length)
        return out
    }

    fun hapNonceFromLabel(label8: String): ByteArray {
        val labelBytes = label8.toByteArray(StandardCharsets.US_ASCII)
        require(labelBytes.size == 8) { "HAP nonce label must be 8 bytes, got ${labelBytes.size}" }
        val nonce = ByteArray(12)
        System.arraycopy(labelBytes, 0, nonce, 4, 8)
        return nonce
    }

    fun hapNonceFromCounter(counter: Long): ByteArray {
        val nonce = ByteArray(12)
        writeHapNonceCounter(counter, nonce)
        return nonce
    }

    fun writeHapNonceCounter(counter: Long, dst12: ByteArray) {
        dst12[0] = 0; dst12[1] = 0; dst12[2] = 0; dst12[3] = 0
        for (i in 0 until 8) {
            dst12[4 + i] = ((counter ushr (i shl 3)) and 0xFFL).toByte()
        }
    }

    fun chacha20Poly1305Encrypt(
        key32: ByteArray,
        nonce12: ByteArray,
        plaintext: ByteArray,
        aad: ByteArray? = null,
    ): ByteArray = chacha20Poly1305EncryptRange(key32, nonce12, plaintext, 0, plaintext.size, aad)

    fun chacha20Poly1305EncryptRange(
        key32: ByteArray,
        nonce12: ByteArray,
        plaintext: ByteArray,
        offset: Int,
        length: Int,
        aad: ByteArray? = null,
    ): ByteArray {
        if (nativeChaChaAvailable) {
            var cipher = nativeChaChaCipherTl.get()!!
            val keySpec = SecretKeySpec(key32, "ChaCha20")
            val ivSpec = IvParameterSpec(nonce12)
            try {
                cipher.init(Cipher.ENCRYPT_MODE, keySpec, ivSpec)
            } catch (_: java.security.InvalidKeyException) {
                // JCA/Conscrypt 禁止同一 Cipher 实例连续复用完全相同的 (key, nonce)；
                // 遇配对重传/固定标签重试时重建 Cipher 兜底，常规流式自增 nonce 仍保持零分配复用。
                cipher = Cipher.getInstance("ChaCha20-Poly1305")
                nativeChaChaCipherTl.set(cipher)
                cipher.init(Cipher.ENCRYPT_MODE, keySpec, ivSpec)
            }
            if (aad != null && aad.isNotEmpty()) cipher.updateAAD(aad)
            return cipher.doFinal(plaintext, offset, length)
        }
        val cipher = bcChaChaCipherTl.get()!!
        cipher.init(true, AEADParameters(KeyParameter(key32), 128, nonce12, aad))
        val out = ByteArray(cipher.getOutputSize(length))
        val n1 = cipher.processBytes(plaintext, offset, length, out, 0)
        val n2 = cipher.doFinal(out, n1)
        return if (n1 + n2 == out.size) out else out.copyOf(n1 + n2)
    }

    fun chacha20Poly1305Decrypt(
        key32: ByteArray,
        nonce12: ByteArray,
        ciphertextWithTag: ByteArray,
        aad: ByteArray? = null,
    ): ByteArray = chacha20Poly1305DecryptRange(key32, nonce12, ciphertextWithTag, 0, ciphertextWithTag.size, aad)

    fun chacha20Poly1305DecryptRange(
        key32: ByteArray,
        nonce12: ByteArray,
        ciphertextWithTag: ByteArray,
        offset: Int,
        length: Int,
        aad: ByteArray? = null,
    ): ByteArray {
        if (nativeChaChaAvailable) {
            val cipher = nativeChaChaCipherTl.get()!!
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key32, "ChaCha20"), IvParameterSpec(nonce12))
            if (aad != null && aad.isNotEmpty()) cipher.updateAAD(aad)
            return cipher.doFinal(ciphertextWithTag, offset, length)
        }
        val cipher = bcChaChaCipherTl.get()!!
        cipher.init(false, AEADParameters(KeyParameter(key32), 128, nonce12, aad))
        val out = ByteArray(cipher.getOutputSize(length))
        val n1 = cipher.processBytes(ciphertextWithTag, offset, length, out, 0)
        val n2 = cipher.doFinal(out, n1)
        return if (n1 + n2 == out.size) out else out.copyOf(n1 + n2)
    }

    fun generateEd25519Seed(): ByteArray {
        val priv = Ed25519PrivateKeyParameters(rng)
        return priv.encoded
    }

    fun ed25519PublicKeyFromSeed(seed32: ByteArray): ByteArray {
        return Ed25519PrivateKeyParameters(seed32, 0).generatePublicKey().encoded
    }

    fun ed25519Sign(seed32: ByteArray, message: ByteArray): ByteArray {
        val signer = Ed25519Signer()
        signer.init(true, Ed25519PrivateKeyParameters(seed32, 0))
        signer.update(message, 0, message.size)
        return signer.generateSignature()
    }

    fun ed25519Verify(pub32: ByteArray, message: ByteArray, signature64: ByteArray): Boolean {
        return try {
            val verifier = Ed25519Signer()
            verifier.init(false, Ed25519PublicKeyParameters(pub32, 0))
            verifier.update(message, 0, message.size)
            verifier.verifySignature(signature64)
        } catch (_: Throwable) {
            false
        }
    }

    fun generateX25519KeyPair(): Pair<ByteArray, ByteArray> {
        val priv = X25519PrivateKeyParameters(rng)
        return priv.encoded to priv.generatePublicKey().encoded
    }

    fun x25519SharedSecret(myPriv32: ByteArray, peerPub32: ByteArray): ByteArray {
        val priv = X25519PrivateKeyParameters(myPriv32, 0)
        val peer = X25519PublicKeyParameters(peerPub32, 0)
        val secret = ByteArray(32)
        priv.generateSecret(peer, secret, 0)
        return secret
    }

    fun padBigInt(n: BigInteger, size: Int = SRP_BYTES): ByteArray {
        val raw = n.toByteArray()
        val stripped = if (raw.size > 1 && raw[0] == 0.toByte()) raw.copyOfRange(1, raw.size) else raw
        if (stripped.size == size) return stripped
        if (stripped.size > size) return stripped.copyOfRange(stripped.size - size, stripped.size)
        val out = ByteArray(size)
        System.arraycopy(stripped, 0, out, size - stripped.size, stripped.size)
        return out
    }

    /**
     * Minimal unsigned big-endian byte representation (no leading zero bytes),
     * matching Stanford libsrp / Apple CoreUtils SRP-6a hashing for H(g), A, B, and S.
     */
    fun unsignedMinimalBytes(n: BigInteger): ByteArray {
        val raw = n.toByteArray()
        var start = 0
        while (start < raw.size - 1 && raw[start] == 0.toByte()) start++
        return if (start == 0) raw else raw.copyOfRange(start, raw.size)
    }

    fun toUnsignedBigInt(bytes: ByteArray): BigInteger = BigInteger(1, bytes)

    fun concat(vararg parts: ByteArray): ByteArray {
        var total = 0
        for (p in parts) total += p.size
        val out = ByteArray(total)
        var off = 0
        for (p in parts) {
            System.arraycopy(p, 0, out, off, p.size)
            off += p.size
        }
        return out
    }
}

/**
 * Apple HAP / AirPlay 2 `NetTransportChaCha20Poly1305` framed stream wrapper.
 *
 * Wire format per frame (plaintext chunk <= 1024 bytes):
 *   [uint16 LE plaintextLen] [ChaCha20-Poly1305 ciphertext (plaintextLen bytes) + 16B tag]
 * AAD = 2-byte LE plaintextLen; Nonce = 0x00000000 || uint64 LE frameCounter.
 */
class HapEncryptedChannel(
    private val rawIn: InputStream,
    private val rawOut: OutputStream,
    private val decryptKey32: ByteArray,
    private val encryptKey32: ByteArray,
) {
    private var rxCounter = 0L
    private var txCounter = 0L
    private val writeLock = Any()
    private val readLock = Any()
    private var rxBuf = ByteArray(0)
    private var rxPos = 0

    // 复用小缓冲区，消除逐字节/逐帧分配
    private val rxLenBuf = ByteArray(2)
    private val rxNonceBuf = ByteArray(12)
    private var rxCipherScratch = ByteArray(1040)
    private val txAadBuf = ByteArray(2)
    private val txNonceBuf = ByteArray(12)
    private val txOneByte = ByteArray(1)

    val inputStream: InputStream = object : InputStream() {
        override fun read(): Int {
            synchronized(readLock) {
                if (rxPos >= rxBuf.size) {
                    val next = readDecryptedFrameLocked() ?: return -1
                    rxBuf = next
                    rxPos = 0
                }
                return rxBuf[rxPos++].toInt() and 0xFF
            }
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            synchronized(readLock) {
                if (rxPos >= rxBuf.size) {
                    val next = readDecryptedFrameLocked() ?: return -1
                    rxBuf = next
                    rxPos = 0
                }
                val copy = minOf(len, rxBuf.size - rxPos)
                System.arraycopy(rxBuf, rxPos, b, off, copy)
                rxPos += copy
                return copy
            }
        }
    }

    val outputStream: OutputStream = object : OutputStream() {
        override fun write(b: Int) {
            synchronized(writeLock) {
                txOneByte[0] = b.toByte()
                writeLocked(txOneByte, 0, 1)
            }
        }

        override fun write(b: ByteArray, off: Int, len: Int) {
            synchronized(writeLock) {
                writeLocked(b, off, len)
            }
        }

        override fun flush() {
            synchronized(writeLock) {
                rawOut.flush()
            }
        }
    }

    private fun writeLocked(b: ByteArray, off: Int, len: Int) {
        var pos = off
        val end = off + len
        while (pos < end) {
            val chunk = minOf(1024, end - pos)
            txAadBuf[0] = (chunk and 0xFF).toByte()
            txAadBuf[1] = ((chunk ushr 8) and 0xFF).toByte()
            CarPlayCrypto.writeHapNonceCounter(txCounter++, txNonceBuf)
            val enc = CarPlayCrypto.chacha20Poly1305EncryptRange(encryptKey32, txNonceBuf, b, pos, chunk, txAadBuf)
            rawOut.write(txAadBuf)
            rawOut.write(enc)
            pos += chunk
        }
    }

    private fun readDecryptedFrameLocked(): ByteArray? {
        if (!readFullyOrEof(rawIn, rxLenBuf, 2)) return null
        val plainLen = (rxLenBuf[0].toInt() and 0xFF) or ((rxLenBuf[1].toInt() and 0xFF) shl 8)
        if (plainLen <= 0 || plainLen > 4096) {
            throw IllegalStateException("Invalid HAP encrypted frame length: $plainLen")
        }
        val totalLen = plainLen + 16
        if (rxCipherScratch.size < totalLen) {
            rxCipherScratch = ByteArray(totalLen)
        }
        readFullyStrict(rawIn, rxCipherScratch, totalLen)
        CarPlayCrypto.writeHapNonceCounter(rxCounter++, rxNonceBuf)
        return CarPlayCrypto.chacha20Poly1305DecryptRange(decryptKey32, rxNonceBuf, rxCipherScratch, 0, totalLen, rxLenBuf)
    }

    private fun readFullyOrEof(ins: InputStream, buf: ByteArray, len: Int): Boolean {
        var off = 0
        while (off < len) {
            val n = ins.read(buf, off, len - off)
            if (n < 0) return false
            off += n
        }
        return true
    }

    private fun readFullyStrict(ins: InputStream, buf: ByteArray, len: Int) {
        var off = 0
        while (off < len) {
            val n = ins.read(buf, off, len - off)
            if (n < 0) throw EOFException("Unexpected EOF in HAP encrypted frame")
            off += n
        }
    }
}

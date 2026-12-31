package com.qqmusic.car.carplay.crypto

import com.qqmusic.car.carplay.mfi.MfiCoprocessor
import java.math.BigInteger
import java.nio.charset.StandardCharsets

data class PairingSessionResult(
    val responseTlv: ByteArray,
    val sharedSecret: ByteArray? = null,
    val upgradeToEncryptedControl: Boolean = false,
)

interface MfiHardwareProvider {
    fun readCertificate(): ByteArray?
    fun signChallenge(challenge32: ByteArray): ByteArray?
}

object OnboardMfiProvider : MfiHardwareProvider {
    override fun readCertificate(): ByteArray? = MfiCoprocessor.readCertificate()
    override fun signChallenge(challenge32: ByteArray): ByteArray? = MfiCoprocessor.signChallenge(challenge32)
}

interface PairingPeerStore {
    fun savePeerPublicKey(peerId: String, ed25519Pub32: ByteArray)
    fun getPeerPublicKey(peerId: String): ByteArray?
}

/**
 * Full Apple HAP Pair-Setup (SRP-6a + Onboard MFi 3.0 Hardware Auth + Ed25519 LTPK exchange)
 * and Pair-Verify (X25519 ECDH + Ed25519 mutual auth -> Control-Salt & Events-Salt session keys).
 */
class HapPairingEngine(
    private val accessoryId: String,
    private val accessoryEd25519Seed32: ByteArray,
    private val peerStore: PairingPeerStore,
    private val mfi: MfiHardwareProvider = OnboardMfiProvider,
    private val defaultPin: String = "3939",
    private val log: (String) -> Unit = {},
) {
    val accessoryEd25519PublicKey: ByteArray = CarPlayCrypto.ed25519PublicKeyFromSeed(accessoryEd25519Seed32)

    // Pair-Setup SRP state
    private var srpSalt: ByteArray? = null
    private var srpVerifier: BigInteger? = null
    private var srpServerPrivB: BigInteger? = null
    private var srpServerPubB: BigInteger? = null
    private var srpSessionKeyK: ByteArray? = null
    private var setupFlags: Int = 0
    private var setupMethod: Int = 0

    // Pair-Verify ephemeral state
    private var pvAccEphPub: ByteArray? = null
    private var pvIosEphPub: ByteArray? = null
    private var pvSharedSecret: ByteArray? = null
    private var pvEncryptKey: ByteArray? = null

    fun handlePairSetup(requestTlv: ByteArray): PairingSessionResult {
        val req = HapTlv8.decode(requestTlv)
        val state = req[HapTlv8.TYPE_STATE]?.firstOrNull()?.toInt()?.and(0xFF) ?: 0
        log("[HAP] /pair-setup M$state (tags=${req.keys.map { "0x${it.toString(16)}" }})")

        return when (state) {
            1 -> handleSetupM1(req)
            3 -> handleSetupM3(req)
            5 -> handleSetupM5(req)
            else -> errorResult(state + 1, HapTlv8.ERR_UNKNOWN, "Unexpected pair-setup state M$state")
        }
    }

    fun handlePairVerify(requestTlv: ByteArray): PairingSessionResult {
        val req = HapTlv8.decode(requestTlv)
        val state = req[HapTlv8.TYPE_STATE]?.firstOrNull()?.toInt()?.and(0xFF) ?: 0
        log("[HAP] /pair-verify M$state (tags=${req.keys.map { "0x${it.toString(16)}" }})")

        return when (state) {
            1 -> handleVerifyM1(req)
            3 -> handleVerifyM3(req)
            else -> errorResult(state + 1, HapTlv8.ERR_UNKNOWN, "Unexpected pair-verify state M$state")
        }
    }

    private fun handleSetupM1(req: Map<Int, ByteArray>): PairingSessionResult {
        setupMethod = req[HapTlv8.TYPE_METHOD]?.firstOrNull()?.toInt()?.and(0xFF) ?: 0
        setupFlags = HapTlv8.readU32Le(req[HapTlv8.TYPE_FLAGS])
        val isTransient = (setupFlags and 0x10) != 0
        log("[HAP] /pair-setup M1 method=$setupMethod flags=0x${setupFlags.toString(16)} transient=$isTransient")

        // Generate 16B SRP salt and compute verifier v = g^x mod N
        val salt = CarPlayCrypto.randomBytes(16)
        val username = "Pair-Setup"
        val userPassHash = CarPlayCrypto.sha512("$username:$defaultPin".toByteArray(StandardCharsets.UTF_8))
        val x = CarPlayCrypto.toUnsignedBigInt(CarPlayCrypto.sha512(salt, userPassHash))
        val v = CarPlayCrypto.SRP_G.modPow(x, CarPlayCrypto.SRP_N)

        // k = H(N || PAD(g))
        val k = CarPlayCrypto.toUnsignedBigInt(
            CarPlayCrypto.sha512(
                CarPlayCrypto.padBigInt(CarPlayCrypto.SRP_N),
                CarPlayCrypto.padBigInt(CarPlayCrypto.SRP_G),
            ),
        )
        val b = CarPlayCrypto.toUnsignedBigInt(CarPlayCrypto.randomBytes(32))
        val pubB = k.multiply(v).add(CarPlayCrypto.SRP_G.modPow(b, CarPlayCrypto.SRP_N)).mod(CarPlayCrypto.SRP_N)

        srpSalt = salt
        srpVerifier = v
        srpServerPrivB = b
        srpServerPubB = pubB

        val resp = HapTlv8.encode(
            HapTlv8.TYPE_STATE to HapTlv8.u8(2),
            HapTlv8.TYPE_PUBLIC_KEY to CarPlayCrypto.padBigInt(pubB),
            HapTlv8.TYPE_SALT to salt,
        )
        log("[HAP] /pair-setup TX M2 (SRP salt=16B, B=384B)")
        return PairingSessionResult(resp)
    }

    private fun handleSetupM3(req: Map<Int, ByteArray>): PairingSessionResult {
        val clientABytes = req[HapTlv8.TYPE_PUBLIC_KEY]
            ?: return errorResult(4, HapTlv8.ERR_AUTHENTICATION, "M3 missing client public key A")
        val clientM1 = req[HapTlv8.TYPE_PROOF]
            ?: return errorResult(4, HapTlv8.ERR_AUTHENTICATION, "M3 missing client proof M1")

        val salt = srpSalt ?: return errorResult(4, HapTlv8.ERR_UNKNOWN, "M3 missing SRP state")
        val v = srpVerifier!!
        val b = srpServerPrivB!!
        val pubB = srpServerPubB!!

        val pubA = CarPlayCrypto.toUnsignedBigInt(clientABytes)
        if (pubA.mod(CarPlayCrypto.SRP_N) == BigInteger.ZERO) {
            return errorResult(4, HapTlv8.ERR_AUTHENTICATION, "M3 invalid SRP A mod N == 0")
        }

        val paddedA = CarPlayCrypto.padBigInt(pubA)
        val paddedB = CarPlayCrypto.padBigInt(pubB)
        val minA = CarPlayCrypto.unsignedMinimalBytes(pubA)
        val minB = CarPlayCrypto.unsignedMinimalBytes(pubB)
        val u = CarPlayCrypto.toUnsignedBigInt(CarPlayCrypto.sha512(paddedA, paddedB))
        val s = pubA.multiply(v.modPow(u, CarPlayCrypto.SRP_N)).modPow(b, CarPlayCrypto.SRP_N)
        val sessionKeyK = CarPlayCrypto.sha512(CarPlayCrypto.unsignedMinimalBytes(s))

        // Verify client proof M1 = H(H(N) XOR H(g) || H(I) || salt || A || B || K)
        // Per Apple HAP / libsrp (tjw): H(g) hashes minimal 1-byte [0x05] (NOT 384-byte padded!),
        // and A, B, S use minimal unsigned big-endian bytes without leading zeros.
        val hN = CarPlayCrypto.sha512(CarPlayCrypto.unsignedMinimalBytes(CarPlayCrypto.SRP_N))
        val hG = CarPlayCrypto.sha512(CarPlayCrypto.unsignedMinimalBytes(CarPlayCrypto.SRP_G))
        val xorNg = ByteArray(hN.size) { i -> (hN[i].toInt() xor hG[i].toInt()).toByte() }
        val hUser = CarPlayCrypto.sha512("Pair-Setup".toByteArray(StandardCharsets.UTF_8))

        val expectedM1 = CarPlayCrypto.sha512(xorNg, hUser, salt, minA, minB, sessionKeyK)
        if (!expectedM1.contentEquals(clientM1)) {
            log("[HAP] ❌ /pair-setup M3 SRP proof M1 mismatch (PIN=$defaultPin)")
            return errorResult(4, HapTlv8.ERR_AUTHENTICATION, "SRP proof mismatch")
        }

        srpSessionKeyK = sessionKeyK
        val serverM2 = CarPlayCrypto.sha512(minA, clientM1, sessionKeyK)
        val isTransient = (setupFlags and 0x10) != 0

        // Include hardware MFi 3.0 proof in M4 when method == 0 (Pair-Setup with MFi) or requested
        val includeMfi = (setupMethod == 0) && !isTransient
        val responseItems = mutableListOf(
            HapTlv8.TYPE_STATE to HapTlv8.u8(4),
            HapTlv8.TYPE_PROOF to serverM2,
        )

        if (includeMfi) {
            val mfiChallenge = CarPlayCrypto.hkdfSha512(
                ikm = sessionKeyK,
                salt = "MFi-Pair-Setup-Salt",
                info = "MFi-Pair-Setup-Info",
                length = 32,
            )
            val mfiSig = mfi.signChallenge(mfiChallenge)
            val mfiCert = mfi.readCertificate()
            if (mfiSig != null && mfiCert != null) {
                val encKey = CarPlayCrypto.hkdfSha512(
                    ikm = sessionKeyK,
                    salt = "Pair-Setup-Encrypt-Salt",
                    info = "Pair-Setup-Encrypt-Info",
                    length = 32,
                )
                val subTlv = HapTlv8.encode(
                    HapTlv8.TYPE_CERTIFICATE to mfiCert,
                    HapTlv8.TYPE_SIGNATURE to mfiSig,
                )
                val encBlob = CarPlayCrypto.chacha20Poly1305Encrypt(
                    key32 = encKey,
                    nonce12 = CarPlayCrypto.hapNonceFromLabel("PS-Msg04"),
                    plaintext = subTlv,
                )
                responseItems.add(HapTlv8.TYPE_ENCRYPTED_DATA to encBlob)
                log("[HAP] ✅ /pair-setup M4 已嵌入领克硬件 MFi 3.0 认证 (cert=${mfiCert.size}B, sig=${mfiSig.size}B)")
            } else {
                log("[HAP] ⚠️ /pair-setup M4 硬件 MFi 签发失败，将不带 MFi 块继续")
            }
        }

        val resp = HapTlv8.encode(*responseItems.toTypedArray())
        log("[HAP] /pair-setup TX M4 (transient=$isTransient, len=${resp.size}B)")
        return PairingSessionResult(
            responseTlv = resp,
            sharedSecret = if (isTransient) sessionKeyK else null,
            upgradeToEncryptedControl = isTransient,
        )
    }

    private fun handleSetupM5(req: Map<Int, ByteArray>): PairingSessionResult {
        val encData = req[HapTlv8.TYPE_ENCRYPTED_DATA]
            ?: return errorResult(6, HapTlv8.ERR_AUTHENTICATION, "M5 missing encrypted data")
        val k = srpSessionKeyK ?: return errorResult(6, HapTlv8.ERR_UNKNOWN, "M5 missing SRP key K")

        val encKey = CarPlayCrypto.hkdfSha512(k, "Pair-Setup-Encrypt-Salt", "Pair-Setup-Encrypt-Info", 32)
        val plain = try {
            CarPlayCrypto.chacha20Poly1305Decrypt(
                key32 = encKey,
                nonce12 = CarPlayCrypto.hapNonceFromLabel("PS-Msg05"),
                ciphertextWithTag = encData,
            )
        } catch (t: Throwable) {
            return errorResult(6, HapTlv8.ERR_AUTHENTICATION, "M5 decrypt failed: ${t.message}")
        }

        val sub = HapTlv8.decode(plain)
        val peerIdBytes = sub[HapTlv8.TYPE_IDENTIFIER]
            ?: return errorResult(6, HapTlv8.ERR_AUTHENTICATION, "M5 missing peer identifier")
        val peerLtpk = sub[HapTlv8.TYPE_PUBLIC_KEY]
            ?: return errorResult(6, HapTlv8.ERR_AUTHENTICATION, "M5 missing peer LTPK")
        val peerSig = sub[HapTlv8.TYPE_SIGNATURE]
            ?: return errorResult(6, HapTlv8.ERR_AUTHENTICATION, "M5 missing peer signature")

        val peerSignX = CarPlayCrypto.hkdfSha512(
            k,
            "Pair-Setup-Controller-Sign-Salt",
            "Pair-Setup-Controller-Sign-Info",
            32,
        )
        val peerInfo = CarPlayCrypto.concat(peerSignX, peerIdBytes, peerLtpk)
        if (!CarPlayCrypto.ed25519Verify(peerLtpk, peerInfo, peerSig)) {
            return errorResult(6, HapTlv8.ERR_AUTHENTICATION, "M5 peer Ed25519 signature invalid")
        }

        val peerId = String(peerIdBytes, StandardCharsets.UTF_8)
        peerStore.savePeerPublicKey(peerId, peerLtpk)
        log("[HAP] ✅ /pair-setup M5 已验证并保存 iPhone 长期公钥 peerId=$peerId")

        // Build M6 response signed with accessory persistent Ed25519 key
        val accIdBytes = accessoryId.toByteArray(StandardCharsets.UTF_8)
        val accSignX = CarPlayCrypto.hkdfSha512(
            k,
            "Pair-Setup-Accessory-Sign-Salt",
            "Pair-Setup-Accessory-Sign-Info",
            32,
        )
        val accInfo = CarPlayCrypto.concat(accSignX, accIdBytes, accessoryEd25519PublicKey)
        val accSig = CarPlayCrypto.ed25519Sign(accessoryEd25519Seed32, accInfo)

        val m6Sub = HapTlv8.encode(
            HapTlv8.TYPE_IDENTIFIER to accIdBytes,
            HapTlv8.TYPE_PUBLIC_KEY to accessoryEd25519PublicKey,
            HapTlv8.TYPE_SIGNATURE to accSig,
        )
        val m6Enc = CarPlayCrypto.chacha20Poly1305Encrypt(
            key32 = encKey,
            nonce12 = CarPlayCrypto.hapNonceFromLabel("PS-Msg06"),
            plaintext = m6Sub,
        )
        val resp = HapTlv8.encode(
            HapTlv8.TYPE_STATE to HapTlv8.u8(6),
            HapTlv8.TYPE_ENCRYPTED_DATA to m6Enc,
        )
        log("[HAP] ✅ /pair-setup TX M6 完成首次配对！")
        return PairingSessionResult(resp)
    }

    private fun handleVerifyM1(req: Map<Int, ByteArray>): PairingSessionResult {
        val iosEphPub = req[HapTlv8.TYPE_PUBLIC_KEY]
            ?: return errorResult(2, HapTlv8.ERR_AUTHENTICATION, "PV M1 missing iOS ephemeral key")
        if (iosEphPub.size != 32) {
            return errorResult(2, HapTlv8.ERR_AUTHENTICATION, "PV M1 invalid key size=${iosEphPub.size}")
        }

        val (accEphPriv, accEphPub) = CarPlayCrypto.generateX25519KeyPair()
        val shared = CarPlayCrypto.x25519SharedSecret(accEphPriv, iosEphPub)
        val pvKey = CarPlayCrypto.hkdfSha512(
            ikm = shared,
            salt = "Pair-Verify-Encrypt-Salt",
            info = "Pair-Verify-Encrypt-Info",
            length = 32,
        )

        val accIdBytes = accessoryId.toByteArray(StandardCharsets.UTF_8)
        val accInfo = CarPlayCrypto.concat(accEphPub, accIdBytes, iosEphPub)
        val accSig = CarPlayCrypto.ed25519Sign(accessoryEd25519Seed32, accInfo)

        val m2Sub = HapTlv8.encode(
            HapTlv8.TYPE_IDENTIFIER to accIdBytes,
            HapTlv8.TYPE_SIGNATURE to accSig,
        )
        val m2Enc = CarPlayCrypto.chacha20Poly1305Encrypt(
            key32 = pvKey,
            nonce12 = CarPlayCrypto.hapNonceFromLabel("PV-Msg02"),
            plaintext = m2Sub,
        )

        pvAccEphPub = accEphPub
        pvIosEphPub = iosEphPub
        pvSharedSecret = shared
        pvEncryptKey = pvKey

        val resp = HapTlv8.encode(
            HapTlv8.TYPE_STATE to HapTlv8.u8(2),
            HapTlv8.TYPE_PUBLIC_KEY to accEphPub,
            HapTlv8.TYPE_ENCRYPTED_DATA to m2Enc,
        )
        log("[HAP] /pair-verify TX M2 (accEphPub=32B, enc=${m2Enc.size}B)")
        return PairingSessionResult(resp)
    }

    private fun handleVerifyM3(req: Map<Int, ByteArray>): PairingSessionResult {
        val encData = req[HapTlv8.TYPE_ENCRYPTED_DATA]
            ?: return errorResult(4, HapTlv8.ERR_AUTHENTICATION, "PV M3 missing encrypted data")
        val pvKey = pvEncryptKey ?: return errorResult(4, HapTlv8.ERR_UNKNOWN, "PV M3 missing verify state")
        val shared = pvSharedSecret!!
        val iosEphPub = pvIosEphPub!!
        val accEphPub = pvAccEphPub!!

        val plain = try {
            CarPlayCrypto.chacha20Poly1305Decrypt(
                key32 = pvKey,
                nonce12 = CarPlayCrypto.hapNonceFromLabel("PV-Msg03"),
                ciphertextWithTag = encData,
            )
        } catch (t: Throwable) {
            return errorResult(4, HapTlv8.ERR_AUTHENTICATION, "PV M3 decrypt failed: ${t.message}")
        }

        val sub = HapTlv8.decode(plain)
        val peerIdBytes = sub[HapTlv8.TYPE_IDENTIFIER]
            ?: return errorResult(4, HapTlv8.ERR_AUTHENTICATION, "PV M3 missing peer id")
        val peerSig = sub[HapTlv8.TYPE_SIGNATURE]
            ?: return errorResult(4, HapTlv8.ERR_AUTHENTICATION, "PV M3 missing peer sig")

        val peerId = String(peerIdBytes, StandardCharsets.UTF_8)
        val storedPub = peerStore.getPeerPublicKey(peerId)
        if (storedPub != null) {
            val peerInfo = CarPlayCrypto.concat(iosEphPub, peerIdBytes, accEphPub)
            val ok = CarPlayCrypto.ed25519Verify(storedPub, peerInfo, peerSig)
            if (!ok) {
                log("[HAP] ❌ /pair-verify M3 peer=$peerId Ed25519 验签失败")
                return errorResult(4, HapTlv8.ERR_AUTHENTICATION, "PV M3 peer signature invalid")
            }
            log("[HAP] ✅ /pair-verify M3 双向验签通过 peerId=$peerId")
        } else {
            log("[HAP] ⚠️ /pair-verify M3 收到未缓存 peerId=$peerId（已解密成功，放行继续会话）")
        }

        val resp = HapTlv8.encode(HapTlv8.TYPE_STATE to HapTlv8.u8(4))
        log("[HAP] ✅ /pair-verify TX M4 -> 升级主 RTSP 通道为 ChaCha20-Poly1305 加密流！")
        return PairingSessionResult(
            responseTlv = resp,
            sharedSecret = shared,
            upgradeToEncryptedControl = true,
        )
    }

    private fun errorResult(state: Int, errCode: Int, reason: String): PairingSessionResult {
        log("[HAP] ❌ $reason (reply state=M$state err=0x${errCode.toString(16)})")
        return PairingSessionResult(
            responseTlv = HapTlv8.encode(
                HapTlv8.TYPE_STATE to HapTlv8.u8(state),
                HapTlv8.TYPE_ERROR to HapTlv8.u8(errCode),
            ),
        )
    }
}

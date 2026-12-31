package com.qqmusic.car.carplay.mfi

data class MfiProbeInfo(
    val deviceVersion: Int,
    val firmwareVersion: Int,
    val protoMajor: Int,
    val protoMinor: Int,
    val deviceId: Int,
    val errorCode: Int,
    val certLength: Int,
) {
    val chipLabel: String
        get() = when (deviceId) {
            0x00000300 -> "Apple Auth Coprocessor 3.0"
            0x00000200 -> "Apple Auth Coprocessor 2.0C"
            else -> "Unknown (0x${deviceId.toString(16).uppercase()})"
        }
}

/**
 * 领克 08 板载正版 Apple MFi 3.0 硬件认证协处理器（/dev/i2c-1 @ 0x10）线程安全 JNI 封装。
 * 仅调用车机主板物理芯片，严禁软件伪造；非领克设备或驱动不可用时优雅返回 null。
 */
object MfiCoprocessor {
    const val DEFAULT_I2C_DEV = "/dev/i2c-1"
    const val DEFAULT_I2C_ADDR = 0x10

    private val lock = Any()

    val isLibraryLoaded: Boolean
    val loadError: String

    init {
        var ok = false
        var err = ""
        try {
            System.loadLibrary("carplay_mfi_jni")
            ok = true
        } catch (t: Throwable) {
            err = t.message ?: t.javaClass.simpleName
        }
        isLibraryLoaded = ok
        loadError = err
    }

    fun probe(dev: String = DEFAULT_I2C_DEV, addr: Int = DEFAULT_I2C_ADDR): MfiProbeInfo? =
        synchronized(lock) {
            if (!isLibraryLoaded) return null
            val raw = runCatching { nativeProbe(dev, addr) }.getOrNull() ?: return null
            if (raw.size < 7) return null
            MfiProbeInfo(
                deviceVersion = raw[0],
                firmwareVersion = raw[1],
                protoMajor = raw[2],
                protoMinor = raw[3],
                deviceId = raw[4],
                errorCode = raw[5],
                certLength = raw[6],
            )
        }

    fun readCertificate(dev: String = DEFAULT_I2C_DEV, addr: Int = DEFAULT_I2C_ADDR): ByteArray? =
        synchronized(lock) {
            if (!isLibraryLoaded) return null
            runCatching { nativeReadCertificate(dev, addr) }.getOrNull()
        }

    fun readCertSerial(dev: String = DEFAULT_I2C_DEV, addr: Int = DEFAULT_I2C_ADDR): ByteArray? =
        synchronized(lock) {
            if (!isLibraryLoaded) return null
            runCatching { nativeReadCertSerial(dev, addr) }.getOrNull()
        }

    fun signChallenge(
        challenge: ByteArray,
        dev: String = DEFAULT_I2C_DEV,
        addr: Int = DEFAULT_I2C_ADDR,
    ): ByteArray? = synchronized(lock) {
        if (!isLibraryLoaded) return null
        runCatching { nativeSignChallenge(dev, addr, challenge) }.getOrNull()
    }

    @JvmStatic
    private external fun nativeProbe(dev: String, addr: Int): IntArray?

    @JvmStatic
    private external fun nativeReadCertificate(dev: String, addr: Int): ByteArray?

    @JvmStatic
    private external fun nativeReadCertSerial(dev: String, addr: Int): ByteArray?

    @JvmStatic
    private external fun nativeSignChallenge(dev: String, addr: Int, challenge: ByteArray): ByteArray?
}

package com.qqmusic.car

import com.qqmusic.car.cache.AppMemoryCacheRegistry
import com.qqmusic.car.spatial.NativeFlacDecoder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

class NativeFlacAndCacheTest {

    private fun buildStreamInfoHeader(
        sampleRate: Int,
        channels: Int,
        bitsPerSample: Int,
        withFlacMagic: Boolean = true,
        isLastMeta: Boolean = false,
    ): ByteArray {
        val streamInfo = ByteArray(34)
        // min/max block size = 4096
        streamInfo[0] = 0x10
        streamInfo[1] = 0x00
        streamInfo[2] = 0x10
        streamInfo[3] = 0x00
        val chMinus1 = (channels - 1) and 0x07
        val bpsMinus1 = (bitsPerSample - 1) and 0x1F
        streamInfo[10] = ((sampleRate ushr 12) and 0xFF).toByte()
        streamInfo[11] = ((sampleRate ushr 4) and 0xFF).toByte()
        streamInfo[12] = (((sampleRate and 0x0F) shl 4) or (chMinus1 shl 1) or (bpsMinus1 ushr 4)).toByte()
        streamInfo[13] = ((bpsMinus1 and 0x0F) shl 4).toByte()

        if (!withFlacMagic) return streamInfo
        val out = ByteArray(42)
        out[0] = 'f'.code.toByte()
        out[1] = 'L'.code.toByte()
        out[2] = 'a'.code.toByte()
        out[3] = 'C'.code.toByte()
        out[4] = if (isLastMeta) 0x80.toByte() else 0x00.toByte()
        out[5] = 0x00
        out[6] = 0x00
        out[7] = 34
        System.arraycopy(streamInfo, 0, out, 8, 34)
        return out
    }

    @Test
    fun parseStreamInfo_supportsCdHiResMasterAndMultichannelFlac() {
        val cases = listOf(
            Triple(44_100, 2, 16),
            Triple(96_000, 2, 24),
            Triple(192_000, 2, 24),
            Triple(48_000, 6, 24),
            Triple(48_000, 8, 16),
        )
        for ((sr, ch, bps) in cases) {
            val h42 = buildStreamInfoHeader(sr, ch, bps, withFlacMagic = true, isLastMeta = false)
            val parsed42 = NativeFlacDecoder.parseStreamInfoBitsAndSupport(listOf(h42))
            assertNotNull("42-byte STREAMINFO should parse for $sr/$ch/$bps", parsed42)
            assertEquals(sr, parsed42!!.sampleRate)
            assertEquals(ch, parsed42.channels)
            assertEquals(bps, parsed42.bitsPerSample)

            val h34 = buildStreamInfoHeader(sr, ch, bps, withFlacMagic = false)
            val parsed34 = NativeFlacDecoder.parseStreamInfoBitsAndSupport(listOf(h34))
            assertNotNull("34-byte raw STREAMINFO should parse for $sr/$ch/$bps", parsed34)
            assertEquals(sr, parsed34!!.sampleRate)
            assertEquals(ch, parsed34.channels)
            assertEquals(bps, parsed34.bitsPerSample)
        }
    }

    @Test
    fun parseStreamInfo_rejectsMalformedOrEmptyHeadersForSafeFallback() {
        assertNull(NativeFlacDecoder.parseStreamInfoBitsAndSupport(emptyList()))
        assertNull(NativeFlacDecoder.parseStreamInfoBitsAndSupport(listOf(ByteArray(12))))
        assertNull(NativeFlacDecoder.parseStreamInfoBitsAndSupport(listOf("NOT_FLAC_HEADER_BYTES_PADDING_1234567890123456".toByteArray())))
        // Non-STREAMINFO block type (e.g. VORBIS_COMMENT = 4) must safely decline
        val badType = buildStreamInfoHeader(48_000, 2, 16)
        badType[4] = 0x04
        assertNull(NativeFlacDecoder.parseStreamInfoBitsAndSupport(listOf(badType)))
    }

    @Test
    fun memoryCacheRegistry_handlesConcurrentRegisterTrimAndExceptionsSafely() {
        val trimHits = AtomicInteger(0)
        val clearImageHits = AtomicInteger(0)
        val clearNonImageHits = AtomicInteger(0)
        val pool = Executors.newFixedThreadPool(4)
        val latch = CountDownLatch(4)

        try {
            repeat(4) { worker ->
                pool.submit {
                    try {
                        repeat(12) { idx ->
                            val isImg = (idx % 2 == 0)
                            val key = "test_cache_${worker}_$idx"
                            AppMemoryCacheRegistry.register(
                                name = key,
                                isImageCache = isImg,
                                trimToFraction = { _ ->
                                    if (idx == 0) throw IllegalStateException("simulated error")
                                    trimHits.incrementAndGet()
                                },
                                clearAll = {
                                    if (isImg) clearImageHits.incrementAndGet()
                                    else clearNonImageHits.incrementAndGet()
                                },
                            )
                        }
                        // TRIM_MEMORY_RUNNING_LOW = 10
                        AppMemoryCacheRegistry.trimForLevel(10)
                        AppMemoryCacheRegistry.clearImageCaches()
                        AppMemoryCacheRegistry.clearAll()
                    } finally {
                        latch.countDown()
                    }
                }
            }
            latch.await()
            assertTrue("Trim callbacks should execute without propagating faults", trimHits.get() > 0)
            assertTrue("Image cache clear callbacks should execute", clearImageHits.get() > 0)
            assertTrue("Non-image cache clear callbacks should execute on clearAll", clearNonImageHits.get() > 0)
        } finally {
            pool.shutdownNow()
        }
    }
}

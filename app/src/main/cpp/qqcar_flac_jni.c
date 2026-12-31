/*
 * In-process Native FLAC frame decoder JNI bridge backed by dr_flac (Public Domain / MIT-0).
 *
 * Why this exists:
 *   Android has no hardware FLAC decoder; Media3 defaults to out-of-process Codec2 software
 *   decoding (c2.android.flac.decoder in media.swcodec). For 192kHz / 24bit Hi-Res Master FLAC
 *   streams, shuttling ~1.5 MB/s PCM back and forth across Binder/Ashmem consumes >21% single-core
 *   CPU (MediaCodec_loop + ExoPlayer:Playback + HwBinder + ExoPlayer:MediaCodecAdapter).
 *
 *   Running dr_flac directly inside our process with ARM64 NEON + DirectByteBuffer zero-copy
 *   eliminates all cross-process Codec2 IPC overhead while preserving 100% bit-exact lossless
 *   16-bit / 24-bit / 32-bit PCM fidelity and supporting 1..8 channels up to 655,350 Hz.
 */

#include <jni.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>
#include <android/log.h>

#define DR_FLAC_IMPLEMENTATION
#define DR_FLAC_NO_STDIO
#define DR_FLAC_NO_OGG
#define DR_FLAC_NO_CRC
#include "dr_flac.h"

#define FLOG_TAG "QqCarFlac"
#define FLOGI(...) __android_log_print(ANDROID_LOG_INFO, FLOG_TAG, __VA_ARGS__)
#define FLOGW(...) __android_log_print(ANDROID_LOG_WARN, FLOG_TAG, __VA_ARGS__)
#define FLOGE(...) __android_log_print(ANDROID_LOG_ERROR, FLOG_TAG, __VA_ARGS__)

typedef struct {
    const uint8_t* ptr;
    size_t pos;
    size_t len;
} QqFlacSlice;

typedef struct {
    drflac* flac;
    QqFlacSlice slice;
    int32_t* scratchS32;
    size_t scratchS32Cap;
    uint32_t sampleRate;
    uint32_t channels;
    uint32_t bitsPerSample;
    uint32_t maxBlockSize;
} QqFlacDecoder;

static size_t qqflac_on_read(void* pUserData, void* pBufferOut, size_t bytesToRead) {
    QqFlacDecoder* dec = (QqFlacDecoder*)pUserData;
    if (!dec || !dec->slice.ptr || dec->slice.pos >= dec->slice.len) {
        return 0;
    }
    size_t avail = dec->slice.len - dec->slice.pos;
    size_t n = (bytesToRead < avail) ? bytesToRead : avail;
    memcpy(pBufferOut, dec->slice.ptr + dec->slice.pos, n);
    dec->slice.pos += n;
    return n;
}

static drflac_bool32 qqflac_on_seek(void* pUserData, int offset, drflac_seek_origin origin) {
    QqFlacDecoder* dec = (QqFlacDecoder*)pUserData;
    if (!dec || !dec->slice.ptr) return DRFLAC_FALSE;
    int64_t target = 0;
    if (origin == DRFLAC_SEEK_SET) {
        target = (int64_t)offset;
    } else if (origin == DRFLAC_SEEK_CUR) {
        target = (int64_t)dec->slice.pos + (int64_t)offset;
    } else {
        target = (int64_t)dec->slice.len + (int64_t)offset;
    }
    if (target < 0 || (size_t)target > dec->slice.len) {
        return DRFLAC_FALSE;
    }
    dec->slice.pos = (size_t)target;
    return DRFLAC_TRUE;
}

static drflac_bool32 qqflac_on_tell(void* pUserData, drflac_int64* pCursor) {
    QqFlacDecoder* dec = (QqFlacDecoder*)pUserData;
    if (!dec || !pCursor) return DRFLAC_FALSE;
    *pCursor = (drflac_int64)dec->slice.pos;
    return DRFLAC_TRUE;
}

/*
 * Normalize Media3 FlacExtractor initializationData[0] into a minimal 42-byte
 * standalone STREAMINFO header with the last-metadata-block flag (0x80) forced on
 * so drflac_open() completes immediately without reading audio frames or trailing tags.
 */
static int build_normalized_streaminfo_header(
    const uint8_t* raw,
    size_t rawLen,
    uint8_t out42[42]
) {
    if (!raw) return 0;
    if (rawLen >= 42 && raw[0] == 'f' && raw[1] == 'L' && raw[2] == 'a' && raw[3] == 'C') {
        uint8_t blockType = raw[4] & 0x7Fu;
        uint32_t blockLen = ((uint32_t)raw[5] << 16) | ((uint32_t)raw[6] << 8) | (uint32_t)raw[7];
        if (blockType != 0 || blockLen != 34) {
            return 0;
        }
        memcpy(out42, raw, 42);
        out42[4] = 0x80u; /* STREAMINFO (0) + isLastMetadataBlock (0x80) */
        return 1;
    }
    if (rawLen == 34) {
        out42[0] = 'f';
        out42[1] = 'L';
        out42[2] = 'a';
        out42[3] = 'C';
        out42[4] = 0x80u;
        out42[5] = 0x00u;
        out42[6] = 0x00u;
        out42[7] = 0x22u; /* 34 bytes */
        memcpy(out42 + 8, raw, 34);
        return 1;
    }
    return 0;
}

JNIEXPORT jlong JNICALL
Java_com_qqmusic_car_spatial_NativeFlacDecoder_nativeInit(
    JNIEnv* env,
    jclass clazz,
    jbyteArray jHeader
) {
    (void)clazz;
    if (!jHeader) return 0;
    jsize rawLen = (*env)->GetArrayLength(env, jHeader);
    if (rawLen < 34) return 0;

    jbyte* rawBytes = (*env)->GetByteArrayElements(env, jHeader, NULL);
    if (!rawBytes) return 0;

    uint8_t hdr42[42];
    int ok = build_normalized_streaminfo_header((const uint8_t*)rawBytes, (size_t)rawLen, hdr42);
    (*env)->ReleaseByteArrayElements(env, jHeader, rawBytes, JNI_ABORT);
    if (!ok) {
        FLOGW("Unsupported FLAC initializationData header (len=%d)", (int)rawLen);
        return 0;
    }

    QqFlacDecoder* dec = (QqFlacDecoder*)calloc(1, sizeof(QqFlacDecoder));
    if (!dec) return 0;

    dec->slice.ptr = hdr42;
    dec->slice.pos = 0;
    dec->slice.len = sizeof(hdr42);

    dec->flac = drflac_open(qqflac_on_read, qqflac_on_seek, qqflac_on_tell, dec, NULL);
    dec->slice.ptr = NULL;
    dec->slice.pos = 0;
    dec->slice.len = 0;

    if (!dec->flac || dec->flac->sampleRate == 0 || dec->flac->channels == 0 || dec->flac->channels > 8) {
        FLOGE("drflac_open failed on STREAMINFO");
        if (dec->flac) drflac_close(dec->flac);
        free(dec);
        return 0;
    }

    dec->sampleRate = dec->flac->sampleRate;
    dec->channels = dec->flac->channels;
    dec->bitsPerSample = dec->flac->bitsPerSample;
    dec->maxBlockSize = dec->flac->maxBlockSizeInPCMFrames;
    if (dec->maxBlockSize == 0) {
        dec->maxBlockSize = 16384;
    }

    FLOGI(
        "Initialized in-process dr_flac: %u Hz, %u ch, %u-bit, maxBlock=%u",
        dec->sampleRate,
        dec->channels,
        dec->bitsPerSample,
        dec->maxBlockSize
    );
    return (jlong)(intptr_t)dec;
}

JNIEXPORT jint JNICALL
Java_com_qqmusic_car_spatial_NativeFlacDecoder_nativeGetSampleRate(
    JNIEnv* env, jclass clazz, jlong handle
) {
    (void)env; (void)clazz;
    QqFlacDecoder* dec = (QqFlacDecoder*)(intptr_t)handle;
    return dec ? (jint)dec->sampleRate : 0;
}

JNIEXPORT jint JNICALL
Java_com_qqmusic_car_spatial_NativeFlacDecoder_nativeGetChannels(
    JNIEnv* env, jclass clazz, jlong handle
) {
    (void)env; (void)clazz;
    QqFlacDecoder* dec = (QqFlacDecoder*)(intptr_t)handle;
    return dec ? (jint)dec->channels : 0;
}

JNIEXPORT jint JNICALL
Java_com_qqmusic_car_spatial_NativeFlacDecoder_nativeGetBitsPerSample(
    JNIEnv* env, jclass clazz, jlong handle
) {
    (void)env; (void)clazz;
    QqFlacDecoder* dec = (QqFlacDecoder*)(intptr_t)handle;
    return dec ? (jint)dec->bitsPerSample : 16;
}

JNIEXPORT jint JNICALL
Java_com_qqmusic_car_spatial_NativeFlacDecoder_nativeGetMaxBlockSize(
    JNIEnv* env, jclass clazz, jlong handle
) {
    (void)env; (void)clazz;
    QqFlacDecoder* dec = (QqFlacDecoder*)(intptr_t)handle;
    return dec ? (jint)dec->maxBlockSize : 4608;
}

JNIEXPORT void JNICALL
Java_com_qqmusic_car_spatial_NativeFlacDecoder_nativeReset(
    JNIEnv* env, jclass clazz, jlong handle
) {
    (void)env; (void)clazz;
    QqFlacDecoder* dec = (QqFlacDecoder*)(intptr_t)handle;
    if (!dec || !dec->flac) return;
    drflac__reset_cache(&dec->flac->bs);
    dec->flac->currentFLACFrame.pcmFramesRemaining = 0;
    dec->slice.ptr = NULL;
    dec->slice.pos = 0;
    dec->slice.len = 0;
}

JNIEXPORT void JNICALL
Java_com_qqmusic_car_spatial_NativeFlacDecoder_nativeRelease(
    JNIEnv* env, jclass clazz, jlong handle
) {
    (void)env; (void)clazz;
    QqFlacDecoder* dec = (QqFlacDecoder*)(intptr_t)handle;
    if (!dec) return;
    if (dec->flac) {
        drflac_close(dec->flac);
        dec->flac = NULL;
    }
    if (dec->scratchS32) {
        free(dec->scratchS32);
        dec->scratchS32 = NULL;
    }
    free(dec);
}

/*
 * Decode a single complete FLAC frame from DirectByteBuffer into DirectByteBuffer.
 * outputMode:
 *   0 = PCM_16BIT (2 bytes/sample, signed LE)
 *   1 = PCM_32BIT (4 bytes/sample, left-aligned signed LE — bit-exact for 24-bit & 32-bit Hi-Res)
 *   2 = PCM_24BIT (3 bytes/sample packed signed LE fallback)
 *
 * Returns written bytes (>= 0), or negative error code on capacity overflow.
 */
JNIEXPORT jint JNICALL
Java_com_qqmusic_car_spatial_NativeFlacDecoder_nativeDecodeFrame(
    JNIEnv* env,
    jclass clazz,
    jlong handle,
    jobject inputBuffer,
    jint inputPos,
    jint inputLen,
    jobject outputBuffer,
    jint outputCapacityBytes,
    jint outputMode
) {
    (void)clazz;
    QqFlacDecoder* dec = (QqFlacDecoder*)(intptr_t)handle;
    if (!dec || !dec->flac || !inputBuffer || !outputBuffer || inputLen <= 0 || outputCapacityBytes <= 0) {
        return 0;
    }

    const uint8_t* inBase = (const uint8_t*)(*env)->GetDirectBufferAddress(env, inputBuffer);
    uint8_t* outBase = (uint8_t*)(*env)->GetDirectBufferAddress(env, outputBuffer);
    if (!inBase || !outBase) {
        return -1;
    }

    drflac* pFlac = dec->flac;
    dec->slice.ptr = inBase + inputPos;
    dec->slice.pos = 0;
    dec->slice.len = (size_t)inputLen;

    /* Reset bitstream reader & frame state so each Media3 Extractor frame is 100% self-contained */
    drflac__reset_cache(&pFlac->bs);
    pFlac->currentFLACFrame.pcmFramesRemaining = 0;

    if (!drflac__read_and_decode_next_flac_frame(pFlac)) {
        dec->slice.ptr = NULL;
        return 0;
    }

    uint32_t frames = pFlac->currentFLACFrame.header.blockSizeInPCMFrames;
    uint32_t ch = drflac__get_channel_count_from_channel_assignment(
        pFlac->currentFLACFrame.header.channelAssignment
    );
    if (frames == 0 || ch == 0) {
        dec->slice.ptr = NULL;
        return 0;
    }

    uint32_t bytesPerSample = (outputMode == 0) ? 2u : ((outputMode == 2) ? 3u : 4u);
    size_t neededBytes = (size_t)frames * (size_t)ch * (size_t)bytesPerSample;
    if (neededBytes > (size_t)outputCapacityBytes) {
        dec->slice.ptr = NULL;
        return -2;
    }

    jint writtenBytes = 0;
    if (outputMode == 0) {
        drflac_uint64 readFrames = drflac_read_pcm_frames_s16(
            pFlac,
            (drflac_uint64)frames,
            (drflac_int16*)outBase
        );
        writtenBytes = (jint)(readFrames * ch * 2u);
    } else if (outputMode == 1) {
        drflac_uint64 readFrames = drflac_read_pcm_frames_s32(
            pFlac,
            (drflac_uint64)frames,
            (drflac_int32*)outBase
        );
        writtenBytes = (jint)(readFrames * ch * 4u);
    } else {
        size_t totalSamples = (size_t)frames * (size_t)ch;
        if (dec->scratchS32Cap < totalSamples) {
            int32_t* nb = (int32_t*)realloc(dec->scratchS32, totalSamples * sizeof(int32_t));
            if (!nb) {
                dec->slice.ptr = NULL;
                return -3;
            }
            dec->scratchS32 = nb;
            dec->scratchS32Cap = totalSamples;
        }
        drflac_uint64 readFrames = drflac_read_pcm_frames_s32(
            pFlac,
            (drflac_uint64)frames,
            (drflac_int32*)dec->scratchS32
        );
        size_t actualSamples = (size_t)readFrames * (size_t)ch;
        const int32_t* src = dec->scratchS32;
        uint8_t* dst = outBase;
        for (size_t i = 0; i < actualSamples; ++i) {
            uint32_t u = (uint32_t)src[i];
            dst[0] = (uint8_t)((u >> 8) & 0xFFu);
            dst[1] = (uint8_t)((u >> 16) & 0xFFu);
            dst[2] = (uint8_t)((u >> 24) & 0xFFu);
            dst += 3;
        }
        writtenBytes = (jint)(actualSamples * 3u);
    }

    dec->slice.ptr = NULL;
    return writtenBytes;
}

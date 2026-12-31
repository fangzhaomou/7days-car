/*
 * Native Xiph libvorbis multi-channel decoder JNI bridge for Media3 DecoderAudioRenderer.
 *
 * Why this exists:
 *   QQ Music "臻品全景声 7.1" (Q003 .ogg) streams are genuine 12-channel (7.1.4) Ogg Vorbis files.
 *   Android's built-in c2.android.vorbis.decoder (AOSP Tremolo) only supports <= 8 channels
 *   ("NoSupport [channelCount.support, 12]"), causing silent corrupted output and endless
 *   UnexpectedDiscontinuityException in ExoPlayer.
 *
 *   Official Xiph libvorbis (BSD-3-Clause) decodes arbitrary channel counts (1..255 ch, including
 *   full 12-channel 7.1.4) cleanly and adapts output channels to the device's real capability:
 *   - 12ch (7.1.4) discrete passthrough on 7.1.4 car head units (e.g. Lynk & Co 08)
 *   - 10ch (5.1.4) / 8ch (7.1) / 6ch (5.1) fold-down on partial multichannel hardware
 *   - Rich energy-preserving stereo fold-down on 2.0 tablets / Bluetooth A2DP headphones
 */

#include <jni.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>
#include <math.h>
#include <android/log.h>

#include <ogg/ogg.h>
#include <vorbis/codec.h>

#define VLOG_TAG "QqCarVorbis"
#define VLOGI(...) __android_log_print(ANDROID_LOG_INFO, VLOG_TAG, __VA_ARGS__)
#define VLOGW(...) __android_log_print(ANDROID_LOG_WARN, VLOG_TAG, __VA_ARGS__)
#define VLOGE(...) __android_log_print(ANDROID_LOG_ERROR, VLOG_TAG, __VA_ARGS__)

typedef struct {
    vorbis_info vi;
    vorbis_comment vc;
    vorbis_dsp_state vd;
    vorbis_block vb;
    int dspInitialized;
    int sourceChannels;
    int outputChannels;
    int targetLayoutCode; /* 712 => 7.1.2 (0x3018FC); 512 => 5.1.2 (0x3000FC); otherwise 10ch => 5.1.4, 8ch => 7.1 */
    int sampleRate;
    int64_t packetNo;
    int loggedRms;
    double chEnergy[16];
    int64_t chSamples;
} QqVorbisDecoder;

/* C1-continuous fast Padé-[3/2] soft knee limiter (zero libm tanhf call, strictly linear below 0.90) */
static inline int16_t float_to_pcm16(float v) {
    const float thresh = 0.90f;
    const float headroom = 0.095f;
    const float invHeadroom = 1.0f / 0.095f;
    float av = fabsf(v);
    if (av > thresh) {
        float u = (av - thresh) * invHeadroom;
        float th;
        if (u >= 3.0f) {
            th = 1.0f;
        } else {
            float u2 = u * u;
            th = u * (27.0f + u2) / (27.0f + 9.0f * u2);
        }
        float limited = thresh + headroom * th;
        v = (v >= 0.0f) ? limited : -limited;
    }
    int iv = (int)(v * 32767.0f);
    if (iv > 32767) iv = 32767;
    if (iv < -32768) iv = -32768;
    return (int16_t)iv;
}

static int choose_output_channels(int srcCh, int maxOutCh) {
    if (srcCh <= 2) return srcCh;
    if (maxOutCh >= 12 && srcCh >= 12) return 12;
    if (maxOutCh >= 10 && srcCh >= 10) return 10;
    if (maxOutCh >= 8 && srcCh >= 8) return 8;
    if (maxOutCh >= 6 && srcCh >= 6) return 6;
    return 2;
}

/*
 * Map arbitrary N-channel Vorbis (including 12ch 7.1.4, 8ch 7.1, 6ch 5.1) into
 * Android AudioFormat output channels (2 / 6 / 8 / 10 / 12).
 *
 * Standard Vorbis channel orders:
 *   6ch (5.1):   0:FL, 1:FC, 2:FR, 3:BL, 4:BR, 5:LFE
 *   8ch (7.1):   0:FL, 1:FC, 2:FR, 3:SL, 4:SR, 5:BL, 6:BR, 7:LFE
 *  12ch (7.1.4): QQ Music Q003 uses 12 discrete channels (standard ITU/Dolby 7.1.4 or
 *                Vorbis 7.1 + 4 height: FL, FR, FC, LFE, BL, BR, SL, SR, TFL, TFR, TBL, TBR).
 */
static void write_interleaved_frame(
    const QqVorbisDecoder* dec,
    float** pcm,
    int sampleIdx,
    int16_t* dst
) {
    const int sc = dec->sourceChannels;
    const int oc = dec->outputChannels;

    /* Helper to safely read channel i */
    float c[16];
    int lim = sc < 16 ? sc : 16;
    for (int i = 0; i < lim; i++) c[i] = pcm[i][sampleIdx];
    for (int i = lim; i < 16; i++) c[i] = 0.0f;

    if (sc == 1) {
        dst[0] = float_to_pcm16(c[0]);
        return;
    }
    if (sc == 2) {
        dst[0] = float_to_pcm16(c[0]);
        dst[1] = float_to_pcm16(c[1]);
        return;
    }

    /* Extract canonical 12-channel bed (FL, FR, FC, LFE, BL, BR, SL, SR, TFL, TFR, TBL, TBR) */
    float fl = 0, fr = 0, fc = 0, lfe = 0, bl = 0, br = 0, sl = 0, sr = 0;
    float tfl = 0, tfr = 0, tbl = 0, tbr = 0;

    if (sc == 6) {
        /* Standard Vorbis 5.1: FL, FC, FR, BL, BR, LFE */
        fl = c[0]; fc = c[1]; fr = c[2]; bl = c[3]; br = c[4]; lfe = c[5];
    } else if (sc == 8) {
        /* Standard Vorbis 7.1: FL, FC, FR, SL, SR, BL, BR, LFE */
        fl = c[0]; fc = c[1]; fr = c[2]; sl = c[3]; sr = c[4]; bl = c[5]; br = c[6]; lfe = c[7];
    } else if (sc == 12) {
        /* ITU / Dolby 7.1.4 channel order (FL, FR, FC, LFE, BL, BR, SL, SR, TFL, TFR, TBL, TBR) */
        fl = c[0]; fr = c[1]; fc = c[2]; lfe = c[3];
        bl = c[4]; br = c[5]; sl = c[6]; sr = c[7];
        tfl = c[8]; tfr = c[9]; tbl = c[10]; tbr = c[11];
    } else {
        /* Generic multichannel fold */
        fl = c[0]; fr = c[1];
        for (int i = 2; i < lim; i++) {
            if (i % 2 == 0) fl += c[i] * 0.5f;
            else fr += c[i] * 0.5f;
        }
    }

    if (oc == 12) {
        dst[0]  = float_to_pcm16(fl);
        dst[1]  = float_to_pcm16(fr);
        dst[2]  = float_to_pcm16(fc);
        dst[3]  = float_to_pcm16(lfe);
        dst[4]  = float_to_pcm16(bl);
        dst[5]  = float_to_pcm16(br);
        dst[6]  = float_to_pcm16(sl);
        dst[7]  = float_to_pcm16(sr);
        dst[8]  = float_to_pcm16(tfl);
        dst[9]  = float_to_pcm16(tfr);
        dst[10] = float_to_pcm16(tbl);
        dst[11] = float_to_pcm16(tbr);
    } else if (oc == 10 && dec->targetLayoutCode == 712) {
        /* Android 7.1.2 (0x3018FC): FL, FR, FC, LFE, BL, BR, SL, SR, TSL, TSR */
        dst[0] = float_to_pcm16(fl);
        dst[1] = float_to_pcm16(fr);
        dst[2] = float_to_pcm16(fc);
        dst[3] = float_to_pcm16(lfe);
        dst[4] = float_to_pcm16(bl);
        dst[5] = float_to_pcm16(br);
        dst[6] = float_to_pcm16(sl);
        dst[7] = float_to_pcm16(sr);
        dst[8] = float_to_pcm16(0.75f * tfl + 0.65f * tbl);
        dst[9] = float_to_pcm16(0.75f * tfr + 0.65f * tbr);
    } else if (oc == 10) {
        /* Android 5.1.4 (0xB40FC): FL, FR, FC, LFE, BL, BR, TFL, TFR, TBL, TBR */
        dst[0] = float_to_pcm16(fl + 0.50f * sl);
        dst[1] = float_to_pcm16(fr + 0.50f * sr);
        dst[2] = float_to_pcm16(fc);
        dst[3] = float_to_pcm16(lfe);
        dst[4] = float_to_pcm16(bl + 0.65f * sl);
        dst[5] = float_to_pcm16(br + 0.65f * sr);
        dst[6] = float_to_pcm16(tfl);
        dst[7] = float_to_pcm16(tfr);
        dst[8] = float_to_pcm16(tbl);
        dst[9] = float_to_pcm16(tbr);
    } else if (oc == 8 && dec->targetLayoutCode == 512) {
        /* Android 5.1.2 (0x3000FC): FL, FR, FC, LFE, BL, BR, TSL, TSR */
        dst[0] = float_to_pcm16(fl + 0.50f * sl);
        dst[1] = float_to_pcm16(fr + 0.50f * sr);
        dst[2] = float_to_pcm16(fc);
        dst[3] = float_to_pcm16(lfe);
        dst[4] = float_to_pcm16(bl + 0.65f * sl);
        dst[5] = float_to_pcm16(br + 0.65f * sr);
        dst[6] = float_to_pcm16(0.75f * tfl + 0.65f * tbl);
        dst[7] = float_to_pcm16(0.75f * tfr + 0.65f * tbr);
    } else if (oc == 8) {
        /* Android 7.1: FL, FR, FC, LFE, BL, BR, SL, SR */
        dst[0] = float_to_pcm16(fl + 0.65f * tfl);
        dst[1] = float_to_pcm16(fr + 0.65f * tfr);
        dst[2] = float_to_pcm16(fc);
        dst[3] = float_to_pcm16(lfe);
        dst[4] = float_to_pcm16(bl + 0.65f * tbl);
        dst[5] = float_to_pcm16(br + 0.65f * tbr);
        dst[6] = float_to_pcm16(sl);
        dst[7] = float_to_pcm16(sr);
    } else if (oc == 6) {
        /* Android 5.1: FL, FR, FC, LFE, BL, BR */
        dst[0] = float_to_pcm16(fl + 0.50f * sl + 0.55f * tfl);
        dst[1] = float_to_pcm16(fr + 0.50f * sr + 0.55f * tfr);
        dst[2] = float_to_pcm16(fc);
        dst[3] = float_to_pcm16(lfe);
        dst[4] = float_to_pcm16(bl + 0.65f * sl + 0.55f * tbl);
        dst[5] = float_to_pcm16(br + 0.65f * sr + 0.55f * tbr);
    } else {
        /* Energy-preserving ITU/Dolby 7.1.4 -> 2.0 stereo fold-down */
        float outL = fl + 0.7071f * fc + 0.50f * lfe
                   + 0.7071f * sl + 0.7071f * bl
                   + 0.60f * tfl + 0.55f * tbl;
        float outR = fr + 0.7071f * fc + 0.50f * lfe
                   + 0.7071f * sr + 0.7071f * br
                   + 0.60f * tfr + 0.55f * tbr;
        /* Gentle headroom scaling so 12 summed channels stay musical & punchy without limiting */
        dst[0] = float_to_pcm16(outL * 0.72f);
        dst[1] = float_to_pcm16(outR * 0.72f);
    }
}

/*
 * Batch-interleave N-channel Vorbis into Android AudioFormat output channels (hoisted branch dispatch outside sample loop).
 */
static void write_interleaved_batch(
    const QqVorbisDecoder* dec,
    float** pcm,
    int count,
    int16_t* dst
) {
    const int sc = dec->sourceChannels;
    const int oc = dec->outputChannels;

    if (sc == 2 && oc == 2) {
        const float* c0 = pcm[0];
        const float* c1 = pcm[1];
        for (int i = 0; i < count; i++, dst += 2) {
            dst[0] = float_to_pcm16(c0[i]);
            dst[1] = float_to_pcm16(c1[i]);
        }
        return;
    }
    if (sc == 1 && oc == 1) {
        const float* c0 = pcm[0];
        for (int i = 0; i < count; i++) {
            dst[i] = float_to_pcm16(c0[i]);
        }
        return;
    }
    /* Fast path: 12ch (7.1.4) Q003 stream -> discrete 12ch / 10ch(7.1.2/5.1.4) / 8ch / 6ch / 2ch */
    if (sc == 12) {
        const float* p0 = pcm[0];  const float* p1 = pcm[1];  const float* p2 = pcm[2];  const float* p3 = pcm[3];
        const float* p4 = pcm[4];  const float* p5 = pcm[5];  const float* p6 = pcm[6];  const float* p7 = pcm[7];
        const float* p8 = pcm[8];  const float* p9 = pcm[9];  const float* p10 = pcm[10]; const float* p11 = pcm[11];
        if (oc == 12) {
            for (int i = 0; i < count; i++, dst += 12) {
                dst[0] = float_to_pcm16(p0[i]);  dst[1] = float_to_pcm16(p1[i]);
                dst[2] = float_to_pcm16(p2[i]);  dst[3] = float_to_pcm16(p3[i]);
                dst[4] = float_to_pcm16(p4[i]);  dst[5] = float_to_pcm16(p5[i]);
                dst[6] = float_to_pcm16(p6[i]);  dst[7] = float_to_pcm16(p7[i]);
                dst[8] = float_to_pcm16(p8[i]);  dst[9] = float_to_pcm16(p9[i]);
                dst[10] = float_to_pcm16(p10[i]); dst[11] = float_to_pcm16(p11[i]);
            }
            return;
        }
        if (oc == 10 && dec->targetLayoutCode == 712) {
            for (int i = 0; i < count; i++, dst += 10) {
                dst[0] = float_to_pcm16(p0[i]); dst[1] = float_to_pcm16(p1[i]);
                dst[2] = float_to_pcm16(p2[i]); dst[3] = float_to_pcm16(p3[i]);
                dst[4] = float_to_pcm16(p4[i]); dst[5] = float_to_pcm16(p5[i]);
                dst[6] = float_to_pcm16(p6[i]); dst[7] = float_to_pcm16(p7[i]);
                dst[8] = float_to_pcm16(0.75f * p8[i] + 0.65f * p10[i]);
                dst[9] = float_to_pcm16(0.75f * p9[i] + 0.65f * p11[i]);
            }
            return;
        }
        if (oc == 10) {
            for (int i = 0; i < count; i++, dst += 10) {
                dst[0] = float_to_pcm16(p0[i] + 0.50f * p6[i]);
                dst[1] = float_to_pcm16(p1[i] + 0.50f * p7[i]);
                dst[2] = float_to_pcm16(p2[i]); dst[3] = float_to_pcm16(p3[i]);
                dst[4] = float_to_pcm16(p4[i] + 0.65f * p6[i]);
                dst[5] = float_to_pcm16(p5[i] + 0.65f * p7[i]);
                dst[6] = float_to_pcm16(p8[i]); dst[7] = float_to_pcm16(p9[i]);
                dst[8] = float_to_pcm16(p10[i]); dst[9] = float_to_pcm16(p11[i]);
            }
            return;
        }
        if (oc == 8 && dec->targetLayoutCode == 512) {
            for (int i = 0; i < count; i++, dst += 8) {
                dst[0] = float_to_pcm16(p0[i] + 0.50f * p6[i]);
                dst[1] = float_to_pcm16(p1[i] + 0.50f * p7[i]);
                dst[2] = float_to_pcm16(p2[i]); dst[3] = float_to_pcm16(p3[i]);
                dst[4] = float_to_pcm16(p4[i] + 0.65f * p6[i]);
                dst[5] = float_to_pcm16(p5[i] + 0.65f * p7[i]);
                dst[6] = float_to_pcm16(0.75f * p8[i] + 0.65f * p10[i]);
                dst[7] = float_to_pcm16(0.75f * p9[i] + 0.65f * p11[i]);
            }
            return;
        }
        if (oc == 8) {
            for (int i = 0; i < count; i++, dst += 8) {
                dst[0] = float_to_pcm16(p0[i] + 0.65f * p8[i]);
                dst[1] = float_to_pcm16(p1[i] + 0.65f * p9[i]);
                dst[2] = float_to_pcm16(p2[i]); dst[3] = float_to_pcm16(p3[i]);
                dst[4] = float_to_pcm16(p4[i] + 0.65f * p10[i]);
                dst[5] = float_to_pcm16(p5[i] + 0.65f * p11[i]);
                dst[6] = float_to_pcm16(p6[i]); dst[7] = float_to_pcm16(p7[i]);
            }
            return;
        }
        if (oc == 6) {
            for (int i = 0; i < count; i++, dst += 6) {
                dst[0] = float_to_pcm16(p0[i] + 0.50f * p6[i] + 0.55f * p8[i]);
                dst[1] = float_to_pcm16(p1[i] + 0.50f * p7[i] + 0.55f * p9[i]);
                dst[2] = float_to_pcm16(p2[i]); dst[3] = float_to_pcm16(p3[i]);
                dst[4] = float_to_pcm16(p4[i] + 0.65f * p6[i] + 0.55f * p10[i]);
                dst[5] = float_to_pcm16(p5[i] + 0.65f * p7[i] + 0.55f * p11[i]);
            }
            return;
        }
        for (int i = 0; i < count; i++, dst += 2) {
            float fc = 0.7071f * p2[i];
            float lfe = 0.50f * p3[i];
            float outL = p0[i] + fc + lfe + 0.7071f * p6[i] + 0.7071f * p4[i] + 0.60f * p8[i] + 0.55f * p10[i];
            float outR = p1[i] + fc + lfe + 0.7071f * p7[i] + 0.7071f * p5[i] + 0.60f * p9[i] + 0.55f * p11[i];
            dst[0] = float_to_pcm16(outL * 0.72f);
            dst[1] = float_to_pcm16(outR * 0.72f);
        }
        return;
    }

    for (int i = 0; i < count; i++) {
        write_interleaved_frame(dec, pcm, i, &dst[i * oc]);
    }
}

JNIEXPORT jlong JNICALL
Java_com_qqmusic_car_spatial_NativeVorbisDecoder_nativeInit(
    JNIEnv* env,
    jclass clazz,
    jbyteArray idHeaderArr,
    jbyteArray setupHeaderArr,
    jint maxOutputChannels,
    jint targetLayoutCode
) {
    (void)clazz;
    if (!idHeaderArr || !setupHeaderArr) return 0;

    jsize idLen = (*env)->GetArrayLength(env, idHeaderArr);
    jsize setupLen = (*env)->GetArrayLength(env, setupHeaderArr);
    if (idLen <= 0 || setupLen <= 0) return 0;

    jbyte* idBytes = (*env)->GetByteArrayElements(env, idHeaderArr, NULL);
    jbyte* setupBytes = (*env)->GetByteArrayElements(env, setupHeaderArr, NULL);

    QqVorbisDecoder* dec = (QqVorbisDecoder*)calloc(1, sizeof(QqVorbisDecoder));
    if (!dec) {
        (*env)->ReleaseByteArrayElements(env, idHeaderArr, idBytes, JNI_ABORT);
        (*env)->ReleaseByteArrayElements(env, setupHeaderArr, setupBytes, JNI_ABORT);
        return 0;
    }

    vorbis_info_init(&dec->vi);
    vorbis_comment_init(&dec->vc);

    /* Packet 1: Identification header */
    ogg_packet op;
    memset(&op, 0, sizeof(op));
    op.packet = (unsigned char*)idBytes;
    op.bytes = idLen;
    op.b_o_s = 1;
    op.packetno = 0;
    int r1 = vorbis_synthesis_headerin(&dec->vi, &dec->vc, &op);

    /* Packet 2: Synthesized empty Vorbis comment header */
    unsigned char dummyComment[16] = {
        0x03, 'v', 'o', 'r', 'b', 'i', 's',
        0x00, 0x00, 0x00, 0x00, /* vendor length = 0 */
        0x00, 0x00, 0x00, 0x00, /* user comment count = 0 */
        0x01                    /* framing bit = 1 */
    };
    memset(&op, 0, sizeof(op));
    op.packet = dummyComment;
    op.bytes = sizeof(dummyComment);
    op.packetno = 1;
    int r2 = (r1 == 0) ? vorbis_synthesis_headerin(&dec->vi, &dec->vc, &op) : r1;

    /* Packet 3: Setup header (codebooks, floors, residues, mappings) */
    memset(&op, 0, sizeof(op));
    op.packet = (unsigned char*)setupBytes;
    op.bytes = setupLen;
    op.packetno = 2;
    int r3 = (r2 == 0) ? vorbis_synthesis_headerin(&dec->vi, &dec->vc, &op) : r2;

    (*env)->ReleaseByteArrayElements(env, idHeaderArr, idBytes, JNI_ABORT);
    (*env)->ReleaseByteArrayElements(env, setupHeaderArr, setupBytes, JNI_ABORT);

    if (r1 != 0 || r2 != 0 || r3 != 0) {
        VLOGE("vorbis_synthesis_headerin failed: r1=%d r2=%d r3=%d", r1, r2, r3);
        vorbis_comment_clear(&dec->vc);
        vorbis_info_clear(&dec->vi);
        free(dec);
        return 0;
    }

    if (vorbis_synthesis_init(&dec->vd, &dec->vi) != 0) {
        VLOGE("vorbis_synthesis_init failed (ch=%d sr=%ld)", dec->vi.channels, dec->vi.rate);
        vorbis_comment_clear(&dec->vc);
        vorbis_info_clear(&dec->vi);
        free(dec);
        return 0;
    }
    vorbis_block_init(&dec->vd, &dec->vb);
    dec->dspInitialized = 1;
    dec->sourceChannels = dec->vi.channels;
    dec->sampleRate = (int)dec->vi.rate;
    dec->outputChannels = choose_output_channels(dec->sourceChannels, (int)maxOutputChannels);
    dec->targetLayoutCode = (int)targetLayoutCode;
    dec->packetNo = 3;

    VLOGI("Native Xiph libvorbis ready: srcCh=%d -> outCh=%d (layout=%d), sr=%d Hz",
          dec->sourceChannels, dec->outputChannels, dec->targetLayoutCode, dec->sampleRate);

    return (jlong)(intptr_t)dec;
}

JNIEXPORT jint JNICALL
Java_com_qqmusic_car_spatial_NativeVorbisDecoder_nativeGetSampleRate(
    JNIEnv* env, jclass clazz, jlong handle
) {
    (void)env; (void)clazz;
    QqVorbisDecoder* dec = (QqVorbisDecoder*)(intptr_t)handle;
    return dec ? dec->sampleRate : 0;
}

JNIEXPORT jint JNICALL
Java_com_qqmusic_car_spatial_NativeVorbisDecoder_nativeGetSourceChannels(
    JNIEnv* env, jclass clazz, jlong handle
) {
    (void)env; (void)clazz;
    QqVorbisDecoder* dec = (QqVorbisDecoder*)(intptr_t)handle;
    return dec ? dec->sourceChannels : 0;
}

JNIEXPORT jint JNICALL
Java_com_qqmusic_car_spatial_NativeVorbisDecoder_nativeGetOutputChannels(
    JNIEnv* env, jclass clazz, jlong handle
) {
    (void)env; (void)clazz;
    QqVorbisDecoder* dec = (QqVorbisDecoder*)(intptr_t)handle;
    return dec ? dec->outputChannels : 0;
}

JNIEXPORT void JNICALL
Java_com_qqmusic_car_spatial_NativeVorbisDecoder_nativeReset(
    JNIEnv* env, jclass clazz, jlong handle
) {
    (void)env; (void)clazz;
    QqVorbisDecoder* dec = (QqVorbisDecoder*)(intptr_t)handle;
    if (dec && dec->dspInitialized) {
        vorbis_synthesis_restart(&dec->vd);
    }
}

JNIEXPORT void JNICALL
Java_com_qqmusic_car_spatial_NativeVorbisDecoder_nativeRelease(
    JNIEnv* env, jclass clazz, jlong handle
) {
    (void)env; (void)clazz;
    QqVorbisDecoder* dec = (QqVorbisDecoder*)(intptr_t)handle;
    if (!dec) return;
    if (dec->dspInitialized) {
        vorbis_block_clear(&dec->vb);
        vorbis_dsp_clear(&dec->vd);
    }
    vorbis_comment_clear(&dec->vc);
    vorbis_info_clear(&dec->vi);
    free(dec);
}

/*
 * Decodes one compressed Vorbis packet from inputBuffer into outputBuffer (interleaved PCM16).
 * Returns number of output BYTES written (>= 0), or negative on fatal decode error.
 */
JNIEXPORT jint JNICALL
Java_com_qqmusic_car_spatial_NativeVorbisDecoder_nativeDecodePacket(
    JNIEnv* env,
    jclass clazz,
    jlong handle,
    jobject inputBuffer,
    jint inputPos,
    jint inputLen,
    jobject outputBuffer,
    jint outputCapacityBytes
) {
    (void)clazz;
    QqVorbisDecoder* dec = (QqVorbisDecoder*)(intptr_t)handle;
    if (!dec || !dec->dspInitialized || !inputBuffer || !outputBuffer || inputLen <= 0) {
        return 0;
    }

    uint8_t* inPtr = (uint8_t*)(*env)->GetDirectBufferAddress(env, inputBuffer);
    uint8_t* outPtr = (uint8_t*)(*env)->GetDirectBufferAddress(env, outputBuffer);
    if (!inPtr || !outPtr) return -1;

    /*
     * Media3 OggExtractor (VorbisReader.preparePayload) appends a 4-byte little-endian
     * sample-count trailer for Android MediaCodec. Strip those 4 bytes first; if synthesis
     * fails (e.g. Matroska/WebM container without trailer), retry with full inputLen.
     */
    ogg_packet op;
    memset(&op, 0, sizeof(op));
    op.packet = inPtr + inputPos;
    op.bytes = (inputLen > 4) ? (inputLen - 4) : inputLen;
    op.packetno = dec->packetNo++;

    int synRes = vorbis_synthesis(&dec->vb, &op);
    if (synRes != 0 && inputLen > 4) {
        op.bytes = inputLen;
        synRes = vorbis_synthesis(&dec->vb, &op);
    }
    if (synRes != 0) {
        return 0; /* Non-audio or malformed packet: skip cleanly */
    }
    if (vorbis_synthesis_blockin(&dec->vd, &dec->vb) != 0) {
        return 0;
    }

    int16_t* dst = (int16_t*)outPtr;
    const int outCh = dec->outputChannels;
    const int maxOutFrames = outputCapacityBytes / (outCh * 2);
    int totalFrames = 0;

    float** pcm = NULL;
    int available;
    while ((available = vorbis_synthesis_pcmout(&dec->vd, &pcm)) > 0) {
        int take = available;
        if (totalFrames + take > maxOutFrames) {
            take = maxOutFrames - totalFrames;
        }
        if (take <= 0) break;

        /* One-time diagnostic RMS log across all decoded channels after ~1s */
        if (!dec->loggedRms) {
            int lim = dec->sourceChannels < 16 ? dec->sourceChannels : 16;
            for (int i = 0; i < take; i++) {
                for (int ch = 0; ch < lim; ch++) {
                    double v = pcm[ch][i];
                    dec->chEnergy[ch] += v * v;
                }
            }
            dec->chSamples += take;
            if (dec->chSamples >= dec->sampleRate) {
                dec->loggedRms = 1;
                char buf[256];
                int off = snprintf(buf, sizeof(buf), "Q003 %dch RMS:", dec->sourceChannels);
                for (int ch = 0; ch < lim && off < (int)sizeof(buf) - 16; ch++) {
                    double rms = sqrt(dec->chEnergy[ch] / (double)dec->chSamples);
                    off += snprintf(buf + off, sizeof(buf) - (size_t)off, " c%d=%.3f", ch, rms);
                }
                VLOGI("%s", buf);
            }
        }

        write_interleaved_batch(dec, pcm, take, &dst[totalFrames * outCh]);
        vorbis_synthesis_read(&dec->vd, take);
        totalFrames += take;
    }

    return totalFrames * outCh * 2;
}

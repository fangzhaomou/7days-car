#include <jni.h>
#include <stdint.h>
#include "qqcar_eq_engine.h"

JNIEXPORT jlong JNICALL
Java_com_qqmusic_car_spatial_EqNativeEngine_nativeCreate(
    JNIEnv* env,
    jclass clazz,
    jint sampleRate,
    jint channels
) {
    (void)env;
    (void)clazz;
    QqCarEqEngine* eng = qqcar_eq_create((int)sampleRate, (int)channels);
    return (jlong)(intptr_t)eng;
}

JNIEXPORT void JNICALL
Java_com_qqmusic_car_spatial_EqNativeEngine_nativeReset(
    JNIEnv* env,
    jclass clazz,
    jlong handle
) {
    (void)env;
    (void)clazz;
    qqcar_eq_reset((QqCarEqEngine*)(intptr_t)handle);
}

JNIEXPORT void JNICALL
Java_com_qqmusic_car_spatial_EqNativeEngine_nativeDestroy(
    JNIEnv* env,
    jclass clazz,
    jlong handle
) {
    (void)env;
    (void)clazz;
    qqcar_eq_destroy((QqCarEqEngine*)(intptr_t)handle);
}

JNIEXPORT void JNICALL
Java_com_qqmusic_car_spatial_EqNativeEngine_nativeConfigure(
    JNIEnv* env,
    jclass clazz,
    jlong handle,
    jboolean eqEnabled,
    jfloat preampDb,
    jboolean autoPreamp,
    jboolean loudnessEnabled,
    jfloat loudnessStrength,
    jfloat trackGainDb,
    jint bandCount,
    jintArray bandEnabledArr,
    jintArray bandTypeArr,
    jfloatArray bandFreqArr,
    jfloatArray bandGainArr,
    jfloatArray bandQArr
) {
    (void)clazz;
    QqCarEqEngine* eng = (QqCarEqEngine*)(intptr_t)handle;
    if (!eng) return;

    QqCarEqBandSpec specs[QQCAR_EQ_MAX_BANDS];
    int count = (int)bandCount;
    if (count < 0) count = 0;
    if (count > QQCAR_EQ_MAX_BANDS) count = QQCAR_EQ_MAX_BANDS;

    if (count > 0 && bandEnabledArr && bandTypeArr && bandFreqArr && bandGainArr && bandQArr) {
        jint enBuf[QQCAR_EQ_MAX_BANDS];
        jint tyBuf[QQCAR_EQ_MAX_BANDS];
        jfloat frBuf[QQCAR_EQ_MAX_BANDS];
        jfloat gnBuf[QQCAR_EQ_MAX_BANDS];
        jfloat qBuf[QQCAR_EQ_MAX_BANDS];

        jsize nEn = (*env)->GetArrayLength(env, bandEnabledArr);
        jsize nTy = (*env)->GetArrayLength(env, bandTypeArr);
        jsize nFr = (*env)->GetArrayLength(env, bandFreqArr);
        jsize nGn = (*env)->GetArrayLength(env, bandGainArr);
        jsize nQ = (*env)->GetArrayLength(env, bandQArr);
        if (count > nEn) count = nEn;
        if (count > nTy) count = nTy;
        if (count > nFr) count = nFr;
        if (count > nGn) count = nGn;
        if (count > nQ) count = nQ;

        if (count > 0) {
            (*env)->GetIntArrayRegion(env, bandEnabledArr, 0, count, enBuf);
            (*env)->GetIntArrayRegion(env, bandTypeArr, 0, count, tyBuf);
            (*env)->GetFloatArrayRegion(env, bandFreqArr, 0, count, frBuf);
            (*env)->GetFloatArrayRegion(env, bandGainArr, 0, count, gnBuf);
            (*env)->GetFloatArrayRegion(env, bandQArr, 0, count, qBuf);
            for (int i = 0; i < count; ++i) {
                specs[i].enabled = enBuf[i] ? 1 : 0;
                specs[i].filterType = (int)tyBuf[i];
                specs[i].freqHz = (double)frBuf[i];
                specs[i].gainDb = (double)gnBuf[i];
                specs[i].q = (double)qBuf[i];
            }
        }
    } else {
        count = 0;
    }

    qqcar_eq_configure(
        eng,
        eqEnabled ? 1 : 0,
        (double)preampDb,
        autoPreamp ? 1 : 0,
        loudnessEnabled ? 1 : 0,
        (double)loudnessStrength,
        (double)trackGainDb,
        count,
        count > 0 ? specs : NULL
    );
}

JNIEXPORT jboolean JNICALL
Java_com_qqmusic_car_spatial_EqNativeEngine_nativeIsFullyBypassed(
    JNIEnv* env,
    jclass clazz,
    jlong handle
) {
    (void)env;
    (void)clazz;
    return qqcar_eq_is_fully_bypassed((const QqCarEqEngine*)(intptr_t)handle) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jfloat JNICALL
Java_com_qqmusic_car_spatial_EqNativeEngine_nativeGetEffectivePreampDb(
    JNIEnv* env,
    jclass clazz,
    jlong handle
) {
    (void)env;
    (void)clazz;
    return (jfloat)qqcar_eq_get_effective_preamp_db((const QqCarEqEngine*)(intptr_t)handle);
}

JNIEXPORT jfloat JNICALL
Java_com_qqmusic_car_spatial_EqNativeEngine_nativeGetAutoCompDb(
    JNIEnv* env,
    jclass clazz,
    jlong handle
) {
    (void)env;
    (void)clazz;
    return (jfloat)qqcar_eq_get_auto_comp_db((const QqCarEqEngine*)(intptr_t)handle);
}

JNIEXPORT jint JNICALL
Java_com_qqmusic_car_spatial_EqNativeEngine_nativeProcessDirectInPlace(
    JNIEnv* env,
    jclass clazz,
    jlong handle,
    jobject directBuffer,
    jint pos,
    jint len,
    jint pcmFormat
) {
    (void)clazz;
    QqCarEqEngine* eng = (QqCarEqEngine*)(intptr_t)handle;
    if (!eng || !directBuffer || pos < 0 || len <= 0) return 0;

    jlong cap = (*env)->GetDirectBufferCapacity(env, directBuffer);
    if (cap <= 0 || (jlong)pos + (jlong)len > cap) return 0;

    uint8_t* ptr = (uint8_t*)(*env)->GetDirectBufferAddress(env, directBuffer);
    if (!ptr) return 0;

    return (jint)qqcar_eq_process_inplace(eng, ptr + pos, (int)len, (int)pcmFormat);
}

JNIEXPORT jint JNICALL
Java_com_qqmusic_car_spatial_EqNativeEngine_nativeProcessByteArrayInPlace(
    JNIEnv* env,
    jclass clazz,
    jlong handle,
    jbyteArray pcmArray,
    jint offset,
    jint len,
    jint pcmFormat
) {
    (void)clazz;
    QqCarEqEngine* eng = (QqCarEqEngine*)(intptr_t)handle;
    if (!eng || !pcmArray || offset < 0 || len <= 0) return 0;

    jsize arrLen = (*env)->GetArrayLength(env, pcmArray);
    if ((jlong)offset + (jlong)len > (jlong)arrLen) return 0;

    jbyte* elems = (*env)->GetByteArrayElements(env, pcmArray, NULL);
    if (!elems) return 0;

    int processed = qqcar_eq_process_inplace(eng, (uint8_t*)(elems + offset), (int)len, (int)pcmFormat);
    (*env)->ReleaseByteArrayElements(env, pcmArray, elems, processed > 0 ? 0 : JNI_ABORT);
    return (jint)processed;
}

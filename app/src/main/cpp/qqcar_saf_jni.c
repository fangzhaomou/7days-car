#include <jni.h>
#include <stdint.h>
#include "qqcar_saf_engine.h"

JNIEXPORT jlong JNICALL
Java_com_qqmusic_car_spatial_SafNativeEngine_nativeCreate(
    JNIEnv* env,
    jclass clazz,
    jint sampleRate,
    jint targetChannels,
    jint layoutCode
) {
    (void)env;
    (void)clazz;
    QqCarSafEngine* eng = qqcar_saf_create((int)sampleRate, (int)targetChannels, (int)layoutCode);
    return (jlong)(intptr_t)eng;
}

JNIEXPORT void JNICALL
Java_com_qqmusic_car_spatial_SafNativeEngine_nativeReset(
    JNIEnv* env,
    jclass clazz,
    jlong handle
) {
    (void)env;
    (void)clazz;
    qqcar_saf_reset((QqCarSafEngine*)(intptr_t)handle);
}

JNIEXPORT void JNICALL
Java_com_qqmusic_car_spatial_SafNativeEngine_nativeDestroy(
    JNIEnv* env,
    jclass clazz,
    jlong handle
) {
    (void)env;
    (void)clazz;
    qqcar_saf_destroy((QqCarSafEngine*)(intptr_t)handle);
}

JNIEXPORT jstring JNICALL
Java_com_qqmusic_car_spatial_SafNativeEngine_nativeGetInfo(
    JNIEnv* env,
    jclass clazz,
    jlong handle
) {
    (void)clazz;
    const char* info = qqcar_saf_engine_info((QqCarSafEngine*)(intptr_t)handle);
    return (*env)->NewStringUTF(env, info ? info : "SAF");
}

JNIEXPORT jint JNICALL
Java_com_qqmusic_car_spatial_SafNativeEngine_nativeProcessDirect(
    JNIEnv* env,
    jclass clazz,
    jlong handle,
    jobject inputBuffer,
    jint inputPos,
    jint inputLen,
    jint inputChannels,
    jint inputPcmFormat,
    jint profile,
    jfloat vocalGain,
    jfloat surroundGain,
    jfloat skyGain,
    jfloat lfeBoostDb,
    jfloat outputGainDb,
    jobject outputBuffer,
    jint outputPos,
    jint maxOutputFrames
) {
    (void)clazz;
    QqCarSafEngine* eng = (QqCarSafEngine*)(intptr_t)handle;
    if (!eng || !inputBuffer || !outputBuffer || inputPos < 0 || inputLen <= 0 || outputPos < 0 || maxOutputFrames <= 0) {
        return 0;
    }

    jlong inCap = (*env)->GetDirectBufferCapacity(env, inputBuffer);
    jlong outCap = (*env)->GetDirectBufferCapacity(env, outputBuffer);
    if (inCap <= 0 || outCap <= 0) return 0;
    if ((jlong)inputPos + (jlong)inputLen > inCap) return 0;
    if ((jlong)outputPos >= outCap) return 0;

    const uint8_t* inPtr = (const uint8_t*)(*env)->GetDirectBufferAddress(env, inputBuffer);
    uint8_t* outPtr = (uint8_t*)(*env)->GetDirectBufferAddress(env, outputBuffer);
    if (!inPtr || !outPtr) return 0;

    jlong availOutBytes = outCap - (jlong)outputPos;
    int outCh = qqcar_saf_get_target_channels(eng);
    if (outCh < 2) outCh = 2;
    jlong bytesPerOutFrame = (jlong)outCh * 2L;
    int safeMaxFrames = (int)maxOutputFrames;
    if ((jlong)safeMaxFrames * bytesPerOutFrame > availOutBytes) {
        safeMaxFrames = (int)(availOutBytes / bytesPerOutFrame);
    }
    if (safeMaxFrames <= 0) return 0;

    int framesWritten = qqcar_saf_process_pcm(
        eng,
        inPtr + inputPos,
        (int)inputLen,
        (int)inputChannels,
        (int)inputPcmFormat,
        (int)profile,
        (float)vocalGain,
        (float)surroundGain,
        (float)skyGain,
        (float)lfeBoostDb,
        (float)outputGainDb,
        (int16_t*)(outPtr + outputPos),
        safeMaxFrames
    );
    return (jint)framesWritten;
}

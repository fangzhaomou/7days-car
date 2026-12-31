#include <jni.h>
#include "qqcar_patch_core.h"

JNIEXPORT jstring JNICALL
Java_com_qqmusic_car_data_ApkPatcher_nativeApplyPatch(
    JNIEnv* env,
    jclass clazz,
    jstring oldPathJ,
    jstring patchPathJ,
    jstring outPathJ
) {
    (void)clazz;
    if (!oldPathJ || !patchPathJ || !outPathJ) {
        return (*env)->NewStringUTF(env, "JNI 补丁参数为空");
    }

    const char* oldPath = (*env)->GetStringUTFChars(env, oldPathJ, NULL);
    const char* patchPath = (*env)->GetStringUTFChars(env, patchPathJ, NULL);
    const char* outPath = (*env)->GetStringUTFChars(env, outPathJ, NULL);
    if (!oldPath || !patchPath || !outPath) {
        if (oldPath) (*env)->ReleaseStringUTFChars(env, oldPathJ, oldPath);
        if (patchPath) (*env)->ReleaseStringUTFChars(env, patchPathJ, patchPath);
        if (outPath) (*env)->ReleaseStringUTFChars(env, outPathJ, outPath);
        return (*env)->NewStringUTF(env, "JNI 路径字符串转换失败");
    }

    char errBuf[256];
    errBuf[0] = '\0';
    int rc = qqcar_apply_patch(oldPath, patchPath, outPath, errBuf, sizeof(errBuf));

    (*env)->ReleaseStringUTFChars(env, oldPathJ, oldPath);
    (*env)->ReleaseStringUTFChars(env, patchPathJ, patchPath);
    (*env)->ReleaseStringUTFChars(env, outPathJ, outPath);

    if (rc == 0) {
        return NULL;
    }
    return (*env)->NewStringUTF(env, errBuf[0] ? errBuf : "补丁合并失败");
}

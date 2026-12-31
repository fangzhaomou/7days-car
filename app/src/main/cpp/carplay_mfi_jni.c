#include <android/log.h>
#include <errno.h>
#include <fcntl.h>
#include <jni.h>
#include <linux/i2c-dev.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>
#include <sys/ioctl.h>
#include <unistd.h>

#define TAG "CarPlayMfiJni"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, TAG, __VA_ARGS__)

static int i2c_open_mfi(const char *dev, int addr) {
    int fd = open(dev, O_RDWR);
    if (fd < 0) {
        LOGE("open(%s) failed: errno=%d (%s)", dev, errno, strerror(errno));
        return -1;
    }
    if (ioctl(fd, I2C_SLAVE, addr) < 0) {
        LOGE("ioctl(I2C_SLAVE, 0x%02x) failed: errno=%d (%s)", addr, errno, strerror(errno));
        close(fd);
        return -1;
    }
    return fd;
}

static int mfi_write_reg(int fd, uint8_t reg, const uint8_t *data, size_t len) {
    if (len > 128) return -1;
    uint8_t buf[1 + 128];
    buf[0] = reg;
    if (len > 0 && data != NULL) {
        memcpy(buf + 1, data, len);
    }
    for (int attempt = 0; attempt < 25; ++attempt) {
        ssize_t w = write(fd, buf, 1 + len);
        if (w == (ssize_t)(1 + len)) return 0;
        usleep(5000);
    }
    LOGE("mfi_write_reg(0x%02x, len=%zu) failed: errno=%d (%s)", reg, len, errno, strerror(errno));
    return -1;
}

static int mfi_read_reg(int fd, uint8_t reg, uint8_t *buf, size_t len) {
    for (int attempt = 0; attempt < 25; ++attempt) {
        if (write(fd, &reg, 1) == 1) break;
        if (attempt == 24) {
            LOGE("mfi_read_reg ptr(0x%02x) failed: errno=%d (%s)", reg, errno, strerror(errno));
            return -1;
        }
        usleep(5000);
    }
    usleep(2000);
    for (int attempt = 0; attempt < 25; ++attempt) {
        ssize_t r = read(fd, buf, len);
        if (r == (ssize_t)len) return 0;
        usleep(5000);
    }
    LOGE("mfi_read_reg data(0x%02x, len=%zu) failed: errno=%d (%s)", reg, len, errno, strerror(errno));
    return -1;
}

/*
 * Returns int[7]: [devVer, fwVer, protoMajor, protoMinor, deviceId, errCode, certLen]
 * or null on failure.
 */
JNIEXPORT jintArray JNICALL
Java_com_qqmusic_car_carplay_mfi_MfiCoprocessor_nativeProbe(JNIEnv *env, jobject thiz, jstring jDev, jint addr) {
    (void)thiz;
    if (!jDev) return NULL;
    const char *dev = (*env)->GetStringUTFChars(env, jDev, NULL);
    if (!dev) return NULL;
    int fd = i2c_open_mfi(dev, (int)addr);
    (*env)->ReleaseStringUTFChars(env, jDev, dev);
    if (fd < 0) return NULL;

    uint8_t dev_ver = 0, fw_ver = 0, p_maj = 0, p_min = 0, err_code = 0;
    uint8_t dev_id[4] = {0};
    uint8_t cert_len_be[2] = {0};

    int ok = 1;
    if (mfi_read_reg(fd, 0x00, &dev_ver, 1) != 0) ok = 0;
    if (ok && mfi_read_reg(fd, 0x01, &fw_ver, 1) != 0) ok = 0;
    if (ok && mfi_read_reg(fd, 0x02, &p_maj, 1) != 0) ok = 0;
    if (ok && mfi_read_reg(fd, 0x03, &p_min, 1) != 0) ok = 0;
    if (ok && mfi_read_reg(fd, 0x04, dev_id, 4) != 0) ok = 0;
    if (ok && mfi_read_reg(fd, 0x05, &err_code, 1) != 0) ok = 0;
    if (ok && mfi_read_reg(fd, 0x30, cert_len_be, 2) != 0) ok = 0;
    close(fd);

    if (!ok) return NULL;

    jint out[7];
    out[0] = (jint)dev_ver;
    out[1] = (jint)fw_ver;
    out[2] = (jint)p_maj;
    out[3] = (jint)p_min;
    out[4] = (jint)(((uint32_t)dev_id[0] << 24) | ((uint32_t)dev_id[1] << 16) |
                    ((uint32_t)dev_id[2] << 8) | dev_id[3]);
    out[5] = (jint)err_code;
    out[6] = (jint)(((uint16_t)cert_len_be[0] << 8) | cert_len_be[1]);

    jintArray arr = (*env)->NewIntArray(env, 7);
    if (arr) {
        (*env)->SetIntArrayRegion(env, arr, 0, 7, out);
    }
    return arr;
}

/*
 * Reads full Accessory Certificate from registers 0x31..0x3A (128 bytes per page on CP 2.0C/3.0).
 */
JNIEXPORT jbyteArray JNICALL
Java_com_qqmusic_car_carplay_mfi_MfiCoprocessor_nativeReadCertificate(JNIEnv *env, jobject thiz, jstring jDev, jint addr) {
    (void)thiz;
    if (!jDev) return NULL;
    const char *dev = (*env)->GetStringUTFChars(env, jDev, NULL);
    if (!dev) return NULL;
    int fd = i2c_open_mfi(dev, (int)addr);
    (*env)->ReleaseStringUTFChars(env, jDev, dev);
    if (fd < 0) return NULL;

    uint8_t cert_len_be[2] = {0};
    if (mfi_read_reg(fd, 0x30, cert_len_be, 2) != 0) {
        close(fd);
        return NULL;
    }
    uint16_t total = (uint16_t)(((uint16_t)cert_len_be[0] << 8) | cert_len_be[1]);
    if (total == 0 || total > 1280) {
        LOGE("Unexpected cert length: %u", total);
        close(fd);
        return NULL;
    }

    uint8_t *cert = (uint8_t *)malloc(total);
    if (!cert) {
        close(fd);
        return NULL;
    }

    size_t offset = 0;
    uint8_t page_reg = 0x31;
    int ok = 1;
    while (offset < total) {
        size_t chunk = total - offset;
        if (chunk > 128) chunk = 128;
        if (mfi_read_reg(fd, page_reg, cert + offset, chunk) != 0) {
            ok = 0;
            break;
        }
        offset += chunk;
        page_reg++;
        if (page_reg > 0x3A && offset < total) {
            ok = 0;
            break;
        }
    }
    close(fd);

    if (!ok) {
        free(cert);
        return NULL;
    }

    jbyteArray out = (*env)->NewByteArray(env, (jsize)total);
    if (out) {
        (*env)->SetByteArrayRegion(env, out, 0, (jsize)total, (const jbyte *)cert);
    }
    free(cert);
    return out;
}

/*
 * Reads 32-byte Accessory Certificate Serial Number from register 0x4E.
 */
JNIEXPORT jbyteArray JNICALL
Java_com_qqmusic_car_carplay_mfi_MfiCoprocessor_nativeReadCertSerial(JNIEnv *env, jobject thiz, jstring jDev, jint addr) {
    (void)thiz;
    if (!jDev) return NULL;
    const char *dev = (*env)->GetStringUTFChars(env, jDev, NULL);
    if (!dev) return NULL;
    int fd = i2c_open_mfi(dev, (int)addr);
    (*env)->ReleaseStringUTFChars(env, jDev, dev);
    if (fd < 0) return NULL;

    uint8_t serial[32] = {0};
    int rc = mfi_read_reg(fd, 0x4E, serial, sizeof(serial));
    close(fd);
    if (rc != 0) return NULL;

    jbyteArray out = (*env)->NewByteArray(env, 32);
    if (out) {
        (*env)->SetByteArrayRegion(env, out, 0, 32, (const jbyte *)serial);
    }
    return out;
}

/*
 * Computes hardware ECDSA Challenge Response signature on Apple Auth Coprocessor 3.0.
 */
JNIEXPORT jbyteArray JNICALL
Java_com_qqmusic_car_carplay_mfi_MfiCoprocessor_nativeSignChallenge(
        JNIEnv *env, jobject thiz, jstring jDev, jint addr, jbyteArray jChallenge) {
    (void)thiz;
    if (!jDev || !jChallenge) return NULL;
    jsize chal_len = (*env)->GetArrayLength(env, jChallenge);
    if (chal_len <= 0 || chal_len > 128) return NULL;

    uint8_t chal[128];
    (*env)->GetByteArrayRegion(env, jChallenge, 0, chal_len, (jbyte *)chal);

    const char *dev = (*env)->GetStringUTFChars(env, jDev, NULL);
    if (!dev) return NULL;
    int fd = i2c_open_mfi(dev, (int)addr);
    (*env)->ReleaseStringUTFChars(env, jDev, dev);
    if (fd < 0) return NULL;

    uint8_t len_be[2] = { (uint8_t)((chal_len >> 8) & 0xFF), (uint8_t)(chal_len & 0xFF) };
    if (mfi_write_reg(fd, 0x20, len_be, 2) != 0) {
        close(fd);
        return NULL;
    }
    usleep(2000);
    if (mfi_write_reg(fd, 0x21, chal, (size_t)chal_len) != 0) {
        close(fd);
        return NULL;
    }
    usleep(2000);

    uint8_t ctrl = 0x01;
    if (mfi_write_reg(fd, 0x10, &ctrl, 1) != 0) {
        close(fd);
        return NULL;
    }

    uint8_t status = 0;
    int ready = 0;
    for (int i = 0; i < 60; ++i) {
        usleep(10000);
        uint8_t reg = 0x10;
        if (write(fd, &reg, 1) != 1) continue;
        usleep(1000);
        if (read(fd, &status, 1) != 1) continue;
        uint8_t code = (status >> 4) & 0x07;
        if (code == 1) {
            ready = 1;
            break;
        }
        if (status & 0x80) {
            uint8_t err = 0;
            mfi_read_reg(fd, 0x05, &err, 1);
            LOGE("CP 3.0 sign error: status=0x%02x err=0x%02x", status, err);
            close(fd);
            return NULL;
        }
    }
    if (!ready) {
        LOGE("CP 3.0 sign timeout: last status=0x%02x", status);
        close(fd);
        return NULL;
    }

    uint8_t sig_len_be[2] = {0};
    if (mfi_read_reg(fd, 0x11, sig_len_be, 2) != 0) {
        close(fd);
        return NULL;
    }
    uint16_t sig_len = (uint16_t)(((uint16_t)sig_len_be[0] << 8) | sig_len_be[1]);
    if (sig_len == 0 || sig_len > 128) {
        LOGE("Unexpected signature len: %u", sig_len);
        close(fd);
        return NULL;
    }

    uint8_t sig[128] = {0};
    if (mfi_read_reg(fd, 0x12, sig, sig_len) != 0) {
        close(fd);
        return NULL;
    }
    close(fd);

    LOGI("CP 3.0 signed %dB challenge -> %uB signature OK", (int)chal_len, sig_len);
    jbyteArray out = (*env)->NewByteArray(env, (jsize)sig_len);
    if (out) {
        (*env)->SetByteArrayRegion(env, out, 0, (jsize)sig_len, (const jbyte *)sig);
    }
    return out;
}

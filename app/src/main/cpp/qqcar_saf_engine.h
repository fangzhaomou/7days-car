#ifndef QQCAR_SAF_ENGINE_H
#define QQCAR_SAF_ENGINE_H

#include <stdint.h>

#ifdef __cplusplus
extern "C" {
#endif

typedef struct QqCarSafEngine QqCarSafEngine;

/* PCM input format codes matching CarSpatialAudioProcessor */
enum {
    QQCAR_PCM_16 = 0,
    QQCAR_PCM_24 = 1,
    QQCAR_PCM_32 = 2,
    QQCAR_PCM_FLOAT = 3
};

/* Acoustic profile codes matching SpatialProfile */
enum {
    QQCAR_PROFILE_CINEMA = 0,
    QQCAR_PROFILE_STUDIO = 1,
    QQCAR_PROFILE_DRIVER = 2
};

QqCarSafEngine* qqcar_saf_create(int sampleRate, int targetChannels, int layoutCode);
void qqcar_saf_reset(QqCarSafEngine* eng);
void qqcar_saf_destroy(QqCarSafEngine* eng);
int qqcar_saf_get_target_channels(const QqCarSafEngine* eng);

int qqcar_saf_process_pcm(
    QqCarSafEngine* eng,
    const uint8_t* inputBytes,
    int inputByteLen,
    int inputChannels,
    int inputPcmFormat,
    int profile,
    float vocalGain,
    float surroundGain,
    float skyGain,
    float lfeBoostDb,
    float outputGainDb,
    int16_t* outputPcm16,
    int maxOutputFrames
);

const char* qqcar_saf_engine_info(QqCarSafEngine* eng);

#ifdef __cplusplus
}
#endif

#endif /* QQCAR_SAF_ENGINE_H */

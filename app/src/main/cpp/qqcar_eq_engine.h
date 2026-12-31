#ifndef QQCAR_EQ_ENGINE_H
#define QQCAR_EQ_ENGINE_H

#include <stdint.h>

#ifdef __cplusplus
extern "C" {
#endif

#define QQCAR_EQ_MAX_BANDS 16
#define QQCAR_EQ_MAX_CHANNELS 12

/* 滤波器类型（对应 Kotlin EqFilterType.code） */
#define QQCAR_EQ_FILTER_PEAK       0
#define QQCAR_EQ_FILTER_LOW_SHELF  1
#define QQCAR_EQ_FILTER_HIGH_SHELF 2
#define QQCAR_EQ_FILTER_HIGH_PASS  3
#define QQCAR_EQ_FILTER_LOW_PASS   4

/* 输入/输出交错 PCM 格式码（与 SafNativeEngine 对齐） */
#define QQCAR_EQ_PCM_16    0
#define QQCAR_EQ_PCM_24    1
#define QQCAR_EQ_PCM_32    2
#define QQCAR_EQ_PCM_FLOAT 3

typedef struct QqCarEqEngine QqCarEqEngine;

typedef struct {
    int enabled;
    int filterType;
    double freqHz;
    double gainDb;
    double q;
} QqCarEqBandSpec;

/**
 * 创建专业多段参量/图形 EQ + ISO 226 参考等响度引擎：
 * - 64-bit double TDF-II 级联，Vicanek 驻值/三点匹配 + 严格 Jury 稳定性校验与 RBJ 安全回退；
 * - 双滤波状态银行（Dual-Bank LTI Crossfade）独立延迟线交叉淡化，任意切频/切预设/A/B 切换 0 瞬态爆音；
 * @param sampleRate 采样率（8000..384000 Hz）
 * @param channels   声道数（1..12；当 channels >= 6 时自动跳过通道 3 即标准 LFE 低音炮）
 */
QqCarEqEngine* qqcar_eq_create(int sampleRate, int channels);

/** 清空全部滤波状态并将最新待生效配置立即切为当前活跃态（切歌 / Seek / Flush 使用）。 */
void qqcar_eq_reset(QqCarEqEngine* eng);

/** 释放引擎内存。 */
void qqcar_eq_destroy(QqCarEqEngine* eng);

/**
 * 更新全部 EQ 频段、前级增益、独立 ISO 226 参考等响度开关/强度与曲目级固定音量均衡增益（trackGainDb）。
 * 内部通过双状态银行 20ms 余弦交叉淡化完成无瞬态切换；淡化期内连续调参自动排队合并至最新目标。
 */
void qqcar_eq_configure(
    QqCarEqEngine* eng,
    int eqEnabled,
    double preampDb,
    int autoPreamp,
    int loudnessEnabled,
    double loudnessStrength,
    double trackGainDb,
    int bandCount,
    const QqCarEqBandSpec* bands
);

/** 返回 1 表示当前活跃态、交叉淡化与挂起队列均已完全直通（0% 滤波开销）；返回 0 表示需要执行滤波。 */
int qqcar_eq_is_fully_bypassed(const QqCarEqEngine* eng);

/** 返回当前目标生效的总前级增益（含手动 preamp + 自动防削顶补偿，单位 dB）。 */
double qqcar_eq_get_effective_preamp_db(const QqCarEqEngine* eng);

/** 返回当前目标的自动防削顶补偿量（<= 0.0 dB）。 */
double qqcar_eq_get_auto_comp_db(const QqCarEqEngine* eng);

/**
 * 原位处理交错 PCM 缓冲区（保持原采样格式与位深不变，零额外分配）。
 * @return 实际处理的帧数；若完全旁路则返回 0（缓冲区原样不动）。
 */
int qqcar_eq_process_inplace(
    QqCarEqEngine* eng,
    uint8_t* pcmBuffer,
    int byteLen,
    int pcmFormat
);

/**
 * 计算给定频率点（Hz）上的理论幅频响应（dB），供测试与一致性校验。
 * @param includeLoudness 1 表示叠加 ISO 226 等响度段，0 表示仅算主 EQ 频段
 * @param singleBandIndex >=0 表示仅计算单个频段响应，-1 表示计算全部激活频段总和
 */
double qqcar_eq_eval_response_db(
    const QqCarEqEngine* eng,
    double freqHz,
    int includeLoudness,
    int singleBandIndex
);

#ifdef __cplusplus
}
#endif

#endif /* QQCAR_EQ_ENGINE_H */

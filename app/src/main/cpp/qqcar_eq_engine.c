#include "qqcar_eq_engine.h"

#include <math.h>
#include <stdlib.h>
#include <string.h>

#ifndef M_PI
#define M_PI 3.14159265358979323846
#endif

/* 总段数 = 最多 16 个用户 EQ 频段 + 2 个独立 ISO 226 参考等响度架式段（低架 95Hz + 高架 9.5kHz） */
#define QQCAR_EQ_LOUDNESS_SLOTS 2
#define QQCAR_EQ_TOTAL_SLOTS (QQCAR_EQ_MAX_BANDS + QQCAR_EQ_LOUDNESS_SLOTS)

typedef struct {
    double b0;
    double b1;
    double b2;
    double a1;
    double a2;
} EqBiquadCoeffs;

typedef struct {
    EqBiquadCoeffs coeffs;
    int filterType;
    double freqHz;
    double gainDb;
    double q;
    int active;
    double z1[QQCAR_EQ_MAX_CHANNELS];
    double z2[QQCAR_EQ_MAX_CHANNELS];
} EqBiquadSlot;

typedef struct {
    EqBiquadSlot slots[QQCAR_EQ_TOTAL_SLOTS];
    int activeIndices[QQCAR_EQ_TOTAL_SLOTS];
    int activeCount;
    double preampLin;
    double trackGainLin;
    double effectivePreampDb;
    double autoCompDb;
    int fullyBypassed;
} EqFilterBank;

typedef struct {
    int eqEnabled;
    double preampDb;
    int autoPreamp;
    int loudnessEnabled;
    double loudnessStrength;
    double trackGainDb;
    int bandCount;
    QqCarEqBandSpec bands[QQCAR_EQ_MAX_BANDS];
} EqConfigSnapshot;

struct QqCarEqEngine {
    int sampleRate;
    int channels;
    int skipLfeChannel; /* 多声道 (>=6ch) 跳过标准通道 3 (LFE) */

    /* 双独立滤波银行（LTI Dual-Bank Crossfade）：任一滤波段在运行期系数 100% 恒定，彻底杜绝 TDF-II 瞬态冲击 */
    EqFilterBank banks[2];
    int activeBank;

    int xfadeActive;
    int xfadePos;
    int xfadeTotalFrames;
    int xfadeFastFrames; /* 连续拖动排队接续时采用 12ms 紧凑淡化 */

    int hasInitialized;
    int hasPendingConfig;
    EqConfigSnapshot latestTarget;
    EqConfigSnapshot appliedTarget;
};

static inline double clamp_d(double v, double lo, double hi) {
    if (v < lo) return lo;
    if (v > hi) return hi;
    return v;
}

static inline EqBiquadCoeffs identity_coeffs(void) {
    EqBiquadCoeffs c;
    c.b0 = 1.0;
    c.b1 = 0.0;
    c.b2 = 0.0;
    c.a1 = 0.0;
    c.a2 = 0.0;
    return c;
}

static inline int is_identity_coeffs(const EqBiquadCoeffs* c) {
    return fabs(c->b0 - 1.0) < 1e-7 &&
           fabs(c->b1) < 1e-7 &&
           fabs(c->b2) < 1e-7 &&
           fabs(c->a1) < 1e-7 &&
           fabs(c->a2) < 1e-7;
}

static inline double db_to_lin(double db) {
    return pow(10.0, db * 0.05);
}

/**
 * 严格二阶 Jury 稳定性判据：保证全部极点严格落在单位圆内（极点半径 r < 0.999995），杜绝振铃与发散。
 */
static inline int is_stable_biquad(const EqBiquadCoeffs* c) {
    if (!isfinite(c->b0) || !isfinite(c->b1) || !isfinite(c->b2) ||
        !isfinite(c->a1) || !isfinite(c->a2)) {
        return 0;
    }
    if (fabs(c->a2) >= 0.99999) return 0;
    if ((1.0 + c->a1 + c->a2) <= 1e-7) return 0;
    if ((1.0 - c->a1 + c->a2) <= 1e-7) return 0;
    return 1;
}

/**
 * 反解 Martin Vicanek (2016) 能量基底 (B0, B1, B2) -> 严格最小相位数字零点 (b0, b1, b2)。
 * 返回 1 表示判别式严格为正且 b0 > b2（反演后极点恒在单位圆内）；返回 0 表示不可实现，调用方必须回退 RBJ。
 */
static inline int solve_vicanek_zeros_strict(double B0, double B1, double B2, EqBiquadCoeffs* out) {
    if (B0 < 0.0 || B1 < 0.0) return 0;
    double s0 = sqrt(B0);
    double s1 = sqrt(B1);
    double W = 0.5 * (s0 + s1);
    double disc = W * W + B2;
    /* 严格要求 disc > 0，彻底消除 disc <= 0 截断成 0 后 b0 == b2 导致反演 a2 = 1.0 单位圆振铃（P0-01） */
    if (!(disc > 1e-7)) return 0;
    double root = sqrt(disc);
    double b0 = 0.5 * (W + root);
    double b1 = 0.5 * (s0 - s1);
    double b2 = 0.5 * (W - root);
    if (fabs(b0) < 1e-9) return 0;
    /* 确保零点严格落在单位圆内部（对互逆反演等价于极点严格在单位圆内） */
    double invB0 = 1.0 / b0;
    double zA1 = b1 * invB0;
    double zA2 = b2 * invB0;
    if (fabs(zA2) >= 0.99999 || (1.0 + zA1 + zA2) <= 1e-7 || (1.0 - zA1 + zA2) <= 1e-7) {
        return 0;
    }
    out->b0 = b0;
    out->b1 = b1;
    out->b2 = b2;
    return 1;
}

/** 将严格最小相位 Boost 滤波器反演为互逆 Cut 滤波器，并校验 Jury 稳定性。 */
static inline int invert_biquad_checked(EqBiquadCoeffs c, EqBiquadCoeffs* out) {
    if (fabs(c.b0) < 1e-9) return 0;
    double invB0 = 1.0 / c.b0;
    EqBiquadCoeffs inv;
    inv.b0 = invB0;
    inv.b1 = c.a1 * invB0;
    inv.b2 = c.a2 * invB0;
    inv.a1 = c.b1 * invB0;
    inv.a2 = c.b2 * invB0;
    if (!is_stable_biquad(&inv)) return 0;
    *out = inv;
    return 1;
}

static inline void design_impulse_invariant_poles(double wp, double zeta, double* a1Out, double* a2Out) {
    double sigma = zeta * wp;
    double r = exp(-sigma);
    double a1;
    if (zeta <= 1.0) {
        double wd = wp * sqrt(1.0 - zeta * zeta);
        a1 = -2.0 * r * cos(wd);
    } else {
        double wd = wp * sqrt(zeta * zeta - 1.0);
        a1 = -2.0 * r * cosh(wd);
    }
    *a1Out = a1;
    *a2Out = r * r;
}

/** 经典双线性 RBJ Audio EQ Cookbook 设计（全参数空间解析保证绝对稳定，作为边界不可实现时的无条件安全回退）。 */
static EqBiquadCoeffs design_rbj_biquad(int filterType, double sr, double freqHz, double gainDb, double Q) {
    double f = clamp_d(freqHz, 10.0, sr * 0.492);
    double w0 = 2.0 * M_PI * f / sr;
    double cosW = cos(w0);
    double sinW = sin(w0);
    double alpha = sinW / (2.0 * Q);
    EqBiquadCoeffs c = identity_coeffs();

    if (filterType == QQCAR_EQ_FILTER_PEAK) {
        if (fabs(gainDb) < 1e-4) return c;
        double A = pow(10.0, gainDb * 0.025); /* sqrt(G) */
        double a0 = 1.0 + alpha / A;
        if (fabs(a0) < 1e-12) return c;
        double inv = 1.0 / a0;
        c.b0 = (1.0 + alpha * A) * inv;
        c.b1 = (-2.0 * cosW) * inv;
        c.b2 = (1.0 - alpha * A) * inv;
        c.a1 = (-2.0 * cosW) * inv;
        c.a2 = (1.0 - alpha / A) * inv;
        return is_stable_biquad(&c) ? c : identity_coeffs();
    }

    if (filterType == QQCAR_EQ_FILTER_LOW_SHELF || filterType == QQCAR_EQ_FILTER_HIGH_SHELF) {
        if (fabs(gainDb) < 1e-4) return c;
        double A = pow(10.0, gainDb * 0.025);
        double sqrtA = sqrt(A);
        /* 标准 RBJ Q-formulation: alpha = sin(w0)/(2*Q), beta = 2*sqrt(A)*alpha */
        double twoSqrtAAlpha = 2.0 * sqrtA * alpha;
        double a0;
        if (filterType == QQCAR_EQ_FILTER_LOW_SHELF) {
            a0 = (A + 1.0) + (A - 1.0) * cosW + twoSqrtAAlpha;
            if (fabs(a0) < 1e-12) return c;
            double inv = 1.0 / a0;
            c.b0 = A * ((A + 1.0) - (A - 1.0) * cosW + twoSqrtAAlpha) * inv;
            c.b1 = 2.0 * A * ((A - 1.0) - (A + 1.0) * cosW) * inv;
            c.b2 = A * ((A + 1.0) - (A - 1.0) * cosW - twoSqrtAAlpha) * inv;
            c.a1 = -2.0 * ((A - 1.0) + (A + 1.0) * cosW) * inv;
            c.a2 = ((A + 1.0) + (A - 1.0) * cosW - twoSqrtAAlpha) * inv;
        } else {
            a0 = (A + 1.0) - (A - 1.0) * cosW + twoSqrtAAlpha;
            if (fabs(a0) < 1e-12) return c;
            double inv = 1.0 / a0;
            c.b0 = A * ((A + 1.0) + (A - 1.0) * cosW + twoSqrtAAlpha) * inv;
            c.b1 = -2.0 * A * ((A - 1.0) + (A + 1.0) * cosW) * inv;
            c.b2 = A * ((A + 1.0) + (A - 1.0) * cosW - twoSqrtAAlpha) * inv;
            c.a1 = 2.0 * ((A - 1.0) - (A + 1.0) * cosW) * inv;
            c.a2 = ((A + 1.0) - (A - 1.0) * cosW - twoSqrtAAlpha) * inv;
        }
        return is_stable_biquad(&c) ? c : identity_coeffs();
    }

    double a0 = 1.0 + alpha;
    if (fabs(a0) < 1e-12) return c;
    double invA0 = 1.0 / a0;
    if (filterType == QQCAR_EQ_FILTER_HIGH_PASS) {
        double k = 0.5 * (1.0 + cosW);
        c.b0 = k * invA0;
        c.b1 = -(1.0 + cosW) * invA0;
        c.b2 = k * invA0;
        c.a1 = (-2.0 * cosW) * invA0;
        c.a2 = (1.0 - alpha) * invA0;
        return is_stable_biquad(&c) ? c : identity_coeffs();
    }
    if (filterType == QQCAR_EQ_FILTER_LOW_PASS) {
        double k = 0.5 * (1.0 - cosW);
        c.b0 = k * invA0;
        c.b1 = (1.0 - cosW) * invA0;
        c.b2 = k * invA0;
        c.a1 = (-2.0 * cosW) * invA0;
        c.a2 = (1.0 - alpha) * invA0;
        return is_stable_biquad(&c) ? c : identity_coeffs();
    }
    return c;
}

/**
 * 基于 Martin Vicanek (2016)《Matched Second Order Digital Filters》与严格稳定回退的系数设计：
 * - Peak：优先采用带中心点一阶导数驻值约束的 Vicanek 闭式匹配（峰值精确锁死在 Fc 无偏移，P2-04）；
 * - LowShelf / HighShelf：采用 Vicanek 匹配，一旦判别式不可实现或未过严格 Jury 稳定判据即自动回退稳定 RBJ（彻底根治 P0-01）；
 * - HPF / LPF：标准 RBJ 2nd-Order。
 */
static EqBiquadCoeffs design_biquad(int filterType, double sampleRate, double freqHz, double gainDb, double q) {
    double sr = clamp_d(sampleRate, 8000.0, 384000.0);
    double f = clamp_d(freqHz, 10.0, sr * 0.492);
    double Q = clamp_d(q, 0.1, 18.0);
    double w0 = 2.0 * M_PI * f / sr;

    if (filterType == QQCAR_EQ_FILTER_PEAK) {
        if (fabs(gainDb) < 1e-4) {
            return identity_coeffs();
        }
        int isCut = gainDb < 0.0;
        double absGainDb = isCut ? -gainDb : gainDb;
        double G = db_to_lin(absGainDb);
        double sqrtG = sqrt(G);

        double zeta = 1.0 / (2.0 * Q * sqrtG);
        double a1 = 0.0, a2 = 0.0;
        design_impulse_invariant_poles(w0, zeta, &a1, &a2);

        double A0 = (1.0 + a1 + a2) * (1.0 + a1 + a2);
        double A1 = (1.0 - a1 + a2) * (1.0 - a1 + a2);
        double A2 = -4.0 * a2;

        double sHalf = sin(0.5 * w0);
        double phi1 = sHalf * sHalf;
        double phi0 = 1.0 - phi1;
        double phi2 = 4.0 * phi0 * phi1;
        double G2 = G * G;

        /* 优先策略 A：Vicanek 驻值约束匹配（DC=1, |H(w0)|=G, d|H(w0)|^2/dw=0），峰值精确锁在 f0 不偏频 */
        if (phi1 > 1e-7) {
            double R1 = (A0 * phi0 + A1 * phi1 + A2 * phi2) * G2;
            double R2 = (-A0 + A1 + 4.0 * (phi0 - phi1) * A2) * G2;
            double B0 = A0;
            double B2 = (R1 - R2 * phi1 - B0) / (4.0 * phi1 * phi1);
            double B1 = R2 + B0 - 4.0 * (phi0 - phi1) * B2;
            EqBiquadCoeffs c;
            c.a1 = a1;
            c.a2 = a2;
            if (is_stable_biquad(&c) && solve_vicanek_zeros_strict(B0, B1, B2, &c)) {
                if (!isCut) return c;
                EqBiquadCoeffs inv;
                if (invert_biquad_checked(c, &inv)) return inv;
            }
        }

        /* 备选策略 B：Vicanek 三点匹配（DC / w0 / Nyquist） */
        double r = M_PI / w0;
        double oneMinusR2 = 1.0 - r * r;
        double oneMinusR2Sq = oneMinusR2 * oneMinusR2;
        double numNyq = oneMinusR2Sq + (sqrtG * r / Q) * (sqrtG * r / Q);
        double denNyq = oneMinusR2Sq + (r / (Q * sqrtG)) * (r / (Q * sqrtG));
        double GnyqSq = (denNyq > 1e-18) ? (numNyq / denNyq) : 1.0;

        double B0 = A0;
        double B1 = GnyqSq * A1;
        double denomPhi2 = phi2 > 1e-12 ? phi2 : 1e-12;
        double B2 = (G2 * (A0 * phi0 + A1 * phi1 + A2 * phi2) - B0 * phi0 - B1 * phi1) / denomPhi2;

        EqBiquadCoeffs c;
        c.a1 = a1;
        c.a2 = a2;
        if (is_stable_biquad(&c) && solve_vicanek_zeros_strict(B0, B1, B2, &c)) {
            if (!isCut) return c;
            EqBiquadCoeffs inv;
            if (invert_biquad_checked(c, &inv)) return inv;
        }

        /* 最终安全兜底：经典 RBJ Peak（绝对稳定） */
        return design_rbj_biquad(filterType, sr, f, gainDb, Q);
    }

    if (filterType == QQCAR_EQ_FILTER_LOW_SHELF || filterType == QQCAR_EQ_FILTER_HIGH_SHELF) {
        if (fabs(gainDb) < 1e-4) {
            return identity_coeffs();
        }
        int isCut = gainDb < 0.0;
        double absGainDb = isCut ? -gainDb : gainDb;
        double G = db_to_lin(absGainDb);
        double A = sqrt(G);
        double sqrtA = sqrt(A);
        double zeta = 1.0 / (2.0 * Q);

        double wp = (filterType == QQCAR_EQ_FILTER_HIGH_SHELF) ? (w0 * sqrtA) : (w0 / sqrtA);
        /* 若极点频率逼近或越过 Nyquist，说明 Vicanek 极点映射已失真，直接切稳定 RBJ Shelf */
        if (wp < 0.94 * M_PI) {
            double a1 = 0.0, a2 = 0.0;
            design_impulse_invariant_poles(wp, zeta, &a1, &a2);

            double A0 = (1.0 + a1 + a2) * (1.0 + a1 + a2);
            double A1 = (1.0 - a1 + a2) * (1.0 - a1 + a2);
            double A2 = -4.0 * a2;

            double sHalf = sin(0.5 * w0);
            double phi1 = sHalf * sHalf;
            double phi0 = 1.0 - phi1;
            double phi2 = 4.0 * phi0 * phi1;

            double r = M_PI / w0;
            double r2 = r * r;
            double midTermSq = (sqrtA * r / Q) * (sqrtA * r / Q);

            double B0, GnyqSq;
            if (filterType == QQCAR_EQ_FILTER_HIGH_SHELF) {
                double reNum = 1.0 - A * r2;
                double reDen = A - r2;
                double numNyq = A * A * (reNum * reNum + midTermSq);
                double denNyq = reDen * reDen + midTermSq;
                GnyqSq = (denNyq > 1e-18) ? (numNyq / denNyq) : (G * G);
                B0 = A0;
            } else {
                double reNum = A - r2;
                double reDen = 1.0 - A * r2;
                double numNyq = A * A * (reNum * reNum + midTermSq);
                double denNyq = reDen * reDen + midTermSq;
                GnyqSq = (denNyq > 1e-18) ? (numNyq / denNyq) : 1.0;
                B0 = (G * G) * A0;
            }

            double B1 = GnyqSq * A1;
            double denomPhi2 = phi2 > 1e-12 ? phi2 : 1e-12;
            double B2 = (G * (A0 * phi0 + A1 * phi1 + A2 * phi2) - B0 * phi0 - B1 * phi1) / denomPhi2;

            EqBiquadCoeffs c;
            c.a1 = a1;
            c.a2 = a2;
            if (is_stable_biquad(&c) && solve_vicanek_zeros_strict(B0, B1, B2, &c)) {
                if (!isCut) return c;
                EqBiquadCoeffs inv;
                if (invert_biquad_checked(c, &inv)) return inv;
            }
        }
        /* 不可实现判别式或极点越界时，切换稳定 RBJ Shelf，100% 杜绝单位圆极点振铃 */
        return design_rbj_biquad(filterType, sr, f, gainDb, Q);
    }

    return design_rbj_biquad(filterType, sr, f, gainDb, Q);
}

static inline double eval_biquad_mag_sq(const EqBiquadCoeffs* c, double phi0, double phi1, double phi2) {
    double sB0 = c->b0 + c->b1 + c->b2;
    double sB1 = c->b0 - c->b1 + c->b2;
    double B0 = sB0 * sB0;
    double B1 = sB1 * sB1;
    double B2 = -4.0 * c->b0 * c->b2;

    double sA0 = 1.0 + c->a1 + c->a2;
    double sA1 = 1.0 - c->a1 + c->a2;
    double A0 = sA0 * sA0;
    double A1 = sA1 * sA1;
    double A2 = -4.0 * c->a2;

    double num = B0 * phi0 + B1 * phi1 + B2 * phi2;
    double den = A0 * phi0 + A1 * phi1 + A2 * phi2;
    if (den < 1e-24) return 1.0;
    if (num < 1e-24) return 1e-24;
    return num / den;
}

static double eval_bank_db_at(const EqFilterBank* bank, int sampleRate, double freqHz) {
    double w = 2.0 * M_PI * clamp_d(freqHz, 10.0, sampleRate * 0.492) / (double)sampleRate;
    double sHalf = sin(0.5 * w);
    double phi1 = sHalf * sHalf;
    double phi0 = 1.0 - phi1;
    double phi2 = 4.0 * phi0 * phi1;

    double totalMagSq = 1.0;
    for (int k = 0; k < bank->activeCount; ++k) {
        int s = bank->activeIndices[k];
        totalMagSq *= eval_biquad_mag_sq(&bank->slots[s].coeffs, phi0, phi1, phi2);
    }
    return 10.0 * log10(totalMagSq > 1e-24 ? totalMagSq : 1e-24);
}

/**
 * 在对数区间 [logLo, logHi] 内执行黄金分割寻峰（8 步可将频率精度收敛至 2% 以内，误差 < 0.01 dB），
 * 精准捕捉高 Q LowShelf / HighShelf 偏离拐点的共振峰（解决 P1-03）。
 */
static double refine_local_peak_db(const EqFilterBank* bank, int sampleRate, double logLo, double logHi) {
    const double invPhi = 0.6180339887498949;
    double a = logLo;
    double b = logHi;
    double c = b - invPhi * (b - a);
    double d = a + invPhi * (b - a);
    double fc = eval_bank_db_at(bank, sampleRate, exp(c));
    double fd = eval_bank_db_at(bank, sampleRate, exp(d));
    double best = fc > fd ? fc : fd;
    for (int iter = 0; iter < 8; ++iter) {
        if (fc < fd) {
            a = c;
            c = d;
            fc = fd;
            d = a + invPhi * (b - a);
            fd = eval_bank_db_at(bank, sampleRate, exp(d));
            if (fd > best) best = fd;
        } else {
            b = d;
            d = c;
            fd = fc;
            c = b - invPhi * (b - a);
            fc = eval_bank_db_at(bank, sampleRate, exp(c));
            if (fc > best) best = fc;
        }
    }
    return best;
}

static int compare_doubles(const void* a, const void* b) {
    double da = *(const double*)a;
    double db = *(const double*)b;
    return (da > db) - (da < db);
}

/**
 * 完整级联真实峰值搜索：
 * 128 点对数基础网格 + 每个激活频段的 Fc + 高 Q Shelf/HPF/LPF 理论共振偏移点 + 局部极大值黄金分割细化。
 */
static double compute_bank_peak_boost_db(const EqFilterBank* bank, int sampleRate) {
    if (bank->activeCount <= 0) return 0.0;

    const int kBasePoints = 128;
    const double fMin = 16.0;
    const double fMax = (sampleRate * 0.49 < 22000.0) ? (sampleRate * 0.49) : 22000.0;
    if (fMax <= fMin) return 0.0;

    double freqs[256];
    int count = 0;
    const double logMin = log(fMin);
    const double logMax = log(fMax);
    const double logSpan = logMax - logMin;

    for (int i = 0; i < kBasePoints; ++i) {
        freqs[count++] = exp(logMin + ((double)i / (double)(kBasePoints - 1)) * logSpan);
    }

    for (int k = 0; k < bank->activeCount; ++k) {
        const EqBiquadSlot* sl = &bank->slots[bank->activeIndices[k]];
        double fc = sl->freqHz;
        if (fc >= fMin && fc <= fMax && count < 250) {
            freqs[count++] = fc;
        }
        /* Shelf 的高 Q 共振峰位于 fc * sqrt(A) 与 fc / sqrt(A) 附近，一并纳入候选点 */
        if ((sl->filterType == QQCAR_EQ_FILTER_LOW_SHELF || sl->filterType == QQCAR_EQ_FILTER_HIGH_SHELF) &&
            sl->q > 0.72 && count < 246) {
            double A = pow(10.0, fabs(sl->gainDb) * 0.025);
            double sqrtA = sqrt(A);
            double candidates[4] = { fc * sqrtA, fc / sqrtA, fc * A, fc / A };
            for (int m = 0; m < 4; ++m) {
                if (candidates[m] >= fMin && candidates[m] <= fMax && count < 250) {
                    freqs[count++] = candidates[m];
                }
            }
        }
    }

    qsort(freqs, (size_t)count, sizeof(double), compare_doubles);

    double vals[256];
    double maxDb = 0.0;
    for (int i = 0; i < count; ++i) {
        vals[i] = eval_bank_db_at(bank, sampleRate, freqs[i]);
        if (vals[i] > maxDb) maxDb = vals[i];
    }

    /* 对全部高于 maxDb - 6dB 的局部极大值区间做黄金分割细化，彻底避免落进采样间隙 */
    for (int i = 1; i < count - 1; ++i) {
        if (vals[i] >= vals[i - 1] && vals[i] >= vals[i + 1] && vals[i] > (maxDb - 6.0)) {
            double lo = log(freqs[i - 1]);
            double hi = log(freqs[i + 1]);
            if (hi - lo > 1e-4) {
                double refined = refine_local_peak_db(bank, sampleRate, lo, hi);
                if (refined > maxDb) maxDb = refined;
            }
        }
    }
    return maxDb;
}

static int snapshot_equals(const EqConfigSnapshot* a, const EqConfigSnapshot* b) {
    if (a->eqEnabled != b->eqEnabled ||
        a->autoPreamp != b->autoPreamp ||
        a->loudnessEnabled != b->loudnessEnabled ||
        a->bandCount != b->bandCount ||
        fabs(a->preampDb - b->preampDb) > 1e-5 ||
        fabs(a->loudnessStrength - b->loudnessStrength) > 1e-5 ||
        fabs(a->trackGainDb - b->trackGainDb) > 1e-4) {
        return 0;
    }
    for (int i = 0; i < a->bandCount; ++i) {
        const QqCarEqBandSpec* ba = &a->bands[i];
        const QqCarEqBandSpec* bb = &b->bands[i];
        if (ba->enabled != bb->enabled ||
            ba->filterType != bb->filterType ||
            fabs(ba->freqHz - bb->freqHz) > 1e-4 ||
            fabs(ba->gainDb - bb->gainDb) > 1e-4 ||
            fabs(ba->q - bb->q) > 1e-4) {
            return 0;
        }
    }
    return 1;
}

static void populate_bank_from_snapshot(EqFilterBank* bank, int sampleRate, const EqConfigSnapshot* cfg) {
    EqBiquadCoeffs id = identity_coeffs();
    bank->activeCount = 0;

    for (int i = 0; i < QQCAR_EQ_MAX_BANDS; ++i) {
        EqBiquadSlot* sl = &bank->slots[i];
        memset(sl->z1, 0, sizeof(sl->z1));
        memset(sl->z2, 0, sizeof(sl->z2));
        if (cfg->eqEnabled && i < cfg->bandCount && cfg->bands[i].enabled) {
            double f = clamp_d(cfg->bands[i].freqHz, 10.0, sampleRate * 0.492);
            double g = clamp_d(cfg->bands[i].gainDb, -18.0, 18.0);
            double q = clamp_d(cfg->bands[i].q, 0.1, 18.0);
            EqBiquadCoeffs c = design_biquad(cfg->bands[i].filterType, (double)sampleRate, f, g, q);
            sl->coeffs = c;
            sl->filterType = cfg->bands[i].filterType;
            sl->freqHz = f;
            sl->gainDb = g;
            sl->q = q;
            sl->active = !is_identity_coeffs(&c);
        } else {
            sl->coeffs = id;
            sl->filterType = QQCAR_EQ_FILTER_PEAK;
            sl->freqHz = 0.0;
            sl->gainDb = 0.0;
            sl->q = 1.0;
            sl->active = 0;
        }
        if (sl->active) {
            bank->activeIndices[bank->activeCount++] = i;
        }
    }

    double lStrength = cfg->loudnessEnabled ? clamp_d(cfg->loudnessStrength, 0.0, 1.0) : 0.0;
    double loudGainLow = 8.5 * lStrength;
    double loudGainHigh = 2.6 * lStrength;
    EqBiquadCoeffs loudCoeffs[2] = { id, id };
    if (lStrength > 1e-4) {
        loudCoeffs[0] = design_biquad(QQCAR_EQ_FILTER_LOW_SHELF, (double)sampleRate, 95.0, loudGainLow, 0.62);
        loudCoeffs[1] = design_biquad(QQCAR_EQ_FILTER_HIGH_SHELF, (double)sampleRate, 9500.0, loudGainHigh, 0.68);
    }
    int loudTypes[2] = { QQCAR_EQ_FILTER_LOW_SHELF, QQCAR_EQ_FILTER_HIGH_SHELF };
    double loudFreqs[2] = { 95.0, 9500.0 };
    double loudGains[2] = { loudGainLow, loudGainHigh };
    double loudQs[2] = { 0.62, 0.68 };

    for (int k = 0; k < QQCAR_EQ_LOUDNESS_SLOTS; ++k) {
        int slotIdx = QQCAR_EQ_MAX_BANDS + k;
        EqBiquadSlot* sl = &bank->slots[slotIdx];
        memset(sl->z1, 0, sizeof(sl->z1));
        memset(sl->z2, 0, sizeof(sl->z2));
        sl->coeffs = loudCoeffs[k];
        sl->filterType = loudTypes[k];
        sl->freqHz = loudFreqs[k];
        sl->gainDb = loudGains[k];
        sl->q = loudQs[k];
        sl->active = !is_identity_coeffs(&loudCoeffs[k]);
        if (sl->active) {
            bank->activeIndices[bank->activeCount++] = slotIdx;
        }
    }

    double manualPreamp = cfg->eqEnabled ? clamp_d(cfg->preampDb, -36.0, 12.0) : 0.0;
    double autoCompDb = 0.0;
    if (cfg->autoPreamp && (bank->activeCount > 0 || manualPreamp > 0.05)) {
        double peakBoost = compute_bank_peak_boost_db(bank, sampleRate);
        /* 联合手动前级与完整级联峰值共同防过载，并取消 -24dB 硬截断（扩宽至 -60dB，彻底解决 P1-04） */
        double combinedPeak = manualPreamp + peakBoost;
        if (combinedPeak > 0.05) {
            autoCompDb = -combinedPeak;
        }
    }
    double totalPreampDb = clamp_d(manualPreamp + autoCompDb, -60.0, 12.0);
    double safeTrackGainDb = clamp_d(cfg->trackGainDb, -24.0, 12.0);
    double combinedLinearDb = clamp_d(totalPreampDb + safeTrackGainDb, -60.0, 18.0);
    bank->autoCompDb = autoCompDb;
    bank->effectivePreampDb = totalPreampDb;
    bank->trackGainLin = db_to_lin(safeTrackGainDb);
    bank->preampLin = db_to_lin(combinedLinearDb);
    bank->fullyBypassed = (bank->activeCount == 0 &&
        fabs(bank->preampLin - 1.0) <= 1e-5 &&
        fabs(bank->trackGainLin - 1.0) <= 1e-5) ? 1 : 0;
}

static void clear_bank_delays(EqFilterBank* bank) {
    for (int s = 0; s < QQCAR_EQ_TOTAL_SLOTS; ++s) {
        memset(bank->slots[s].z1, 0, sizeof(bank->slots[s].z1));
        memset(bank->slots[s].z2, 0, sizeof(bank->slots[s].z2));
    }
}

QqCarEqEngine* qqcar_eq_create(int sampleRate, int channels) {
    if (sampleRate < 8000 || sampleRate > 384000) return NULL;
    if (channels < 1 || channels > QQCAR_EQ_MAX_CHANNELS) return NULL;

    QqCarEqEngine* eng = (QqCarEqEngine*)calloc(1, sizeof(QqCarEqEngine));
    if (!eng) return NULL;

    eng->sampleRate = sampleRate;
    eng->channels = channels;
    eng->skipLfeChannel = (channels >= 6) ? 1 : 0;
    eng->activeBank = 0;
    eng->xfadeActive = 0;
    eng->xfadePos = 0;
    eng->xfadeTotalFrames = (int)((double)sampleRate * 0.020); /* 20ms 标准 LTI 交叉淡化 */
    if (eng->xfadeTotalFrames < 128) eng->xfadeTotalFrames = 128;
    eng->xfadeFastFrames = (int)((double)sampleRate * 0.012);  /* 12ms 连续拖动跟手接续淡化 */
    if (eng->xfadeFastFrames < 64) eng->xfadeFastFrames = 64;

    EqConfigSnapshot emptyCfg;
    memset(&emptyCfg, 0, sizeof(emptyCfg));
    populate_bank_from_snapshot(&eng->banks[0], sampleRate, &emptyCfg);
    populate_bank_from_snapshot(&eng->banks[1], sampleRate, &emptyCfg);
    eng->latestTarget = emptyCfg;
    eng->appliedTarget = emptyCfg;
    eng->hasInitialized = 0;
    eng->hasPendingConfig = 0;
    return eng;
}

void qqcar_eq_reset(QqCarEqEngine* eng) {
    if (!eng) return;
    if (eng->xfadeActive || eng->hasPendingConfig) {
        populate_bank_from_snapshot(&eng->banks[eng->activeBank], eng->sampleRate, &eng->latestTarget);
        eng->appliedTarget = eng->latestTarget;
        eng->xfadeActive = 0;
        eng->xfadePos = 0;
        eng->hasPendingConfig = 0;
    }
    clear_bank_delays(&eng->banks[0]);
    clear_bank_delays(&eng->banks[1]);
}

void qqcar_eq_destroy(QqCarEqEngine* eng) {
    if (!eng) return;
    free(eng);
}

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
) {
    if (!eng) return;

    EqConfigSnapshot nextCfg;
    memset(&nextCfg, 0, sizeof(nextCfg));
    nextCfg.eqEnabled = eqEnabled ? 1 : 0;
    nextCfg.preampDb = clamp_d(preampDb, -36.0, 12.0);
    nextCfg.autoPreamp = autoPreamp ? 1 : 0;
    nextCfg.loudnessEnabled = loudnessEnabled ? 1 : 0;
    nextCfg.loudnessStrength = clamp_d(loudnessStrength, 0.0, 1.0);
    nextCfg.trackGainDb = clamp_d(trackGainDb, -24.0, 12.0);

    int safeBands = bandCount;
    if (safeBands < 0) safeBands = 0;
    if (safeBands > QQCAR_EQ_MAX_BANDS) safeBands = QQCAR_EQ_MAX_BANDS;
    nextCfg.bandCount = safeBands;
    if (bands && safeBands > 0) {
        for (int i = 0; i < safeBands; ++i) {
            nextCfg.bands[i].enabled = bands[i].enabled ? 1 : 0;
            nextCfg.bands[i].filterType = bands[i].filterType;
            nextCfg.bands[i].freqHz = clamp_d(bands[i].freqHz, 10.0, eng->sampleRate * 0.492);
            nextCfg.bands[i].gainDb = clamp_d(bands[i].gainDb, -18.0, 18.0);
            nextCfg.bands[i].q = clamp_d(bands[i].q, 0.1, 18.0);
        }
    }

    if (eng->hasInitialized && snapshot_equals(&eng->latestTarget, &nextCfg)) {
        return;
    }

    eng->latestTarget = nextCfg;

    if (!eng->hasInitialized) {
        eng->hasInitialized = 1;
        populate_bank_from_snapshot(&eng->banks[eng->activeBank], eng->sampleRate, &nextCfg);
        eng->appliedTarget = nextCfg;
        eng->xfadeActive = 0;
        eng->xfadePos = 0;
        eng->hasPendingConfig = 0;
        return;
    }

    if (eng->xfadeActive) {
        /* 正在淡化中，暂存最新目标待本轮 12~20ms 交叉淡化完成后无缝接续下一轮淡化，绝不中断当前 LTI 银行 */
        eng->hasPendingConfig = 1;
        return;
    }

    int nextBank = 1 - eng->activeBank;
    populate_bank_from_snapshot(&eng->banks[nextBank], eng->sampleRate, &nextCfg);
    eng->appliedTarget = nextCfg;
    eng->xfadeActive = 1;
    eng->xfadePos = 0;
    eng->hasPendingConfig = 0;
}

int qqcar_eq_is_fully_bypassed(const QqCarEqEngine* eng) {
    if (!eng) return 1;
    if (eng->xfadeActive || eng->hasPendingConfig) return 0;
    return eng->banks[eng->activeBank].fullyBypassed ? 1 : 0;
}

double qqcar_eq_get_effective_preamp_db(const QqCarEqEngine* eng) {
    if (!eng) return 0.0;
    if (eng->xfadeActive) {
        return eng->banks[1 - eng->activeBank].effectivePreampDb;
    }
    return eng->banks[eng->activeBank].effectivePreampDb;
}

double qqcar_eq_get_auto_comp_db(const QqCarEqEngine* eng) {
    if (!eng) return 0.0;
    if (eng->xfadeActive) {
        return eng->banks[1 - eng->activeBank].autoCompDb;
    }
    return eng->banks[eng->activeBank].autoCompDb;
}

static inline double soft_limit_transparent(double x) {
    /* |x| <= 0.992 (-0.07 dBFS) 完全 1:1 线性无染色，仅在真正逼近/超过 0 dBFS 时柔顺保护至 0.9995（解决 P2-03） */
    const double thresh = 0.992;
    const double headroom = 0.0075;
    double ax = fabs(x);
    if (ax <= thresh) return x;
    double u = (ax - thresh) / headroom;
    double th;
    if (u >= 3.0) {
        th = 1.0;
    } else {
        double u2 = u * u;
        th = u * (27.0 + u2) / (27.0 + 9.0 * u2);
    }
    double y = thresh + headroom * th;
    return (x >= 0.0) ? y : -y;
}

static inline int bytes_per_sample_for(int pcmFormat) {
    switch (pcmFormat) {
        case QQCAR_EQ_PCM_16:    return 2;
        case QQCAR_EQ_PCM_24:    return 3;
        case QQCAR_EQ_PCM_32:    return 4;
        case QQCAR_EQ_PCM_FLOAT: return 4;
        default:                 return 0;
    }
}

static inline double read_sample_norm(const uint8_t* ptr, int pcmFormat) {
    switch (pcmFormat) {
        case QQCAR_EQ_PCM_16: {
            int16_t s = (int16_t)((uint16_t)ptr[0] | ((uint16_t)ptr[1] << 8));
            return (double)s * (1.0 / 32768.0);
        }
        case QQCAR_EQ_PCM_24: {
            /* 无符号拼接 + 明确二补码符号扩展，彻底消除负有符号数左移 C11 UB（解决 P2-01） */
            uint32_t raw = (uint32_t)ptr[0] | ((uint32_t)ptr[1] << 8) | ((uint32_t)ptr[2] << 16);
            int32_t v = (int32_t)(raw ^ 0x800000u) - 0x800000;
            return (double)v * (1.0 / 8388608.0);
        }
        case QQCAR_EQ_PCM_32: {
            uint32_t raw = (uint32_t)ptr[0] | ((uint32_t)ptr[1] << 8) |
                           ((uint32_t)ptr[2] << 16) | ((uint32_t)ptr[3] << 24);
            int32_t v = (int32_t)raw;
            return (double)v * (1.0 / 2147483648.0);
        }
        case QQCAR_EQ_PCM_FLOAT: {
            float f;
            memcpy(&f, ptr, sizeof(float));
            return (double)f;
        }
        default:
            return 0.0;
    }
}

static inline void write_sample_norm(uint8_t* ptr, int pcmFormat, double val) {
    /* 读写统一使用 2^(N-1) 对称缩放基准，四舍五入后再钳位至整数上下界，消除 1 LSB 偏差（解决 P2-02） */
    switch (pcmFormat) {
        case QQCAR_EQ_PCM_16: {
            double scaled = floor(val * 32768.0 + 0.5);
            if (scaled > 32767.0) scaled = 32767.0;
            if (scaled < -32768.0) scaled = -32768.0;
            int16_t s = (int16_t)scaled;
            ptr[0] = (uint8_t)(s & 0xFF);
            ptr[1] = (uint8_t)((s >> 8) & 0xFF);
            break;
        }
        case QQCAR_EQ_PCM_24: {
            double scaled = floor(val * 8388608.0 + 0.5);
            if (scaled > 8388607.0) scaled = 8388607.0;
            if (scaled < -8388608.0) scaled = -8388608.0;
            int32_t v = (int32_t)scaled;
            uint32_t u = (uint32_t)v;
            ptr[0] = (uint8_t)(u & 0xFFu);
            ptr[1] = (uint8_t)((u >> 8) & 0xFFu);
            ptr[2] = (uint8_t)((u >> 16) & 0xFFu);
            break;
        }
        case QQCAR_EQ_PCM_32: {
            double scaled = floor(val * 2147483648.0 + 0.5);
            if (scaled > 2147483647.0) scaled = 2147483647.0;
            if (scaled < -2147483648.0) scaled = -2147483648.0;
            int32_t v = (int32_t)scaled;
            uint32_t u = (uint32_t)v;
            ptr[0] = (uint8_t)(u & 0xFFu);
            ptr[1] = (uint8_t)((u >> 8) & 0xFFu);
            ptr[2] = (uint8_t)((u >> 16) & 0xFFu);
            ptr[3] = (uint8_t)((u >> 24) & 0xFFu);
            break;
        }
        case QQCAR_EQ_PCM_FLOAT: {
            float f = (float)val;
            memcpy(ptr, &f, sizeof(float));
            break;
        }
        default:
            break;
    }
}

static inline double run_bank_sample(EqFilterBank* bank, int chIdx, double input) {
    if (bank->fullyBypassed) return input;
    double x = input * bank->preampLin;
    int n = bank->activeCount;
    for (int k = 0; k < n; ++k) {
        EqBiquadSlot* sl = &bank->slots[bank->activeIndices[k]];
        double b0 = sl->coeffs.b0;
        double b1 = sl->coeffs.b1;
        double b2 = sl->coeffs.b2;
        double a1 = sl->coeffs.a1;
        double a2 = sl->coeffs.a2;
        double z1 = sl->z1[chIdx];
        double z2 = sl->z2[chIdx];
        double y = b0 * x + z1;
        sl->z1[chIdx] = b1 * x - a1 * y + z2;
        sl->z2[chIdx] = b2 * x - a2 * y;
        x = y;
    }
    return x;
}

static void flush_denormals(EqFilterBank* bank, int channels) {
    for (int k = 0; k < bank->activeCount; ++k) {
        EqBiquadSlot* sl = &bank->slots[bank->activeIndices[k]];
        for (int c = 0; c < channels; ++c) {
            if (fabs(sl->z1[c]) < 1e-24) sl->z1[c] = 0.0;
            if (fabs(sl->z2[c]) < 1e-24) sl->z2[c] = 0.0;
        }
    }
}

int qqcar_eq_process_inplace(
    QqCarEqEngine* eng,
    uint8_t* pcmBuffer,
    int byteLen,
    int pcmFormat
) {
    if (!eng || !pcmBuffer || byteLen <= 0) return 0;
    if (qqcar_eq_is_fully_bypassed(eng)) return 0;

    int bps = bytes_per_sample_for(pcmFormat);
    if (bps <= 0) return 0;
    int ch = eng->channels;
    int frameBytes = ch * bps;
    int totalFrames = byteLen / frameBytes;
    if (totalFrames <= 0) return 0;

    uint8_t* ptr = pcmBuffer;
    int frameIdx = 0;

    while (frameIdx < totalFrames) {
        if (!eng->xfadeActive) {
            if (eng->hasPendingConfig) {
                int nextBank = 1 - eng->activeBank;
                populate_bank_from_snapshot(&eng->banks[nextBank], eng->sampleRate, &eng->latestTarget);
                eng->appliedTarget = eng->latestTarget;
                eng->xfadeActive = 1;
                eng->xfadePos = 0;
                eng->hasPendingConfig = 0;
                continue;
            }
            EqFilterBank* cur = &eng->banks[eng->activeBank];
            if (cur->fullyBypassed) {
                /* 已在帧中间收敛为完全直通，后续帧原样不动 */
                break;
            }
            int remaining = totalFrames - frameIdx;
            int applyLfeTrackGain = (eng->skipLfeChannel && fabs(cur->trackGainLin - 1.0) > 1e-5) ? 1 : 0;
            for (int f = 0; f < remaining; ++f) {
                for (int c = 0; c < ch; ++c) {
                    if (eng->skipLfeChannel && c == 3) {
                        if (applyLfeTrackGain) {
                            double lx = read_sample_norm(ptr, pcmFormat) * cur->trackGainLin;
                            write_sample_norm(ptr, pcmFormat, soft_limit_transparent(lx));
                        }
                        ptr += bps;
                        continue;
                    }
                    double x = read_sample_norm(ptr, pcmFormat);
                    double y = run_bank_sample(cur, c, x);
                    write_sample_norm(ptr, pcmFormat, soft_limit_transparent(y));
                    ptr += bps;
                }
            }
            frameIdx += remaining;
            flush_denormals(cur, ch);
        } else {
            EqFilterBank* oldBank = &eng->banks[eng->activeBank];
            EqFilterBank* newBank = &eng->banks[1 - eng->activeBank];
            int xfadeLen = eng->hasPendingConfig ? eng->xfadeFastFrames : eng->xfadeTotalFrames;
            if (xfadeLen < 64) xfadeLen = 64;
            int applyLfeXfade = (eng->skipLfeChannel &&
                (fabs(oldBank->trackGainLin - 1.0) > 1e-5 || fabs(newBank->trackGainLin - 1.0) > 1e-5)) ? 1 : 0;

            while (frameIdx < totalFrames && eng->xfadePos < xfadeLen) {
                double progress = (double)(eng->xfadePos + 1) / (double)xfadeLen;
                double t = 0.5 - 0.5 * cos(M_PI * progress);
                double oneMinusT = 1.0 - t;
                for (int c = 0; c < ch; ++c) {
                    if (eng->skipLfeChannel && c == 3) {
                        if (applyLfeXfade) {
                            double lfeGain = oneMinusT * oldBank->trackGainLin + t * newBank->trackGainLin;
                            double lx = read_sample_norm(ptr, pcmFormat) * lfeGain;
                            write_sample_norm(ptr, pcmFormat, soft_limit_transparent(lx));
                        }
                        ptr += bps;
                        continue;
                    }
                    double x = read_sample_norm(ptr, pcmFormat);
                    double yOld = run_bank_sample(oldBank, c, x);
                    double yNew = run_bank_sample(newBank, c, x);
                    double y = oneMinusT * yOld + t * yNew;
                    write_sample_norm(ptr, pcmFormat, soft_limit_transparent(y));
                    ptr += bps;
                }
                eng->xfadePos++;
                frameIdx++;
            }

            if (eng->xfadePos >= xfadeLen) {
                eng->activeBank = 1 - eng->activeBank;
                eng->xfadeActive = 0;
                eng->xfadePos = 0;
                clear_bank_delays(oldBank);
                flush_denormals(newBank, ch);
            } else {
                flush_denormals(oldBank, ch);
                flush_denormals(newBank, ch);
            }
        }
    }

    return frameIdx;
}

double qqcar_eq_eval_response_db(
    const QqCarEqEngine* eng,
    double freqHz,
    int includeLoudness,
    int singleBandIndex
) {
    if (!eng || freqHz <= 0.0) return 0.0;
    const EqFilterBank* bank = eng->xfadeActive ? &eng->banks[1 - eng->activeBank] : &eng->banks[eng->activeBank];
    double w = 2.0 * M_PI * clamp_d(freqHz, 5.0, eng->sampleRate * 0.495) / (double)eng->sampleRate;
    double sHalf = sin(0.5 * w);
    double phi1 = sHalf * sHalf;
    double phi0 = 1.0 - phi1;
    double phi2 = 4.0 * phi0 * phi1;

    if (singleBandIndex >= 0 && singleBandIndex < QQCAR_EQ_MAX_BANDS) {
        if (!bank->slots[singleBandIndex].active) return 0.0;
        double m2 = eval_biquad_mag_sq(&bank->slots[singleBandIndex].coeffs, phi0, phi1, phi2);
        return 10.0 * log10(m2 > 1e-24 ? m2 : 1e-24);
    }

    int limit = includeLoudness ? QQCAR_EQ_TOTAL_SLOTS : QQCAR_EQ_MAX_BANDS;
    double totalMagSq = 1.0;
    for (int s = 0; s < limit; ++s) {
        if (!bank->slots[s].active) continue;
        totalMagSq *= eval_biquad_mag_sq(&bank->slots[s].coeffs, phi0, phi1, phi2);
    }
    return 10.0 * log10(totalMagSq > 1e-24 ? totalMagSq : 1e-24);
}

/*
 * Open-source SAF (Spatial Audio Framework) Native Car Spatial Upmixer
 *
 * Uses official unmodified Aalto University SAF C modules (ISC license):
 *   1. afSTFT (sample-rate-adaptive alias-free filterbank:
 *        44.1/48 kHz -> hop=128 hybrid 133 bands,
 *        88.2/96 kHz -> hop=256 hybrid 261 bands,
 *        176.4/192 kHz -> hop=512 uniform 513 bands;
 *        consistent ~2.67 ms hop and ~187.5 Hz resolution at ALL sample rates!)
 *   2. transientDucker (sample-rate-scaled transient/steady-state separation)
 *   3. latticeDecorrelator (musical all-pass lattice decorrelation without metallic ringing)
 *   4. saf_vbap + convhull_3d + getPvalues (energy/room-compensated 3D/2D VBAP/MDAP panning)
 *
 * Plus afSTFT-delay-aligned 95 Hz 4th-order Linkwitz-Riley LFE crossover,
 * driver-focus Haas time alignment, 45 ms parameter smoothing, and soft tanh limiter.
 */

#include "qqcar_saf_engine.h"

#include "afSTFTlib.h"
#include "saf_utilities.h"
#include "saf_vbap.h"

#include <math.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#ifndef M_PI
#define M_PI 3.14159265358979323846
#endif

#define SAF_MAX_FRAME_SIZE 1024
#define SAF_MAX_CH         12
#define SAF_PAN_STEPS      41  /* pan index 0..40 maps stereo pan [-1..+1] -> [+105..-105 deg] */
#define SAF_EL_LEVELS      2   /* 0 = ear-level (0 deg), 1 = lifted (+28 deg for height sparkle) */
#define SAF_POW_LUT_STEPS  256
#define SAF_POW_LUT_STRIDE 257 /* indices 0..256 covering x in [0, SAF_POW_LUT_MAX] */
#define SAF_POW_FWD_MAX    1.6f
#define SAF_POW_INV_MAX    4.0f

typedef struct {
    float b0, b1, b2, a1, a2;
    float z1, z2;
} BiquadLp;

typedef struct {
    float* buf;
    int size;
    int idx;
} DelayLine;

struct QqCarSafEngine {
    int sampleRate;
    int hopSize;          /* 128 (@44.1/48k), 256 (@88.2/96k), 512 (@176.4/192k) */
    int hybridMode;       /* 1 for hop 128/256, 0 for hop 512 */
    int timeSlots;        /* 4 (@44.1/48k -> 512), 2 (@96k -> 512, @192k -> 1024) */
    int frameSize;        /* hopSize * timeSlots */
    int targetChannels;   /* 2, 6, 8, 10, 12 */
    int layoutCode;       /* 20, 51, 512, 71, 514, 712, 714 */
    int hasLfe;           /* 1 for 6/8/10/12ch, 0 for 2ch */
    int hasHeight;        /* 1 for 5.1.2 / 5.1.4 / 7.1.2 / 7.1.4 */
    int nonLfeCount;      /* 2, 5, 7, 9, 11 */
    int outMap[SAF_MAX_CH];
    int isSurroundRole[SAF_MAX_CH]; /* 0=front/center, 1=surround/rear, 2=height */
    int isLeftSpeaker[SAF_MAX_CH];
    int isRightSpeaker[SAF_MAX_CH];

    /* Official SAF handles */
    void* hSTFT;
    void* hTransient;
    void* hDecor;
    int nBands;
    int nProcBands;       /* active bands handled by transient/decorrelator (<=22kHz in 2.0, full nBands in Mch) */
    int stftProcDelay;    /* afSTFT internal latency in samples (for exact LFE alignment) */
    float* freqVector;
    float* pValues;

    /* Precomputed per-band lookup tables (memory-for-CPU: zero divisions/branches in hot path) */
    float* lutBassTight;
    float* lutSkyBand;
    float* lutAudioFade;
    float* lutMainBassTrim;
    float* lutInvPVal;
    uint8_t* lutVocal2ch;
    uint8_t* lutVocalMch;
    uint8_t* lutHeightEligible;
    uint8_t* lutAmbFloorEligible;
    uint8_t* lutPValBranch; /* 0: <=1.02, 1: >=1.98, 2: general */
    /* Per-band 1D power lookup tables (memory-for-CPU: zero exp2f/log2f in general pVal hot loop) */
    int* lutPowBandSlot;    /* -1 if branch!=2, else slot index [0..powLutBandCount-1] */
    float* lutPowFwd;       /* [powLutBandCount * SAF_POW_LUT_STRIDE]: x^pVal for x in [0, 1.6] */
    float* lutPowInv;       /* [powLutBandCount * SAF_POW_LUT_STRIDE]: x^(-1/pVal) for x in [0, 4.0] */

    /* Sample-rate-normalized time constants */
    float covAlpha;
    float transAlpha;
    float transBeta;

    /* Precomputed SAF VBAP/MDAP tables: [elLevel * SAF_PAN_STEPS + panIdx][nonLfeCount] */
    float* vbapDirect;
    int vbapNumTriangles;

    /* Time-domain & TF-domain working buffers (allocated once, zero GC/malloc in hot path) */
    float** inTD;                /* 2 x frameSize */
    float** outTD;               /* nonLfeCount x frameSize */
    float_complex*** inFD;       /* nBands x 2 x timeSlots */
    float_complex*** transFD;    /* nBands x 2 x timeSlots */
    float_complex*** residFD;    /* nBands x 2 x timeSlots */
    float_complex*** ambInFD;    /* nBands x nonLfeCount x timeSlots */
    float_complex*** ambDecorFD; /* nBands x nonLfeCount x timeSlots */
    float_complex*** outFD;      /* nBands x nonLfeCount x timeSlots */

    /* Input accumulation buffer */
    float accumL[SAF_MAX_FRAME_SIZE];
    float accumR[SAF_MAX_FRAME_SIZE];
    int accumFill;

    /* Per-band smoothed covariance stats for DirAC coherence/DOA */
    float* smPL;
    float* smPR;
    float* smCr;
    float* smCi;

    /* 95 Hz 4th-order Linkwitz-Riley LFE biquads + exact afSTFT latency alignment */
    BiquadLp lfe1;
    BiquadLp lfe2;
    DelayLine lfeAlignDelay;

    /* Main-driver microsecond Haas delay lines for left-side channels */
    DelayLine drvDelay[SAF_MAX_CH];
    int lfeWasActive;
    int driverAlignWasActive;

    /* Smoothed parameters (45 ms time constant) */
    float smoothAlphaBlock;
    float curVocal;
    float curSurround;
    float curSky;
    float curLfeLin;
    float curCinemaW;
    float curDriverW;
    float lastTargetLfeDb;
    float cachedTgtLfeLin;
    float curOutGainLin;
    float lastTargetOutGainDb;
    float cachedTgtOutGainLin;
    int outGainInitialized;

    char infoStr[192];
};

/* ---- Helpers -------------------------------------------------------------- */

static void biquad_init_lp(BiquadLp* f, int sampleRate, double cutoffHz, double q) {
    double sr = sampleRate < 8000 ? 8000.0 : (double)sampleRate;
    double w0 = 2.0 * M_PI * cutoffHz / sr;
    double cosW0 = cos(w0);
    double alpha = sin(w0) / (2.0 * q);
    double a0 = 1.0 + alpha;
    f->b0 = (float)(((1.0 - cosW0) * 0.5) / a0);
    f->b1 = (float)((1.0 - cosW0) / a0);
    f->b2 = (float)(((1.0 - cosW0) * 0.5) / a0);
    f->a1 = (float)((-2.0 * cosW0) / a0);
    f->a2 = (float)((1.0 - alpha) / a0);
    f->z1 = 0.0f;
    f->z2 = 0.0f;
}

static inline float biquad_process(BiquadLp* f, float x) {
    float y = f->b0 * x + f->z1;
    f->z1 = f->b1 * x - f->a1 * y + f->z2;
    f->z2 = f->b2 * x - f->a2 * y;
    return y;
}

static void delay_init(DelayLine* d, int samples) {
    int sz = samples < 1 ? 1 : samples;
    d->buf = (float*)calloc((size_t)sz, sizeof(float));
    d->size = sz;
    d->idx = 0;
}

static void delay_reset(DelayLine* d) {
    if (d->buf && d->size > 0) {
        memset(d->buf, 0, (size_t)d->size * sizeof(float));
    }
    d->idx = 0;
}

static void delay_destroy(DelayLine* d) {
    free(d->buf);
    d->buf = NULL;
    d->size = 0;
    d->idx = 0;
}

static inline float delay_process(DelayLine* d, float x) {
    if (!d->buf || d->size <= 1) return x;
    float out = d->buf[d->idx];
    d->buf[d->idx] = x;
    d->idx++;
    if (d->idx >= d->size) d->idx = 0;
    return out;
}

static inline int ms_to_samples(int sr, float ms) {
    int s = (int)(ms * (float)sr / 1000.0f + 0.5f);
    return s < 1 ? 1 : s;
}

/*
 * C1-continuous fast rational soft knee limiter (zero libm tanhf call):
 *   - Strictly linear (0% distortion) below |x| <= 0.88 (-1.1 dBFS)
 *   - Smooth Padé-[3/2] tanh approximation (error < 0.0005, value & 1st derivative continuous at 0.88)
 *   - Asymptotically bounded below 0.995 so PCM16 never hard-clips
 */
/* Fast positive-input x^p via exp2f(p * log2f(x)) — fallback when outside LUT domain */
static inline float fast_powf_pos(float x, float p) {
    if (x <= 1e-12f) return 0.0f;
    return exp2f(p * log2f(x));
}

static inline float lut_eval_linear(const float* tbl, float x, float invStep, float maxX, float fallbackExp, int isRecip) {
    if (x <= 1e-12f) return isRecip ? 1.0f : 0.0f;
    if (x >= maxX) {
        float v = fast_powf_pos(x, fallbackExp);
        return isRecip ? ((v > 1e-12f) ? (1.0f / v) : 1.0f) : v;
    }
    float pos = x * invStep;
    int idx = (int)pos;
    float frac = pos - (float)idx;
    float v0 = tbl[idx];
    return v0 + (tbl[idx + 1] - v0) * frac;
}

static inline float soft_limit(float x) {
    const float thresh = 0.88f;
    const float headroom = 0.115f;
    const float invHeadroom = 1.0f / 0.115f;
    float ax = fabsf(x);
    if (ax <= thresh) return x;
    float u = (ax - thresh) * invHeadroom;
    float th;
    if (u >= 3.0f) {
        th = 1.0f;
    } else {
        float u2 = u * u;
        th = u * (27.0f + u2) / (27.0f + 9.0f * u2);
    }
    float y = thresh + headroom * th;
    return (x >= 0.0f) ? y : -y;
}

/*
 * Build speaker layout geometry in SAF spherical convention:
 *   azimuth: +left, -right, 0=front center
 *   elevation: +up
 * Returns non-LFE speaker coordinates (FLAT: nonLfeCount x 2).
 */
static void setup_cabin_layout(QqCarSafEngine* e, float* lsDirsDeg, float* drvDelayMs) {
    memset(e->isSurroundRole, 0, sizeof(e->isSurroundRole));
    memset(e->isLeftSpeaker, 0, sizeof(e->isLeftSpeaker));
    memset(e->isRightSpeaker, 0, sizeof(e->isRightSpeaker));
    for (int i = 0; i < SAF_MAX_CH; i++) drvDelayMs[i] = 0.0f;

    typedef struct {
        int androidCh;
        float az;
        float el;
        int role;   /* 0=front, 1=surround, 2=height */
        int side;   /* -1=left, 0=center, +1=right */
        float dMs;
    } SpkSpec;

    SpkSpec specs[SAF_MAX_CH];
    int n = 0;

    if (e->targetChannels <= 2) {
        e->hasLfe = 0;
        e->hasHeight = 0;
        specs[n++] = (SpkSpec){0,  30.0f, 0.0f, 0, -1, 1.85f};
        specs[n++] = (SpkSpec){1, -30.0f, 0.0f, 0,  1, 0.0f};
    } else {
        e->hasLfe = 1;
        e->hasHeight = (e->targetChannels >= 10 || e->layoutCode == 512) ? 1 : 0;
        specs[n++] = (SpkSpec){0,   30.0f, 0.0f, 0, -1, 1.92f}; /* FL */
        specs[n++] = (SpkSpec){1,  -30.0f, 0.0f, 0,  1, 0.0f};  /* FR */
        specs[n++] = (SpkSpec){2,    0.0f, 0.0f, 0,  0, 0.0f};  /* FC */
        specs[n++] = (SpkSpec){4,  135.0f, 0.0f, 1, -1, 1.40f}; /* BL */
        specs[n++] = (SpkSpec){5, -135.0f, 0.0f, 1,  1, 0.0f};  /* BR */

        if ((e->targetChannels == 8 && e->layoutCode != 512) || e->layoutCode == 712 || e->targetChannels >= 12) {
            specs[n++] = (SpkSpec){6,  90.0f, 0.0f, 1, -1, 1.55f}; /* SL */
            specs[n++] = (SpkSpec){7, -90.0f, 0.0f, 1,  1, 0.0f};  /* SR */
        }
        if (e->targetChannels == 8 && e->layoutCode == 512) {
            /* Android 5.1.2 (0x3000FC): TOP_SIDE_LEFT / TOP_SIDE_RIGHT */
            specs[n++] = (SpkSpec){6,   75.0f, 45.0f, 2, -1, 1.60f}; /* TSL */
            specs[n++] = (SpkSpec){7,  -75.0f, 45.0f, 2,  1, 0.0f};  /* TSR */
        } else if (e->targetChannels == 10 && e->layoutCode == 712) {
            /* Android 7.1.2 (0x3018FC): TOP_SIDE_LEFT / TOP_SIDE_RIGHT */
            specs[n++] = (SpkSpec){8,   75.0f, 45.0f, 2, -1, 1.60f}; /* TSL */
            specs[n++] = (SpkSpec){9,  -75.0f, 45.0f, 2,  1, 0.0f};  /* TSR */
        } else if (e->targetChannels == 10) {
            specs[n++] = (SpkSpec){6,   45.0f, 45.0f, 2, -1, 1.70f}; /* TFL */
            specs[n++] = (SpkSpec){7,  -45.0f, 45.0f, 2,  1, 0.0f};  /* TFR */
            specs[n++] = (SpkSpec){8,  135.0f, 45.0f, 2, -1, 1.45f}; /* TBL */
            specs[n++] = (SpkSpec){9, -135.0f, 45.0f, 2,  1, 0.0f};  /* TBR */
        } else if (e->targetChannels >= 12) {
            specs[n++] = (SpkSpec){8,   45.0f, 45.0f, 2, -1, 1.70f}; /* TFL */
            specs[n++] = (SpkSpec){9,  -45.0f, 45.0f, 2,  1, 0.0f};  /* TFR */
            specs[n++] = (SpkSpec){10, 135.0f, 45.0f, 2, -1, 1.45f}; /* TBL */
            specs[n++] = (SpkSpec){11,-135.0f, 45.0f, 2,  1, 0.0f};  /* TBR */
        }
    }

    e->nonLfeCount = n;
    for (int i = 0; i < n; i++) {
        e->outMap[i] = specs[i].androidCh;
        e->isSurroundRole[i] = specs[i].role;
        e->isLeftSpeaker[i] = (specs[i].side < 0) ? 1 : 0;
        e->isRightSpeaker[i] = (specs[i].side > 0) ? 1 : 0;
        lsDirsDeg[i * 2 + 0] = specs[i].az;
        lsDirsDeg[i * 2 + 1] = specs[i].el;
        drvDelayMs[specs[i].androidCh] = specs[i].dMs;
    }
}

/* Precompute official SAF VBAP/MDAP panning table across pan [-1..+1] and 2 elevation planes */
static void build_saf_vbap_table(QqCarSafEngine* e, float* lsDirsDeg) {
    const int nSrc = SAF_PAN_STEPS * SAF_EL_LEVELS;
    const int L = e->nonLfeCount;
    e->vbapDirect = (float*)calloc((size_t)nSrc * (size_t)L, sizeof(float));
    e->vbapNumTriangles = 0;

    if (L <= 2) {
        for (int el = 0; el < SAF_EL_LEVELS; el++) {
            for (int p = 0; p < SAF_PAN_STEPS; p++) {
                float u = (float)p / (float)(SAF_PAN_STEPS - 1);
                float angle = u * (float)(M_PI * 0.5);
                float* row = &e->vbapDirect[(el * SAF_PAN_STEPS + p) * L];
                row[0] = sinf(angle);
                row[1] = cosf(angle);
            }
        }
        return;
    }

    float srcDirs[SAF_PAN_STEPS * SAF_EL_LEVELS * 2];
    float srcAzOnly[SAF_PAN_STEPS * SAF_EL_LEVELS];
    const float maxPanDeg = 68.0f;
    for (int el = 0; el < SAF_EL_LEVELS; el++) {
        float elDeg = (el == 1 && e->hasHeight) ? 28.0f : 0.0f;
        for (int p = 0; p < SAF_PAN_STEPS; p++) {
            float norm = ((float)p / (float)(SAF_PAN_STEPS - 1)) * 2.0f - 1.0f;
            float azDeg = norm * maxPanDeg;
            int idx = el * SAF_PAN_STEPS + p;
            srcDirs[idx * 2 + 0] = azDeg;
            srcDirs[idx * 2 + 1] = elDeg;
            srcAzOnly[idx] = azDeg;
        }
    }

    float* gtable = NULL;
    int nTable = 0;
    int nTri = 0;

    if (e->hasHeight) {
        generateVBAPgainTable3D_srcs(
            srcDirs, nSrc,
            lsDirsDeg, L,
            0,      /* omitLargeTriangles = 0 */
            1,      /* enableDummies = 1 for zenith/nadir closure */
            18.0f,  /* MDAP spread = 18 deg for smooth cabin imaging */
            &gtable, &nTable, &nTri
        );
    } else {
        /* Upstream SAF vbap2D indexes src_dirs[ns] as 1-D azimuths, while ls_dirs_deg is L x 2 */
        generateVBAPgainTable2D_srcs(
            srcAzOnly, nSrc,
            lsDirsDeg, L,
            &gtable, &nTable, &nTri
        );
    }

    if (gtable && nTable == nSrc) {
        memcpy(e->vbapDirect, gtable, (size_t)nSrc * (size_t)L * sizeof(float));
        e->vbapNumTriangles = nTri;
        free(gtable);
    } else {
        free(gtable);
        for (int el = 0; el < SAF_EL_LEVELS; el++) {
            for (int p = 0; p < SAF_PAN_STEPS; p++) {
                float u = (float)p / (float)(SAF_PAN_STEPS - 1);
                float* row = &e->vbapDirect[(el * SAF_PAN_STEPS + p) * L];
                row[0] = sinf(u * (float)(M_PI * 0.5));
                row[1] = cosf(u * (float)(M_PI * 0.5));
                if (L > 2) row[2] = 0.5f * sinf(u * (float)M_PI);
            }
        }
    }
}

/* ---- Lifecycle ------------------------------------------------------------ */

QqCarSafEngine* qqcar_saf_create(int sampleRate, int targetChannels, int layoutCode) {
    QqCarSafEngine* e = (QqCarSafEngine*)calloc(1, sizeof(QqCarSafEngine));
    if (!e) return NULL;

    e->sampleRate = sampleRate < 8000 ? 48000 : sampleRate;
    if (targetChannels <= 2) e->targetChannels = 2;
    else if (targetChannels <= 6) e->targetChannels = 6;
    else if (targetChannels <= 8) e->targetChannels = 8;
    else if (targetChannels <= 10) e->targetChannels = 10;
    else e->targetChannels = 12;
    e->layoutCode = layoutCode;

    /*
     * Sample-rate-adaptive afSTFT geometry:
     *   44.1 / 48 kHz   -> hop=128, hybrid=1 (133 bands), 4 slots (512 samples)
     *   88.2 / 96 kHz   -> hop=256, hybrid=1 (261 bands), 2 slots (512 samples)
     *   176.4 / 192 kHz -> hop=512, hybrid=0 (513 bands), 2 slots (1024 samples)
     * Keeps hop duration (~2.67 ms) and frequency resolution (~187.5 Hz) uniform across all rates!
     */
    if (e->sampleRate >= 150000) {
        e->hopSize = 512;
        e->hybridMode = 0;
        e->timeSlots = 2;
    } else if (e->sampleRate >= 75000) {
        e->hopSize = 256;
        e->hybridMode = 1;
        e->timeSlots = 2;
    } else {
        e->hopSize = 128;
        e->hybridMode = 1;
        e->timeSlots = 4;
    }
    e->frameSize = e->hopSize * e->timeSlots;

    float lsDirsDeg[SAF_MAX_CH * 2];
    float drvDelayMs[SAF_MAX_CH];
    setup_cabin_layout(e, lsDirsDeg, drvDelayMs);

    /* 1. Official SAF afSTFT alias-free filterbank */
    afSTFT_create(
        &e->hSTFT,
        2,                      /* stereo input */
        e->nonLfeCount,         /* non-LFE output channels */
        e->hopSize,
        0,                      /* lowDelayMode = 0 (maximum alias suppression) */
        e->hybridMode,
        AFSTFT_BANDS_CH_TIME
    );
    e->nBands = afSTFT_getNBands(e->hSTFT);
    e->stftProcDelay = afSTFT_getProcDelay(e->hSTFT);
    e->freqVector = (float*)calloc((size_t)e->nBands, sizeof(float));
    e->pValues = (float*)calloc((size_t)e->nBands, sizeof(float));
    afSTFT_getCentreFreqs(e->hSTFT, (float)e->sampleRate, e->nBands, e->freqVector);

    /* Official SAF room-compensated VBAP p-values (car cabin DTT=0.45) */
    getPvalues(0.45f, e->freqVector, e->nBands, e->pValues);

    /* Precompute per-band frequency/mask lookup tables once at engine creation (memory-for-CPU) */
    e->lutBassTight = (float*)calloc((size_t)e->nBands, sizeof(float));
    e->lutSkyBand = (float*)calloc((size_t)e->nBands, sizeof(float));
    e->lutAudioFade = (float*)calloc((size_t)e->nBands, sizeof(float));
    e->lutMainBassTrim = (float*)calloc((size_t)e->nBands, sizeof(float));
    e->lutInvPVal = (float*)calloc((size_t)e->nBands, sizeof(float));
    e->lutVocal2ch = (uint8_t*)calloc((size_t)e->nBands, sizeof(uint8_t));
    e->lutVocalMch = (uint8_t*)calloc((size_t)e->nBands, sizeof(uint8_t));
    e->lutHeightEligible = (uint8_t*)calloc((size_t)e->nBands, sizeof(uint8_t));
    e->lutAmbFloorEligible = (uint8_t*)calloc((size_t)e->nBands, sizeof(uint8_t));
    e->lutPValBranch = (uint8_t*)calloc((size_t)e->nBands, sizeof(uint8_t));
    e->lutPowBandSlot = (int*)malloc((size_t)e->nBands * sizeof(int));
    int generalBandCount = 0;
    int active2chBands = 0;
    for (int b = 0; b < e->nBands; b++) {
        float freq = e->freqVector[b];
        float pVal = e->pValues[b];
        e->lutBassTight[b] = (freq < 140.0f) ? (freq / 140.0f) : 1.0f;
        e->lutSkyBand[b] = (freq > 320.0f) ? fminf(1.0f, (freq - 320.0f) / 1400.0f) : 0.0f;
        e->lutAudioFade[b] = (freq <= 16000.0f) ? 1.0f
            : fmaxf(0.0f, 1.0f - (freq - 16000.0f) / 6000.0f);
        e->lutMainBassTrim[b] = (freq < 85.0f) ? (0.72f + 0.28f * (freq / 85.0f)) : 1.0f;
        e->lutInvPVal[b] = 1.0f / (pVal + 1e-12f);
        e->lutVocal2ch[b] = (freq >= 220.0f && freq <= 4200.0f) ? 1U : 0U;
        e->lutVocalMch[b] = (freq >= 200.0f && freq <= 4500.0f) ? 1U : 0U;
        if (e->lutAudioFade[b] > 0.0f || e->lutVocal2ch[b] != 0U) {
            active2chBands = b + 1;
        }
        e->lutHeightEligible[b] = (e->hasHeight && freq > 900.0f) ? 1U : 0U;
        e->lutAmbFloorEligible[b] = (freq > 180.0f) ? 1U : 0U;
        uint8_t br = (pVal >= 1.98f) ? 1U : ((pVal <= 1.02f) ? 0U : 2U);
        e->lutPValBranch[b] = br;
        if (br == 2U && e->targetChannels > 2) {
            e->lutPowBandSlot[b] = generalBandCount++;
        } else {
            e->lutPowBandSlot[b] = -1;
        }
    }
    if (active2chBands <= 0 || active2chBands > e->nBands) {
        active2chBands = e->nBands;
    }
    e->nProcBands = (e->targetChannels <= 2) ? active2chBands : e->nBands;
    if (generalBandCount > 0) {
        size_t totalElems = (size_t)generalBandCount * SAF_POW_LUT_STRIDE;
        e->lutPowFwd = (float*)malloc(totalElems * sizeof(float));
        e->lutPowInv = (float*)malloc(totalElems * sizeof(float));
        if (e->lutPowFwd && e->lutPowInv) {
            const float fwdStep = SAF_POW_FWD_MAX / (float)SAF_POW_LUT_STEPS;
            const float invStep = SAF_POW_INV_MAX / (float)SAF_POW_LUT_STEPS;
            for (int b = 0; b < e->nBands; b++) {
                int slot = e->lutPowBandSlot[b];
                if (slot < 0) continue;
                float pVal = e->pValues[b];
                float invP = e->lutInvPVal[b];
                float* fwdRow = &e->lutPowFwd[(size_t)slot * SAF_POW_LUT_STRIDE];
                float* invRow = &e->lutPowInv[(size_t)slot * SAF_POW_LUT_STRIDE];
                fwdRow[0] = 0.0f;
                invRow[0] = 1.0f;
                for (int i = 1; i <= SAF_POW_LUT_STEPS; i++) {
                    float xf = (float)i * fwdStep;
                    fwdRow[i] = powf(xf, pVal);
                    float xi = (float)i * invStep;
                    invRow[i] = 1.0f / powf(xi, invP);
                }
            }
        } else {
            free(e->lutPowFwd);
            free(e->lutPowInv);
            e->lutPowFwd = NULL;
            e->lutPowInv = NULL;
        }
    }

    /* Sample-rate-normalized time constants (anchored to 2.67 ms hop at 48 kHz) */
    float hopSec = (float)e->hopSize / (float)e->sampleRate;
    e->covAlpha   = 1.0f - expf(-hopSec / 0.035f); /* 35 ms smooth covariance window */
    e->transAlpha = expf(-hopSec / 0.052f);        /* ~0.950 at 48k/128 */
    e->transBeta  = expf(-hopSec / 0.530f);        /* ~0.995 at 48k/128 */

    /* 2. Official SAF 3D/2D VBAP + convhull_3d loudspeaker triangulation */
    build_saf_vbap_table(e, lsDirsDeg);

    /* 3. Official SAF Transient Ducker (protects kick/snare/vocal transients; 2.0 mode skips >22kHz zero-weight ultrasonic bands) */
    transientDucker_create(&e->hTransient, 2, e->nProcBands);

    /*
     * 4. Official SAF Lattice All-Pass Decorrelator (musical low-ringing tuning):
     *   - In 2.0 stereo output: ultra-clean short orders {4, 3, 2, 2} with tiny static delay,
     *     blended gently as pure spatial air halo so dry stereo instruments NEVER comb-filter!
     *   - In 5.1~7.1.4 multichannel: balanced orders {8, 6, 4, 2} with guaranteed >=24 ms maxDelay
     *     (so SAF getDecorrelationDelays never hits inverted delayRangeMax < delayRangeMin).
     */
    int decorOrders2ch[4] = { 4, 3, 2, 2 };
    int decorOrdersMch[4] = { 8, 6, 4, 2 };
    float decorCutoffs[4] = { 600.0f, 1800.0f, 4500.0f, 10000.0f };
    int maxTfDelay;
    if (e->targetChannels <= 2) {
        /* Keep maxMilliseconds small (~6 ms) for transparent 2.0 air halo without echo/comb artifacts */
        maxTfDelay = (int)(0.006f / hopSec + 1.5f);
        if (maxTfDelay < 2) maxTfDelay = 2;
        if (maxTfDelay > 4) maxTfDelay = 4;
    } else {
        /* Ensure (maxTfDelay - 1) * hopMs >= 24 ms (> 20 ms delayRangeMin in SAF) */
        maxTfDelay = (int)(0.025f / hopSec + 1.5f);
        if (maxTfDelay < 10) maxTfDelay = 10;
        if (maxTfDelay > 24) maxTfDelay = 24;
    }

    latticeDecorrelator_create(
        &e->hDecor,
        (float)e->sampleRate,
        e->hopSize,
        e->freqVector,
        e->nProcBands,
        e->nonLfeCount,
        (e->targetChannels <= 2) ? decorOrders2ch : decorOrdersMch,
        decorCutoffs,
        4,
        maxTfDelay,
        0,
        0.72f
    );

    /* 5. Allocate working buffers once */
    e->inTD = (float**)calloc2d(2, e->frameSize, sizeof(float));
    e->outTD = (float**)calloc2d(e->nonLfeCount, e->frameSize, sizeof(float));
    e->inFD = (float_complex***)calloc3d(e->nBands, 2, e->timeSlots, sizeof(float_complex));
    e->transFD = (float_complex***)calloc3d(e->nBands, 2, e->timeSlots, sizeof(float_complex));
    e->residFD = (float_complex***)calloc3d(e->nBands, 2, e->timeSlots, sizeof(float_complex));
    e->ambInFD = (float_complex***)calloc3d(e->nBands, e->nonLfeCount, e->timeSlots, sizeof(float_complex));
    e->ambDecorFD = (float_complex***)calloc3d(e->nBands, e->nonLfeCount, e->timeSlots, sizeof(float_complex));
    e->outFD = (float_complex***)calloc3d(e->nBands, e->nonLfeCount, e->timeSlots, sizeof(float_complex));

    e->smPL = (float*)calloc((size_t)e->nBands, sizeof(float));
    e->smPR = (float*)calloc((size_t)e->nBands, sizeof(float));
    e->smCr = (float*)calloc((size_t)e->nBands, sizeof(float));
    e->smCi = (float*)calloc((size_t)e->nBands, sizeof(float));

    /* 6. Dedicated 95 Hz 4th-order Linkwitz-Riley LFE filter + exact afSTFT latency alignment */
    biquad_init_lp(&e->lfe1, e->sampleRate, 95.0, 0.70710678);
    biquad_init_lp(&e->lfe2, e->sampleRate, 95.0, 0.70710678);
    delay_init(&e->lfeAlignDelay, e->stftProcDelay > 1 ? e->stftProcDelay : 1);

    /* 7. Main-driver microsecond delay lines */
    for (int ch = 0; ch < SAF_MAX_CH; ch++) {
        if (drvDelayMs[ch] > 0.0f) {
            delay_init(&e->drvDelay[ch], ms_to_samples(e->sampleRate, drvDelayMs[ch]));
        } else {
            delay_init(&e->drvDelay[ch], 1);
        }
    }

    e->smoothAlphaBlock = 1.0f - expf(-(float)e->frameSize / (0.045f * (float)e->sampleRate));
    if (e->smoothAlphaBlock > 1.0f) e->smoothAlphaBlock = 1.0f;
    e->curVocal = 1.00f;
    e->curSurround = 1.00f;
    e->curSky = 1.00f;
    e->curLfeLin = 1.00f;
    e->curCinemaW = 0.35f;
    e->curDriverW = 0.0f;
    e->lastTargetLfeDb = 0.0f;
    e->cachedTgtLfeLin = 1.0f;
    e->curOutGainLin = 1.0f;
    e->lastTargetOutGainDb = 0.0f;
    e->cachedTgtOutGainLin = 1.0f;
    e->outGainInitialized = 0;
    e->lfeWasActive = 0;
    e->driverAlignWasActive = 0;

    int srKhzInt = (e->sampleRate + 500) / 1000;
    if (e->targetChannels <= 2) {
        snprintf(
            e->infoStr, sizeof(e->infoStr),
            "SAF afSTFT(%d bands@%dkHz) + TransientDucker + HiFi Stereo-Air",
            e->nBands, srKhzInt
        );
    } else {
        snprintf(
            e->infoStr, sizeof(e->infoStr),
            "SAF afSTFT(%d bands@%dkHz) + TransientDucker + LatticeDecor + %s(%d %s)",
            e->nBands, srKhzInt,
            e->hasHeight ? "3D-VBAP/MDAP" : "2D-VBAP",
            e->vbapNumTriangles,
            e->hasHeight ? "tris" : "pairs"
        );
    }

    return e;
}

void qqcar_saf_reset(QqCarSafEngine* e) {
    if (!e) return;
    afSTFT_clearBuffers(e->hSTFT);
    if (e->hTransient) {
        transientDucker_destroy(&e->hTransient);
        transientDucker_create(&e->hTransient, 2, e->nProcBands);
    }
    latticeDecorrelator_reset(e->hDecor);
    e->accumFill = 0;
    memset(e->accumL, 0, sizeof(e->accumL));
    memset(e->accumR, 0, sizeof(e->accumR));
    memset(e->smPL, 0, (size_t)e->nBands * sizeof(float));
    memset(e->smPR, 0, (size_t)e->nBands * sizeof(float));
    memset(e->smCr, 0, (size_t)e->nBands * sizeof(float));
    memset(e->smCi, 0, (size_t)e->nBands * sizeof(float));
    e->lfe1.z1 = e->lfe1.z2 = 0.0f;
    e->lfe2.z1 = e->lfe2.z2 = 0.0f;
    delay_reset(&e->lfeAlignDelay);
    for (int ch = 0; ch < SAF_MAX_CH; ch++) {
        delay_reset(&e->drvDelay[ch]);
    }
    e->outGainInitialized = 0;
    e->lfeWasActive = 0;
    e->driverAlignWasActive = 0;
}

void qqcar_saf_destroy(QqCarSafEngine* e) {
    if (!e) return;
    if (e->hSTFT) afSTFT_destroy(&e->hSTFT);
    if (e->hTransient) transientDucker_destroy(&e->hTransient);
    if (e->hDecor) latticeDecorrelator_destroy(&e->hDecor);
    free(e->freqVector);
    free(e->pValues);
    free(e->lutBassTight);
    free(e->lutSkyBand);
    free(e->lutAudioFade);
    free(e->lutMainBassTrim);
    free(e->lutInvPVal);
    free(e->lutVocal2ch);
    free(e->lutVocalMch);
    free(e->lutHeightEligible);
    free(e->lutAmbFloorEligible);
    free(e->lutPValBranch);
    free(e->lutPowBandSlot);
    free(e->lutPowFwd);
    free(e->lutPowInv);
    free(e->vbapDirect);
    free(e->inTD);
    free(e->outTD);
    free(e->inFD);
    free(e->transFD);
    free(e->residFD);
    free(e->ambInFD);
    free(e->ambDecorFD);
    free(e->outFD);
    free(e->smPL);
    free(e->smPR);
    free(e->smCr);
    free(e->smCi);
    delay_destroy(&e->lfeAlignDelay);
    for (int ch = 0; ch < SAF_MAX_CH; ch++) {
        delay_destroy(&e->drvDelay[ch]);
    }
    free(e);
}

const char* qqcar_saf_engine_info(QqCarSafEngine* e) {
    if (!e) return "SAF (uninitialized)";
    return e->infoStr;
}

int qqcar_saf_get_target_channels(const QqCarSafEngine* e) {
    return e ? e->targetChannels : 0;
}

/* ---- Core SAF block processor --------------------------------------------- */

static void process_saf_block(
    QqCarSafEngine* e,
    int profile,
    float targetVocal,
    float targetSurround,
    float targetSky,
    float targetLfeDb,
    float targetOutGainDb,
    int16_t* outInterleaved
) {
    const int L = e->nonLfeCount;
    const int nBands = e->nBands;
    const int nSlots = e->timeSlots;
    const int frameSz = e->frameSize;

    /* Smooth user parameters (cache dB->linear gains to skip powf per block) */
    float tgtCinema = (profile == QQCAR_PROFILE_CINEMA) ? 1.0f : (profile == QQCAR_PROFILE_DRIVER ? 0.65f : 0.35f);
    float tgtDriver = (profile == QQCAR_PROFILE_DRIVER) ? 1.0f : 0.0f;
    if (fabsf(targetLfeDb - e->lastTargetLfeDb) > 1e-4f) {
        e->lastTargetLfeDb = targetLfeDb;
        e->cachedTgtLfeLin = powf(10.0f, targetLfeDb / 20.0f);
    }
    float clampedOutDb = targetOutGainDb;
    if (clampedOutDb < -18.0f) clampedOutDb = -18.0f;
    if (clampedOutDb > 6.0f) clampedOutDb = 6.0f;
    if (!e->outGainInitialized || fabsf(clampedOutDb - e->lastTargetOutGainDb) > 1e-4f) {
        e->lastTargetOutGainDb = clampedOutDb;
        e->cachedTgtOutGainLin = powf(10.0f, clampedOutDb / 20.0f);
    }
    float tgtLfeLin = e->cachedTgtLfeLin;
    float tgtOutLin = e->cachedTgtOutGainLin;
    float a = e->smoothAlphaBlock;
    e->curVocal    += (targetVocal    - e->curVocal)    * a;
    e->curSurround += (targetSurround - e->curSurround) * a;
    e->curSky      += (targetSky      - e->curSky)      * a;
    e->curLfeLin   += (tgtLfeLin      - e->curLfeLin)   * a;
    e->curCinemaW  += (tgtCinema      - e->curCinemaW)  * a;
    e->curDriverW  += (tgtDriver      - e->curDriverW)  * a;

    float blockStartOutGain;
    float blockEndOutGain;
    if (!e->outGainInitialized) {
        e->curOutGainLin = tgtOutLin;
        e->outGainInitialized = 1;
        blockStartOutGain = tgtOutLin;
        blockEndOutGain = tgtOutLin;
    } else {
        blockStartOutGain = e->curOutGainLin;
        e->curOutGainLin += (tgtOutLin - e->curOutGainLin) * a;
        blockEndOutGain = e->curOutGainLin;
    }
    float outGainStep = (frameSz > 0) ? ((blockEndOutGain - blockStartOutGain) / (float)frameSz) : 0.0f;

    memcpy(e->inTD[0], e->accumL, (size_t)frameSz * sizeof(float));
    memcpy(e->inTD[1], e->accumR, (size_t)frameSz * sizeof(float));

    /* 1. Forward SAF Alias-Free STFT (sample-rate-adaptive bands x 2ch x nSlots) */
    afSTFT_forward_knownDimensions(e->hSTFT, e->inTD, frameSz, 2, nSlots, e->inFD);

    /* 2. Official SAF Transient Ducker (sample-rate-normalized alpha/beta) */
    transientDucker_apply(e->hTransient, e->inFD, nSlots, e->transAlpha, e->transBeta, e->residFD, e->transFD);

    /* 3. Per-band DirAC Coherence + Pan + Ambient feed construction (LUT-accelerated) */
    const float covAlpha = e->covAlpha;
    const float covKeep = 1.0f - covAlpha;
    const float eps = 1e-12f;
    const float vocal2chScale = 1.0f + 0.14f * (e->curVocal - 1.0f);
    const float vocalMchScale = 0.76f + 0.24f * e->curVocal;
    const float widthBase = (0.04f + 0.14f * e->curCinemaW) * fmaxf(0.0f, e->curSurround - 0.50f);
    const float airBase = 0.04f * fmaxf(0.0f, e->curSky - 0.90f);
    const float ambFloorVal = 0.10f + 0.12f * e->curCinemaW;
    const float elMixBase = 0.16f * e->curSky * e->curCinemaW;
    const float panScale = 0.5f * (float)(SAF_PAN_STEPS - 1);

    const int loopBands = e->nProcBands;
    for (int b = 0; b < loopBands; b++) {
        float pVal = e->pValues[b];

        /* Estimate smoothed 2x2 covariance over nSlots */
        float pL = e->smPL[b];
        float pR = e->smPR[b];
        float cr = e->smCr[b];
        float ci = e->smCi[b];
        const float_complex* inL = e->inFD[b][0];
        const float_complex* inR = e->inFD[b][1];
        for (int t = 0; t < nSlots; t++) {
            float lr = crealf(inL[t]);
            float li = cimagf(inL[t]);
            float rr = crealf(inR[t]);
            float ri = cimagf(inR[t]);
            pL = pL * covKeep + (lr * lr + li * li) * covAlpha;
            pR = pR * covKeep + (rr * rr + ri * ri) * covAlpha;
            cr = cr * covKeep + (lr * rr + li * ri) * covAlpha;
            ci = ci * covKeep + (li * rr - lr * ri) * covAlpha;
        }
        e->smPL[b] = pL;
        e->smPR[b] = pR;
        e->smCr[b] = cr;
        e->smCi[b] = ci;

        /* Inter-channel coherence (ICC) & stereo pan [-1..+1] */
        float invDenom = 1.0f / sqrtf(pL * pR + eps);
        float cMag = sqrtf(cr * cr + ci * ci);
        float icc = cMag * invDenom;
        if (icc > 1.0f) icc = 1.0f;
        float posCorr = (cr > 0.0f) ? (cr * invDenom) : 0.0f;
        if (posCorr > 1.0f) posCorr = 1.0f;

        float pan = (pL - pR) / (pL + pR + eps);
        if (pan < -1.0f) pan = -1.0f;
        if (pan >  1.0f) pan =  1.0f;

        /* Direct vs Diffuse energy-preserving split: icc^1.25 == icc * sqrt(sqrt(icc)) */
        float sqrtIcc = sqrtf(fmaxf(0.0f, icc));
        float directW = icc * sqrtf(sqrtIcc);
        float diffuseW = sqrtf(fmaxf(0.0f, 1.0f - directW * directW));

        /* O(1) lookup from precomputed per-band tables */
        float bassTight = e->lutBassTight[b];
        float skyBand = e->lutSkyBand[b];
        float audioBandFade = e->lutAudioFade[b];

        if (e->targetChannels <= 2) {
            float vocalGainBand = e->lutVocal2ch[b] ? vocal2chScale : 1.0f;
            float widthDelta = widthBase * bassTight * audioBandFade;
            float sideScale = 1.0f + widthDelta;
            float msComp = 1.0f / sqrtf(1.0f + 0.35f * widthDelta * widthDelta + 0.25f * widthDelta);
            float airShelf = 1.0f + airBase * skyBand * audioBandFade;
            float outScale = airShelf * msComp;
            float ambFeedScale = diffuseW * skyBand * audioBandFade * 0.42f;
            const float_complex* rsL = e->residFD[b][0];
            const float_complex* rsR = e->residFD[b][1];
            float_complex* oL = e->outFD[b][0];
            float_complex* oR = e->outFD[b][1];
            float_complex* aL = e->ambInFD[b][0];
            float_complex* aR = e->ambInFD[b][1];

            for (int t = 0; t < nSlots; t++) {
                float_complex xL = inL[t];
                float_complex xR = inR[t];

                float_complex dryMid  = crmulf(ccaddf(xL, xR), 0.5f * vocalGainBand);
                float_complex drySide = crmulf(ccsubf(xL, xR), 0.5f * sideScale);

                oL[t] = crmulf(ccaddf(dryMid, drySide), outScale);
                oR[t] = crmulf(ccsubf(dryMid, drySide), outScale);

                float_complex haloIn = crmulf(ccsubf(rsL[t], rsR[t]), 0.5f * ambFeedScale);
                aL[t] = haloIn;
                aR[t] = crmulf(haloIn, -1.0f);
            }
        } else {
            float ambFloor = e->lutAmbFloorEligible[b] ? ambFloorVal : 0.0f;
            float ambGain = fminf(1.0f, diffuseW + ambFloor * (1.0f - 0.60f * posCorr)) * audioBandFade;
            float mainBassTrim = e->lutMainBassTrim[b];

            float panF = (pan + 1.0f) * panScale;
            int pIdx = (int)(panF + 0.5f);
            if (pIdx < 0) pIdx = 0;
            if (pIdx >= SAF_PAN_STEPS) pIdx = SAF_PAN_STEPS - 1;

            const float* gEar = &e->vbapDirect[pIdx * L];
            const float* gTop = &e->vbapDirect[(SAF_PAN_STEPS + pIdx) * L];
            float elMix = e->lutHeightEligible[b]
                ? fminf(0.36f, elMixBase * skyBand * audioBandFade)
                : 0.0f;
            float oneMinusEl = 1.0f - elMix;
            uint8_t applyVocal = e->lutVocalMch[b];

            float gDir[SAF_MAX_CH];
            float normSum = 0.0f;
            uint8_t pBranch = e->lutPValBranch[b];
            if (pBranch == 1U) {
                for (int ch = 0; ch < L; ch++) {
                    float g = gEar[ch] * oneMinusEl + gTop[ch] * elMix;
                    if (ch == 2 && applyVocal) g *= vocalMchScale;
                    gDir[ch] = g;
                    if (g > 0.0f) normSum += g * g;
                }
                float scale = ((normSum > 1e-8f) ? (1.0f / sqrtf(normSum)) : 1.0f) * mainBassTrim;
                for (int ch = 0; ch < L; ch++) gDir[ch] *= scale;
            } else if (pBranch == 0U) {
                for (int ch = 0; ch < L; ch++) {
                    float g = gEar[ch] * oneMinusEl + gTop[ch] * elMix;
                    if (ch == 2 && applyVocal) g *= vocalMchScale;
                    gDir[ch] = g;
                    if (g > 0.0f) normSum += g;
                }
                float scale = ((normSum > 1e-8f) ? (1.0f / normSum) : 1.0f) * mainBassTrim;
                for (int ch = 0; ch < L; ch++) gDir[ch] *= scale;
            } else {
                int powSlot = (e->lutPowFwd && e->lutPowInv) ? e->lutPowBandSlot[b] : -1;
                if (powSlot >= 0) {
                    const float* fwdRow = &e->lutPowFwd[(size_t)powSlot * SAF_POW_LUT_STRIDE];
                    const float* invRow = &e->lutPowInv[(size_t)powSlot * SAF_POW_LUT_STRIDE];
                    const float fwdInvStep = (float)SAF_POW_LUT_STEPS / SAF_POW_FWD_MAX;
                    const float invInvStep = (float)SAF_POW_LUT_STEPS / SAF_POW_INV_MAX;
                    for (int ch = 0; ch < L; ch++) {
                        float g = gEar[ch] * oneMinusEl + gTop[ch] * elMix;
                        if (ch == 2 && applyVocal) g *= vocalMchScale;
                        gDir[ch] = g;
                        if (g > 0.0f) {
                            normSum += lut_eval_linear(fwdRow, g, fwdInvStep, SAF_POW_FWD_MAX, pVal, 0);
                        }
                    }
                    float scale = ((normSum > 1e-8f)
                        ? lut_eval_linear(invRow, normSum, invInvStep, SAF_POW_INV_MAX, e->lutInvPVal[b], 1)
                        : 1.0f) * mainBassTrim;
                    for (int ch = 0; ch < L; ch++) gDir[ch] *= scale;
                } else {
                    for (int ch = 0; ch < L; ch++) {
                        float g = gEar[ch] * oneMinusEl + gTop[ch] * elMix;
                        if (ch == 2 && applyVocal) g *= vocalMchScale;
                        gDir[ch] = g;
                        if (g > 0.0f) normSum += fast_powf_pos(g, pVal);
                    }
                    float scale = ((normSum > 1e-8f) ? (1.0f / fast_powf_pos(normSum, e->lutInvPVal[b])) : 1.0f) * mainBassTrim;
                    for (int ch = 0; ch < L; ch++) gDir[ch] *= scale;
                }
            }

            float frontBed = 0.52f * mainBassTrim;
            float frontBedSq = frontBed * frontBed;
            float gFL = fminf(1.0f, sqrtf(gDir[0] * gDir[0] + frontBedSq));
            float gFR = fminf(1.0f, sqrtf(gDir[1] * gDir[1] + frontBedSq));
            float gFC = (L > 2) ? (gDir[2] * 0.78f) : 0.0f;
            float dirLrWeight = 0.55f + 0.45f * directW;

            for (int t = 0; t < nSlots; t++) {
                float_complex trL = e->transFD[b][0][t];
                float_complex trR = e->transFD[b][1][t];
                float_complex rsL = e->residFD[b][0][t];
                float_complex rsR = e->residFD[b][1][t];

                float_complex trMono = crmulf(ccaddf(trL, trR), 0.56f);
                float_complex rsMono = crmulf(ccaddf(rsL, rsR), 0.56f);
                float_complex dirMono = ccaddf(trMono, crmulf(rsMono, directW));
                float_complex dirL = ccaddf(trL, crmulf(rsL, dirLrWeight));
                float_complex dirR = ccaddf(trR, crmulf(rsR, dirLrWeight));

                float_complex ambL = crmulf(rsL, ambGain);
                float_complex ambR = crmulf(rsR, ambGain);
                float_complex ambM = crmulf(ccaddf(ambL, ambR), 0.11f);

                e->outFD[b][0][t] = crmulf(dirL, gFL);
                e->outFD[b][1][t] = crmulf(dirR, gFR);
                e->ambInFD[b][0][t] = ambL;
                e->ambInFD[b][1][t] = ambR;
                if (L > 2) {
                    e->outFD[b][2][t] = crmulf(dirMono, gFC);
                    e->ambInFD[b][2][t] = ambM;
                }
                for (int ch = 3; ch < L; ch++) {
                    e->outFD[b][ch][t] = crmulf(dirMono, gDir[ch]);
                    if (e->isLeftSpeaker[ch]) {
                        e->ambInFD[b][ch][t] = ambL;
                    } else if (e->isRightSpeaker[ch]) {
                        e->ambInFD[b][ch][t] = ambR;
                    } else {
                        e->ambInFD[b][ch][t] = ambM;
                    }
                }
            }
        }
    }

    /* 2.0 Hi-Res ultrasonic bands (>=22kHz, audioFade==0 & vocal2ch==0): bit-exact dry passthrough without covariance/ICC/decor */
    if (e->targetChannels <= 2 && loopBands < nBands) {
        const size_t slotBytes = (size_t)nSlots * sizeof(float_complex);
        for (int b = loopBands; b < nBands; b++) {
            memcpy(e->outFD[b][0], e->inFD[b][0], slotBytes);
            memcpy(e->outFD[b][1], e->inFD[b][1], slotBytes);
        }
    }

    /* 4. Official SAF Multi-Channel Lattice All-Pass Decorrelator */
    latticeDecorrelator_apply(e->hDecor, e->ambInFD, nSlots, e->ambDecorFD);

    /* 5. Sum decorrelated ambient field into output bands with role gains (LUT-accelerated) */
    const float wet2chBase = (0.025f + 0.065f * e->curCinemaW) * e->curSurround;
    const float surrRoleBase = (0.42f + 0.24f * e->curCinemaW) * e->curSurround;
    const float skyRoleBase = (0.40f + 0.28f * e->curCinemaW) * e->curSky;

    for (int b = 0; b < loopBands; b++) {
        float bassTight = e->lutBassTight[b];
        float skyBand = e->lutSkyBand[b];
        float audioBandFade = e->lutAudioFade[b];

        if (e->targetChannels <= 2) {
            float wet = wet2chBase * skyBand * audioBandFade;
            if (wet <= 0.001f) continue;
            float_complex* oL = e->outFD[b][0];
            float_complex* oR = e->outFD[b][1];
            const float_complex* dL = e->ambDecorFD[b][0];
            const float_complex* dR = e->ambDecorFD[b][1];
            for (int t = 0; t < nSlots; t++) {
                oL[t] = ccaddf(oL[t], crmulf(dL[t], wet));
                oR[t] = ccaddf(oR[t], crmulf(dR[t], wet));
            }
        } else {
            for (int ch = 0; ch < L; ch++) {
                float roleGain = 0.0f;
                int role = e->isSurroundRole[ch];
                if (role == 0) {
                    roleGain = (ch == 2) ? (0.06f * bassTight) : (0.18f * bassTight);
                } else if (role == 1) {
                    roleGain = surrRoleBase * bassTight * audioBandFade;
                } else {
                    roleGain = skyRoleBase * skyBand * audioBandFade;
                }
                if (roleGain <= 0.001f) continue;
                float_complex* oCh = e->outFD[b][ch];
                const float_complex* dCh = e->ambDecorFD[b][ch];
                for (int t = 0; t < nSlots; t++) {
                    oCh[t] = ccaddf(oCh[t], crmulf(dCh[t], roleGain));
                }
            }
        }
    }

    /* 6. Inverse SAF Alias-Free STFT -> Time-Domain Multichannel PCM */
    afSTFT_backward_knownDimensions(e->hSTFT, e->outFD, frameSz, L, nSlots, e->outTD);

    /* 7. afSTFT-aligned 95 Hz LR4 LFE, Main-Driver Haas alignment, pre-limiter output gain, and fast soft limiter */
    const int outCh = e->targetChannels;
    float frameBuf[SAF_MAX_CH];
    float sampleOutGain = blockStartOutGain;
    const float lfe2chDelta = (!e->hasLfe && fabsf(e->curLfeLin - 1.0f) > 0.01f)
        ? (e->curLfeLin - 1.0f) * 0.30f
        : 0.0f;
    const float lfeOutGain = e->curLfeLin * 0.68f;
    const int needLfe = e->hasLfe || (lfe2chDelta != 0.0f);
    const int needDriverAlign = (e->curDriverW > 0.001f);
    if (needLfe && !e->lfeWasActive) {
        e->lfe1.z1 = e->lfe1.z2 = 0.0f;
        e->lfe2.z1 = e->lfe2.z2 = 0.0f;
        delay_reset(&e->lfeAlignDelay);
    }
    e->lfeWasActive = needLfe;
    if (needDriverAlign && !e->driverAlignWasActive) {
        for (int ch = 0; ch < SAF_MAX_CH; ch++) {
            delay_reset(&e->drvDelay[ch]);
        }
    }
    e->driverAlignWasActive = needDriverAlign;
    const float dw = e->curDriverW;
    const float oneMinusDw = 1.0f - dw;
    const float rightBoost = 1.0f + 0.14f * dw;

    for (int s = 0; s < frameSz; s++) {
        float lfeSig = 0.0f;
        if (needLfe) {
            float monoAligned = delay_process(&e->lfeAlignDelay, 0.5f * (e->accumL[s] + e->accumR[s]));
            lfeSig = biquad_process(&e->lfe2, biquad_process(&e->lfe1, monoAligned));
        }

        for (int i = 0; i < L; i++) {
            int androidCh = e->outMap[i];
            float v = e->outTD[i][s];
            if (lfe2chDelta != 0.0f) {
                v += lfeSig * lfe2chDelta;
            }
            frameBuf[androidCh] = v;
        }
        if (e->hasLfe) {
            frameBuf[3] = lfeSig * lfeOutGain;
        }

        if (needDriverAlign) {
            for (int i = 0; i < L; i++) {
                int ch = e->outMap[i];
                if (e->isLeftSpeaker[i]) {
                    float delayed = delay_process(&e->drvDelay[ch], frameBuf[ch]);
                    frameBuf[ch] = frameBuf[ch] * oneMinusDw + delayed * dw;
                } else if (e->isRightSpeaker[i]) {
                    frameBuf[ch] *= rightBoost;
                }
            }
        }

        sampleOutGain += outGainStep;
        int16_t* dst = &outInterleaved[s * outCh];
        for (int ch = 0; ch < outCh; ch++) {
            float v = soft_limit(frameBuf[ch] * sampleOutGain);
            int iv = (int)(v * 32767.0f);
            if (iv > 32767) iv = 32767;
            if (iv < -32768) iv = -32768;
            dst[ch] = (int16_t)iv;
        }
    }
}

/* ---- Block-deinterleaved PCM readers (hoist format switch outside loop for NEON vectorization) ---- */

static inline void deinterleave_chunk(
    const uint8_t* ptr,
    int frames,
    int inputChannels,
    int inputPcmFormat,
    float* dstL,
    float* dstR
) {
    if (inputPcmFormat == QQCAR_PCM_16 && inputChannels == 2) {
        const int16_t* s = (const int16_t*)ptr;
        const float inv16 = 1.0f / 32768.0f;
        for (int i = 0; i < frames; i++) {
            dstL[i] = (float)s[2 * i] * inv16;
            dstR[i] = (float)s[2 * i + 1] * inv16;
        }
        return;
    }
    if (inputPcmFormat == QQCAR_PCM_FLOAT && inputChannels == 2) {
        const float* f = (const float*)ptr;
        for (int i = 0; i < frames; i++) {
            float l = f[2 * i];
            float r = f[2 * i + 1];
            if (l > 1.0f) l = 1.0f; else if (l < -1.0f) l = -1.0f;
            if (r > 1.0f) r = 1.0f; else if (r < -1.0f) r = -1.0f;
            dstL[i] = l;
            dstR[i] = r;
        }
        return;
    }
    if (inputPcmFormat == QQCAR_PCM_24 && inputChannels == 2) {
        const float inv24 = 1.0f / 8388608.0f;
        const uint8_t* p = ptr;
        for (int i = 0; i < frames; i++, p += 6) {
            int32_t sl = ((int32_t)(int8_t)p[2] << 16) | ((int32_t)p[1] << 8) | (int32_t)p[0];
            int32_t sr = ((int32_t)(int8_t)p[5] << 16) | ((int32_t)p[4] << 8) | (int32_t)p[3];
            dstL[i] = (float)sl * inv24;
            dstR[i] = (float)sr * inv24;
        }
        return;
    }
    if (inputPcmFormat == QQCAR_PCM_32 && inputChannels == 2) {
        const int32_t* s = (const int32_t*)ptr;
        const float inv32 = 1.0f / 2147483648.0f;
        for (int i = 0; i < frames; i++) {
            dstL[i] = (float)s[2 * i] * inv32;
            dstR[i] = (float)s[2 * i + 1] * inv32;
        }
        return;
    }

    const int bps = (inputPcmFormat == QQCAR_PCM_16) ? 2 : (inputPcmFormat == QQCAR_PCM_24 ? 3 : 4);
    const int frameBytes = inputChannels * bps;
    const uint8_t* p = ptr;
    for (int i = 0; i < frames; i++, p += frameBytes) {
        float l = 0.0f;
        float r = 0.0f;
        if (inputPcmFormat == QQCAR_PCM_16) {
            int16_t sl = (int16_t)((uint16_t)p[0] | ((uint16_t)p[1] << 8));
            l = (float)sl * (1.0f / 32768.0f);
            if (inputChannels >= 2) {
                int16_t sr = (int16_t)((uint16_t)p[2] | ((uint16_t)p[3] << 8));
                r = (float)sr * (1.0f / 32768.0f);
            } else {
                r = l;
            }
        } else if (inputPcmFormat == QQCAR_PCM_24) {
            int32_t sl = ((int32_t)(int8_t)p[2] << 16) | ((int32_t)p[1] << 8) | (int32_t)p[0];
            l = (float)sl * (1.0f / 8388608.0f);
            if (inputChannels >= 2) {
                int32_t sr = ((int32_t)(int8_t)p[5] << 16) | ((int32_t)p[4] << 8) | (int32_t)p[3];
                r = (float)sr * (1.0f / 8388608.0f);
            } else {
                r = l;
            }
        } else if (inputPcmFormat == QQCAR_PCM_32) {
            int32_t sl;
            memcpy(&sl, p, 4);
            l = (float)sl * (1.0f / 2147483648.0f);
            if (inputChannels >= 2) {
                int32_t sr;
                memcpy(&sr, p + 4, 4);
                r = (float)sr * (1.0f / 2147483648.0f);
            } else {
                r = l;
            }
        } else if (inputPcmFormat == QQCAR_PCM_FLOAT) {
            memcpy(&l, p, 4);
            if (l > 1.0f) l = 1.0f; else if (l < -1.0f) l = -1.0f;
            if (inputChannels >= 2) {
                memcpy(&r, p + 4, 4);
                if (r > 1.0f) r = 1.0f; else if (r < -1.0f) r = -1.0f;
            } else {
                r = l;
            }
        }
        dstL[i] = l;
        dstR[i] = r;
    }
}

int qqcar_saf_process_pcm(
    QqCarSafEngine* e,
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
) {
    if (!e || !inputBytes || !outputPcm16 || inputChannels <= 0) return 0;
    const int bps = (inputPcmFormat == QQCAR_PCM_16) ? 2 : (inputPcmFormat == QQCAR_PCM_24 ? 3 : 4);
    const int frameBytes = inputChannels * bps;
    const int inFrames = inputByteLen / frameBytes;
    if (inFrames <= 0) return 0;

    const int frameSz = e->frameSize;
    int outFramesWritten = 0;
    int consumed = 0;

    while (consumed < inFrames) {
        int need = frameSz - e->accumFill;
        int avail = inFrames - consumed;
        int take = (avail < need) ? avail : need;
        deinterleave_chunk(
            inputBytes + (size_t)consumed * (size_t)frameBytes,
            take,
            inputChannels,
            inputPcmFormat,
            e->accumL + e->accumFill,
            e->accumR + e->accumFill
        );
        e->accumFill += take;
        consumed += take;

        if (e->accumFill == frameSz) {
            if (outFramesWritten + frameSz > maxOutputFrames) {
                break;
            }
            process_saf_block(
                e,
                profile,
                vocalGain,
                surroundGain,
                skyGain,
                lfeBoostDb,
                outputGainDb,
                &outputPcm16[outFramesWritten * e->targetChannels]
            );
            outFramesWritten += frameSz;
            e->accumFill = 0;
        }
    }

    return outFramesWritten;
}

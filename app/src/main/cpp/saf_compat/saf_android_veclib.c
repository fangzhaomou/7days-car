/*
 * Lightweight pure-C11 CBLAS + SAF veclib backend for Android arm64-v8a.
 * Implements the exact subset required by upstream SAF afSTFT, kissFFT,
 * saf_utility_decor, saf_utility_geometry, and saf_vbap without external
 * OpenBLAS/LAPACKE binaries.
 */

#include "cblas.h"
#include "lapacke.h"
#include "saf_utilities.h"

#include <math.h>
#include <stdlib.h>
#include <string.h>
#if defined(__ARM_NEON) || defined(__ARM_NEON__)
#include <arm_neon.h>
#define QQCAR_HAS_NEON 1
#else
#define QQCAR_HAS_NEON 0
#endif

/* ---- CBLAS Level 1 -------------------------------------------------------- */

void cblas_scopy(const int N, const float* X, const int incX, float* Y, const int incY) {
    if (N <= 0) return;
    if (incX == 1 && incY == 1) {
        memcpy(Y, X, (size_t)N * sizeof(float));
        return;
    }
    int ix = (incX < 0) ? (-N + 1) * incX : 0;
    int iy = (incY < 0) ? (-N + 1) * incY : 0;
    for (int i = 0; i < N; i++) {
        Y[iy] = X[ix];
        ix += incX;
        iy += incY;
    }
}

void cblas_dcopy(const int N, const double* X, const int incX, double* Y, const int incY) {
    if (N <= 0) return;
    if (incX == 1 && incY == 1) {
        memcpy(Y, X, (size_t)N * sizeof(double));
        return;
    }
    int ix = (incX < 0) ? (-N + 1) * incX : 0;
    int iy = (incY < 0) ? (-N + 1) * incY : 0;
    for (int i = 0; i < N; i++) {
        Y[iy] = X[ix];
        ix += incX;
        iy += incY;
    }
}

void cblas_ccopy(const int N, const void* X, const int incX, void* Y, const int incY) {
    if (N <= 0) return;
    const float* fx = (const float*)X;
    float* fy = (float*)Y;
    if (incX == 1 && incY == 1) {
        memcpy(fy, fx, (size_t)N * 2U * sizeof(float));
        return;
    }
    int ix = (incX < 0) ? (-N + 1) * incX : 0;
    int iy = (incY < 0) ? (-N + 1) * incY : 0;
    for (int i = 0; i < N; i++) {
        fy[2 * iy] = fx[2 * ix];
        fy[2 * iy + 1] = fx[2 * ix + 1];
        ix += incX;
        iy += incY;
    }
}

void cblas_zcopy(const int N, const void* X, const int incX, void* Y, const int incY) {
    if (N <= 0) return;
    const double* dx = (const double*)X;
    double* dy = (double*)Y;
    if (incX == 1 && incY == 1) {
        memcpy(dy, dx, (size_t)N * 2U * sizeof(double));
        return;
    }
    int ix = (incX < 0) ? (-N + 1) * incX : 0;
    int iy = (incY < 0) ? (-N + 1) * incY : 0;
    for (int i = 0; i < N; i++) {
        dy[2 * iy] = dx[2 * ix];
        dy[2 * iy + 1] = dx[2 * ix + 1];
        ix += incX;
        iy += incY;
    }
}

void cblas_saxpy(const int N, const float alpha, const float* X, const int incX, float* Y, const int incY) {
    if (N <= 0 || alpha == 0.0f) return;
    if (incX == 1 && incY == 1) {
        int i = 0;
#if QQCAR_HAS_NEON
        float32x4_t va = vdupq_n_f32(alpha);
        for (; i + 4 <= N; i += 4) {
            float32x4_t vx = vld1q_f32(X + i);
            float32x4_t vy = vld1q_f32(Y + i);
            vst1q_f32(Y + i, vmlaq_f32(vy, vx, va));
        }
#endif
        for (; i < N; i++) {
            Y[i] += alpha * X[i];
        }
        return;
    }
    int ix = (incX < 0) ? (-N + 1) * incX : 0;
    int iy = (incY < 0) ? (-N + 1) * incY : 0;
    for (int i = 0; i < N; i++) {
        Y[iy] += alpha * X[ix];
        ix += incX;
        iy += incY;
    }
}

void cblas_sscal(const int N, const float alpha, float* X, const int incX) {
    if (N <= 0 || incX <= 0) return;
    if (incX == 1) {
        int i = 0;
#if QQCAR_HAS_NEON
        float32x4_t va = vdupq_n_f32(alpha);
        for (; i + 4 <= N; i += 4) {
            vst1q_f32(X + i, vmulq_f32(vld1q_f32(X + i), va));
        }
#endif
        for (; i < N; i++) X[i] *= alpha;
        return;
    }
    for (int i = 0; i < N; i++) X[i * incX] *= alpha;
}

float cblas_sdot(const int N, const float* X, const int incX, const float* Y, const int incY) {
    if (N <= 0) return 0.0f;
    float sum = 0.0f;
    if (incX == 1 && incY == 1) {
        int i = 0;
#if QQCAR_HAS_NEON
        float32x4_t vacc = vdupq_n_f32(0.0f);
        for (; i + 4 <= N; i += 4) {
            vacc = vmlaq_f32(vacc, vld1q_f32(X + i), vld1q_f32(Y + i));
        }
        sum = vaddvq_f32(vacc);
#endif
        for (; i < N; i++) sum += X[i] * Y[i];
        return sum;
    }
    int ix = (incX < 0) ? (-N + 1) * incX : 0;
    int iy = (incY < 0) ? (-N + 1) * incY : 0;
    for (int i = 0; i < N; i++) {
        sum += X[ix] * Y[iy];
        ix += incX;
        iy += incY;
    }
    return sum;
}

size_t cblas_isamax(const int N, const float* X, const int incX) {
    if (N <= 0 || incX <= 0) return 0;
    size_t best = 0;
    float maxv = fabsf(X[0]);
    for (int i = 1; i < N; i++) {
        float v = fabsf(X[i * incX]);
        if (v > maxv) {
            maxv = v;
            best = (size_t)i;
        }
    }
    return best;
}

size_t cblas_idamax(const int N, const double* X, const int incX) {
    if (N <= 0 || incX <= 0) return 0;
    size_t best = 0;
    double maxv = fabs(X[0]);
    for (int i = 1; i < N; i++) {
        double v = fabs(X[i * incX]);
        if (v > maxv) {
            maxv = v;
            best = (size_t)i;
        }
    }
    return best;
}

/* ---- CBLAS Level 3 -------------------------------------------------------- */

void cblas_sgemm(const CBLAS_LAYOUT Layout, const CBLAS_TRANSPOSE TransA,
                 const CBLAS_TRANSPOSE TransB, const int M, const int N,
                 const int K, const float alpha, const float* A,
                 const int lda, const float* B, const int ldb,
                 const float beta, float* C, const int ldc) {
    if (M <= 0 || N <= 0) return;
    const int rowMajor = (Layout == CblasRowMajor);
    const int tA = (TransA != CblasNoTrans);
    const int tB = (TransB != CblasNoTrans);

    for (int i = 0; i < M; i++) {
        for (int j = 0; j < N; j++) {
            float sum = 0.0f;
            for (int k = 0; k < K; k++) {
                float aVal = rowMajor
                    ? (tA ? A[k * lda + i] : A[i * lda + k])
                    : (tA ? A[i * lda + k] : A[k * lda + i]);
                float bVal = rowMajor
                    ? (tB ? B[j * ldb + k] : B[k * ldb + j])
                    : (tB ? B[k * ldb + j] : B[j * ldb + k]);
                sum += aVal * bVal;
            }
            int cIdx = rowMajor ? (i * ldc + j) : (j * ldc + i);
            C[cIdx] = (beta == 0.0f) ? (alpha * sum) : (alpha * sum + beta * C[cIdx]);
        }
    }
}

void cblas_dgemm(const CBLAS_LAYOUT Layout, const CBLAS_TRANSPOSE TransA,
                 const CBLAS_TRANSPOSE TransB, const int M, const int N,
                 const int K, const double alpha, const double* A,
                 const int lda, const double* B, const int ldb,
                 const double beta, double* C, const int ldc) {
    if (M <= 0 || N <= 0) return;
    const int rowMajor = (Layout == CblasRowMajor);
    const int tA = (TransA != CblasNoTrans);
    const int tB = (TransB != CblasNoTrans);

    for (int i = 0; i < M; i++) {
        for (int j = 0; j < N; j++) {
            double sum = 0.0;
            for (int k = 0; k < K; k++) {
                double aVal = rowMajor
                    ? (tA ? A[k * lda + i] : A[i * lda + k])
                    : (tA ? A[i * lda + k] : A[k * lda + i]);
                double bVal = rowMajor
                    ? (tB ? B[j * ldb + k] : B[k * ldb + j])
                    : (tB ? B[k * ldb + j] : B[j * ldb + k]);
                sum += aVal * bVal;
            }
            int cIdx = rowMajor ? (i * ldc + j) : (j * ldc + i);
            C[cIdx] = (beta == 0.0) ? (alpha * sum) : (alpha * sum + beta * C[cIdx]);
        }
    }
}

/* ---- SAF veclib wrappers required by afSTFT / decor / geometry / vbap ----- */

void utility_svvcopy(const float* a, const int len, float* c) {
    if (len <= 0 || a == c) return;
    memcpy(c, a, (size_t)len * sizeof(float));
}

void utility_svvadd(const float* a, const float* b, const int len, float* c) {
    int i = 0;
#if QQCAR_HAS_NEON
    for (; i + 4 <= len; i += 4) {
        vst1q_f32(c + i, vaddq_f32(vld1q_f32(a + i), vld1q_f32(b + i)));
    }
#endif
    for (; i < len; i++) {
        c[i] = a[i] + b[i];
    }
}

void utility_svvmul(const float* a, const float* b, const int len, float* c) {
    int i = 0;
#if QQCAR_HAS_NEON
    for (; i + 4 <= len; i += 4) {
        vst1q_f32(c + i, vmulq_f32(vld1q_f32(a + i), vld1q_f32(b + i)));
    }
#endif
    for (; i < len; i++) {
        c[i] = a[i] * b[i];
    }
}

void utility_cvvmul(const float_complex* a, const float_complex* b, const int len, float_complex* c) {
    int i = 0;
#if QQCAR_HAS_NEON
    const float* fa = (const float*)a;
    const float* fb = (const float*)b;
    float* fc = (float*)c;
    for (; i + 4 <= len; i += 4) {
        float32x4x2_t va = vld2q_f32(fa + 2 * i);
        float32x4x2_t vb = vld2q_f32(fb + 2 * i);
        float32x4x2_t vc;
        vc.val[0] = vmlsq_f32(vmulq_f32(va.val[0], vb.val[0]), va.val[1], vb.val[1]);
        vc.val[1] = vmlaq_f32(vmulq_f32(va.val[0], vb.val[1]), va.val[1], vb.val[0]);
        vst2q_f32(fc + 2 * i, vc);
    }
#endif
    for (; i < len; i++) {
        c[i] = ccmulf(a[i], b[i]);
    }
}

void utility_svvdot(const float* a, const float* b, const int len, float* c) {
    float sum = 0.0f;
    int i = 0;
#if QQCAR_HAS_NEON
    float32x4_t vacc = vdupq_n_f32(0.0f);
    for (; i + 4 <= len; i += 4) {
        vacc = vmlaq_f32(vacc, vld1q_f32(a + i), vld1q_f32(b + i));
    }
    sum = vaddvq_f32(vacc);
#endif
    for (; i < len; i++) {
        sum += a[i] * b[i];
    }
    *c = sum;
}

void utility_svsmul(float* a, const float* s, const int len, float* c) {
    const float sc = *s;
    int i = 0;
#if QQCAR_HAS_NEON
    float32x4_t vs = vdupq_n_f32(sc);
    for (; i + 4 <= len; i += 4) {
        vst1q_f32(c + i, vmulq_f32(vld1q_f32(a + i), vs));
    }
#endif
    for (; i < len; i++) {
        c[i] = a[i] * sc;
    }
}

typedef struct {
    int maxDim;
    double* aug;
} SinvWork;

void utility_sinv_create(void** const phWork, int maxDim) {
    SinvWork* w = (SinvWork*)malloc(sizeof(SinvWork));
    if (!w) {
        *phWork = NULL;
        return;
    }
    w->maxDim = maxDim > 0 ? maxDim : 4;
    w->aug = (double*)calloc((size_t)w->maxDim * (size_t)(2 * w->maxDim), sizeof(double));
    *phWork = w;
}

void utility_sinv_destroy(void** const phWork) {
    if (!phWork || !*phWork) return;
    SinvWork* w = (SinvWork*)(*phWork);
    free(w->aug);
    free(w);
    *phWork = NULL;
}

/* Gauss-Jordan matrix inversion with partial pivoting (exact for 2x2 / 3x3 / NxN) */
void utility_sinv(void* const hWork, float* A, float* B, const int dim) {
    if (dim <= 0 || !A || !B) return;

    SinvWork* w = (SinvWork*)hWork;
    double* aug = NULL;
    int localAlloc = 0;
    if (w && w->maxDim >= dim && w->aug) {
        aug = w->aug;
    } else {
        aug = (double*)calloc((size_t)dim * (size_t)(2 * dim), sizeof(double));
        localAlloc = 1;
    }
    if (!aug) return;

    const int cols = 2 * dim;
    for (int r = 0; r < dim; r++) {
        for (int c = 0; c < dim; c++) {
            aug[r * cols + c] = (double)A[r * dim + c];
            aug[r * cols + dim + c] = (r == c) ? 1.0 : 0.0;
        }
    }

    for (int col = 0; col < dim; col++) {
        int pivotRow = col;
        double maxAbs = fabs(aug[col * cols + col]);
        for (int r = col + 1; r < dim; r++) {
            double v = fabs(aug[r * cols + col]);
            if (v > maxAbs) {
                maxAbs = v;
                pivotRow = r;
            }
        }
        if (maxAbs < 1e-12) {
            memset(B, 0, (size_t)dim * (size_t)dim * sizeof(float));
            if (localAlloc) free(aug);
            return;
        }
        if (pivotRow != col) {
            for (int c = 0; c < cols; c++) {
                double tmp = aug[col * cols + c];
                aug[col * cols + c] = aug[pivotRow * cols + c];
                aug[pivotRow * cols + c] = tmp;
            }
        }
        double invPivot = 1.0 / aug[col * cols + col];
        for (int c = 0; c < cols; c++) {
            aug[col * cols + c] *= invPivot;
        }
        for (int r = 0; r < dim; r++) {
            if (r == col) continue;
            double factor = aug[r * cols + col];
            if (factor == 0.0) continue;
            for (int c = 0; c < cols; c++) {
                aug[r * cols + c] -= factor * aug[col * cols + c];
            }
        }
    }

    for (int r = 0; r < dim; r++) {
        for (int c = 0; c < dim; c++) {
            B[r * dim + c] = (float)aug[r * cols + dim + c];
        }
    }

    if (localAlloc) free(aug);
}

/* Linear solver A * X = B (row-major dim x dim, dim x nCol) using Gaussian elimination */
void utility_sglslv(void* const hWork, const float* A, const int dim, float* B, int nCol, float* X) {
    (void)hWork;
    if (dim <= 0 || nCol <= 0 || !A || !B || !X) return;
    float* invA = (float*)calloc((size_t)dim * (size_t)dim, sizeof(float));
    float* aCopy = (float*)malloc((size_t)dim * (size_t)dim * sizeof(float));
    if (!invA || !aCopy) {
        free(invA);
        free(aCopy);
        return;
    }
    memcpy(aCopy, A, (size_t)dim * (size_t)dim * sizeof(float));
    utility_sinv(NULL, aCopy, invA, dim);
    cblas_sgemm(CblasRowMajor, CblasNoTrans, CblasNoTrans, dim, nCol, dim,
                1.0f, invA, dim, B, nCol, 0.0f, X, nCol);
    free(invA);
    free(aCopy);
}

/* Determinant via LU / Gaussian elimination with partial pivoting */
float utility_sdet(void* const hWork, float* A, int N) {
    (void)hWork;
    if (N <= 0 || !A) return 0.0f;
    if (N == 1) return A[0];
    if (N == 2) return A[0] * A[3] - A[1] * A[2];
    if (N == 3) {
        return A[0] * (A[4] * A[8] - A[5] * A[7])
             - A[1] * (A[3] * A[8] - A[5] * A[6])
             + A[2] * (A[3] * A[7] - A[4] * A[6]);
    }
    double* M = (double*)malloc((size_t)N * (size_t)N * sizeof(double));
    if (!M) return 0.0f;
    for (int i = 0; i < N * N; i++) M[i] = (double)A[i];
    double det = 1.0;
    for (int col = 0; col < N; col++) {
        int pivot = col;
        double maxAbs = fabs(M[col * N + col]);
        for (int r = col + 1; r < N; r++) {
            double v = fabs(M[r * N + col]);
            if (v > maxAbs) {
                maxAbs = v;
                pivot = r;
            }
        }
        if (maxAbs < 1e-12) {
            free(M);
            return 0.0f;
        }
        if (pivot != col) {
            for (int c = col; c < N; c++) {
                double tmp = M[col * N + c];
                M[col * N + c] = M[pivot * N + c];
                M[pivot * N + c] = tmp;
            }
            det = -det;
        }
        double diag = M[col * N + col];
        det *= diag;
        for (int r = col + 1; r < N; r++) {
            double factor = M[r * N + col] / diag;
            for (int c = col + 1; c < N; c++) {
                M[r * N + c] -= factor * M[col * N + c];
            }
        }
    }
    free(M);
    return (float)det;
}

void utility_dinv(void* const hWork, double* A, double* B, const int dim) {
    (void)hWork;
    if (dim <= 0 || !A || !B) return;
    const int cols = 2 * dim;
    double* aug = (double*)calloc((size_t)dim * (size_t)cols, sizeof(double));
    if (!aug) return;
    for (int r = 0; r < dim; r++) {
        for (int c = 0; c < dim; c++) {
            aug[r * cols + c] = A[r * dim + c];
            aug[r * cols + dim + c] = (r == c) ? 1.0 : 0.0;
        }
    }
    for (int col = 0; col < dim; col++) {
        int pivotRow = col;
        double maxAbs = fabs(aug[col * cols + col]);
        for (int r = col + 1; r < dim; r++) {
            double v = fabs(aug[r * cols + col]);
            if (v > maxAbs) {
                maxAbs = v;
                pivotRow = r;
            }
        }
        if (maxAbs < 1e-15) {
            memset(B, 0, (size_t)dim * (size_t)dim * sizeof(double));
            free(aug);
            return;
        }
        if (pivotRow != col) {
            for (int c = 0; c < cols; c++) {
                double tmp = aug[col * cols + c];
                aug[col * cols + c] = aug[pivotRow * cols + c];
                aug[pivotRow * cols + c] = tmp;
            }
        }
        double invPivot = 1.0 / aug[col * cols + col];
        for (int c = 0; c < cols; c++) aug[col * cols + c] *= invPivot;
        for (int r = 0; r < dim; r++) {
            if (r == col) continue;
            double factor = aug[r * cols + col];
            if (factor == 0.0) continue;
            for (int c = 0; c < cols; c++) aug[r * cols + c] -= factor * aug[col * cols + c];
        }
    }
    for (int r = 0; r < dim; r++) {
        for (int c = 0; c < dim; c++) B[r * dim + c] = aug[r * cols + dim + c];
    }
    free(aug);
}

void utility_dglslv(void* const hWork, const double* A, const int dim, double* B, int nCol, double* X) {
    (void)hWork;
    if (dim <= 0 || nCol <= 0 || !A || !B || !X) return;
    double* invA = (double*)calloc((size_t)dim * (size_t)dim, sizeof(double));
    double* aCopy = (double*)malloc((size_t)dim * (size_t)dim * sizeof(double));
    if (!invA || !aCopy) {
        free(invA);
        free(aCopy);
        return;
    }
    memcpy(aCopy, A, (size_t)dim * (size_t)dim * sizeof(double));
    utility_dinv(NULL, aCopy, invA, dim);
    cblas_dgemm(CblasRowMajor, CblasNoTrans, CblasNoTrans, dim, nCol, dim,
                1.0, invA, dim, B, nCol, 0.0, X, nCol);
    free(invA);
    free(aCopy);
}

/* Stub for unused eigenvalue helper referenced only by saf_utility_misc.c's optional poly roots */
void utility_zeig(void* const hWork, const double_complex* A, const int dim,
                  double_complex* VL, double_complex* VR, double_complex* D,
                  double_complex* eig) {
    (void)hWork;
    (void)A;
    if (VL) memset(VL, 0, (size_t)dim * (size_t)dim * sizeof(double_complex));
    if (VR) memset(VR, 0, (size_t)dim * (size_t)dim * sizeof(double_complex));
    if (D) memset(D, 0, (size_t)dim * (size_t)dim * sizeof(double_complex));
    if (eig) memset(eig, 0, (size_t)dim * sizeof(double_complex));
}

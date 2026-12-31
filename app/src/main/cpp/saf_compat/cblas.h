#ifndef QQCAR_SAF_COMPAT_CBLAS_H
#define QQCAR_SAF_COMPAT_CBLAS_H

#include <stddef.h>

#ifdef __cplusplus
extern "C" {
#endif

typedef enum CBLAS_ORDER {
    CblasRowMajor = 101,
    CblasColMajor = 102
} CBLAS_ORDER;

typedef CBLAS_ORDER CBLAS_LAYOUT;

typedef enum CBLAS_TRANSPOSE {
    CblasNoTrans = 111,
    CblasTrans = 112,
    CblasConjTrans = 113
} CBLAS_TRANSPOSE;

typedef enum CBLAS_UPLO {
    CblasUpper = 121,
    CblasLower = 122
} CBLAS_UPLO;

typedef enum CBLAS_DIAG {
    CblasNonUnit = 131,
    CblasUnit = 132
} CBLAS_DIAG;

typedef enum CBLAS_SIDE {
    CblasLeft = 141,
    CblasRight = 142
} CBLAS_SIDE;

void cblas_scopy(const int N, const float* X, const int incX, float* Y, const int incY);
void cblas_dcopy(const int N, const double* X, const int incX, double* Y, const int incY);
void cblas_ccopy(const int N, const void* X, const int incX, void* Y, const int incY);
void cblas_zcopy(const int N, const void* X, const int incX, void* Y, const int incY);

void cblas_saxpy(const int N, const float alpha, const float* X, const int incX, float* Y, const int incY);
void cblas_sscal(const int N, const float alpha, float* X, const int incX);
float cblas_sdot(const int N, const float* X, const int incX, const float* Y, const int incY);

size_t cblas_isamax(const int N, const float* X, const int incX);
size_t cblas_idamax(const int N, const double* X, const int incX);

void cblas_sgemm(const CBLAS_LAYOUT Layout, const CBLAS_TRANSPOSE TransA,
                 const CBLAS_TRANSPOSE TransB, const int M, const int N,
                 const int K, const float alpha, const float* A,
                 const int lda, const float* B, const int ldb,
                 const float beta, float* C, const int ldc);

void cblas_dgemm(const CBLAS_LAYOUT Layout, const CBLAS_TRANSPOSE TransA,
                 const CBLAS_TRANSPOSE TransB, const int M, const int N,
                 const int K, const double alpha, const double* A,
                 const int lda, const double* B, const int ldb,
                 const double beta, double* C, const int ldc);

#ifdef __cplusplus
}
#endif

#endif /* QQCAR_SAF_COMPAT_CBLAS_H */

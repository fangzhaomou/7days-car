#ifndef QQCAR_SAF_COMPAT_LAPACKE_H
#define QQCAR_SAF_COMPAT_LAPACKE_H

#include <complex.h>

#ifdef __cplusplus
extern "C" {
#endif

typedef int lapack_int;
typedef float _Complex lapack_complex_float;
typedef double _Complex lapack_complex_double;

#define LAPACK_ROW_MAJOR 101
#define LAPACK_COL_MAJOR 102

#ifdef __cplusplus
}
#endif

#endif /* QQCAR_SAF_COMPAT_LAPACKE_H */

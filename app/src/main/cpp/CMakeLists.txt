cmake_minimum_required(VERSION 3.22.1)
project(qqcar_saf LANGUAGES C)

set(CMAKE_C_STANDARD 11)
set(CMAKE_C_STANDARD_REQUIRED ON)

set(SAF_ROOT "${CMAKE_CURRENT_SOURCE_DIR}/third_party/saf/framework")
set(OGG_ROOT "${CMAKE_CURRENT_SOURCE_DIR}/third_party/ogg")
set(VORBIS_ROOT "${CMAKE_CURRENT_SOURCE_DIR}/third_party/vorbis")
set(DRLIBS_ROOT "${CMAKE_CURRENT_SOURCE_DIR}/third_party/dr_libs")

add_library(qqcar_saf SHARED
    # Our JNI + SAF spatial upmixer + Vicanek PEQ/GEQ + lightweight CBLAS/veclib compat layer + streaming APK patcher + in-process FLAC
    qqcar_saf_jni.c
    qqcar_saf_engine.c
    qqcar_eq_jni.c
    qqcar_eq_engine.c
    qqcar_vorbis_jni.c
    qqcar_flac_jni.c
    qqcar_patch_core.c
    qqcar_patch_jni.c
    saf_compat/saf_android_veclib.c

    # Official unmodified Xiph.org libogg + libvorbis decoder (BSD-3-Clause, 1..255ch incl. 12ch 7.1.4)
    ${OGG_ROOT}/src/bitwise.c
    ${OGG_ROOT}/src/framing.c
    ${VORBIS_ROOT}/lib/analysis.c
    ${VORBIS_ROOT}/lib/bitrate.c
    ${VORBIS_ROOT}/lib/block.c
    ${VORBIS_ROOT}/lib/codebook.c
    ${VORBIS_ROOT}/lib/envelope.c
    ${VORBIS_ROOT}/lib/floor0.c
    ${VORBIS_ROOT}/lib/floor1.c
    ${VORBIS_ROOT}/lib/info.c
    ${VORBIS_ROOT}/lib/lookup.c
    ${VORBIS_ROOT}/lib/lpc.c
    ${VORBIS_ROOT}/lib/lsp.c
    ${VORBIS_ROOT}/lib/mapping0.c
    ${VORBIS_ROOT}/lib/mdct.c
    ${VORBIS_ROOT}/lib/psy.c
    ${VORBIS_ROOT}/lib/registry.c
    ${VORBIS_ROOT}/lib/res0.c
    ${VORBIS_ROOT}/lib/sharedbook.c
    ${VORBIS_ROOT}/lib/smallft.c
    ${VORBIS_ROOT}/lib/synthesis.c
    ${VORBIS_ROOT}/lib/window.c

    # Official unmodified Aalto University SAF modules (ISC / MIT / BSD permissive license)
    ${SAF_ROOT}/resources/md_malloc/md_malloc.c
    ${SAF_ROOT}/resources/kissFFT/kiss_fft.c
    ${SAF_ROOT}/resources/kissFFT/kiss_fftr.c
    ${SAF_ROOT}/resources/convhull_3d/convhull_3d.c
    ${SAF_ROOT}/resources/afSTFT/afSTFT_internal.c
    ${SAF_ROOT}/resources/afSTFT/afSTFTlib.c

    ${SAF_ROOT}/modules/saf_utilities/saf_utility_complex.c
    ${SAF_ROOT}/modules/saf_utilities/saf_utility_fft.c
    ${SAF_ROOT}/modules/saf_utilities/saf_utility_filters.c
    ${SAF_ROOT}/modules/saf_utilities/saf_utility_sort.c
    ${SAF_ROOT}/modules/saf_utilities/saf_utility_misc.c
    ${SAF_ROOT}/modules/saf_utilities/saf_utility_geometry.c
    ${SAF_ROOT}/modules/saf_utilities/saf_utility_latticeCoeffs.c
    ${SAF_ROOT}/modules/saf_utilities/saf_utility_decor.c

    ${SAF_ROOT}/modules/saf_vbap/saf_vbap_internal.c
    ${SAF_ROOT}/modules/saf_vbap/saf_vbap.c
)

target_include_directories(qqcar_saf PRIVATE
    ${CMAKE_CURRENT_SOURCE_DIR}
    ${CMAKE_CURRENT_SOURCE_DIR}/saf_compat
    ${OGG_ROOT}/include
    ${VORBIS_ROOT}/include
    ${VORBIS_ROOT}/lib
    ${DRLIBS_ROOT}
    ${SAF_ROOT}/include
    ${SAF_ROOT}/modules/saf_utilities
    ${SAF_ROOT}/modules/saf_vbap
    ${SAF_ROOT}/resources/afSTFT
    ${SAF_ROOT}/resources/kissFFT
    ${SAF_ROOT}/resources/md_malloc
    ${SAF_ROOT}/resources/convhull_3d
)

target_compile_definitions(qqcar_saf PRIVATE
    SAF_USE_OPEN_BLAS_AND_LAPACKE=1
    CONVHULL_3D_USE_FLOAT_PRECISION=1
)

target_compile_options(qqcar_saf PRIVATE
    -O3
    -ffast-math
    -fno-math-errno
    -fno-trapping-math
    -funroll-loops
    -fomit-frame-pointer
    -flto=thin
    -fvisibility=hidden
    -ffunction-sections
    -fdata-sections
    -Wno-unused-parameter
    -Wno-unused-variable
    -Wno-sign-compare
    -Wno-incompatible-pointer-types
    -Wno-macro-redefined
)

target_link_options(qqcar_saf PRIVATE
    -flto=thin
    -Wl,--gc-sections
    -Wl,-O2
)

target_link_libraries(qqcar_saf PRIVATE m log z)

# 保障 EQ 64-bit Vicanek 稳定性判据中的 isfinite() 与 IEEE-754 数值安全不被 -ffast-math 折叠，同时不改动原有 SAF/Vorbis 编译选项
set_source_files_properties(qqcar_eq_engine.c PROPERTIES
    COMPILE_OPTIONS "-fno-fast-math;-fno-finite-math-only;-fno-math-errno;-fno-trapping-math"
)

# 内嵌无线 CarPlay 板载 MFi 3.0 硬件芯片 I2C 驱动（仅调用车机主板正版认证协处理器）
add_library(carplay_mfi_jni SHARED carplay_mfi_jni.c)
target_compile_options(carplay_mfi_jni PRIVATE -O2)
target_link_libraries(carplay_mfi_jni PRIVATE log)

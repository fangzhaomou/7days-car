#ifndef QQCAR_PATCH_CORE_H
#define QQCAR_PATCH_CORE_H

#include <stddef.h>
#include <stdint.h>

#ifdef __cplusplus
extern "C" {
#endif

/**
 * QQPATCH1 二进制增量补丁格式头（固定 40 字节，小端无符号 64 位整数）：
 *   [0..7]   magic          = "QQPATCH1"
 *   [8..15]  new_size       = 目标新文件精确字节数
 *   [16..23] ctrl_comp_len  = zlib 压缩后的 ctrl 控制流长度
 *   [24..31] diff_comp_len  = zlib 压缩后的 diff 差值流长度
 *   [32..39] extra_comp_len = zlib 压缩后的 extra 新增流长度
 *   [40..]   依次存放 ctrl_stream、diff_stream、extra_stream
 */
#define QQPATCH_MAGIC "QQPATCH1"
#define QQPATCH_MAGIC_LEN 8
#define QQPATCH_HEADER_LEN 40
#define QQPATCH_MAX_NEW_SIZE (256ULL * 1024ULL * 1024ULL)

/**
 * 将 QQPATCH1 补丁应用到 old_path，流式低内存生成 out_path。
 *
 * @return 0 表示成功；非 0 表示失败（并在 err_buf 中写入错误说明，且自动清理残缺的 out_path）。
 */
int qqcar_apply_patch(
    const char* old_path,
    const char* patch_path,
    const char* out_path,
    char* err_buf,
    size_t err_cap
);

#ifdef __cplusplus
}
#endif

#endif // QQCAR_PATCH_CORE_H

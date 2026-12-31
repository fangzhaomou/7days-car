#define _FILE_OFFSET_BITS 64

#include "qqcar_patch_core.h"

#include <errno.h>
#include <fcntl.h>
#include <stdarg.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/mman.h>
#include <sys/stat.h>
#include <unistd.h>
#include <zlib.h>

#define QQPATCH_ZBUF_SIZE (32 * 1024)
#define QQPATCH_IO_CHUNK  (64 * 1024)

static void set_err(char* err_buf, size_t err_cap, const char* fmt, ...) {
    if (!err_buf || err_cap == 0) return;
    va_list ap;
    va_start(ap, fmt);
    vsnprintf(err_buf, err_cap, fmt, ap);
    va_end(ap);
}

static uint64_t read_le64(const uint8_t* p) {
    return ((uint64_t)p[0]) |
           ((uint64_t)p[1] << 8) |
           ((uint64_t)p[2] << 16) |
           ((uint64_t)p[3] << 24) |
           ((uint64_t)p[4] << 32) |
           ((uint64_t)p[5] << 40) |
           ((uint64_t)p[6] << 48) |
           ((uint64_t)p[7] << 56);
}

typedef struct {
    FILE* fp;
    uint64_t comp_rem;
    z_stream zs;
    int initialized;
    int stream_end;
    uint8_t in_buf[QQPATCH_ZBUF_SIZE];
} ZSubStream;

static int zsub_open(
    ZSubStream* s,
    const char* path,
    uint64_t offset,
    uint64_t comp_len,
    char* err_buf,
    size_t err_cap,
    const char* label
) {
    memset(s, 0, sizeof(*s));
    s->fp = fopen(path, "rb");
    if (!s->fp) {
        set_err(err_buf, err_cap, "无法打开补丁流(%s): %s", label, strerror(errno));
        return -1;
    }
    if (fseeko(s->fp, (off_t)offset, SEEK_SET) != 0) {
        set_err(err_buf, err_cap, "补丁流定位失败(%s)", label);
        fclose(s->fp);
        s->fp = NULL;
        return -1;
    }
    s->comp_rem = comp_len;
    if (inflateInit(&s->zs) != Z_OK) {
        set_err(err_buf, err_cap, "zlib 初始化失败(%s)", label);
        fclose(s->fp);
        s->fp = NULL;
        return -1;
    }
    s->initialized = 1;
    return 0;
}

static void zsub_close(ZSubStream* s) {
    if (s->initialized) {
        inflateEnd(&s->zs);
        s->initialized = 0;
    }
    if (s->fp) {
        fclose(s->fp);
        s->fp = NULL;
    }
}

static int zsub_read_exact(
    ZSubStream* s,
    uint8_t* dst,
    size_t len,
    char* err_buf,
    size_t err_cap,
    const char* label
) {
    if (len == 0) return 0;
    s->zs.next_out = dst;
    s->zs.avail_out = (uInt)len;

    while (s->zs.avail_out > 0) {
        if (s->zs.avail_in == 0) {
            if (s->comp_rem == 0) {
                set_err(err_buf, err_cap, "补丁流提前结束(%s)", label);
                return -1;
            }
            size_t to_read = s->comp_rem < QQPATCH_ZBUF_SIZE ? (size_t)s->comp_rem : QQPATCH_ZBUF_SIZE;
            size_t got = fread(s->in_buf, 1, to_read, s->fp);
            if (got != to_read) {
                set_err(err_buf, err_cap, "读取补丁压缩数据失败(%s)", label);
                return -1;
            }
            s->comp_rem -= got;
            s->zs.next_in = s->in_buf;
            s->zs.avail_in = (uInt)got;
        }

        int ret = inflate(&s->zs, Z_NO_FLUSH);
        if (ret == Z_STREAM_END) {
            s->stream_end = 1;
            if (s->zs.avail_out > 0) {
                set_err(err_buf, err_cap, "补丁解压数据不足(%s)", label);
                return -1;
            }
            return 0;
        }
        if (ret != Z_OK) {
            set_err(err_buf, err_cap, "补丁 zlib 解压损坏(%s, code=%d)", label, ret);
            return -1;
        }
    }
    return 0;
}

static int zsub_verify_eof(
    ZSubStream* s,
    char* err_buf,
    size_t err_cap,
    const char* label
) {
    uint8_t dummy = 0;
    while (!s->stream_end) {
        if (s->zs.avail_in == 0 && s->comp_rem > 0) {
            size_t to_read = s->comp_rem < QQPATCH_ZBUF_SIZE ? (size_t)s->comp_rem : QQPATCH_ZBUF_SIZE;
            size_t got = fread(s->in_buf, 1, to_read, s->fp);
            if (got != to_read) {
                set_err(err_buf, err_cap, "读取补丁尾部失败(%s)", label);
                return -1;
            }
            s->comp_rem -= got;
            s->zs.next_in = s->in_buf;
            s->zs.avail_in = (uInt)got;
        }
        s->zs.next_out = &dummy;
        s->zs.avail_out = 1;
        int ret = inflate(&s->zs, Z_NO_FLUSH);
        if (s->zs.avail_out == 0) {
            set_err(err_buf, err_cap, "补丁流存在多余未消费字节(%s)", label);
            return -1;
        }
        if (ret == Z_STREAM_END) {
            s->stream_end = 1;
            break;
        }
        if (ret != Z_OK) {
            set_err(err_buf, err_cap, "补丁流结尾校验失败(%s, code=%d)", label, ret);
            return -1;
        }
        if (s->zs.avail_in == 0 && s->comp_rem == 0) {
            set_err(err_buf, err_cap, "补丁流未正常结束(%s)", label);
            return -1;
        }
    }
    if (s->comp_rem != 0 || s->zs.avail_in != 0) {
        set_err(err_buf, err_cap, "补丁流长度不匹配(%s)", label);
        return -1;
    }
    return 0;
}

int qqcar_apply_patch(
    const char* old_path,
    const char* patch_path,
    const char* out_path,
    char* err_buf,
    size_t err_cap
) {
    if (!old_path || !patch_path || !out_path) {
        set_err(err_buf, err_cap, "补丁路径参数为空");
        return -1;
    }

    int old_fd = -1;
    const uint8_t* old_map = NULL;
    uint64_t old_size = 0;

    FILE* patch_hdr_fp = NULL;
    FILE* out_fp = NULL;
    uint8_t* work_buf = NULL;
    ZSubStream ctrl_s, diff_s, extra_s;
    memset(&ctrl_s, 0, sizeof(ctrl_s));
    memset(&diff_s, 0, sizeof(diff_s));
    memset(&extra_s, 0, sizeof(extra_s));

    int rc = -1;

    // 1. 只读 mmap 旧 APK（不占进程堆内存，内核按需分页）
    old_fd = open(old_path, O_RDONLY);
    if (old_fd < 0) {
        set_err(err_buf, err_cap, "无法读取本机旧安装包: %s", strerror(errno));
        goto cleanup;
    }
    struct stat old_st;
    if (fstat(old_fd, &old_st) != 0 || old_st.st_size < 0) {
        set_err(err_buf, err_cap, "获取旧安装包大小失败");
        goto cleanup;
    }
    old_size = (uint64_t)old_st.st_size;
    if (old_size > 0) {
        void* mapped = mmap(NULL, (size_t)old_size, PROT_READ, MAP_PRIVATE, old_fd, 0);
        if (mapped == MAP_FAILED) {
            set_err(err_buf, err_cap, "mmap 旧安装包失败: %s", strerror(errno));
            goto cleanup;
        }
        old_map = (const uint8_t*)mapped;
    }

    // 2. 读取并严格校验 QQPATCH1 头部与文件总长
    struct stat patch_st;
    if (stat(patch_path, &patch_st) != 0 || patch_st.st_size < QQPATCH_HEADER_LEN) {
        set_err(err_buf, err_cap, "补丁文件不存在或过短");
        goto cleanup;
    }
    uint64_t patch_file_size = (uint64_t)patch_st.st_size;

    patch_hdr_fp = fopen(patch_path, "rb");
    if (!patch_hdr_fp) {
        set_err(err_buf, err_cap, "打开补丁文件失败: %s", strerror(errno));
        goto cleanup;
    }
    uint8_t hdr[QQPATCH_HEADER_LEN];
    if (fread(hdr, 1, QQPATCH_HEADER_LEN, patch_hdr_fp) != QQPATCH_HEADER_LEN) {
        set_err(err_buf, err_cap, "读取补丁头失败");
        goto cleanup;
    }
    fclose(patch_hdr_fp);
    patch_hdr_fp = NULL;

    if (memcmp(hdr, QQPATCH_MAGIC, QQPATCH_MAGIC_LEN) != 0) {
        set_err(err_buf, err_cap, "补丁魔数不匹配");
        goto cleanup;
    }

    uint64_t new_size = read_le64(hdr + 8);
    uint64_t ctrl_len = read_le64(hdr + 16);
    uint64_t diff_len = read_le64(hdr + 24);
    uint64_t extra_len = read_le64(hdr + 32);

    if (new_size == 0 || new_size > QQPATCH_MAX_NEW_SIZE) {
        set_err(err_buf, err_cap, "目标安装包大小异常(%llu)", (unsigned long long)new_size);
        goto cleanup;
    }
    if (ctrl_len > patch_file_size ||
        diff_len > patch_file_size - ctrl_len ||
        extra_len > patch_file_size - ctrl_len - diff_len ||
        (uint64_t)QQPATCH_HEADER_LEN + ctrl_len + diff_len + extra_len != patch_file_size) {
        set_err(err_buf, err_cap, "补丁分段长度校验失败");
        goto cleanup;
    }

    uint64_t ctrl_off = QQPATCH_HEADER_LEN;
    uint64_t diff_off = ctrl_off + ctrl_len;
    uint64_t extra_off = diff_off + diff_len;

    if (zsub_open(&ctrl_s, patch_path, ctrl_off, ctrl_len, err_buf, err_cap, "ctrl") != 0 ||
        zsub_open(&diff_s, patch_path, diff_off, diff_len, err_buf, err_cap, "diff") != 0 ||
        zsub_open(&extra_s, patch_path, extra_off, extra_len, err_buf, err_cap, "extra") != 0) {
        goto cleanup;
    }

    out_fp = fopen(out_path, "wb");
    if (!out_fp) {
        set_err(err_buf, err_cap, "创建目标安装包失败: %s", strerror(errno));
        goto cleanup;
    }

    work_buf = (uint8_t*)malloc(QQPATCH_IO_CHUNK);
    if (!work_buf) {
        set_err(err_buf, err_cap, "分配合并缓冲区失败");
        goto cleanup;
    }

    // 3. 流式应用三元组控制流
    uint64_t new_pos = 0;
    int64_t old_pos = 0;

    while (new_pos < new_size) {
        uint8_t cbuf[24];
        if (zsub_read_exact(&ctrl_s, cbuf, sizeof(cbuf), err_buf, err_cap, "ctrl") != 0) {
            goto cleanup;
        }
        uint64_t add_len = read_le64(cbuf);
        uint64_t copy_len = read_le64(cbuf + 8);
        int64_t seek_off = (int64_t)read_le64(cbuf + 16);

        if (add_len > new_size - new_pos) {
            set_err(err_buf, err_cap, "add_len 超出目标文件范围");
            goto cleanup;
        }
        if (add_len > 0) {
            if (old_pos < 0 || (uint64_t)old_pos > old_size || add_len > old_size - (uint64_t)old_pos) {
                set_err(err_buf, err_cap, "diff 区间越过旧安装包范围");
                goto cleanup;
            }
            uint64_t rem = add_len;
            while (rem > 0) {
                size_t step = rem < QQPATCH_IO_CHUNK ? (size_t)rem : QQPATCH_IO_CHUNK;
                if (zsub_read_exact(&diff_s, work_buf, step, err_buf, err_cap, "diff") != 0) {
                    goto cleanup;
                }
                const uint8_t* old_ptr = old_map + (uint64_t)old_pos;
                for (size_t i = 0; i < step; ++i) {
                    work_buf[i] = (uint8_t)(work_buf[i] + old_ptr[i]);
                }
                if (fwrite(work_buf, 1, step, out_fp) != step) {
                    set_err(err_buf, err_cap, "写入合并安装包失败(diff): %s", strerror(errno));
                    goto cleanup;
                }
                old_pos += (int64_t)step;
                new_pos += step;
                rem -= step;
            }
        }

        if (copy_len > new_size - new_pos) {
            set_err(err_buf, err_cap, "copy_len 超出目标文件范围");
            goto cleanup;
        }
        if (copy_len > 0) {
            uint64_t rem = copy_len;
            while (rem > 0) {
                size_t step = rem < QQPATCH_IO_CHUNK ? (size_t)rem : QQPATCH_IO_CHUNK;
                if (zsub_read_exact(&extra_s, work_buf, step, err_buf, err_cap, "extra") != 0) {
                    goto cleanup;
                }
                if (fwrite(work_buf, 1, step, out_fp) != step) {
                    set_err(err_buf, err_cap, "写入合并安装包失败(extra): %s", strerror(errno));
                    goto cleanup;
                }
                new_pos += step;
                rem -= step;
            }
        }

        // 使用 __int128 防 seek_off 加法溢出
        __int128 next_old = (__int128)old_pos + (__int128)seek_off;
        if (next_old < -(__int128)QQPATCH_MAX_NEW_SIZE || next_old > (__int128)QQPATCH_MAX_NEW_SIZE) {
            set_err(err_buf, err_cap, "old_pos 跳转偏移溢出");
            goto cleanup;
        }
        old_pos = (int64_t)next_old;
    }

    if (zsub_verify_eof(&ctrl_s, err_buf, err_cap, "ctrl") != 0 ||
        zsub_verify_eof(&diff_s, err_buf, err_cap, "diff") != 0 ||
        zsub_verify_eof(&extra_s, err_buf, err_cap, "extra") != 0) {
        goto cleanup;
    }

    if (fflush(out_fp) != 0 || fclose(out_fp) != 0) {
        out_fp = NULL;
        set_err(err_buf, err_cap, "刷新关闭目标安装包失败: %s", strerror(errno));
        goto cleanup;
    }
    out_fp = NULL;
    rc = 0;

cleanup:
    if (work_buf) free(work_buf);
    if (out_fp) fclose(out_fp);
    if (rc != 0 && out_path) unlink(out_path);
    zsub_close(&ctrl_s);
    zsub_close(&diff_s);
    zsub_close(&extra_s);
    if (patch_hdr_fp) fclose(patch_hdr_fp);
    if (old_map && old_size > 0) munmap((void*)old_map, (size_t)old_size);
    if (old_fd >= 0) close(old_fd);
    return rc;
}

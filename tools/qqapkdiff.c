/*
 * qqapkdiff - 宿主机 QQPATCH1 增量补丁生成与自校验工具
 *
 * 编译命令（macOS / Linux）：
 *   clang -O3 tools/qqapkdiff.c app/src/main/cpp/qqcar_patch_core.c \
 *       -Iapp/src/main/cpp -lz -o tools/qqapkdiff
 *
 * 用法：
 *   ./tools/qqapkdiff diff  <old.apk> <new.apk> <out.qqpatch>
 *   ./tools/qqapkdiff patch <old.apk> <in.qqpatch> <out.apk>
 *
 * 算法说明：
 *   - 经典 Colin Percival bsdiff 算法（qsufsort 后缀排序 + 前后模糊匹配 + 重叠裁剪），
 *     特别适合 Android APK 内未压缩 classes.dex 字节码整体偏移场景；
 *   - 使用 zlib level 9 分别压缩 ctrl / diff / extra 三条独立流（Android NDK 系统自带 libz，
 *     客户端体积零膨胀，流式低内存合并 < 256 KB 堆内存）；
 *   - diff 完成后自动调用与 Android 端 100% 同源的 qqcar_apply_patch() 进行逐字节自检，
 *     确认还原文件与 new.apk 完全一致才返回成功。
 */
#define _FILE_OFFSET_BITS 64

#include "qqcar_patch_core.h"

#include <errno.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <unistd.h>
#include <zlib.h>

#define MIN_VAL(x, y) (((x) < (y)) ? (x) : (y))

static void write_le64(uint8_t* p, uint64_t v) {
    p[0] = (uint8_t)(v & 0xFF);
    p[1] = (uint8_t)((v >> 8) & 0xFF);
    p[2] = (uint8_t)((v >> 16) & 0xFF);
    p[3] = (uint8_t)((v >> 24) & 0xFF);
    p[4] = (uint8_t)((v >> 32) & 0xFF);
    p[5] = (uint8_t)((v >> 40) & 0xFF);
    p[6] = (uint8_t)((v >> 48) & 0xFF);
    p[7] = (uint8_t)((v >> 56) & 0xFF);
}

static void split_sa(int64_t* I, int64_t* V, int64_t start, int64_t len, int64_t h) {
    int64_t i, j, k, x, tmp, jj, kk;

    if (len < 16) {
        for (k = start; k < start + len; k += j) {
            j = 1;
            x = V[I[k] + h];
            for (i = 1; k + i < start + len; i++) {
                if (V[I[k + i] + h] < x) {
                    x = V[I[k + i] + h];
                    j = 0;
                }
                if (V[I[k + i] + h] == x) {
                    tmp = I[k + j];
                    I[k + j] = I[k + i];
                    I[k + i] = tmp;
                    j++;
                }
            }
            for (i = 0; i < j; i++) V[I[k + i]] = k + j - 1;
            if (j == 1) I[k] = -1;
        }
        return;
    }

    x = V[I[start + len / 2] + h];
    jj = 0;
    kk = 0;
    for (i = start; i < start + len; i++) {
        if (V[I[i] + h] < x) jj++;
        if (V[I[i] + h] == x) kk++;
    }
    jj += start;
    kk += jj;

    i = start;
    j = 0;
    k = 0;
    while (i < jj) {
        if (V[I[i] + h] < x) {
            i++;
        } else if (V[I[i] + h] == x) {
            tmp = I[i];
            I[i] = I[jj + j];
            I[jj + j] = tmp;
            j++;
        } else {
            tmp = I[i];
            I[i] = I[kk + k];
            I[kk + k] = tmp;
            k++;
        }
    }

    while (jj + j < kk) {
        if (V[I[jj + j] + h] == x) {
            j++;
        } else {
            tmp = I[jj + j];
            I[jj + j] = I[kk + k];
            I[kk + k] = tmp;
            k++;
        }
    }

    if (jj > start) split_sa(I, V, start, jj - start, h);

    for (i = 0; i < kk - jj; i++) V[I[jj + i]] = kk - 1;
    if (jj == kk - 1) I[jj] = -1;

    if (start + len > kk) split_sa(I, V, kk, start + len - kk, h);
}

static void qsufsort(int64_t* I, int64_t* V, const uint8_t* old, int64_t oldsize) {
    int64_t buckets[256];
    int64_t i, h, len;

    for (i = 0; i < 256; i++) buckets[i] = 0;
    for (i = 0; i < oldsize; i++) buckets[old[i]]++;
    for (i = 1; i < 256; i++) buckets[i] += buckets[i - 1];
    for (i = 255; i > 0; i--) buckets[i] = buckets[i - 1];
    buckets[0] = 0;

    for (i = 0; i < oldsize; i++) I[++buckets[old[i]]] = i;
    I[0] = oldsize;
    for (i = 0; i < oldsize; i++) V[i] = buckets[old[i]];
    V[oldsize] = 0;
    for (i = 1; i < 256; i++) {
        if (buckets[i] == buckets[i - 1] + 1) I[buckets[i]] = -1;
    }
    I[0] = -1;

    for (h = 1; I[0] != -(oldsize + 1); h += h) {
        len = 0;
        for (i = 0; i < oldsize + 1;) {
            if (I[i] < 0) {
                len -= I[i];
                i -= I[i];
            } else {
                if (len) I[i - len] = -len;
                len = V[I[i]] + 1 - i;
                split_sa(I, V, i, len, h);
                i += len;
                len = 0;
            }
        }
        if (len) I[i - len] = -len;
    }

    for (i = 0; i < oldsize + 1; i++) I[V[i]] = i;
}

static int64_t matchlen(const uint8_t* old, int64_t oldsize, const uint8_t* newb, int64_t newsize) {
    int64_t i;
    int64_t lim = MIN_VAL(oldsize, newsize);
    for (i = 0; i < lim; i++) {
        if (old[i] != newb[i]) break;
    }
    return i;
}

static int64_t search_sa(
    const int64_t* I,
    const uint8_t* old,
    int64_t oldsize,
    const uint8_t* newb,
    int64_t newsize,
    int64_t st,
    int64_t en,
    int64_t* pos
) {
    int64_t x, y;
    if (en - st < 2) {
        x = matchlen(old + I[st], oldsize - I[st], newb, newsize);
        y = matchlen(old + I[en], oldsize - I[en], newb, newsize);
        if (x > y) {
            *pos = I[st];
            return x;
        } else {
            *pos = I[en];
            return y;
        }
    }

    x = st + (en - st) / 2;
    if (memcmp(old + I[x], newb, (size_t)MIN_VAL(oldsize - I[x], newsize)) < 0) {
        return search_sa(I, old, oldsize, newb, newsize, x, en, pos);
    } else {
        return search_sa(I, old, oldsize, newb, newsize, st, x, pos);
    }
}

typedef struct {
    uint8_t* data;
    size_t len;
    size_t cap;
} DynBuf;

static int dynbuf_append(DynBuf* b, const void* src, size_t n) {
    if (n == 0) return 0;
    if (b->len + n > b->cap) {
        size_t next = b->cap ? b->cap * 2 : 65536;
        while (next < b->len + n) next *= 2;
        uint8_t* p = (uint8_t*)realloc(b->data, next);
        if (!p) return -1;
        b->data = p;
        b->cap = next;
    }
    memcpy(b->data + b->len, src, n);
    b->len += n;
    return 0;
}

static uint8_t* zlib_compress_buf(const uint8_t* src, size_t src_len, size_t* out_len) {
    uLongf bound = compressBound((uLong)src_len);
    uint8_t* dst = (uint8_t*)malloc(bound);
    if (!dst) return NULL;
    uLongf actual = bound;
    int ret = compress2(dst, &actual, src, (uLong)src_len, Z_BEST_COMPRESSION);
    if (ret != Z_OK) {
        free(dst);
        return NULL;
    }
    *out_len = (size_t)actual;
    return dst;
}

static uint8_t* read_entire_file(const char* path, int64_t* out_size) {
    FILE* fp = fopen(path, "rb");
    if (!fp) {
        fprintf(stderr, "无法打开文件 %s: %s\n", path, strerror(errno));
        return NULL;
    }
    if (fseeko(fp, 0, SEEK_END) != 0) {
        fclose(fp);
        return NULL;
    }
    off_t sz = ftello(fp);
    if (sz < 0) {
        fclose(fp);
        return NULL;
    }
    rewind(fp);
    uint8_t* buf = (uint8_t*)malloc((size_t)(sz > 0 ? sz : 1));
    if (!buf) {
        fclose(fp);
        return NULL;
    }
    if (sz > 0 && fread(buf, 1, (size_t)sz, fp) != (size_t)sz) {
        free(buf);
        fclose(fp);
        return NULL;
    }
    fclose(fp);
    *out_size = (int64_t)sz;
    return buf;
}

static int cmd_diff(const char* old_path, const char* new_path, const char* patch_path) {
    int64_t oldsize = 0, newsize = 0;
    uint8_t* oldb = read_entire_file(old_path, &oldsize);
    uint8_t* newb = read_entire_file(new_path, &newsize);
    if (!oldb || !newb) {
        free(oldb);
        free(newb);
        return 1;
    }

    int64_t* I = (int64_t*)malloc((size_t)(oldsize + 1) * sizeof(int64_t));
    int64_t* V = (int64_t*)malloc((size_t)(oldsize + 1) * sizeof(int64_t));
    if (!I || !V) {
        fprintf(stderr, "分配后缀数组内存失败\n");
        free(I); free(V); free(oldb); free(newb);
        return 1;
    }

    qsufsort(I, V, oldb, oldsize);
    free(V);
    V = NULL;

    DynBuf ctrl_raw = {0}, diff_raw = {0}, extra_raw = {0};

    int64_t scan = 0, len = 0, pos = 0;
    int64_t lastscan = 0, lastpos = 0, lastoffset = 0;
    int64_t oldscore = 0, scsc = 0;

    while (scan < newsize) {
        oldscore = 0;
        for (scsc = scan += len; scan < newsize; scan++) {
            len = search_sa(I, oldb, oldsize, newb + scan, newsize - scan, 0, oldsize, &pos);
            for (; scsc < scan + len; scsc++) {
                if ((scsc + lastoffset < oldsize) && (oldb[scsc + lastoffset] == newb[scsc])) {
                    oldscore++;
                }
            }
            if (((len == oldscore) && (len != 0)) || (len > oldscore + 8)) break;
            if ((scan + lastoffset < oldsize) && (oldb[scan + lastoffset] == newb[scan])) {
                oldscore--;
            }
        }

        if ((len != oldscore) || (scan == newsize)) {
            int64_t s = 0, Sf = 0, lenf = 0;
            for (int64_t i = 0; (lastscan + i < scan) && (lastpos + i < oldsize);) {
                if (oldb[lastpos + i] == newb[lastscan + i]) s++;
                i++;
                if (s * 2 - i > Sf * 2 - lenf) {
                    Sf = s;
                    lenf = i;
                }
            }

            int64_t lenb = 0;
            if (scan < newsize) {
                s = 0;
                int64_t Sb = 0;
                for (int64_t i = 1; (scan >= lastscan + i) && (pos >= i); i++) {
                    if (oldb[pos - i] == newb[scan - i]) s++;
                    if (s * 2 - i > Sb * 2 - lenb) {
                        Sb = s;
                        lenb = i;
                    }
                }
            }

            if (lastscan + lenf > scan - lenb) {
                int64_t overlap = (lastscan + lenf) - (scan - lenb);
                s = 0;
                int64_t Ss = 0, lens = 0;
                for (int64_t i = 0; i < overlap; i++) {
                    if (newb[lastscan + lenf - overlap + i] == oldb[lastpos + lenf - overlap + i]) s++;
                    if (newb[scan - lenb + i] == oldb[pos - lenb + i]) s--;
                    if (s > Ss) {
                        Ss = s;
                        lens = i + 1;
                    }
                }
                lenf += lens - overlap;
                lenb -= lens;
            }

            uint8_t cbuf[24];
            uint64_t add_len = (uint64_t)lenf;
            uint64_t copy_len = (uint64_t)((scan - lenb) - (lastscan + lenf));
            int64_t seek_off = (pos - lenb) - (lastpos + lenf);
            write_le64(cbuf, add_len);
            write_le64(cbuf + 8, copy_len);
            write_le64(cbuf + 16, (uint64_t)seek_off);
            if (dynbuf_append(&ctrl_raw, cbuf, sizeof(cbuf)) != 0) goto oom;

            if (lenf > 0) {
                if (diff_raw.len + (size_t)lenf > diff_raw.cap) {
                    size_t next = diff_raw.cap ? diff_raw.cap * 2 : 65536;
                    while (next < diff_raw.len + (size_t)lenf) next *= 2;
                    uint8_t* p = (uint8_t*)realloc(diff_raw.data, next);
                    if (!p) goto oom;
                    diff_raw.data = p;
                    diff_raw.cap = next;
                }
                for (int64_t i = 0; i < lenf; i++) {
                    diff_raw.data[diff_raw.len++] = (uint8_t)(newb[lastscan + i] - oldb[lastpos + i]);
                }
            }

            if (copy_len > 0) {
                if (dynbuf_append(&extra_raw, newb + lastscan + lenf, (size_t)copy_len) != 0) goto oom;
            }

            lastscan = scan - lenb;
            lastpos = pos - lenb;
            lastoffset = pos - scan;
        }
    }

    free(I);
    I = NULL;

    size_t ctrl_clen = 0, diff_clen = 0, extra_clen = 0;
    uint8_t* ctrl_comp = zlib_compress_buf(ctrl_raw.data ? ctrl_raw.data : (const uint8_t*)"", ctrl_raw.len, &ctrl_clen);
    uint8_t* diff_comp = zlib_compress_buf(diff_raw.data ? diff_raw.data : (const uint8_t*)"", diff_raw.len, &diff_clen);
    uint8_t* extra_comp = zlib_compress_buf(extra_raw.data ? extra_raw.data : (const uint8_t*)"", extra_raw.len, &extra_clen);
    if (!ctrl_comp || !diff_comp || !extra_comp) {
        fprintf(stderr, "zlib 压缩补丁流失败\n");
        free(ctrl_comp); free(diff_comp); free(extra_comp);
        goto fail;
    }

    uint8_t hdr[QQPATCH_HEADER_LEN];
    memcpy(hdr, QQPATCH_MAGIC, QQPATCH_MAGIC_LEN);
    write_le64(hdr + 8, (uint64_t)newsize);
    write_le64(hdr + 16, (uint64_t)ctrl_clen);
    write_le64(hdr + 24, (uint64_t)diff_clen);
    write_le64(hdr + 32, (uint64_t)extra_clen);

    FILE* fp = fopen(patch_path, "wb");
    if (!fp) {
        fprintf(stderr, "无法写入补丁 %s: %s\n", patch_path, strerror(errno));
        free(ctrl_comp); free(diff_comp); free(extra_comp);
        goto fail;
    }
    int write_ok =
        fwrite(hdr, 1, sizeof(hdr), fp) == sizeof(hdr) &&
        fwrite(ctrl_comp, 1, ctrl_clen, fp) == ctrl_clen &&
        fwrite(diff_comp, 1, diff_clen, fp) == diff_clen &&
        fwrite(extra_comp, 1, extra_clen, fp) == extra_clen &&
        fclose(fp) == 0;

    size_t total_patch = sizeof(hdr) + ctrl_clen + diff_clen + extra_clen;
    free(ctrl_comp);
    free(diff_comp);
    free(extra_comp);
    if (!write_ok) {
        fprintf(stderr, "写入补丁文件失败\n");
        goto fail;
    }

    // 强制端到端还原自检：调用同源 qqcar_apply_patch 逐字节验证与 new.apk 100% 一致
    char verify_path[1024];
    snprintf(verify_path, sizeof(verify_path), "%s.verify.tmp", patch_path);
    char err_buf[256] = {0};
    if (qqcar_apply_patch(old_path, patch_path, verify_path, err_buf, sizeof(err_buf)) != 0) {
        fprintf(stderr, "补丁自检还原失败: %s\n", err_buf);
        unlink(verify_path);
        unlink(patch_path);
        goto fail;
    }

    int64_t ver_size = 0;
    uint8_t* ver_buf = read_entire_file(verify_path, &ver_size);
    unlink(verify_path);
    if (!ver_buf || ver_size != newsize || memcmp(ver_buf, newb, (size_t)newsize) != 0) {
        fprintf(stderr, "补丁自检字节不一致！已删除损坏补丁\n");
        free(ver_buf);
        unlink(patch_path);
        goto fail;
    }
    free(ver_buf);

    double ratio = newsize > 0 ? (100.0 * (double)total_patch / (double)newsize) : 0.0;
    printf(
        "OK: patch=%zu B (%.2f%% of %lld B) | ctrl=%zu B, diff=%zu B, extra=%zu B | byte-for-byte verified\n",
        total_patch,
        ratio,
        (long long)newsize,
        ctrl_clen,
        diff_clen,
        extra_clen
    );

    free(ctrl_raw.data);
    free(diff_raw.data);
    free(extra_raw.data);
    free(oldb);
    free(newb);
    return 0;

oom:
    fprintf(stderr, "内存不足\n");
fail:
    free(I);
    free(ctrl_raw.data);
    free(diff_raw.data);
    free(extra_raw.data);
    free(oldb);
    free(newb);
    return 1;
}

static int cmd_patch(const char* old_path, const char* patch_path, const char* out_path) {
    char err_buf[256] = {0};
    if (qqcar_apply_patch(old_path, patch_path, out_path, err_buf, sizeof(err_buf)) != 0) {
        fprintf(stderr, "PATCH FAILED: %s\n", err_buf);
        return 1;
    }
    printf("PATCH OK: %s\n", out_path);
    return 0;
}

int main(int argc, char** argv) {
    if (argc == 5 && strcmp(argv[1], "diff") == 0) {
        return cmd_diff(argv[2], argv[3], argv[4]);
    }
    if (argc == 5 && strcmp(argv[1], "patch") == 0) {
        return cmd_patch(argv[2], argv[3], argv[4]);
    }
    fprintf(stderr, "Usage:\n  %s diff  <old.apk> <new.apk> <out.qqpatch>\n  %s patch <old.apk> <in.qqpatch> <out.apk>\n", argv[0], argv[0]);
    return 2;
}

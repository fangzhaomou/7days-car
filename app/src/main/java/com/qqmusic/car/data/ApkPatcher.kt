package com.qqmusic.car.data

import java.io.File

/**
 * 原生流式 APK 二进制差分还原桥接（复用 libqqcar_saf.so + Android 系统 libz.so）。
 *
 * 特点：
 * - 零常驻内存与 CPU 损耗：仅在点击增量升级时按需调用一次；
 * - 极低临时内存：旧 APK 走只读 mmap，新 APK 走 64 KB 流式块写出，堆峰值约 256 KB；
 * - 严格安全校验：头部魔数、分段长度、边界与 zlib 完整性全检，任意异常均清理残片并返回错误，
 *   由上层 AppUpdater 自动回退全量下载。
 */
object ApkPatcher {
    @Volatile
    private var loaded: Boolean = false

    @Volatile
    private var loadAttempted: Boolean = false

    val isAvailable: Boolean
        get() {
            if (!loadAttempted) {
                synchronized(this) {
                    if (!loadAttempted) {
                        loadAttempted = true
                        loaded = runCatching {
                            System.loadLibrary("qqcar_saf")
                            true
                        }.getOrDefault(false)
                    }
                }
            }
            return loaded
        }

    fun applyPatch(oldApk: File, patchFile: File, outApk: File): Result<Unit> {
        return runCatching {
            if (!isAvailable) error("原生补丁引擎不可用")
            if (!oldApk.isFile || !oldApk.canRead()) error("无法读取当前已安装旧包")
            if (!patchFile.isFile || !patchFile.canRead()) error("补丁文件不存在或不可读")
            outApk.parentFile?.mkdirs()
            if (outApk.exists()) outApk.delete()

            val err = nativeApplyPatch(
                oldApk.absolutePath,
                patchFile.absolutePath,
                outApk.absolutePath,
            )
            if (err != null) {
                runCatching { outApk.delete() }
                error(err)
            }
            if (!outApk.isFile || outApk.length() <= 0L) {
                runCatching { outApk.delete() }
                error("合成后的安装包为空")
            }
        }
    }

    @JvmStatic
    private external fun nativeApplyPatch(
        oldPath: String,
        patchPath: String,
        outPath: String,
    ): String?
}

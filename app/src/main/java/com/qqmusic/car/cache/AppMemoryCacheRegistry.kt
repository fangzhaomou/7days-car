package com.qqmusic.car.cache

import android.content.ComponentCallbacks2
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicLong

/**
 * 进程级统一内存缓存治理注册表：
 * - 将分散在封面取色、封面墙 HARDWARE 纹理、黑胶预合成、歌词 LRU、同版本替换等模块的内存缓存集中管控；
 * - 响应 Application.onTrimMemory / onLowMemory 分级缩容，杜绝低内存 OOM；
 * - 与设置页「清理封面缓存 / 一键清理全部缓存」联动，彻底消除孤岛幽灵内存；
 * - 每次注册返回显式注销句柄，并支持多宿主独立实例并存而不互盖。
 */
object AppMemoryCacheRegistry {

    private data class CacheEntry(
        val id: Long,
        val name: String,
        val isImageCache: Boolean,
        val trimToFraction: (fraction: Float) -> Unit,
        val clearAll: () -> Unit,
    )

    private val nextId = AtomicLong(0L)
    private val entries = CopyOnWriteArrayList<CacheEntry>()

    fun register(
        name: String,
        isImageCache: Boolean,
        trimToFraction: (Float) -> Unit,
        clearAll: () -> Unit,
        uniquePerRegistration: Boolean = false,
    ): () -> Unit {
        val id = nextId.incrementAndGet()
        if (!uniquePerRegistration) {
            entries.removeAll { it.name == name }
        }
        entries.add(CacheEntry(id, name, isImageCache, trimToFraction, clearAll))
        return {
            entries.removeAll { it.id == id }
        }
    }

    fun clearImageCaches() {
        entries.forEach { entry ->
            if (entry.isImageCache) {
                runCatching { entry.clearAll() }
            }
        }
    }

    fun clearAll() {
        entries.forEach { entry ->
            runCatching { entry.clearAll() }
        }
    }

    @Suppress("DEPRECATION")
    fun trimForLevel(level: Int) {
        when {
            level >= ComponentCallbacks2.TRIM_MEMORY_COMPLETE -> clearAll()
            level >= ComponentCallbacks2.TRIM_MEMORY_MODERATE -> {
                entries.forEach { entry ->
                    runCatching {
                        if (entry.isImageCache) entry.clearAll() else entry.trimToFraction(0.25f)
                    }
                }
            }
            level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL -> {
                entries.forEach { entry ->
                    runCatching { entry.trimToFraction(0.25f) }
                }
            }
            level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW ||
                level == ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN -> {
                entries.forEach { entry ->
                    runCatching { entry.trimToFraction(0.5f) }
                }
            }
        }
    }
}

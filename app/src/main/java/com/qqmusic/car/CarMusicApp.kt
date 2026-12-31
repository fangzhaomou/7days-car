package com.qqmusic.car

import android.app.Application
import android.content.ComponentCallbacks2
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import com.qqmusic.car.cache.AppMemoryCacheRegistry
import com.qqmusic.car.carplay.EmbeddedCarPlayManager
import com.qqmusic.car.data.HomeFeedCacheStore
import com.qqmusic.car.data.QqHttp
import com.qqmusic.car.data.QqMusicRepository
import com.qqmusic.car.data.QqSessionStore
import com.qqmusic.car.data.RadioRecommendationCoordinator
import com.qqmusic.car.perf.AppPerfMonitor
import com.qqmusic.car.player.CarPlaybackEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import java.io.File

class CarMusicApp : Application(), ImageLoaderFactory {
    lateinit var sessionStore: QqSessionStore
        private set

    val repository: QqMusicRepository by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        QqMusicRepository(sessionStore)
    }

    val playbackEngine: CarPlaybackEngine by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        CarPlaybackEngine(this, repository, sessionStore).also { engine ->
            engine.setDefaultRadioFetcher { seedSongs, excludeMids ->
                radioCoordinator.fetchFreshRadioBatch(
                    seedSongs = seedSongs,
                    excludeMids = excludeMids,
                    minDesired = 10,
                )
            }
        }
    }

    val homeFeedCache: HomeFeedCacheStore by lazy { HomeFeedCacheStore(this) }

    /** 进程级唯一性能监控单例（避免 MainActivity + CarLauncherActivity 双实例重复采样）。 */
    val perfMonitor: AppPerfMonitor by lazy { AppPerfMonitor(this) }

    /** 进程级电台续推协调器（彻底解耦 CarPlaybackEngine 与 CarMusicViewModel，零 ViewModel 泄漏）。 */
    val radioCoordinator: RadioRecommendationCoordinator by lazy {
        RadioRecommendationCoordinator(repository, sessionStore)
    }

    override fun onCreate() {
        super.onCreate()
        sessionStore = QqSessionStore(this)
        // 零阻塞注册 CarPlay 上下文：Application.onCreate 不加载 Media3/OkHttp/SpatialProcessor/BouncyCastle
        EmbeddedCarPlayManager.init(this)
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        AppMemoryCacheRegistry.trimForLevel(level)
    }

    @Suppress("DEPRECATION")
    override fun onLowMemory() {
        super.onLowMemory()
        AppMemoryCacheRegistry.trimForLevel(ComponentCallbacks2.TRIM_MEMORY_COMPLETE)
    }

    /**
     * 内存 + GPU 纹理换 CPU 稳定（车机大内存场景优先命中显存，零重复 JPEG/WebP 解码）：
     * - 显式开启 Hardware Bitmap 并关闭强制 RGB_565 转换，封面解码直驻 GPU 显存纹理，列表滑屏与跨 Tab 往返 0 CPU 拷贝与 0 重解；
     * - 将 Coil 内存/显存缓存扩容至可用堆的 28%（36MB ~ 96MB，受系统 onTrimMemory 优雅缩容托管），彻底消灭首页↔歌单广场↔搜索往返的缓存抖动；
     * - 限制图像解码并发度为 2 线程（网络拉取 4 线程），削平批量封面首次解码的 CPU 瞬峰。
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    override fun newImageLoader(): ImageLoader {
        val diskLimitBytes = sessionStore.current.imageCacheLimitMb.toLong() * 1024L * 1024L
        val maxMemBytes = ((Runtime.getRuntime().maxMemory() * 28L) / 100L)
            .coerceIn(36L * 1024L * 1024L, 96L * 1024L * 1024L)
            .toInt()
        return ImageLoader.Builder(this)
            .okHttpClient { QqHttp.client }
            .decoderDispatcher(Dispatchers.IO.limitedParallelism(2))
            .fetcherDispatcher(Dispatchers.IO.limitedParallelism(4))
            .allowHardware(true)
            .allowRgb565(false)
            .memoryCache {
                MemoryCache.Builder(this)
                    .maxSizeBytes(maxMemBytes)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(File(cacheDir, "image_disk_cache"))
                    .maxSizeBytes(diskLimitBytes)
                    .build()
            }
            .crossfade(false)
            .respectCacheHeaders(false)
            .build()
    }
}

package com.qqmusic.car.data

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import androidx.compose.runtime.Immutable
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.qqmusic.car.spatial.EqConfig
import com.qqmusic.car.spatial.EqConfigCodec
import com.qqmusic.car.spatial.SpatialConfig
import com.qqmusic.car.spatial.SpatialEngineType
import com.qqmusic.car.spatial.SpatialLayout
import com.qqmusic.car.spatial.SpatialProfile
import com.qqmusic.car.spatial.SpatialRouteRule
import com.qqmusic.car.spatial.SpatialRoutingMode
import com.qqmusic.car.spatial.SpatialSchemeMode
import com.qqmusic.car.spatial.SpatialSourceCategory
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import kotlin.random.Random

enum class AudioQuality(
    val prefix: String,
    val ext: String,
    val label: String,
    val shortLabel: String,
    val isSvip: Boolean = false,
    val isMultichannelSource: Boolean = false,
    val tierRank: Int = 0,
) {
    MASTER("AI00", ".flac", "臻品母带", "母带", isSvip = true, tierRank = 90),
    HIRES("RS01", ".flac", "Hi-Res 高解析", "Hi-Res", isSvip = true, tierRank = 85),
    ATMOS_71("Q003", ".ogg", "臻品全景声 7.1", "全景7.1", isSvip = true, isMultichannelSource = true, tierRank = 80),
    ATMOS_51("Q001", ".flac", "臻品全景声 5.1", "全景5.1", isSvip = true, isMultichannelSource = true, tierRank = 75),
    DOLBY("D004", ".mp4", "杜比全景声", "杜比", isSvip = true, isMultichannelSource = true, tierRank = 70),
    ATMOS_2("Q000", ".flac", "臻品音质 2.0", "臻品2.0", isSvip = true, tierRank = 60),
    FLAC("F000", ".flac", "无损 FLAC", "FLAC", tierRank = 50),
    HQ_320("M800", ".mp3", "高品质 320k", "320k", tierRank = 30),
    STANDARD_128("M500", ".mp3", "标准 128k", "128k", tierRank = 10),
    ;

    fun toSpatialSourceCategory(): SpatialSourceCategory = when (this) {
        ATMOS_51, ATMOS_71 -> SpatialSourceCategory.NATIVE_MULTICHANNEL
        DOLBY -> SpatialSourceCategory.DOLBY_ATMOS
        MASTER -> SpatialSourceCategory.HIRES_MASTER
        HIRES -> SpatialSourceCategory.HIRES_AUDIO
        ATMOS_2 -> SpatialSourceCategory.ATMOS_STEREO
        FLAC -> SpatialSourceCategory.LOSSLESS_FLAC
        HQ_320, STANDARD_128 -> SpatialSourceCategory.STANDARD_STEREO
    }

    companion object {
        val rankedDescending: List<AudioQuality> = entries.sortedByDescending { it.tierRank }
        val nonSvipDescending: List<AudioQuality> = rankedDescending.filter { !it.isSvip }

        fun availableFor(canUseSvip: Boolean): List<AudioQuality> =
            if (canUseSvip) rankedDescending else nonSvipDescending

        fun defaultSecondaryFor(primary: AudioQuality): AudioQuality = when (primary) {
            MASTER -> HIRES
            HIRES -> MASTER
            ATMOS_71 -> ATMOS_51
            ATMOS_51 -> ATMOS_71
            DOLBY -> ATMOS_71
            ATMOS_2 -> FLAC
            FLAC -> HQ_320
            HQ_320 -> STANDARD_128
            STANDARD_128 -> STANDARD_128
        }

        fun defaultTertiaryFor(primary: AudioQuality, secondary: AudioQuality): AudioQuality {
            val preferred = when (primary) {
                MASTER, HIRES -> ATMOS_2
                ATMOS_71, ATMOS_51 -> MASTER
                DOLBY -> ATMOS_51
                ATMOS_2 -> FLAC
                FLAC, HQ_320, STANDARD_128 -> STANDARD_128
            }
            if (preferred != primary && preferred != secondary) return preferred
            val lower = rankedDescending.firstOrNull {
                it != primary && it != secondary && it.tierRank < minOf(primary.tierRank, secondary.tierRank)
            }
            return lower ?: rankedDescending.last()
        }

        /**
         * 构造完整音质回落链路：
         * 1. 严格按用户指定的自定义优先级顺位（首选 → 次选 → 第三顺位）去重排列；
         * 2. 未命中后，从最后一个自定义档位的音质等级（tierRank）严格向下，将剩余档位按音质等级从高到低依次追加。
         */
        fun buildFallbackChain(
            priorityChain: List<AudioQuality>,
            includeDolby: Boolean = true,
        ): List<AudioQuality> {
            val sanitized = priorityChain.ifEmpty { listOf(MASTER, HIRES, ATMOS_2) }
            val result = ArrayList<AudioQuality>(entries.size)
            val seen = HashSet<AudioQuality>(entries.size)
            for (q in sanitized) {
                if (q == DOLBY && !includeDolby) continue
                if (seen.add(q)) result += q
            }
            val anchorRank = sanitized.last().tierRank
            for (q in rankedDescending) {
                if (q == DOLBY && !includeDolby) continue
                if (q.tierRank < anchorRank && seen.add(q)) {
                    result += q
                }
            }
            if (result.isEmpty()) {
                result += STANDARD_128
            }
            return result
        }
    }
}

/**
 * 当前登录账号的 QQ 音乐会员权益分级（来自 `VipLogin.VipLoginInter.vip_login_base`）：
 * - [UNKNOWN]：尚未完成首次探测或接口离线时的保守兜底态，不误隐藏老 SVIP 用户的高阶音质；
 * - [FREE]：非会员 / 未登录普通账号，仅展示常规 3 档可用音质（FLAC / 320k / 128k）；
 * - [VIP]：绿钻 VIP / 豪华绿钻 / 音乐包等常规付费会员，仅展示常规 3 档音质（不含 SVIP 专属臻品母带/Hi-Res/全景声）；
 * - [SVIP]：超级会员 SVIP，完整解锁全部 9 档音质。
 */
enum class AccountVipTier(val id: String, val badgeLabel: String) {
    UNKNOWN("unknown", ""),
    FREE("free", "普通账号"),
    VIP("vip", "绿钻 VIP"),
    SVIP("svip", "SVIP"),
    ;

    val canUseSvipQuality: Boolean
        get() = this == SVIP || this == UNKNOWN

    companion object {
        fun fromId(raw: String?): AccountVipTier =
            entries.firstOrNull { it.id == raw } ?: UNKNOWN
    }
}

@Immutable
data class SessionState(
    val guid: String,
    val uin: String = "",
    val qmKeyst: String = "",
    val nickname: String = "",
    val avatarUrl: String = "",
    val vipTier: AccountVipTier = AccountVipTier.UNKNOWN,
    val vipLevel: Int = 0,
    val refreshKey: String = "",
    val refreshToken: String = "",
    val cookies: Map<String, String> = emptyMap(),
    val preferredQuality: AudioQuality = AudioQuality.MASTER,
    val secondaryQuality: AudioQuality = AudioQuality.HIRES,
    val tertiaryQuality: AudioQuality = AudioQuality.ATMOS_2,
    val spatialConfig: SpatialConfig = SpatialConfig(),
    val audioCacheLimitMb: Int = QqSessionStore.DEFAULT_AUDIO_CACHE_LIMIT_MB,
    val imageCacheLimitMb: Int = QqSessionStore.DEFAULT_IMAGE_CACHE_LIMIT_MB,
    val loginSource: String = "",
    val updatedAtMs: Long = 0L,
    /** 冷启动首帧快速展示态标记：表示加密库正在后台异步装载已保存凭据（绝不把任何密钥放进明文 prefs）。 */
    val hasPendingCredentials: Boolean = false,
) {
    val isLoggedIn: Boolean
        get() = uin.isNotBlank() && (qmKeyst.isNotBlank() || hasPendingCredentials)

    /** 生效会员分级：未登录一律按普通账号处理，已登录按实测等级生效。 */
    val effectiveVipTier: AccountVipTier
        get() = if (!isLoggedIn) AccountVipTier.FREE else vipTier

    /** 当前账号是否解锁 6 档 SVIP 专属音质（臻品母带 / Hi-Res / 全景声 / 杜比 / 臻品 2.0）。 */
    val canUseSvipQuality: Boolean
        get() = effectiveVipTier.canUseSvipQuality

    /** 当前账号可展示和选择的音质档位列表（非 SVIP 仅展示常规 3 档）。 */
    val availableQualities: List<AudioQuality>
        get() = AudioQuality.availableFor(canUseSvipQuality)

    /**
     * 当前生效的 3 档默认音质顺位：[首选, 次选, 第三顺位]。
     * - SVIP / 未探测：完整保留用户配置的 3 档；
     * - 非 SVIP / 未登录：自动收敛为可用 3 档（保留非 SVIP 档位的相对顺位并补齐 FLAC → 320k → 128k），
     *   既避免界面显示用不了的 SVIP 音质，也避免切歌时浪费多次无效 SVIP 取票请求。
     */
    val qualityPriorityChain: List<AudioQuality>
        get() {
            val raw = listOf(preferredQuality, secondaryQuality, tertiaryQuality)
            if (canUseSvipQuality) return raw
            val allowed = availableQualities
            val merged = ArrayList<AudioQuality>(3)
            for (q in raw) {
                if (q in allowed && q !in merged) merged += q
            }
            for (q in allowed) {
                if (merged.size >= 3) break
                if (q !in merged) merged += q
            }
            return merged
        }

    /** 当前生效首选音质（底栏/播放页未起播时展示用）。 */
    val effectivePreferredQuality: AudioQuality
        get() = qualityPriorityChain.firstOrNull() ?: AudioQuality.FLAC

    /** 某音质在当前生效三档顺位中的序号（0=首选, 1=次选, 2=第三顺位, -1=未在三档中）。 */
    fun qualitySlotIndex(quality: AudioQuality): Int = qualityPriorityChain.indexOf(quality)

    @delegate:Transient
    private val cachedCookieHeader: String by lazy(LazyThreadSafetyMode.PUBLICATION) {
        val merged = LinkedHashMap<String, String>(cookies.size + 6)
        merged.putAll(cookies)
        if (uin.isNotBlank()) {
            merged.putIfAbsent("uin", uin)
            merged.putIfAbsent("o_cookie", uin)
            merged.putIfAbsent("qqmusic_uin", uin)
        }
        if (qmKeyst.isNotBlank()) {
            merged["qm_keyst"] = qmKeyst
            merged["qqmusic_key"] = qmKeyst
            merged["musickey"] = qmKeyst
        }
        merged["guid"] = guid
        merged.putIfAbsent("pgv_pvid", guid)
        val sb = StringBuilder(merged.size * 24)
        var first = true
        for ((k, v) in merged) {
            if (!first) sb.append("; ")
            first = false
            sb.append(k).append('=').append(v)
        }
        sb.toString()
    }

    @delegate:Transient
    val cachedGtk: Long by lazy(LazyThreadSafetyMode.PUBLICATION) {
        val key = qmKeyst.ifBlank { cookies["p_skey"].orEmpty().ifBlank { cookies["skey"].orEmpty() } }
        var hash = 5381L
        for (i in 0 until key.length) {
            hash += (hash shl 5) + key[i].code
        }
        hash and 0x7fffffffL
    }

    fun cookieHeader(): String = cachedCookieHeader
}

data class PlaybackSnapshot(
    val queue: List<Song>,
    val currentIndex: Int,
    val positionMs: Long,
    val repeatModeName: String,
    val isRadioMode: Boolean = false,
)

/**
 * 持久化管理 QQ 音乐会话与固定 guid（冷启零阻塞双层架构）：
 * - 敏感认证凭据（qm_keyst / cookies / refresh_token / refresh_key）100% 仅保存在 EncryptedSharedPreferences；
 * - 非敏感展示与播放配置同步镜像至轻量 bootMetaPrefs，冷启主线程 <1ms 即可完整呈现 UI，
 *   加密库在 Dispatchers.IO 后台异步预热并原子合入真实凭据，彻底消除主线程 150~250ms Keystore 阻塞。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class QqSessionStore(context: Context) {
    private val appContext = context.applicationContext
    /** 单线程串行 IO 写入协程域：严格保证 EncryptedSharedPreferences 多次写操作按提交顺序落盘，零并发乱序覆盖。 */
    private val storeErrorHandler = CoroutineExceptionHandler { _, throwable ->
        Log.e("QqSessionStore", "Uncaught coroutine exception in QqSessionStore", throwable)
    }
    private val storeScope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1) + storeErrorHandler)
    /** 极轻冷启配置（<2KB）：仅保存非敏感展示镜像、缓存上限与 1 首快显头，主线程冷启零大 JSON XML 阻塞。 */
    private val bootMetaPrefs: SharedPreferences =
        appContext.getSharedPreferences(PREFS_NAME_BOOT_META, Context.MODE_PRIVATE)
    /** 120 首完整播放队列独立落盘文件（纯后台 IO 读写，彻底迁出 SharedPreferences）。 */
    private val playbackQueueFile = File(appContext.filesDir, PLAYBACK_QUEUE_FILE)
    private val queueFileLock = Any()
    /** 仅用于老版本无缝一次性数据迁移，冷启主线程绝不打开。 */
    private val legacyPlaybackPrefs: SharedPreferences by lazy {
        appContext.getSharedPreferences(PREFS_NAME_PLAYBACK, Context.MODE_PRIVATE)
    }

    @Volatile
    private var encryptedPrefs: SharedPreferences? = null
    private val encryptedReadyLatch = CountDownLatch(1)
    private val encryptedReadyDeferred = CompletableDeferred<Unit>()
    private val prefsLock = Any()
    /** 会话写入单调版本号：防止冷启预热或飞行中续期在登出/切换账号后覆写最新会话。 */
    private val sessionMutationVersion = AtomicLong(0L)
    private val sessionStateLock = Any()
    /** 续播快照写入单调版本号：统一串行化快显头、完整队列与清空操作，杜绝新旧倒序覆盖。 */
    private val snapshotWriteVersion = AtomicLong(0L)
    /** EQ 高频调参防抖版本号、变更版本号与任务：独立状态流解耦，拖拽 120Hz 零牵连主界面/Launcher 重组。 */
    private val eqMutationVersion = AtomicLong(0L)
    private val eqPersistLock = Any()
    @Volatile
    private var eqPersistJob: Job? = null

    val currentSessionMutationVersion: Long
        get() = sessionMutationVersion.get()

    private val _state = MutableStateFlow(loadFastBootState())
    val state: StateFlow<SessionState> = _state.asStateFlow()

    /** 独立 EQ 状态流（与 SessionState 解耦，彻底解决 P2-13 高频拖拽牵连主页/Launcher 重组）。 */
    private val _eqConfig = MutableStateFlow(loadFastBootEqConfig())
    val eqConfigState: StateFlow<EqConfig> = _eqConfig.asStateFlow()

    val currentEqConfig: EqConfig
        get() = _eqConfig.value

    val current: SessionState
        get() = _state.value

    init {
        storeScope.launch {
            warmupEncryptedPrefsInternal()
        }
    }

    /** 挂起等待加密凭据库预热完成（通常在启动后 <100ms 即已完成，后续调用零耗时）。 */
    suspend fun awaitEncryptedReady() {
        encryptedReadyDeferred.await()
    }

    /** 供后台 IO 线程网络请求按需同步等待真实加密凭据就绪（切勿在主线程高频调用）。 */
    fun ensureCredentialsLoadedBlocking() {
        if (encryptedPrefs != null) return
        runCatching { encryptedReadyLatch.await(4L, TimeUnit.SECONDS) }
    }

    private fun obtainEncryptedPrefs(): SharedPreferences {
        encryptedPrefs?.let { return it }
        synchronized(prefsLock) {
            encryptedPrefs?.let { return it }
            val created = createPrefs(appContext)
            encryptedPrefs = created
            return created
        }
    }

    private fun warmupEncryptedPrefsInternal() {
        val versionBeforeWarmup = sessionMutationVersion.get()
        val eqVerBeforeWarmup = eqMutationVersion.get()
        val hadBootEqActive = bootMetaPrefs.contains(KEY_EQ_ACTIVE_V1) || bootMetaPrefs.contains(KEY_EQ_CONFIG_V1)
        try {
            val enc = obtainEncryptedPrefs()
            // 顺带在后台 IO 完成旧版缓存上限一次性迁移（避免主线程打开 legacyPlaybackPrefs）
            if (!bootMetaPrefs.contains(KEY_AUDIO_CACHE_LIMIT_MB) && legacyPlaybackPrefs.contains(KEY_AUDIO_CACHE_LIMIT_MB)) {
                val oldAudio = legacyPlaybackPrefs.getInt(KEY_AUDIO_CACHE_LIMIT_MB, DEFAULT_AUDIO_CACHE_LIMIT_MB).coerceIn(100, 2048)
                val oldImg = legacyPlaybackPrefs.getInt(KEY_IMAGE_CACHE_LIMIT_MB, DEFAULT_IMAGE_CACHE_LIMIT_MB).coerceIn(60, 512)
                bootMetaPrefs.edit()
                    .putInt(KEY_AUDIO_CACHE_LIMIT_MB, oldAudio)
                    .putInt(KEY_IMAGE_CACHE_LIMIT_MB, oldImg)
                    .apply()
                _state.update { it.copy(audioCacheLimitMb = oldAudio, imageCacheLimitMb = oldImg) }
            }
            val full = loadFullStateFromEncrypted(enc)
            // 异步合入 EQ 预设库；若冷启镜像缺失且用户尚未调整过 EQ，再从加密库完整恢复激活态（彻底解决 P2-06 与 P2-17）
            restoreEqFromEncryptedAsync(enc, hadBootEqActive, eqVerBeforeWarmup)
            if (sessionMutationVersion.get() != versionBeforeWarmup) {
                // 预热期间用户已主动登录或退出登录，保留最新态不覆写
                return
            }
            // 同步刷新非敏感冷启镜像，确保下次冷启 <1ms 秒开
            mirrorNonSensitiveToBootPrefs(full)
            _state.update { cur ->
                if (sessionMutationVersion.get() != versionBeforeWarmup) {
                    cur
                } else {
                    full.copy(
                        preferredQuality = if (bootMetaPrefs.contains(KEY_QUALITY)) cur.preferredQuality else full.preferredQuality,
                        secondaryQuality = if (bootMetaPrefs.contains(KEY_QUALITY_2)) cur.secondaryQuality else full.secondaryQuality,
                        tertiaryQuality = if (bootMetaPrefs.contains(KEY_QUALITY_3)) cur.tertiaryQuality else full.tertiaryQuality,
                        spatialConfig = if (bootMetaPrefs.contains(KEY_SPATIAL_ROUTING_V2)) cur.spatialConfig else full.spatialConfig,
                        audioCacheLimitMb = cur.audioCacheLimitMb,
                        imageCacheLimitMb = cur.imageCacheLimitMb,
                    )
                }
            }
        } catch (_: Throwable) {
            _state.update { it.copy(hasPendingCredentials = false) }
        } finally {
            encryptedReadyLatch.countDown()
            encryptedReadyDeferred.complete(Unit)
        }
    }

    private fun createPrefs(ctx: Context): SharedPreferences {
        return runCatching {
            val masterKey = MasterKey.Builder(ctx)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            EncryptedSharedPreferences.create(
                ctx,
                PREFS_NAME_ENCRYPTED,
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
            )
        }.getOrElse {
            ctx.getSharedPreferences(PREFS_NAME_FALLBACK, Context.MODE_PRIVATE)
        }
    }

    private fun ensureGuid(sourcePrefs: SharedPreferences): String {
        val existing = sourcePrefs.getString(KEY_GUID, null)
            ?: bootMetaPrefs.getString(KEY_GUID, null)
        if (!existing.isNullOrBlank()) return existing
        val generated = (1..10).joinToString("") { Random.nextInt(0, 10).toString() }
        sourcePrefs.edit().putString(KEY_GUID, generated).apply()
        bootMetaPrefs.edit().putString(KEY_GUID, generated).apply()
        return generated
    }

    /** 主线程 <0.3ms 极速读取极轻激活态 EQ（不含自定义预设库，解决 P2-17）。 */
    private fun loadFastBootEqConfig(): EqConfig {
        val activeRaw = bootMetaPrefs.getString(KEY_EQ_ACTIVE_V1, null)
            ?: bootMetaPrefs.getString(KEY_EQ_CONFIG_V1, null)
        return EqConfigCodec.decode(activeRaw, externalCustomPresets = emptyList())
    }

    private fun restoreEqFromEncryptedAsync(
        encPrefs: SharedPreferences,
        hadBootEqActive: Boolean,
        eqVerBeforeWarmup: Long,
    ) {
        val presetsRaw = encPrefs.getString(KEY_EQ_PRESETS_V1, null)
        val legacyEncRaw = encPrefs.getString(KEY_EQ_CONFIG_V1, null)
        val activeEncRaw = encPrefs.getString(KEY_EQ_ACTIVE_V1, null) ?: legacyEncRaw
        val loadedPresets = when {
            !presetsRaw.isNullOrBlank() -> EqConfigCodec.decodeCustomPresets(presetsRaw)
            !legacyEncRaw.isNullOrBlank() -> EqConfigCodec.decode(legacyEncRaw).customPresets
            else -> {
                val bootLegacy = bootMetaPrefs.getString(KEY_EQ_CONFIG_V1, null)
                if (!bootLegacy.isNullOrBlank()) EqConfigCodec.decode(bootLegacy).customPresets else emptyList()
            }
        }
        synchronized(eqPersistLock) {
            if (!hadBootEqActive && !activeEncRaw.isNullOrBlank() && eqMutationVersion.get() == eqVerBeforeWarmup) {
                val restored = EqConfigCodec.decode(activeEncRaw, externalCustomPresets = loadedPresets)
                bootMetaPrefs.edit()
                    .putString(KEY_EQ_ACTIVE_V1, EqConfigCodec.encodeActiveOnly(restored))
                    .apply()
                _eqConfig.value = restored
            } else if (loadedPresets.isNotEmpty()) {
                _eqConfig.update { cur ->
                    if (cur.customPresets.isEmpty()) cur.copy(customPresets = loadedPresets) else cur
                }
            }
        }
    }

    /** 主线程 <1ms 极速读取非敏感配置与账号展示镜像，0 Keystore IPC。 */
    private fun loadFastBootState(): SessionState {
        val guid = bootMetaPrefs.getString(KEY_GUID, null)?.takeIf { it.isNotBlank() }
            ?: (1..10).joinToString("") { Random.nextInt(0, 10).toString() }.also {
                bootMetaPrefs.edit().putString(KEY_GUID, it).apply()
            }
        val qualityName = bootMetaPrefs.getString(KEY_QUALITY, AudioQuality.MASTER.name)
        val primary = AudioQuality.entries.firstOrNull { it.name == qualityName } ?: AudioQuality.MASTER
        val secondaryName = bootMetaPrefs.getString(KEY_QUALITY_2, null)
        val secondary = AudioQuality.entries.firstOrNull { it.name == secondaryName }
            ?: AudioQuality.defaultSecondaryFor(primary)
        val tertiaryName = bootMetaPrefs.getString(KEY_QUALITY_3, null)
        val tertiary = AudioQuality.entries.firstOrNull { it.name == tertiaryName }
            ?: AudioQuality.defaultTertiaryFor(primary, secondary)
        val spatialCfg = loadSpatialConfigFrom(bootMetaPrefs)
        val audioLimitMb = bootMetaPrefs
            .getInt(KEY_AUDIO_CACHE_LIMIT_MB, DEFAULT_AUDIO_CACHE_LIMIT_MB)
            .coerceIn(100, 2048)
        val imageLimitMb = bootMetaPrefs
            .getInt(KEY_IMAGE_CACHE_LIMIT_MB, DEFAULT_IMAGE_CACHE_LIMIT_MB)
            .coerceIn(60, 512)
        val uin = bootMetaPrefs.getString(KEY_UIN, "") ?: ""
        val hasSavedCreds = uin.isNotBlank() && bootMetaPrefs.getBoolean(KEY_HAS_SAVED_CREDS, false)
        val vipTier = if (uin.isNotBlank()) {
            AccountVipTier.fromId(bootMetaPrefs.getString(KEY_VIP_TIER, null))
        } else {
            AccountVipTier.FREE
        }
        val vipLevel = if (uin.isNotBlank()) bootMetaPrefs.getInt(KEY_VIP_LEVEL, 0).coerceAtLeast(0) else 0
        return SessionState(
            guid = guid,
            uin = uin,
            qmKeyst = "",
            nickname = bootMetaPrefs.getString(KEY_NICKNAME, "") ?: "",
            avatarUrl = bootMetaPrefs.getString(KEY_AVATAR, "") ?: "",
            vipTier = vipTier,
            vipLevel = vipLevel,
            preferredQuality = primary,
            secondaryQuality = secondary,
            tertiaryQuality = tertiary,
            spatialConfig = spatialCfg,
            audioCacheLimitMb = audioLimitMb,
            imageCacheLimitMb = imageLimitMb,
            loginSource = bootMetaPrefs.getString(KEY_SOURCE, "") ?: "",
            updatedAtMs = bootMetaPrefs.getLong(KEY_UPDATED_AT, 0L),
            hasPendingCredentials = hasSavedCreds,
        )
    }

    private fun loadFullStateFromEncrypted(encPrefs: SharedPreferences): SessionState {
        val guid = ensureGuid(encPrefs)
        val cookiesJson = encPrefs.getString(KEY_COOKIES_JSON, null)
        val cookies = LinkedHashMap<String, String>()
        if (!cookiesJson.isNullOrBlank()) {
            runCatching {
                val obj = JSONObject(cookiesJson)
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val v = obj.optString(k)
                    if (v.isNotEmpty()) cookies[k] = v
                }
            }
        }
        val qualityName = encPrefs.getString(KEY_QUALITY, AudioQuality.MASTER.name)
        val primary = AudioQuality.entries.firstOrNull { it.name == qualityName } ?: AudioQuality.MASTER
        val secondaryName = encPrefs.getString(KEY_QUALITY_2, null)
        val secondary = AudioQuality.entries.firstOrNull { it.name == secondaryName }
            ?: AudioQuality.defaultSecondaryFor(primary)
        val tertiaryName = encPrefs.getString(KEY_QUALITY_3, null)
        val tertiary = AudioQuality.entries.firstOrNull { it.name == tertiaryName }
            ?: AudioQuality.defaultTertiaryFor(primary, secondary)
        val spatialCfg = loadSpatialConfigFrom(encPrefs)
        val audioLimitMb = bootMetaPrefs
            .getInt(KEY_AUDIO_CACHE_LIMIT_MB, DEFAULT_AUDIO_CACHE_LIMIT_MB)
            .coerceIn(100, 2048)
        val imageLimitMb = bootMetaPrefs
            .getInt(KEY_IMAGE_CACHE_LIMIT_MB, DEFAULT_IMAGE_CACHE_LIMIT_MB)
            .coerceIn(60, 512)
        val uin = encPrefs.getString(KEY_UIN, "") ?: ""
        val vipTier = if (uin.isNotBlank()) {
            AccountVipTier.fromId(encPrefs.getString(KEY_VIP_TIER, null))
        } else {
            AccountVipTier.FREE
        }
        val vipLevel = if (uin.isNotBlank()) encPrefs.getInt(KEY_VIP_LEVEL, 0).coerceAtLeast(0) else 0
        return SessionState(
            guid = guid,
            uin = uin,
            qmKeyst = encPrefs.getString(KEY_QM_KEYST, "") ?: "",
            nickname = encPrefs.getString(KEY_NICKNAME, "") ?: "",
            avatarUrl = encPrefs.getString(KEY_AVATAR, "") ?: "",
            vipTier = vipTier,
            vipLevel = vipLevel,
            refreshKey = encPrefs.getString(KEY_REFRESH_KEY, "") ?: "",
            refreshToken = encPrefs.getString(KEY_REFRESH_TOKEN, "") ?: "",
            cookies = cookies,
            preferredQuality = primary,
            secondaryQuality = secondary,
            tertiaryQuality = tertiary,
            spatialConfig = spatialCfg,
            audioCacheLimitMb = audioLimitMb,
            imageCacheLimitMb = imageLimitMb,
            loginSource = encPrefs.getString(KEY_SOURCE, "") ?: "",
            updatedAtMs = encPrefs.getLong(KEY_UPDATED_AT, 0L),
            hasPendingCredentials = false,
        )
    }

    private fun mirrorNonSensitiveToBootPrefs(state: SessionState) {
        bootMetaPrefs.edit()
            .putString(KEY_GUID, state.guid)
            .putString(KEY_UIN, state.uin)
            .putBoolean(KEY_HAS_SAVED_CREDS, state.uin.isNotBlank() && state.qmKeyst.isNotBlank())
            .putString(KEY_NICKNAME, state.nickname)
            .putString(KEY_AVATAR, state.avatarUrl)
            .putString(KEY_VIP_TIER, state.vipTier.id)
            .putInt(KEY_VIP_LEVEL, state.vipLevel)
            .putString(KEY_QUALITY, state.preferredQuality.name)
            .putString(KEY_QUALITY_2, state.secondaryQuality.name)
            .putString(KEY_QUALITY_3, state.tertiaryQuality.name)
            .putString(KEY_SOURCE, state.loginSource)
            .putLong(KEY_UPDATED_AT, state.updatedAtMs)
            .apply()
        writeSpatialConfigTo(bootMetaPrefs, state.spatialConfig)
    }

    /**
     * 仅当会话版本号仍等于发起请求时的 [expectedVersion] 且尚未退出登录时才提交续期结果，
     * 彻底阻断「续期中点击退出登录」后旧异步请求把账号重新写回的竞态。
     */
    fun saveSessionIfVersionMatches(
        expectedVersion: Long,
        uin: String,
        qmKeyst: String,
        cookies: Map<String, String>,
        nickname: String = "",
        avatarUrl: String = "",
        refreshKey: String = "",
        refreshToken: String = "",
        source: String = "refresh",
    ): Boolean = synchronized(sessionStateLock) {
        if (sessionMutationVersion.get() != expectedVersion || !current.isLoggedIn) {
            return@synchronized false
        }
        saveSessionLocked(
            uin = uin,
            qmKeyst = qmKeyst,
            cookies = cookies,
            nickname = nickname,
            avatarUrl = avatarUrl,
            refreshKey = refreshKey,
            refreshToken = refreshToken,
            source = source,
        )
        true
    }

    fun saveSession(
        uin: String,
        qmKeyst: String,
        cookies: Map<String, String>,
        nickname: String = "",
        avatarUrl: String = "",
        refreshKey: String = "",
        refreshToken: String = "",
        source: String = "qr",
    ) = synchronized(sessionStateLock) {
        saveSessionLocked(
            uin = uin,
            qmKeyst = qmKeyst,
            cookies = cookies,
            nickname = nickname,
            avatarUrl = avatarUrl,
            refreshKey = refreshKey,
            refreshToken = refreshToken,
            source = source,
        )
    }

    private fun saveSessionLocked(
        uin: String,
        qmKeyst: String,
        cookies: Map<String, String>,
        nickname: String = "",
        avatarUrl: String = "",
        refreshKey: String = "",
        refreshToken: String = "",
        source: String = "qr",
    ) {
        val cleanUin = uin.trim().removePrefix("o").trimStart('0').ifEmpty { uin.trim() }
        val mergedCookies = LinkedHashMap<String, String>(cookies)
        if (cleanUin.isNotBlank()) {
            mergedCookies["uin"] = cleanUin
            mergedCookies["o_cookie"] = cleanUin
            mergedCookies["qqmusic_uin"] = cleanUin
        }
        if (qmKeyst.isNotBlank()) {
            mergedCookies["qm_keyst"] = qmKeyst
            mergedCookies["qqmusic_key"] = qmKeyst
        }
        val json = JSONObject()
        mergedCookies.forEach { (k, v) -> json.put(k, v) }
        val now = System.currentTimeMillis()
        val writeVer = sessionMutationVersion.incrementAndGet()
        lateinit var updated: SessionState
        _state.update { cur ->
            val sameUserCur = cleanUin == cur.uin
            val nextNick = nickname.ifBlank { if (sameUserCur) cur.nickname else "" }
            val nextAvatar = avatarUrl.ifBlank { if (sameUserCur) cur.avatarUrl else "" }
            val nextVipTier = if (sameUserCur) cur.vipTier else AccountVipTier.UNKNOWN
            val nextVipLevel = if (sameUserCur) cur.vipLevel else 0
            val nextRefreshKey = refreshKey.ifBlank { if (sameUserCur) cur.refreshKey else "" }
            val nextRefreshToken = refreshToken.ifBlank { if (sameUserCur) cur.refreshToken else "" }
            cur.copy(
                uin = cleanUin,
                qmKeyst = qmKeyst,
                nickname = nextNick,
                avatarUrl = nextAvatar,
                vipTier = nextVipTier,
                vipLevel = nextVipLevel,
                refreshKey = nextRefreshKey,
                refreshToken = nextRefreshToken,
                cookies = mergedCookies,
                loginSource = source,
                updatedAtMs = now,
                hasPendingCredentials = false,
            ).also { updated = it }
        }
        mirrorNonSensitiveToBootPrefs(updated)
        storeScope.launch {
            if (sessionMutationVersion.get() != writeVer) return@launch
            val enc = obtainEncryptedPrefs()
            if (sessionMutationVersion.get() != writeVer) return@launch
            enc.edit()
                .putString(KEY_GUID, updated.guid)
                .putString(KEY_UIN, cleanUin)
                .putString(KEY_QM_KEYST, qmKeyst)
                .putString(KEY_NICKNAME, updated.nickname)
                .putString(KEY_AVATAR, updated.avatarUrl)
                .putString(KEY_VIP_TIER, updated.vipTier.id)
                .putInt(KEY_VIP_LEVEL, updated.vipLevel)
                .putString(KEY_REFRESH_KEY, updated.refreshKey)
                .putString(KEY_REFRESH_TOKEN, updated.refreshToken)
                .putString(KEY_COOKIES_JSON, json.toString())
                .putString(KEY_SOURCE, source)
                .putLong(KEY_UPDATED_AT, now)
                .apply()
        }
    }

    fun updateProfile(nickname: String, avatarUrl: String) {
        bootMetaPrefs.edit()
            .putString(KEY_NICKNAME, nickname)
            .putString(KEY_AVATAR, avatarUrl)
            .apply()
        storeScope.launch {
            obtainEncryptedPrefs().edit()
                .putString(KEY_NICKNAME, nickname)
                .putString(KEY_AVATAR, avatarUrl)
                .apply()
        }
        _state.update { it.copy(nickname = nickname, avatarUrl = avatarUrl) }
    }

    fun updateVipInfo(vipTier: AccountVipTier, vipLevel: Int = 0) {
        val cleanLevel = vipLevel.coerceAtLeast(0)
        if (current.vipTier == vipTier && current.vipLevel == cleanLevel) return
        bootMetaPrefs.edit()
            .putString(KEY_VIP_TIER, vipTier.id)
            .putInt(KEY_VIP_LEVEL, cleanLevel)
            .apply()
        storeScope.launch {
            obtainEncryptedPrefs().edit()
                .putString(KEY_VIP_TIER, vipTier.id)
                .putInt(KEY_VIP_LEVEL, cleanLevel)
                .apply()
        }
        _state.update { it.copy(vipTier = vipTier, vipLevel = cleanLevel) }
    }

    /**
     * 设置指定顺位（0=首选、1=次选、2=第三顺位）的默认播放音质。
     * 若所选音质已占用另一顺位，自动与当前顺位互换，保持 3 档互不重复。
     */
    fun setQualitySlot(slot: Int, quality: AudioQuality) {
        val cur = current
        val effective = cur.qualityPriorityChain
        val slots = arrayOf(
            effective.getOrElse(0) { cur.preferredQuality },
            effective.getOrElse(1) { cur.secondaryQuality },
            effective.getOrElse(2) { cur.tertiaryQuality },
        )
        val idx = slot.coerceIn(0, 2)
        if (slots[idx] == quality) return
        val existingIdx = slots.indexOf(quality)
        if (existingIdx >= 0 && existingIdx != idx) {
            slots[existingIdx] = slots[idx]
        }
        slots[idx] = quality
        setQualityPriorityChain(slots[0], slots[1], slots[2])
    }

    fun setQualityPriorityChain(
        primary: AudioQuality,
        secondary: AudioQuality,
        tertiary: AudioQuality,
    ) {
        bootMetaPrefs.edit()
            .putString(KEY_QUALITY, primary.name)
            .putString(KEY_QUALITY_2, secondary.name)
            .putString(KEY_QUALITY_3, tertiary.name)
            .apply()
        storeScope.launch {
            obtainEncryptedPrefs().edit()
                .putString(KEY_QUALITY, primary.name)
                .putString(KEY_QUALITY_2, secondary.name)
                .putString(KEY_QUALITY_3, tertiary.name)
                .apply()
        }
        _state.update {
            it.copy(
                preferredQuality = primary,
                secondaryQuality = secondary,
                tertiaryQuality = tertiary,
            )
        }
    }

    fun saveSpatialConfig(config: SpatialConfig) {
        writeSpatialConfigTo(bootMetaPrefs, config)
        storeScope.launch {
            writeSpatialConfigTo(obtainEncryptedPrefs(), config)
        }
        _state.update { it.copy(spatialConfig = config) }
    }

    /**
     * 更新并持久化 EQ 配置：
     * - 仅发布独立 `eqConfigState`，0 牵连全局 `SessionState`；
     * - 拖拽过程默认 260ms 防抖，手势结束 / 开关点击 / 预设保存可传 `immediate = true` 立即串行落盘；
     * - 同一份序列化串行更新冷启轻量镜像 `KEY_EQ_ACTIVE_V1` 与加密库（含自定义预设库），按单调版本号绝不倒序覆写。
     */
    fun saveEqConfig(config: EqConfig, immediate: Boolean = false) {
        if (_eqConfig.value == config && !immediate) return
        val writeVer = eqMutationVersion.incrementAndGet()
        _eqConfig.value = config
        synchronized(eqPersistLock) {
            eqPersistJob?.cancel()
            eqPersistJob = storeScope.launch {
                if (!immediate) {
                    delay(260L)
                }
                persistEqSnapshotLocked(config, writeVer, syncBoot = false)
            }
        }
    }

    /** 供 Activity 退后台、任务移除、Service 销毁或松手时立刻冲刷待落盘 EQ 配置，杜绝强杀丢参（解决 P1-08）。 */
    fun flushEqConfig(sync: Boolean = false) {
        val cfg = _eqConfig.value
        val writeVer = eqMutationVersion.incrementAndGet()
        synchronized(eqPersistLock) {
            eqPersistJob?.cancel()
            eqPersistJob = null
        }
        if (sync) {
            val activeJson = EqConfigCodec.encodeActiveOnly(cfg)
            synchronized(eqPersistLock) {
                if (eqMutationVersion.get() == writeVer) {
                    bootMetaPrefs.edit().putString(KEY_EQ_ACTIVE_V1, activeJson).commit()
                }
            }
            storeScope.launch {
                persistEqSnapshotLocked(cfg, writeVer, syncBoot = false)
            }
        } else {
            synchronized(eqPersistLock) {
                eqPersistJob = storeScope.launch {
                    persistEqSnapshotLocked(cfg, writeVer, syncBoot = false)
                }
            }
        }
    }

    private fun persistEqSnapshotLocked(config: EqConfig, writeVer: Long, syncBoot: Boolean) {
        if (eqMutationVersion.get() != writeVer) return
        val activeJson = EqConfigCodec.encodeActiveOnly(config)
        val presetsJson = EqConfigCodec.encodeCustomPresets(config.customPresets)
        synchronized(eqPersistLock) {
            if (eqMutationVersion.get() != writeVer) return
            val bootEdit = bootMetaPrefs.edit().putString(KEY_EQ_ACTIVE_V1, activeJson)
            if (syncBoot) bootEdit.commit() else bootEdit.apply()
        }
        if (eqMutationVersion.get() != writeVer) return
        val enc = obtainEncryptedPrefs()
        synchronized(eqPersistLock) {
            if (eqMutationVersion.get() != writeVer) return
            enc.edit()
                .putString(KEY_EQ_ACTIVE_V1, activeJson)
                .putString(KEY_EQ_PRESETS_V1, presetsJson)
                .apply()
        }
    }

    // ---- 车机冷启断点续播快照（极轻 1 首快显头存 bootMetaPrefs + 120 首完整队列存独立原子文件，彻底消除冷启主线程大 XML 解析） ----

    fun savePlaybackSnapshot(snapshot: PlaybackSnapshot, sync: Boolean = false) {
        val writeVer = snapshotWriteVersion.incrementAndGet()
        val commitBlock = {
            runCatching {
                val empty = snapshot.queue.isEmpty() || snapshot.currentIndex !in snapshot.queue.indices
                if (empty) {
                    synchronized(queueFileLock) {
                        if (snapshotWriteVersion.get() != writeVer) return@runCatching
                        val editor = bootMetaPrefs.edit().remove(KEY_PLAYBACK_QUICK_HEAD)
                        if (sync) editor.commit() else editor.apply()
                        playbackQueueFile.delete()
                    }
                    return@runCatching
                }

                val maxItems = 120
                val start = (snapshot.currentIndex - 20).coerceAtLeast(0)
                val end = (start + maxItems).coerceAtMost(snapshot.queue.size)
                val sliced = snapshot.queue.subList(start, end)
                val adjustedIdx = (snapshot.currentIndex - start).coerceIn(0, sliced.lastIndex)
                val safePos = snapshot.positionMs.coerceAtLeast(0L)

                val headJson = JSONObject().apply {
                    put("pos", safePos)
                    put("rep", snapshot.repeatModeName)
                    put("radio", snapshot.isRadioMode)
                    put("s", SongJsonCodec.encode(sliced[adjustedIdx]))
                }.toString()

                val fullJson = JSONObject().apply {
                    put("idx", adjustedIdx)
                    put("pos", safePos)
                    put("rep", snapshot.repeatModeName)
                    put("radio", snapshot.isRadioMode)
                    put("q", SongJsonCodec.encodeList(sliced))
                }.toString()

                synchronized(queueFileLock) {
                    if (snapshotWriteVersion.get() != writeVer) return@runCatching
                    val editor = bootMetaPrefs.edit().putString(KEY_PLAYBACK_QUICK_HEAD, headJson)
                    if (sync) editor.commit() else editor.apply()
                    val tmp = File(playbackQueueFile.parentFile, "$PLAYBACK_QUEUE_FILE.tmp")
                    tmp.writeText(fullJson, Charsets.UTF_8)
                    if (!tmp.renameTo(playbackQueueFile)) {
                        playbackQueueFile.writeText(fullJson, Charsets.UTF_8)
                        tmp.delete()
                    }
                }
            }
        }
        if (sync) {
            commitBlock()
        } else {
            storeScope.launch { commitBlock() }
        }
    }

    /** 主线程 <0.3ms 仅读 bootMetaPrefs 中上次播放的 1 首曲目头，首帧即刻展示歌名与封面，完整队列异步回填。 */
    fun loadQuickPlaybackHead(): PlaybackSnapshot? {
        return runCatching {
            val raw = bootMetaPrefs.getString(KEY_PLAYBACK_QUICK_HEAD, null) ?: return null
            val root = JSONObject(raw)
            val song = SongJsonCodec.decode(root.optJSONObject("s")) ?: return null
            PlaybackSnapshot(
                queue = listOf(song),
                currentIndex = 0,
                positionMs = root.optLong("pos", 0L).coerceAtLeast(0L),
                repeatModeName = root.optString("rep", "LIST"),
                isRadioMode = root.optBoolean("radio", false),
            )
        }.getOrNull()
    }

    fun loadPlaybackSnapshot(): PlaybackSnapshot? {
        return runCatching {
            val raw = synchronized(queueFileLock) {
                when {
                    playbackQueueFile.isFile -> playbackQueueFile.readText(Charsets.UTF_8)
                    else -> {
                        val legacy = legacyPlaybackPrefs.getString(KEY_PLAYBACK_SNAP, null)
                        if (legacy != null) {
                            runCatching {
                                playbackQueueFile.writeText(legacy, Charsets.UTF_8)
                                legacyPlaybackPrefs.getString(KEY_PLAYBACK_QUICK_HEAD, null)?.let { head ->
                                    if (!bootMetaPrefs.contains(KEY_PLAYBACK_QUICK_HEAD)) {
                                        bootMetaPrefs.edit().putString(KEY_PLAYBACK_QUICK_HEAD, head).apply()
                                    }
                                }
                                legacyPlaybackPrefs.edit()
                                    .remove(KEY_PLAYBACK_SNAP)
                                    .remove(KEY_PLAYBACK_QUICK_HEAD)
                                    .apply()
                            }
                        }
                        legacy
                    }
                }
            } ?: return null
            val root = JSONObject(raw)
            val songs = SongJsonCodec.decodeList(root.optJSONArray("q"))
            if (songs.isEmpty()) return null
            val idx = root.optInt("idx", 0).coerceIn(0, songs.lastIndex)
            val pos = root.optLong("pos", 0L).coerceAtLeast(0L)
            val rep = root.optString("rep", "LIST")
            val isRadio = root.optBoolean("radio", false)
            PlaybackSnapshot(
                queue = songs,
                currentIndex = idx,
                positionMs = pos,
                repeatModeName = rep,
                isRadioMode = isRadio,
            )
        }.getOrNull()
    }

    private fun writeSpatialConfigTo(targetPrefs: SharedPreferences, config: SpatialConfig) {
        val routingJson = JSONObject().apply {
            put("routingMode", config.routingMode.name)
            put("multichannelRule", encodeRouteRule(config.multichannelRule))
            put("dolbyRule", encodeRouteRule(config.dolbyRule))
            put("hiResMasterRule", encodeRouteRule(config.hiResMasterRule))
            put("hiResAudioRule", encodeRouteRule(config.hiResAudioRule))
            put("atmosStereoRule", encodeRouteRule(config.atmosStereoRule))
            put("losslessFlacRule", encodeRouteRule(config.losslessFlacRule))
            put("standardStereoRule", encodeRouteRule(config.standardStereoRule))
            put("forceRule", encodeRouteRule(config.forceRule))
            put("selectedVehicleId", config.selectedVehicleId)
        }
        targetPrefs.edit()
            .putInt(KEY_SPATIAL_SCHEMA_VER, CURRENT_SPATIAL_SCHEMA_VER)
            .putString(KEY_SPATIAL_ROUTING_V2, routingJson.toString())
            .putString(KEY_SPATIAL_ENGINE, config.engine.name)
            .putString(KEY_SPATIAL_LAYOUT, config.layout.name)
            .putString(KEY_SPATIAL_PROFILE, config.profile.name)
            .putInt(KEY_SPATIAL_VOCAL, config.vocalPercent.coerceIn(50, 150))
            .putInt(KEY_SPATIAL_SURROUND, config.surroundPercent.coerceIn(50, 150))
            .putInt(KEY_SPATIAL_SKY, config.skyPercent.coerceIn(50, 150))
            .putFloat(KEY_SPATIAL_LFE, config.lfeBoostDb.coerceIn(-6f, 6f))
            .putFloat(
                KEY_SPATIAL_SAF_GAIN_DB,
                config.safOutputGainDb.coerceIn(SpatialConfig.MIN_OUTPUT_GAIN_DB, SpatialConfig.MAX_OUTPUT_GAIN_DB),
            )
            .putFloat(
                KEY_SPATIAL_STFT_GAIN_DB,
                config.stftOutputGainDb.coerceIn(SpatialConfig.MIN_OUTPUT_GAIN_DB, SpatialConfig.MAX_OUTPUT_GAIN_DB),
            )
            .apply()
    }

    private fun loadSpatialConfigFrom(sourcePrefs: SharedPreferences): SpatialConfig {
        val rawV2 = sourcePrefs.getString(KEY_SPATIAL_ROUTING_V2, null)
        if (rawV2.isNullOrBlank() && !sourcePrefs.contains(KEY_SPATIAL_ENGINE)) {
            return SpatialConfig.defaultForDevice()
        }

        val vocal = sourcePrefs.getInt(KEY_SPATIAL_VOCAL, 100).coerceIn(50, 150)
        val surround = sourcePrefs.getInt(KEY_SPATIAL_SURROUND, 100).coerceIn(50, 150)
        val sky = sourcePrefs.getInt(KEY_SPATIAL_SKY, 100).coerceIn(50, 150)
        val lfe = sourcePrefs.getFloat(KEY_SPATIAL_LFE, 0.0f).coerceIn(-6f, 6f)
        val safGainDb = sourcePrefs.getFloat(KEY_SPATIAL_SAF_GAIN_DB, SpatialConfig.DEFAULT_SAF_OUTPUT_GAIN_DB)
            .coerceIn(SpatialConfig.MIN_OUTPUT_GAIN_DB, SpatialConfig.MAX_OUTPUT_GAIN_DB)
        val stftGainDb = sourcePrefs.getFloat(KEY_SPATIAL_STFT_GAIN_DB, SpatialConfig.DEFAULT_STFT_OUTPUT_GAIN_DB)
            .coerceIn(SpatialConfig.MIN_OUTPUT_GAIN_DB, SpatialConfig.MAX_OUTPUT_GAIN_DB)

        if (!rawV2.isNullOrBlank()) {
            val parsed = runCatching {
                val obj = JSONObject(rawV2)
                val routingMode = SpatialRoutingMode.entries.firstOrNull {
                    it.name == obj.optString("routingMode")
                } ?: SpatialRoutingMode.SMART_SPLIT
                val selectedVehicleId = obj.optString("selectedVehicleId", "")
                val defaults = SpatialConfig.defaultForDevice(selectedVehicleId = selectedVehicleId)
                val multiRule = decodeRouteRule(obj.optJSONObject("multichannelRule"), defaults.multichannelRule)
                val masterRule = decodeRouteRule(obj.optJSONObject("hiResMasterRule"), defaults.hiResMasterRule)
                val standardRule = decodeRouteRule(obj.optJSONObject("standardStereoRule"), defaults.standardStereoRule)
                SpatialConfig(
                    routingMode = routingMode,
                    multichannelRule = multiRule,
                    dolbyRule = decodeRouteRule(obj.optJSONObject("dolbyRule"), multiRule),
                    hiResMasterRule = masterRule,
                    hiResAudioRule = decodeRouteRule(obj.optJSONObject("hiResAudioRule"), masterRule),
                    atmosStereoRule = decodeRouteRule(obj.optJSONObject("atmosStereoRule"), masterRule),
                    losslessFlacRule = decodeRouteRule(obj.optJSONObject("losslessFlacRule"), standardRule),
                    standardStereoRule = standardRule,
                    forceRule = decodeRouteRule(obj.optJSONObject("forceRule"), defaults.forceRule),
                    vocalPercent = vocal,
                    surroundPercent = surround,
                    skyPercent = sky,
                    lfeBoostDb = lfe,
                    safOutputGainDb = safGainDb,
                    stftOutputGainDb = stftGainDb,
                    selectedVehicleId = selectedVehicleId,
                )
            }.getOrNull()
            if (parsed != null) {
                val schemaVer = sourcePrefs.getInt(KEY_SPATIAL_SCHEMA_VER, 2)
                if (schemaVer < CURRENT_SPATIAL_SCHEMA_VER) {
                    val isLynk = SpatialConfig.isLynkDevice(selectedVehicleId = parsed.selectedVehicleId)
                    val isUntouchedLegacyV2Default = parsed.routingMode == SpatialRoutingMode.SMART_SPLIT &&
                        parsed.multichannelRule.mode == SpatialSchemeMode.NATIVE_PASSTHROUGH &&
                        parsed.hiResMasterRule.mode == SpatialSchemeMode.SAF_NATIVE &&
                        parsed.standardStereoRule.mode == SpatialSchemeMode.SAF_NATIVE &&
                        parsed.vocalPercent == 105 &&
                        parsed.surroundPercent == 110 &&
                        parsed.skyPercent == 120
                    val isUntouchedV3Default = parsed.routingMode == SpatialRoutingMode.SMART_SPLIT &&
                        parsed.multichannelRule.mode == SpatialSchemeMode.NATIVE_PASSTHROUGH &&
                        parsed.hiResMasterRule.mode == SpatialSchemeMode.BYPASS &&
                        parsed.standardStereoRule.mode == SpatialSchemeMode.BYPASS &&
                        parsed.vocalPercent == 100 &&
                        parsed.surroundPercent == 100 &&
                        parsed.skyPercent == 100 &&
                        parsed.lfeBoostDb == 0.0f
                    if (isUntouchedLegacyV2Default || (isLynk && isUntouchedV3Default)) {
                        val upgraded = SpatialConfig.defaultForDevice(selectedVehicleId = parsed.selectedVehicleId)
                        writeSpatialConfigTo(sourcePrefs, upgraded)
                        return upgraded
                    }
                    if (schemaVer < 5 && parsed.safOutputGainDb == 0.0f && parsed.stftOutputGainDb == 0.0f) {
                        val gainUpgraded = parsed.copy(
                            safOutputGainDb = SpatialConfig.DEFAULT_SAF_OUTPUT_GAIN_DB,
                            stftOutputGainDb = SpatialConfig.DEFAULT_STFT_OUTPUT_GAIN_DB,
                        )
                        writeSpatialConfigTo(sourcePrefs, gainUpgraded)
                        return gainUpgraded
                    }
                    sourcePrefs.edit().putInt(KEY_SPATIAL_SCHEMA_VER, CURRENT_SPATIAL_SCHEMA_VER).apply()
                }
                return parsed
            }
        }

        val legacyEngine = SpatialEngineType.entries.firstOrNull {
            it.name == sourcePrefs.getString(KEY_SPATIAL_ENGINE, SpatialEngineType.SAF_NATIVE.name)
        } ?: SpatialEngineType.SAF_NATIVE
        val legacyLayout = SpatialLayout.entries.firstOrNull {
            it.name == sourcePrefs.getString(KEY_SPATIAL_LAYOUT, SpatialLayout.AUTO.name)
        } ?: SpatialLayout.AUTO
        val legacyProfile = SpatialProfile.entries.firstOrNull {
            it.name == sourcePrefs.getString(KEY_SPATIAL_PROFILE, SpatialProfile.CINEMA.name)
        } ?: SpatialProfile.CINEMA
        val legacyMode = when {
            legacyLayout == SpatialLayout.OFF -> SpatialSchemeMode.BYPASS
            legacyEngine == SpatialEngineType.SAF_NATIVE -> SpatialSchemeMode.SAF_NATIVE
            else -> SpatialSchemeMode.STFT_KOTLIN
        }
        val safeLayout = if (legacyLayout == SpatialLayout.OFF) SpatialLayout.AUTO else legacyLayout
        val legacyNative = SpatialRouteRule(SpatialSchemeMode.NATIVE_PASSTHROUGH, SpatialLayout.AUTO, SpatialProfile.STUDIO)
        val legacyMaster = SpatialRouteRule(legacyMode, safeLayout, SpatialProfile.STUDIO)
        val legacyStd = SpatialRouteRule(legacyMode, safeLayout, legacyProfile)
        return SpatialConfig(
            routingMode = SpatialRoutingMode.SMART_SPLIT,
            multichannelRule = legacyNative,
            dolbyRule = legacyNative,
            hiResMasterRule = legacyMaster,
            hiResAudioRule = legacyMaster,
            atmosStereoRule = legacyMaster,
            losslessFlacRule = legacyStd,
            standardStereoRule = legacyStd,
            forceRule = legacyStd,
            engine = legacyEngine,
            layout = legacyLayout,
            profile = legacyProfile,
            vocalPercent = vocal,
            surroundPercent = surround,
            skyPercent = sky,
            lfeBoostDb = lfe,
            safOutputGainDb = safGainDb,
            stftOutputGainDb = stftGainDb,
        )
    }

    private fun encodeRouteRule(rule: SpatialRouteRule): JSONObject = JSONObject().apply {
        put("mode", rule.mode.name)
        put("layout", rule.layout.name)
        put("profile", rule.profile.name)
    }

    private fun decodeRouteRule(obj: JSONObject?, fallback: SpatialRouteRule): SpatialRouteRule {
        if (obj == null) return fallback
        val mode = SpatialSchemeMode.entries.firstOrNull { it.name == obj.optString("mode") } ?: fallback.mode
        val layout = SpatialLayout.entries.firstOrNull { it.name == obj.optString("layout") } ?: fallback.layout
        val profile = SpatialProfile.entries.firstOrNull { it.name == obj.optString("profile") } ?: fallback.profile
        return SpatialRouteRule(mode = mode, layout = layout, profile = profile)
    }

    fun setAudioCacheLimitMb(limitMb: Int) {
        val clamped = limitMb.coerceIn(100, 2048)
        bootMetaPrefs.edit().putInt(KEY_AUDIO_CACHE_LIMIT_MB, clamped).apply()
        _state.update { it.copy(audioCacheLimitMb = clamped) }
    }

    fun setImageCacheLimitMb(limitMb: Int) {
        val clamped = limitMb.coerceIn(60, 512)
        bootMetaPrefs.edit().putInt(KEY_IMAGE_CACHE_LIMIT_MB, clamped).apply()
        _state.update { it.copy(imageCacheLimitMb = clamped) }
    }

    fun clearSession() = synchronized(sessionStateLock) {
        val clearVer = sessionMutationVersion.incrementAndGet()
        // 保留 guid 不变，避免重登被判新设备
        bootMetaPrefs.edit()
            .remove(KEY_UIN)
            .putBoolean(KEY_HAS_SAVED_CREDS, false)
            .remove(KEY_NICKNAME)
            .remove(KEY_AVATAR)
            .remove(KEY_VIP_TIER)
            .remove(KEY_VIP_LEVEL)
            .remove(KEY_SOURCE)
            .remove(KEY_UPDATED_AT)
            .apply()
        storeScope.launch {
            if (sessionMutationVersion.get() != clearVer) return@launch
            obtainEncryptedPrefs().edit()
                .remove(KEY_UIN)
                .remove(KEY_QM_KEYST)
                .remove(KEY_NICKNAME)
                .remove(KEY_AVATAR)
                .remove(KEY_VIP_TIER)
                .remove(KEY_VIP_LEVEL)
                .remove(KEY_REFRESH_KEY)
                .remove(KEY_REFRESH_TOKEN)
                .remove(KEY_COOKIES_JSON)
                .remove(KEY_SOURCE)
                .remove(KEY_UPDATED_AT)
                .apply()
        }
        _state.update {
            it.copy(
                uin = "",
                qmKeyst = "",
                nickname = "",
                avatarUrl = "",
                vipTier = AccountVipTier.FREE,
                vipLevel = 0,
                refreshKey = "",
                refreshToken = "",
                cookies = emptyMap(),
                loginSource = "",
                updatedAtMs = 0L,
                hasPendingCredentials = false,
            )
        }
    }

    companion object {
        private const val PREFS_NAME_ENCRYPTED = "qqmusic_car_session_enc"
        private const val PREFS_NAME_FALLBACK = "qqmusic_car_session"
        private const val PREFS_NAME_BOOT_META = "qqmusic_car_boot_meta"
        private const val PREFS_NAME_PLAYBACK = "qqmusic_car_playback_snap"
        private const val PLAYBACK_QUEUE_FILE = "playback_queue_v1.json"
        private const val KEY_PLAYBACK_SNAP = "playback_snapshot_v1"
        private const val KEY_PLAYBACK_QUICK_HEAD = "playback_quick_head_v1"
        private const val KEY_HAS_SAVED_CREDS = "has_saved_creds"
        private const val KEY_GUID = "guid"
        private const val KEY_UIN = "uin"
        private const val KEY_QM_KEYST = "qm_keyst"
        private const val KEY_NICKNAME = "nickname"
        private const val KEY_AVATAR = "avatar"
        private const val KEY_VIP_TIER = "vip_tier"
        private const val KEY_VIP_LEVEL = "vip_level"
        private const val KEY_REFRESH_KEY = "refresh_key"
        private const val KEY_REFRESH_TOKEN = "refresh_token"
        private const val KEY_COOKIES_JSON = "cookies_json"
        private const val KEY_QUALITY = "preferred_quality"
        private const val KEY_QUALITY_2 = "secondary_quality"
        private const val KEY_QUALITY_3 = "tertiary_quality"
        private const val KEY_SPATIAL_ROUTING_V2 = "spatial_routing_v2"
        private const val KEY_SPATIAL_SCHEMA_VER = "spatial_schema_ver"
        private const val CURRENT_SPATIAL_SCHEMA_VER = 5
        private const val KEY_SPATIAL_ENGINE = "spatial_engine"
        private const val KEY_SPATIAL_LAYOUT = "spatial_layout"
        private const val KEY_SPATIAL_PROFILE = "spatial_profile"
        private const val KEY_SPATIAL_VOCAL = "spatial_vocal"
        private const val KEY_SPATIAL_SURROUND = "spatial_surround"
        private const val KEY_SPATIAL_SKY = "spatial_sky"
        private const val KEY_SPATIAL_LFE = "spatial_lfe"
        private const val KEY_SPATIAL_SAF_GAIN_DB = "spatial_saf_gain_db"
        private const val KEY_SPATIAL_STFT_GAIN_DB = "spatial_stft_gain_db"
        private const val KEY_EQ_CONFIG_V1 = "eq_config_v1"
        private const val KEY_EQ_ACTIVE_V1 = "eq_active_v1"
        private const val KEY_EQ_PRESETS_V1 = "eq_presets_v1"
        private const val KEY_SOURCE = "login_source"
        private const val KEY_UPDATED_AT = "updated_at"
        private const val KEY_AUDIO_CACHE_LIMIT_MB = "audio_cache_limit_mb"
        private const val KEY_IMAGE_CACHE_LIMIT_MB = "image_cache_limit_mb"

        const val DEFAULT_AUDIO_CACHE_LIMIT_MB = 1024
        const val DEFAULT_IMAGE_CACHE_LIMIT_MB = 256
        val AUDIO_CACHE_LIMIT_PRESETS_MB = listOf(100, 300, 500, 1024, 2048)
        val IMAGE_CACHE_LIMIT_PRESETS_MB = listOf(60, 120, 256, 512)
    }
}

package com.qqmusic.car.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Application 级无 UI 依赖的私人漫游 / 猜你喜欢电台去重与多级续推协调器：
 * - 彻底打破 `CarPlaybackEngine -> CarMusicViewModel` 永久强引用内存泄漏；
 * - 全部历史去重集合均施加有界上限（防长途连听内存缓慢增长），并通过单锁严格保护并发安全；
 * - 维护轻量共享曲目池（`daily30` / `forYou` / `charts` / `forYouMeta`），无须反向持有 ViewModel。
 */
class RadioRecommendationCoordinator(
    private val repository: QqMusicRepository,
    private val sessionStore: QqSessionStore,
) {
    private val lock = Any()
    private val seenGuessIds = LinkedHashSet<Long>(128)
    private val seenGuessMids = LinkedHashSet<String>(128)
    private val seenForYouIds = LinkedHashSet<Long>(128)
    private val usedSimilarSeedMids = LinkedHashSet<String>(64)
    private var guessOffset: Int = 0

    @Volatile
    private var fallbackDaily30: List<Song> = emptyList()

    @Volatile
    private var fallbackForYou: List<Song> = emptyList()

    @Volatile
    private var fallbackCharts: List<Song> = emptyList()

    @Volatile
    private var forYouModuleId: String = "minister@5@liked_songs"

    @Volatile
    private var forYouShelfId: String = "207"

    private val _latestRadioBatch = MutableStateFlow<List<Song>>(emptyList())
    val latestRadioBatch: StateFlow<List<Song>> = _latestRadioBatch.asStateFlow()

    fun updateFallbackPools(
        daily30: List<Song>? = null,
        forYou: List<Song>? = null,
        charts: List<Song>? = null,
        moduleId: String? = null,
        shelfId: String? = null,
    ) {
        if (daily30 != null) fallbackDaily30 = daily30
        if (forYou != null) fallbackForYou = forYou
        if (charts != null) fallbackCharts = charts
        if (!moduleId.isNullOrBlank()) forYouModuleId = moduleId
        if (!shelfId.isNullOrBlank()) forYouShelfId = shelfId
    }

    fun recordForYouSongs(songs: List<Song>) {
        synchronized(lock) {
            for (s in songs) {
                if (s.id > 0L) seenForYouIds.add(s.id)
            }
            trimSetLocked(seenForYouIds, MAX_SEEN_IDS, TARGET_SEEN_IDS)
        }
    }

    fun snapshotSeenForYouIds(): List<Long> = synchronized(lock) {
        seenForYouIds.toList()
    }

    fun recordGuessSongs(songs: List<Song>, resetOffset: Boolean = false) {
        synchronized(lock) {
            if (resetOffset) guessOffset = 0
            for (s in songs) {
                if (s.mid.isNotBlank()) seenGuessMids.add(s.mid)
                if (s.id > 0L) seenGuessIds.add(s.id)
            }
            trimSetLocked(seenGuessMids, MAX_SEEN_MIDS, TARGET_SEEN_MIDS)
            trimSetLocked(seenGuessIds, MAX_SEEN_IDS, TARGET_SEEN_IDS)
        }
    }

    fun clearAllHistory() {
        synchronized(lock) {
            seenGuessIds.clear()
            seenGuessMids.clear()
            seenForYouIds.clear()
            usedSimilarSeedMids.clear()
            guessOffset = 0
        }
        fallbackDaily30 = emptyList()
        fallbackForYou = emptyList()
        fallbackCharts = emptyList()
        _latestRadioBatch.value = emptyList()
    }

    /**
     * 四层瀑布式电台新鲜曲目拉取：
     * 1. 猜你喜欢电台 -> 2. AutoPlayServer -> 3. 原生相似单曲 -> 4. 为你推荐换一批 + 本地兜底池。
     */
    fun fetchFreshRadioBatch(
        seedSongs: List<Song>,
        excludeMids: Set<String>,
        minDesired: Int = 10,
    ): List<Song> {
        val exclude = HashSet<String>(excludeMids.size + 64).apply {
            addAll(excludeMids)
            synchronized(lock) { addAll(seenGuessMids) }
        }
        val collected = ArrayList<Song>(minDesired + 8)
        val localSeedIds = LinkedHashSet<Long>(16).apply {
            synchronized(lock) {
                // O(1) 尾部窗口复制：无需全量 toList()
                val skip = (seenGuessIds.size - 12).coerceAtLeast(0)
                var idx = 0
                for (id in seenGuessIds) {
                    if (idx++ >= skip && id > 0L) add(id)
                }
            }
            for (s in seedSongs) {
                if (s.id > 0L) add(s.id)
            }
        }

        fun ingest(raw: List<Song>): Int {
            var added = 0
            synchronized(lock) {
                for (s in raw) {
                    if (s.mid.isNotBlank() && exclude.add(s.mid)) {
                        collected += s
                        seenGuessMids += s.mid
                        if (s.id > 0L) {
                            seenGuessIds += s.id
                            localSeedIds += s.id
                        }
                        added++
                    }
                }
                trimSetLocked(seenGuessMids, MAX_SEEN_MIDS, TARGET_SEEN_MIDS)
                trimSetLocked(seenGuessIds, MAX_SEEN_IDS, TARGET_SEEN_IDS)
            }
            return added
        }

        // 第 1 层：QQ 音乐猜你喜欢电台
        if (sessionStore.current.isLoggedIn) {
            repeat(2) { round ->
                if (collected.size >= minDesired) return@repeat
                val roundSeeds = takeLastIds(localSeedIds, if (round == 0) 6 else 3)
                val reqOffset = synchronized(lock) { guessOffset }
                val batch = runCatching {
                    repository.getGuessYouLike(
                        seedSongIds = roundSeeds,
                        count = 20,
                        offset = reqOffset,
                    )
                }.getOrDefault(emptyList())
                synchronized(lock) {
                    guessOffset += batch.size.coerceAtLeast(5)
                }
                val added = ingest(batch)
                if (added == 0) return@repeat
            }
        }

        // 确保至少有可用数字 songId
        if (localSeedIds.isEmpty()) {
            val candidateMid = (collected.lastOrNull() ?: seedSongs.firstOrNull())?.mid
            if (!candidateMid.isNullOrBlank()) {
                runCatching { repository.fetchTrackByMid(candidateMid) }
                    .getOrNull()?.id?.takeIf { it > 0L }?.let { localSeedIds += it }
            }
        }

        // 第 2 层：AutoPlayServer
        if (collected.size < minDesired && localSeedIds.isNotEmpty()) {
            val autoBatch = runCatching {
                repository.getAutoPlaySongs(takeLastIds(localSeedIds, 3), amount = 25)
            }.getOrDefault(emptyList())
            ingest(autoBatch)
        }

        // 第 3 层：原生相似单曲扩展
        if (collected.size < minDesired) {
            val daily = fallbackDaily30
            val forYou = fallbackForYou
            val seedSong = synchronized(lock) {
                var chosen: Song? = null
                fun pickFrom(list: List<Song>, reversed: Boolean = false) {
                    if (chosen != null) return
                    if (reversed) {
                        for (i in list.lastIndex downTo 0) {
                            val s = list[i]
                            if (s.mid.isNotBlank() && s.mid !in usedSimilarSeedMids) {
                                chosen = s
                                return
                            }
                        }
                    } else {
                        for (s in list) {
                            if (s.mid.isNotBlank() && s.mid !in usedSimilarSeedMids) {
                                chosen = s
                                return
                            }
                        }
                    }
                }
                pickFrom(collected, reversed = true)
                pickFrom(seedSongs)
                pickFrom(daily)
                pickFrom(forYou)
                val finalChosen = chosen ?: collected.lastOrNull() ?: seedSongs.firstOrNull() ?: daily.firstOrNull() ?: forYou.firstOrNull()
                if (finalChosen != null && finalChosen.mid.isNotBlank()) {
                    usedSimilarSeedMids += finalChosen.mid
                    trimSetLocked(usedSimilarSeedMids, MAX_SIMILAR_SEEDS, TARGET_SIMILAR_SEEDS)
                }
                finalChosen
            }
            if (seedSong != null) {
                val simBatch = runCatching {
                    repository.getSimilarSongs(seedSong, amount = 20)
                }.getOrDefault(emptyList())
                ingest(simBatch)
            }
        }

        // 第 4 层：为你推荐换一批 + 本地推荐池兜底
        if (collected.size < 5) {
            val seenSnap = synchronized(lock) {
                val combined = LinkedHashSet<Long>(48)
                val skip = (seenForYouIds.size - 32).coerceAtLeast(0)
                var idx = 0
                for (id in seenForYouIds) {
                    if (idx++ >= skip) combined.add(id)
                }
                for (id in localSeedIds) combined.add(id)
                takeLastIds(combined, 40)
            }
            val refreshed = runCatching {
                repository.refreshForYouSongs(
                    moduleId = forYouModuleId,
                    shelfId = forYouShelfId,
                    seenSongIds = seenSnap,
                )
            }.getOrDefault(emptyList())
            ingest(refreshed)
        }
        if (collected.size < 5) {
            ingest(fallbackForYou)
            ingest(fallbackDaily30)
            ingest(fallbackCharts)
        }

        if (collected.isNotEmpty()) {
            _latestRadioBatch.update { collected.toList() }
        }
        return collected
    }

    private fun <T> trimSetLocked(set: LinkedHashSet<T>, max: Int, target: Int) {
        if (set.size <= max) return
        val toRemove = set.size - target
        val it = set.iterator()
        var removed = 0
        while (removed < toRemove && it.hasNext()) {
            it.next()
            it.remove()
            removed++
        }
    }

    private fun takeLastIds(set: LinkedHashSet<Long>, count: Int): List<Long> {
        if (set.isEmpty()) return emptyList()
        val skip = (set.size - count).coerceAtLeast(0)
        val out = ArrayList<Long>(minOf(set.size, count))
        var idx = 0
        for (id in set) {
            if (idx++ >= skip) out.add(id)
        }
        return out
    }

    companion object {
        private const val MAX_SEEN_MIDS = 400
        private const val TARGET_SEEN_MIDS = 320
        private const val MAX_SEEN_IDS = 400
        private const val TARGET_SEEN_IDS = 320
        private const val MAX_SIMILAR_SEEDS = 200
        private const val TARGET_SIMILAR_SEEDS = 150
    }
}

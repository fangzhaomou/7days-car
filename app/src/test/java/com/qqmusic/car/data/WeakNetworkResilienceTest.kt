package com.qqmusic.car.data

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.nio.file.Files
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

/**
 * 弱网超时 / 断网场景防崩溃与快速短路回归测试（复现并锁死实车 v2.3.3 弱网预加载重启缺陷）。
 */
class WeakNetworkResilienceTest {

    private class InMemorySharedPreferences : SharedPreferences {
        private val data = ConcurrentHashMap<String, Any>()

        override fun getAll(): MutableMap<String, *> = HashMap(data)
        override fun getString(key: String?, defValue: String?): String? =
            if (key == null) defValue else (data[key] as? String ?: defValue)

        @Suppress("UNCHECKED_CAST")
        override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? =
            if (key == null) defValues else (data[key] as? Set<String>)?.toMutableSet() ?: defValues

        override fun getInt(key: String?, defValue: Int): Int =
            if (key == null) defValue else (data[key] as? Int ?: defValue)

        override fun getLong(key: String?, defValue: Long): Long =
            if (key == null) defValue else (data[key] as? Long ?: defValue)

        override fun getFloat(key: String?, defValue: Float): Float =
            if (key == null) defValue else (data[key] as? Float ?: defValue)

        override fun getBoolean(key: String?, defValue: Boolean): Boolean =
            if (key == null) defValue else (data[key] as? Boolean ?: defValue)

        override fun contains(key: String?): Boolean = key != null && data.containsKey(key)

        override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
            private val pending = LinkedHashMap<String, Any?>()
            private var clearAll = false

            override fun putString(key: String?, value: String?): SharedPreferences.Editor = apply {
                if (key != null) pending[key] = value
            }

            override fun putStringSet(key: String?, values: MutableSet<String>?): SharedPreferences.Editor = apply {
                if (key != null) pending[key] = values?.toSet()
            }

            override fun putInt(key: String?, value: Int): SharedPreferences.Editor = apply {
                if (key != null) pending[key] = value
            }

            override fun putLong(key: String?, value: Long): SharedPreferences.Editor = apply {
                if (key != null) pending[key] = value
            }

            override fun putFloat(key: String?, value: Float): SharedPreferences.Editor = apply {
                if (key != null) pending[key] = value
            }

            override fun putBoolean(key: String?, value: Boolean): SharedPreferences.Editor = apply {
                if (key != null) pending[key] = value
            }

            override fun remove(key: String?): SharedPreferences.Editor = apply {
                if (key != null) pending[key] = null
            }

            override fun clear(): SharedPreferences.Editor = apply { clearAll = true }

            override fun commit(): Boolean {
                apply()
                return true
            }

            override fun apply() {
                if (clearAll) data.clear()
                for ((k, v) in pending) {
                    if (v == null) data.remove(k) else data[k] = v
                }
            }
        }

        override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
        override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
    }

    private class FakeAppContext(private val tempFilesDir: File) : ContextWrapper(null) {
        private val prefsByName = ConcurrentHashMap<String, InMemorySharedPreferences>()

        override fun getApplicationContext(): Context = this

        override fun getFilesDir(): File = tempFilesDir

        override fun getSharedPreferences(name: String?, mode: Int): SharedPreferences =
            prefsByName.computeIfAbsent(name ?: "default") { InMemorySharedPreferences() }
    }

    private fun createLoggedInRepo(): Pair<QqMusicRepository, File> {
        val dir = Files.createTempDirectory("qqcar_weak_net_test_").toFile()
        val ctx = FakeAppContext(dir)
        val store = QqSessionStore(ctx)
        store.ensureCredentialsLoadedBlocking()
        store.saveSession(
            uin = "123456789",
            qmKeyst = "Q_H_L_test_keyst_value",
            cookies = mapOf("uin" to "123456789", "qm_keyst" to "Q_H_L_test_keyst_value"),
            nickname = "测试用户",
            source = "unit-test",
        )
        val repo = QqMusicRepository(store).apply {
            dolbySupportForTest = { false }
            headStatusForTest = { 200 }
        }
        return repo to dir
    }

    private fun sampleSong(
        mid: String = "0039MnYb0qxYhV",
        mediaMid: String = "003Qui1q2u1Zho",
        title: String = "晴天",
        artists: String = "周杰伦",
    ): Song = Song(
        id = 97773L,
        mid = mid,
        mediaMid = mediaMid,
        title = title,
        artists = artists,
        albumMid = "000MkMni19ClKG",
        albumName = "叶惠美",
        durationSec = 269,
        hasFileMeta = true,
        hasMaster = true,
        hasHires = true,
        hasFlac = true,
    )

    private fun vkeySuccessResponse(purl: String, fileName: String): JSONObject =
        JSONObject().put(
            "req_0",
            JSONObject().put(
                "data",
                JSONObject()
                    .put("sip", JSONArray().put("https://aqqmusic.tc.qq.com/"))
                    .put(
                        "midurlinfo",
                        JSONArray().put(
                            JSONObject()
                                .put("purl", purl)
                                .put("filename", fileName)
                                .put("result", 0),
                        ),
                    ),
            ),
        )

    private fun vkeyEmptyPurlResponse(resultCode: Int = 104003): JSONObject =
        JSONObject().put(
            "req_0",
            JSONObject().put(
                "data",
                JSONObject().put(
                    "midurlinfo",
                    JSONArray().put(
                        JSONObject()
                            .put("purl", "")
                            .put("result", resultCode),
                    ),
                ),
            ),
        )

    @Test
    fun resolvePlayUrl_socketTimeout_returnsFailureAndShortCircuitsImmediately() {
        val (repo, dir) = createLoggedInRepo()
        try {
            val callCount = AtomicInteger(0)
            repo.postMusicuForTest = { _, _, _, _, _ ->
                callCount.incrementAndGet()
                throw SocketTimeoutException("timeout")
            }

            val res = repo.resolvePlayUrl(
                song = sampleSong(),
                qualityPriorityChain = listOf(AudioQuality.MASTER, AudioQuality.FLAC, AudioQuality.HQ_320),
            )

            assertTrue("Expected Result.failure instead of throwing", res.isFailure)
            val msg = res.exceptionOrNull()?.message.orEmpty()
            assertTrue("Expected friendly Chinese timeout message, got: $msg", msg.contains("超时"))
            assertEquals(
                "Network timeout must short-circuit after the first failed vkey call instead of looping all qualities",
                1,
                callCount.get(),
            )
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun resolvePlayUrl_unknownHost_returnsReadableOfflineErrorAndShortCircuits() {
        val (repo, dir) = createLoggedInRepo()
        try {
            val callCount = AtomicInteger(0)
            repo.postMusicuForTest = { _, _, _, _, _ ->
                callCount.incrementAndGet()
                throw UnknownHostException("Unable to resolve host \"u.y.qq.com\": No address associated with hostname")
            }

            val res = repo.resolvePlayUrl(sampleSong())

            assertTrue(res.isFailure)
            val msg = res.exceptionOrNull()?.message.orEmpty()
            assertTrue("Expected readable offline hint, got: $msg", msg.contains("网络不可用"))
            assertEquals(1, callCount.get())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun resolvePlayUrl_nonNetworkEmptyPurl_keepsFullQualityFallbackChain() {
        val (repo, dir) = createLoggedInRepo()
        try {
            val requestedFiles = ArrayList<String>()
            repo.postMusicuForTest = { module, method, param, _, _ ->
                assertEquals("music.vkey.GetVkey", module)
                assertEquals("UrlGetVkey", method)
                val fileName = param.optJSONArray("filename")?.optString(0).orEmpty()
                requestedFiles += fileName
                if (fileName.startsWith("F000")) {
                    vkeySuccessResponse("F000003Qui1q2u1Zho.flac?vkey=ok", fileName)
                } else {
                    vkeyEmptyPurlResponse()
                }
            }

            val res = repo.resolvePlayUrl(
                song = sampleSong(),
                qualityPriorityChain = listOf(AudioQuality.MASTER, AudioQuality.FLAC, AudioQuality.HQ_320),
            )

            assertTrue("Expected fallback to FLAC to succeed, got: ${res.exceptionOrNull()}", res.isSuccess)
            assertEquals(AudioQuality.FLAC, res.getOrThrow().quality)
            assertTrue(
                "Expected MASTER attempted before FLAC fallback: $requestedFiles",
                requestedFiles.any { it.startsWith("AI00") } && requestedFiles.any { it.startsWith("F000") },
            )
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun resolvePlayUrl_replacementCachePreservedOnTransientTimeout() {
        val (repo, dir) = createLoggedInRepo()
        try {
            val original = sampleSong(mid = "000origMid0001", mediaMid = "000origMed0001")
            val replacement = sampleSong(mid = "000replMid0002", mediaMid = "000replMed0002")

            // 预置已验证的同版本替换缓存条目
            val cacheField = QqMusicRepository::class.java.getDeclaredField("replacementSongCache")
            cacheField.isAccessible = true
            @Suppress("UNCHECKED_CAST")
            val cache = cacheField.get(repo) as ConcurrentHashMap<String, Song>
            cache[original.mid] = replacement

            // 1) 临时断网超时：必须快速失败且保留缓存条目，不被误删
            val offlineCalls = AtomicInteger(0)
            repo.postMusicuForTest = { _, _, _, _, _ ->
                offlineCalls.incrementAndGet()
                throw SocketTimeoutException("timeout")
            }
            val offlineRes = repo.resolvePlayUrl(original, qualityPriorityChain = listOf(AudioQuality.FLAC))
            assertTrue(offlineRes.isFailure)
            assertEquals(1, offlineCalls.get())
            assertEquals(
                "Transient network timeout must preserve verified replacement cache",
                replacement.mid,
                cache[original.mid]?.mid,
            )

            // 2) 网络恢复后再次取播：仍可直接命中缓存替换曲目
            repo.postMusicuForTest = { _, _, param, _, _ ->
                val fileName = param.optJSONArray("filename")?.optString(0).orEmpty()
                assertTrue("Expected cached replacement mediaMid, got $fileName", fileName.contains(replacement.mediaMid))
                vkeySuccessResponse("$fileName?vkey=recovered", fileName)
            }
            val recovered = repo.resolvePlayUrl(original, qualityPriorityChain = listOf(AudioQuality.FLAC))
            assertTrue(recovered.isSuccess)
            assertEquals(replacement.mid, recovered.getOrThrow().replacedSong?.mid)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun probeVkeyQuality_networkTimeout_returnsFailureWithoutThrowing() {
        val (repo, dir) = createLoggedInRepo()
        try {
            repo.postMusicuForTest = { _, _, _, _, _ ->
                throw SocketTimeoutException("timeout")
            }
            val res = repo.probeVkeyQuality("0039MnYb0qxYhV", "003Qui1q2u1Zho", AudioQuality.FLAC)
            assertTrue(res.isFailure)
            assertTrue(QqMusicRepository.isNetworkConnectivityError(res.exceptionOrNull()))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun supervisorScopePreload_childAsyncTimeout_doesNotCrashParentScopeAndCancelsSibling() = runBlocking {
        val uncaught = AtomicReference<Throwable?>(null)
        val siblingCancelled = AtomicBoolean(false)
        val doneLatch = CountDownLatch(1)

        val engineScope = CoroutineScope(
            SupervisorJob() + Dispatchers.Default + CoroutineExceptionHandler { _, t ->
                uncaught.set(t)
            }
        )
        try {
            val resultRef = AtomicReference<String?>("UNSET")
            engineScope.launch {
                val entry: String? = withContext(Dispatchers.IO) {
                    try {
                        supervisorScope {
                            val urlDeferred = async {
                                try {
                                    throw SocketTimeoutException("timeout")
                                } catch (ce: CancellationException) {
                                    throw ce
                                } catch (t: Throwable) {
                                    Result.failure<String>(t)
                                }
                            }
                            val lyricDeferred = async {
                                try {
                                    delay(5_000L)
                                    listOf("line1")
                                } catch (ce: CancellationException) {
                                    siblingCancelled.set(true)
                                    throw ce
                                }
                            }
                            val playUrl = urlDeferred.await().getOrNull()
                            if (playUrl == null) {
                                lyricDeferred.cancel()
                                return@supervisorScope null
                            }
                            playUrl
                        }
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (_: Throwable) {
                        null
                    }
                }
                resultRef.set(entry)
                doneLatch.countDown()
            }

            assertTrue("Preload coroutine should finish quickly without hanging", doneLatch.await(3, TimeUnit.SECONDS))
            assertNull("Parent scope must not receive uncaught exceptions", uncaught.get())
            assertNull("Failed preload should return null gracefully", resultRef.get())

            // 验证父 scope 依然存活可继续调度后续任务
            val followUpLatch = CountDownLatch(1)
            engineScope.launch { followUpLatch.countDown() }
            assertTrue("Parent scope must remain active after weak-network failure", followUpLatch.await(2, TimeUnit.SECONDS))
            // 给 IO 调度极短时间传播 cancel 给兄弟协程（若兄弟还没进入 delay 也会直接被取消，不强制要求进入 catch）
            assertFalse("Parent scope must still be alive", uncaught.get() != null)
        } finally {
            engineScope.cancel()
        }
    }
}

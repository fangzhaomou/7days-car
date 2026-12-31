package com.qqmusic.car.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

class AppUpdaterTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val primaryBase = "https://updates.example.com/qitian"
    private val r2FallbackBase = "https://r2-origin.example.com/qitian"
    private val workerFallbackBase = "https://worker-origin.example.com/qitian"
    private val sampleBases = listOf(primaryBase, r2FallbackBase, workerFallbackBase)

    @Test
    fun manifestCandidatesPreferOptimizedEdgeThenFallbacksWithoutDuplicates() {
        val urls = AppUpdater.buildManifestCandidateUrls(
            primaryUrl = "$primaryBase/latest.json",
            fallbackUrls = listOf(
                "$r2FallbackBase/latest.json",
                "$workerFallbackBase/latest.json",
            ),
        )
        assertEquals(
            listOf(
                "$primaryBase/latest.json",
                "$r2FallbackBase/latest.json",
                "$workerFallbackBase/latest.json",
            ),
            urls,
        )

        val deduped = AppUpdater.buildManifestCandidateUrls(
            primaryUrl = "$primaryBase/latest.json",
            fallbackUrls = listOf(
                "$primaryBase/latest.json",
                "$r2FallbackBase/latest.json",
            ),
        )
        assertEquals(
            listOf(
                "$primaryBase/latest.json",
                "$r2FallbackBase/latest.json",
            ),
            deduped,
        )
    }

    @Test
    fun fetchLatestManifestReturnsClearErrorWhenNoUpdateSourceConfigured() {
        val res = AppUpdater.fetchLatestManifestWith(emptyList()) {
            error("should not invoke fetcher when unconfigured")
        }
        assertTrue(res.isFailure)
        assertEquals("当前构建未配置在线更新源", res.exceptionOrNull()?.message)
    }

    @Test
    fun downloadCandidatesExpandKnownBasesAndPreserveCustomUrls() {
        val fromPrimary = AppUpdater.buildDownloadCandidateUrls(
            rawUrl = "$primaryBase/qitian-v2.3.2-arm64.apk",
            knownBases = sampleBases,
        )
        assertEquals(
            listOf(
                "$primaryBase/qitian-v2.3.2-arm64.apk",
                "$r2FallbackBase/qitian-v2.3.2-arm64.apk",
                "$workerFallbackBase/qitian-v2.3.2-arm64.apk",
            ),
            fromPrimary,
        )

        val fromFallback = AppUpdater.buildDownloadCandidateUrls(
            rawUrl = "$r2FallbackBase/qitian-v2.3.1-to-v2.3.2.qqpatch",
            knownBases = sampleBases,
        )
        assertEquals(
            listOf(
                "$r2FallbackBase/qitian-v2.3.1-to-v2.3.2.qqpatch",
                "$primaryBase/qitian-v2.3.1-to-v2.3.2.qqpatch",
                "$workerFallbackBase/qitian-v2.3.1-to-v2.3.2.qqpatch",
            ),
            fromFallback,
        )

        val thirdParty = AppUpdater.buildDownloadCandidateUrls(
            rawUrl = "https://cdn.other.example/releases/custom.apk",
            knownBases = sampleBases,
        )
        assertEquals(listOf("https://cdn.other.example/releases/custom.apk"), thirdParty)
    }

    @Test
    fun parseManifestJsonResolvesRelativeUrlsAndCompatibleFieldAliases() {
        val json = """
            {
              "versionCode": 104,
              "versionName": "2.3.3",
              "downloadUrl": "qitian-v2.3.3-arm64.apk",
              "sha256": "ABCDEF0123456789",
              "sizeBytes": 8100000,
              "releaseNotes": "修复与优化",
              "publishedAt": "2026-12-31",
              "forceUpdate": true,
              "patches": [
                {
                  "fromVersionCode": 103,
                  "fromVersionName": "2.3.2",
                  "fromSha256": "112233",
                  "algorithm": "QQPATCH1",
                  "patchUrl": "qitian-v2.3.2-to-v2.3.3.qqpatch",
                  "sha256": "998877",
                  "patchSizeBytes": 654321
                }
              ]
            }
        """.trimIndent()

        val manifest = AppUpdater.parseManifestJson(
            jsonText = json,
            sourceUrl = "$primaryBase/latest.json",
        )
        assertEquals(104, manifest.versionCode)
        assertEquals("2.3.3", manifest.versionName)
        assertEquals("$primaryBase/qitian-v2.3.3-arm64.apk", manifest.downloadUrl)
        assertEquals("abcdef0123456789", manifest.sha256)
        assertEquals(8100000L, manifest.sizeBytes)
        assertEquals("修复与优化", manifest.changelog)
        assertTrue(manifest.force)
        assertEquals(1, manifest.patches.size)
        val patch = manifest.patches.single()
        assertEquals("qqpatch1", patch.algorithm)
        assertEquals("$primaryBase/qitian-v2.3.2-to-v2.3.3.qqpatch", patch.patchUrl)
        assertEquals("998877", patch.patchSha256)
        assertEquals(654321L, patch.patchSizeBytes)
    }

    @Test
    fun fetchLatestManifestFallsBackWhenPreferredEdgeFails() {
        val visited = ArrayList<String>()
        val validBody = """
            {
              "versionCode": 103,
              "versionName": "2.3.2",
              "downloadUrl": "$primaryBase/qitian-v2.3.2-arm64.apk",
              "sha256": "3f62db024692dad6dc64a300247b1d4ed6ca2659fe8889002d9acfb84d212b0b",
              "size": 8107059
            }
        """.trimIndent().toByteArray()

        val result = AppUpdater.fetchLatestManifestWith(
            candidateUrls = listOf(
                "$primaryBase/latest.json",
                "$r2FallbackBase/latest.json",
            ),
        ) { url ->
            visited += url
            if (url.startsWith(primaryBase)) {
                throw IOException("timeout")
            }
            HttpResponseData(code = 200, bytes = validBody, setCookies = emptyMap(), location = null)
        }

        assertTrue(result.isSuccess)
        assertEquals(
            listOf(
                "$primaryBase/latest.json",
                "$r2FallbackBase/latest.json",
            ),
            visited,
        )
        assertEquals(103, result.getOrThrow().versionCode)
    }

    @Test
    fun downloadWithFallbackSwitchesOriginOnNetworkOrShaMismatchAndDeletesCorruptPart() {
        val destFile = File(tempFolder.root, "pkg.apk.part")
        val attempted = ArrayList<String>()
        val statusLog = ArrayList<String>()
        val expectedSha = "deadbeef"

        val stats = AppUpdater.downloadWithFallback(
            url = "$primaryBase/qitian-v2.3.2-arm64.apk",
            destFile = destFile,
            expectedSize = 1024L,
            expectedSha256 = expectedSha,
            shaMismatchMessage = "SHA mismatch",
            onStatus = { statusLog += it },
            knownBases = sampleBases,
        ) { candidate, file, _, _ ->
            attempted += candidate
            when {
                candidate.startsWith(primaryBase) -> {
                    file.writeText("corrupt-edge-bytes")
                    AppUpdater.StreamDownloadStats(bytes = 18L, sha256 = "00000000")
                }
                candidate.startsWith(r2FallbackBase) -> {
                    assertFalse("上次校验失败的残余 part 文件应已清理", file.exists())
                    file.writeText("valid-r2-bytes")
                    AppUpdater.StreamDownloadStats(bytes = 14L, sha256 = expectedSha)
                }
                else -> error("不应触发三级兜底")
            }
        }

        assertEquals(14L, stats.bytes)
        assertEquals(expectedSha, stats.sha256)
        assertEquals("valid-r2-bytes", destFile.readText())
        assertEquals(
            listOf(
                "$primaryBase/qitian-v2.3.2-arm64.apk",
                "$r2FallbackBase/qitian-v2.3.2-arm64.apk",
            ),
            attempted,
        )
        assertTrue(statusLog.any { it.contains("备用通道") })
    }

    @Test
    fun downloadWithFallbackFailsCleanlyWhenAllCandidatesHaveWrongSha() {
        val destFile = File(tempFolder.root, "bad.apk.part")
        val attempted = ArrayList<String>()
        val res = runCatching {
            AppUpdater.downloadWithFallback(
                url = "$primaryBase/qitian-v2.3.2-arm64.apk",
                destFile = destFile,
                expectedSize = 100L,
                expectedSha256 = "expected_sha",
                shaMismatchMessage = "安装包 SHA-256 校验失败",
                knownBases = sampleBases,
            ) { candidate, file, _, _ ->
                attempted += candidate
                file.writeText("tampered")
                AppUpdater.StreamDownloadStats(bytes = 8L, sha256 = "wrong_sha")
            }
        }

        assertTrue(res.isFailure)
        assertEquals("安装包 SHA-256 校验失败", res.exceptionOrNull()?.message)
        assertEquals(3, attempted.size)
        assertFalse("全源失败后必须删除临时文件", destFile.exists())
    }
}

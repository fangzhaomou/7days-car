package com.qqmusic.car.data

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ComponentName
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Process
import android.provider.MediaStore
import android.provider.Settings
import androidx.compose.runtime.Immutable
import androidx.core.content.FileProvider
import com.qqmusic.car.BuildConfig
import dadb.AdbKeyPair
import dadb.Dadb
import dadb.InstallResult
import dadb.SyncResult
import okhttp3.OkHttpClient
import okhttp3.Request
import okio.source
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.URI
import java.security.MessageDigest
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

@Immutable
data class ReleasePatchEntry(
    val fromVersionCode: Int,
    val fromVersionName: String = "",
    val fromSha256: String,
    val algorithm: String = "qqpatch1",
    val patchUrl: String,
    val patchSha256: String = "",
    val patchSizeBytes: Long = 0L,
)

@Immutable
data class ReleaseManifest(
    val versionCode: Int,
    val versionName: String,
    val downloadUrl: String,
    val sha256: String = "",
    val sizeBytes: Long = 0L,
    val changelog: String = "",
    val publishedAt: String = "",
    val force: Boolean = false,
    val patches: List<ReleasePatchEntry> = emptyList(),
)

data class ApkUpdateResult(
    val apkFile: File,
    val usedIncrementalPatch: Boolean,
    val downloadedBytes: Long,
    val savedBytes: Long,
    val reusedCache: Boolean = false,
)

data class InstalledVersionInfo(
    val versionCode: Int,
    val versionName: String,
)

/**
 * 探测到的本机可用 APK 安装器（参考吉听车机多通道安装策略，支持 EVCC 与系统安装器）。
 */
@Immutable
data class ApkInstallerTarget(
    val component: ComponentName,
    val label: String,
    val isEvcc: Boolean,
)

/**
 * 基于 Cloudflare R2 + 优选只读加速网关的车机多通道自更新引擎：
 * 1. 拉取更新清单 `latest.json`（优先走主优选加速通道，异常自动无缝回退 R2 自定义域 / 只读备用通道，
 *    带时间戳与 `no-cache` 防边缘缓存；更新基地址通过 `local.properties` 或构建环境变量注入）；
 * 2. 优先匹配 `QQPATCH1` 增量补丁（多源容灾流式下载 + 逐字节校验，异常自动回退全量下载），全链路严格 SHA-256 校验；
 * 3. 通道 A（领克/Flyme Auto 车机推荐）：内置 dadb 连接本机回环 127.0.0.1:5555，
 *    自动适配多用户 `--user <uid>`，优先 abb_exec / cmd 流式安装、回落 sync + pm install；
 * 4. 通道 B（EVCC 车机助手）：若检测到 `com.kooo.evcc` 注册了 APK 安装入口，免未知来源检查显式拉起；
 * 5. 通道 C（系统安装器）：显式枚举系统 PackageInstaller，附带 Component + ClipData + URI 授权拉起；
 * 6. 通道 D（公共 Download 另存）：通过 MediaStore.Downloads 免存储权限另存 APK，方便文件管理器手动覆盖。
 */
object AppUpdater {
    /** 优选加速只读基地址（由本地构建配置 `updater.primaryBaseUrl` / `QQCAR_UPDATE_PRIMARY_BASE_URL` 注入）。 */
    val PRIMARY_BASE_URL: String = BuildConfig.UPDATE_PRIMARY_BASE_URL.trim().trimEnd('/')

    /** R2 内部自定义域直连备用基地址（由 `updater.fallbackR2BaseUrl` / `QQCAR_UPDATE_FALLBACK_R2_BASE_URL` 注入）。 */
    val FALLBACK_R2_BASE_URL: String = BuildConfig.UPDATE_FALLBACK_R2_BASE_URL.trim().trimEnd('/')

    /** 只读二级备用基地址（由 `updater.fallbackWorkerBaseUrl` / `QQCAR_UPDATE_FALLBACK_WORKER_BASE_URL` 注入）。 */
    val FALLBACK_WORKER_BASE_URL: String = BuildConfig.UPDATE_FALLBACK_WORKER_BASE_URL.trim().trimEnd('/')

    /** 在线更新清单主地址（优选加速通道，永久指向最新 latest.json；未配置时为空字符串）。 */
    val MANIFEST_URL: String = PRIMARY_BASE_URL.takeIf { it.isNotEmpty() }?.let { "$it/latest.json" }.orEmpty()

    /** 在线更新清单备用地址（按优先级顺序容灾回退）。 */
    val MANIFEST_FALLBACK_URLS: List<String> = listOfNotNull(
        FALLBACK_R2_BASE_URL.takeIf { it.isNotEmpty() }?.let { "$it/latest.json" },
        FALLBACK_WORKER_BASE_URL.takeIf { it.isNotEmpty() }?.let { "$it/latest.json" },
    )

    private val KNOWN_RELEASE_BASES: List<String> = listOf(
        PRIMARY_BASE_URL,
        FALLBACK_R2_BASE_URL,
        FALLBACK_WORKER_BASE_URL,
    ).filter { it.isNotEmpty() }.distinct()

    /** 清单拉取专用轻量客户端：复用主连接池与调度器，缩短单源超时以在弱网下快速切换备用通道。 */
    private val manifestClient: OkHttpClient by lazy {
        QqHttp.client.newBuilder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(12, TimeUnit.SECONDS)
            .build()
    }

    private const val EVCC_PACKAGE = "com.kooo.evcc"
    private const val APK_MIME = "application/vnd.android.package-archive"
    private const val ADB_HOST = "127.0.0.1"
    private const val ADB_PORT = 5555

    private val PERMISSION_CONTROLLER_PKGS = setOf(
        "com.android.permissioncontroller",
        "com.google.android.permissioncontroller",
    )
    private val KNOWN_INSTALLER_SUFFIXES = listOf(
        ".apkinstaller",
        ".appinstaller",
        ".pkginstaller",
        ".package.installer",
    )

    fun currentVersion(context: Context): InstalledVersionInfo {
        return runCatching {
            val pm = context.packageManager
            val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(context.packageName, PackageManager.PackageInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(context.packageName, 0)
            }
            val code = info.longVersionCode.toInt()
            val name = info.versionName?.ifBlank { "1.0.0" } ?: "1.0.0"
            InstalledVersionInfo(versionCode = code, versionName = name)
        }.getOrDefault(InstalledVersionInfo(versionCode = 1, versionName = "1.0.0"))
    }

    fun fetchLatestManifest(): Result<ReleaseManifest> {
        return fetchLatestManifestWith(buildManifestCandidateUrls()) { candidateUrl ->
            val sep = if (candidateUrl.contains("?")) "&" else "?"
            val url = "$candidateUrl${sep}t=${System.currentTimeMillis()}"
            QqHttp.execute(
                url = url,
                method = "GET",
                referer = "",
                origin = null,
                extraHeaders = mapOf(
                    "Cache-Control" to "no-cache",
                    "Pragma" to "no-cache",
                ),
                customClient = manifestClient,
            )
        }
    }

    internal fun buildManifestCandidateUrls(
        primaryUrl: String = MANIFEST_URL,
        fallbackUrls: List<String> = MANIFEST_FALLBACK_URLS,
    ): List<String> {
        val out = LinkedHashSet<String>()
        primaryUrl.trim().takeIf { it.isNotEmpty() }?.let(out::add)
        fallbackUrls.forEach { url ->
            url.trim().takeIf { it.isNotEmpty() }?.let(out::add)
        }
        return out.toList()
    }

    internal fun resolveManifestAssetUrl(rawUrl: String, manifestSourceUrl: String): String {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) return ""
        if (trimmed.startsWith("https://", ignoreCase = true) ||
            trimmed.startsWith("http://", ignoreCase = true)
        ) {
            return trimmed
        }
        return runCatching {
            URI(manifestSourceUrl).resolve(trimmed).toString()
        }.getOrDefault(trimmed)
    }

    internal fun buildDownloadCandidateUrls(
        rawUrl: String,
        knownBases: List<String> = KNOWN_RELEASE_BASES,
    ): List<String> {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) return emptyList()
        val normalizedBases = knownBases.map { it.trim().trimEnd('/') }.filter { it.isNotEmpty() }.distinct()
        val matchedBase = normalizedBases.firstOrNull { base ->
            trimmed.startsWith("$base/", ignoreCase = true)
        } ?: return listOf(trimmed)

        val relPath = trimmed.substring(matchedBase.length + 1)
        if (relPath.isBlank()) return listOf(trimmed)

        val out = LinkedHashSet<String>()
        out.add(trimmed)
        normalizedBases.forEach { base ->
            out.add("$base/$relPath")
        }
        return out.toList()
    }

    internal fun parseManifestJson(
        jsonText: String,
        sourceUrl: String = MANIFEST_URL,
    ): ReleaseManifest {
        val obj = JSONObject(jsonText)
        val versionCode = obj.optInt("versionCode", 0)
        val versionName = obj.optString("versionName").trim()
        val rawDownloadUrl = obj.optString("downloadUrl").trim()
        val downloadUrl = resolveManifestAssetUrl(rawDownloadUrl, sourceUrl)
        if (versionCode <= 0 || versionName.isBlank() || downloadUrl.isBlank()) {
            error("更新清单缺少必要字段")
        }
        val patches = buildList {
            val arr = obj.optJSONArray("patches")
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val item = arr.optJSONObject(i) ?: continue
                    val fromCode = item.optInt("fromVersionCode", 0)
                    val fromSha = item.optString("fromSha256").trim().lowercase()
                    val rawPatchUrl = item.optString("patchUrl").trim()
                    val pUrl = resolveManifestAssetUrl(rawPatchUrl, sourceUrl)
                    if (fromCode <= 0 || fromSha.isBlank() || pUrl.isBlank()) continue
                    add(
                        ReleasePatchEntry(
                            fromVersionCode = fromCode,
                            fromVersionName = item.optString("fromVersionName").trim(),
                            fromSha256 = fromSha,
                            algorithm = item.optString("algorithm", "qqpatch1").trim().lowercase(),
                            patchUrl = pUrl,
                            patchSha256 = item.optString(
                                "patchSha256",
                                item.optString("sha256", ""),
                            ).trim().lowercase(),
                            patchSizeBytes = item.optLong(
                                "patchSize",
                                item.optLong("patchSizeBytes", item.optLong("size", 0L)),
                            ),
                        )
                    )
                }
            }
        }
        return ReleaseManifest(
            versionCode = versionCode,
            versionName = versionName,
            downloadUrl = downloadUrl,
            sha256 = obj.optString("sha256").trim().lowercase(),
            sizeBytes = obj.optLong("size", obj.optLong("sizeBytes", 0L)),
            changelog = obj.optString("changelog", obj.optString("releaseNotes", "")).trim(),
            publishedAt = obj.optString("publishedAt").trim(),
            force = obj.optBoolean("force", obj.optBoolean("forceUpdate", false)),
            patches = patches,
        )
    }

    internal fun fetchLatestManifestWith(
        candidateUrls: List<String>,
        fetcher: (String) -> HttpResponseData,
    ): Result<ReleaseManifest> {
        return runCatching {
            if (candidateUrls.isEmpty()) error("当前构建未配置在线更新源")
            val errors = ArrayList<String>(candidateUrls.size)
            for (candidate in candidateUrls) {
                if (Thread.currentThread().isInterrupted) {
                    throw InterruptedException("检查更新已取消")
                }
                val attempt = runCatching {
                    val resp = fetcher(candidate)
                    if (resp.code !in 200..299) {
                        error("HTTP ${resp.code}")
                    }
                    parseManifestJson(resp.text, sourceUrl = candidate)
                }
                if (attempt.isSuccess) {
                    return@runCatching attempt.getOrThrow()
                }
                val err = attempt.exceptionOrNull()
                if (err is InterruptedException) throw err
                val host = runCatching { URI(candidate).host }.getOrNull().orEmpty().ifBlank { candidate }
                errors += "$host: ${err?.message ?: "网络异常"}"
            }
            error("获取更新清单失败（${errors.joinToString("；")}）")
        }
    }

    @Volatile
    private var cachedInstalledShaKey: String = ""

    @Volatile
    private var cachedInstalledShaValue: String = ""

    fun installedApkFile(context: Context): File? {
        val src = context.applicationInfo?.sourceDir?.takeIf { it.isNotBlank() } ?: return null
        val file = File(src)
        return file.takeIf { it.isFile && it.canRead() && it.length() > 0L }
    }

    fun installedApkSha256(context: Context): String? {
        val file = installedApkFile(context) ?: return null
        val key = "${file.absolutePath}|${file.length()}|${file.lastModified()}"
        if (key == cachedInstalledShaKey && cachedInstalledShaValue.isNotBlank()) {
            return cachedInstalledShaValue
        }
        val sha = runCatching { sha256OfFile(file) }.getOrNull() ?: return null
        cachedInstalledShaKey = key
        cachedInstalledShaValue = sha
        return sha
    }

    /**
     * 检查当前已安装的本机 APK 是否精确命中清单中的某个二进制差分补丁。
     * 严格校验：原生引擎可用 + 清单含目标完整 SHA-256 + 版本号与旧包 SHA-256 精确一致 + 补丁小于全量包。
     */
    fun findMatchingPatch(context: Context, manifest: ReleaseManifest): ReleasePatchEntry? {
        if (manifest.patches.isEmpty()) return null
        if (manifest.sha256.isBlank()) return null
        if (!ApkPatcher.isAvailable) return null
        val current = currentVersion(context)
        val installedSha = installedApkSha256(context) ?: return null
        return manifest.patches.firstOrNull { entry ->
            entry.algorithm == "qqpatch1" &&
                entry.fromVersionCode == current.versionCode &&
                entry.fromSha256.equals(installedSha, ignoreCase = true) &&
                entry.patchUrl.isNotBlank() &&
                (manifest.sizeBytes <= 0L || entry.patchSizeBytes <= 0L || entry.patchSizeBytes < manifest.sizeBytes)
        }
    }

    private val SAFE_VER_REGEX = Regex("[^0-9A-Za-z._-]")
    private val adbKeyLock = Any()

    fun formatByteSize(bytes: Long): String =
        if (bytes <= 0L) "" else FormatUtils.formatByteSize(bytes)

    fun downloadAndVerifyApk(
        context: Context,
        manifest: ReleaseManifest,
        onProgress: (downloadedBytes: Long, totalBytes: Long, fraction: Float) -> Unit,
        onStatus: (String) -> Unit = {},
    ): Result<ApkUpdateResult> {
        return runCatching {
            val dir = File(context.cacheDir, "apk_updates").apply { mkdirs() }
            val safeVer = manifest.versionName.replace(SAFE_VER_REGEX, "_")
            val targetFile = File(dir, "qqmusic-$safeVer.apk")
            val partFile = File(dir, "qqmusic-$safeVer.apk.part")
            val patchPartFile = File(dir, "qqmusic-$safeVer.qqpatch.part")

            // 1. 若本地已存在且 SHA-256 完整匹配，直接免重复下载
            if (targetFile.isFile && manifest.sha256.isNotBlank()) {
                if (sha256OfFile(targetFile).equals(manifest.sha256, ignoreCase = true)) {
                    val sz = targetFile.length()
                    onStatus("已命中本地已校验安装包")
                    onProgress(sz, sz, 1f)
                    return@runCatching ApkUpdateResult(
                        apkFile = targetFile,
                        usedIncrementalPatch = false,
                        downloadedBytes = 0L,
                        savedBytes = sz,
                        reusedCache = true,
                    )
                }
            }

            // 清理旧安装包与临时文件，避免占空间
            dir.listFiles()?.forEach { f ->
                if (f.name != partFile.name && f.name != patchPartFile.name) f.delete()
            }
            if (partFile.exists()) partFile.delete()
            if (patchPartFile.exists()) patchPartFile.delete()

            // 2. 优先尝试 APK 二进制差分增量更新（失败任意一环均自动无缝回退全量下载）
            val matchedPatch = findMatchingPatch(context, manifest)
            val oldApk = if (matchedPatch != null) installedApkFile(context) else null
            if (matchedPatch != null && oldApk != null) {
                val incResult = runCatching {
                    val patchSizeLabel = formatByteSize(matchedPatch.patchSizeBytes)
                    onStatus(
                        if (patchSizeLabel.isNotBlank()) {
                            "正在增量下载补丁（$patchSizeLabel）…"
                        } else {
                            "正在增量下载更新补丁…"
                        }
                    )
                    val dlPatch = downloadWithFallback(
                        url = matchedPatch.patchUrl,
                        destFile = patchPartFile,
                        expectedSize = matchedPatch.patchSizeBytes,
                        expectedSha256 = matchedPatch.patchSha256,
                        shaMismatchMessage = "补丁 SHA-256 校验失败",
                        onStatus = onStatus,
                        onProgress = { dl, total ->
                            val frac = if (total > 0L) (dl.toFloat() / total.toFloat()).coerceIn(0f, 1f) * 0.90f else 0f
                            onProgress(dl, total, frac)
                        },
                    )

                    onStatus("补丁校验通过，正在流式合并安装包…")
                    onProgress(dlPatch.bytes, dlPatch.bytes, 0.94f)
                    ApkPatcher.applyPatch(oldApk, patchPartFile, partFile).getOrThrow()

                    onStatus("正在校验合成后的完整安装包…")
                    onProgress(dlPatch.bytes, dlPatch.bytes, 0.98f)
                    val mergedSha = sha256OfFile(partFile)
                    if (!mergedSha.equals(manifest.sha256, ignoreCase = true)) {
                        error("合并后的安装包 SHA-256 校验不匹配")
                    }

                    patchPartFile.delete()
                    promotePartFile(partFile, targetFile)
                    onProgress(dlPatch.bytes, dlPatch.bytes, 1f)

                    val fullSize = manifest.sizeBytes.takeIf { it > 0L } ?: targetFile.length()
                    ApkUpdateResult(
                        apkFile = targetFile,
                        usedIncrementalPatch = true,
                        downloadedBytes = dlPatch.bytes,
                        savedBytes = (fullSize - dlPatch.bytes).coerceAtLeast(0L),
                    )
                }

                if (incResult.isSuccess) {
                    return@runCatching incResult.getOrThrow()
                }
                // 清理残余临时文件，静默回退至全量下载
                runCatching { patchPartFile.delete() }
                runCatching { partFile.delete() }
                onStatus("增量更新异常，已自动切换全量下载…")
                onProgress(0L, manifest.sizeBytes, 0f)
            }

            // 3. 全量下载与严格 SHA-256 校验（支持优选节点失败自动切备用源）
            onStatus("正在通过优选节点下载完整安装包…")
            val dlFull = downloadWithFallback(
                url = manifest.downloadUrl,
                destFile = partFile,
                expectedSize = manifest.sizeBytes,
                expectedSha256 = manifest.sha256,
                shaMismatchMessage = "安装包 SHA-256 校验失败，请重试下载",
                onStatus = onStatus,
                onProgress = { dl, total ->
                    val frac = if (total > 0L) (dl.toFloat() / total.toFloat()).coerceIn(0f, 1f) * 0.99f else 0f
                    onProgress(dl, total, frac)
                },
            )

            promotePartFile(partFile, targetFile)
            onProgress(dlFull.bytes, dlFull.bytes, 1f)
            ApkUpdateResult(
                apkFile = targetFile,
                usedIncrementalPatch = false,
                downloadedBytes = dlFull.bytes,
                savedBytes = 0L,
            )
        }
    }

    internal data class StreamDownloadStats(
        val bytes: Long,
        val sha256: String,
    )

    internal fun downloadWithFallback(
        url: String,
        destFile: File,
        expectedSize: Long,
        expectedSha256: String,
        shaMismatchMessage: String,
        onStatus: (String) -> Unit = {},
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit = { _, _ -> },
        knownBases: List<String> = KNOWN_RELEASE_BASES,
        downloader: (String, File, Long, (Long, Long) -> Unit) -> StreamDownloadStats = ::streamDownloadToFile,
    ): StreamDownloadStats {
        val candidates = buildDownloadCandidateUrls(url, knownBases = knownBases)
        if (candidates.isEmpty()) error("下载地址为空")

        var lastError: Throwable? = null
        for ((index, candidate) in candidates.withIndex()) {
            if (Thread.currentThread().isInterrupted) {
                runCatching { destFile.delete() }
                throw InterruptedException("下载已取消")
            }
            if (index > 0) {
                onStatus("优选节点暂不可用，已切换备用通道重试…")
                onProgress(0L, expectedSize)
            }
            try {
                val stats = downloader(candidate, destFile, expectedSize, onProgress)
                if (expectedSha256.isNotBlank() && !stats.sha256.equals(expectedSha256, ignoreCase = true)) {
                    runCatching { destFile.delete() }
                    throw IllegalStateException(shaMismatchMessage)
                }
                return stats
            } catch (err: InterruptedException) {
                runCatching { destFile.delete() }
                throw err
            } catch (err: Throwable) {
                runCatching { destFile.delete() }
                lastError = err
            }
        }
        throw lastError ?: IllegalStateException("下载失败，请稍后重试")
    }

    private fun streamDownloadToFile(
        url: String,
        destFile: File,
        expectedSize: Long,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit,
    ): StreamDownloadStats {
        if (destFile.exists()) destFile.delete()
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", QqHttp.WEB_UA)
            .get()
            .build()

        val digest = MessageDigest.getInstance("SHA-256")
        var downloaded = 0L
        val call = QqHttp.downloadClient.newCall(req)
        call.execute().use { resp ->
            if (!resp.isSuccessful) {
                error("下载失败 (HTTP ${resp.code})")
            }
            val body = resp.body ?: error("响应体为空")
            val total = body.contentLength().takeIf { it > 0L } ?: expectedSize
            val buf = ByteArray(32 * 1024)
            var lastReportMs = 0L
            body.byteStream().use { input ->
                FileOutputStream(destFile).use { out ->
                    while (true) {
                        if (Thread.currentThread().isInterrupted) {
                            call.cancel()
                            throw InterruptedException("下载已取消")
                        }
                        val read = input.read(buf)
                        if (read < 0) break
                        out.write(buf, 0, read)
                        digest.update(buf, 0, read)
                        downloaded += read
                        val now = System.currentTimeMillis()
                        if (now - lastReportMs >= 120L) {
                            lastReportMs = now
                            onProgress(downloaded, total)
                        }
                    }
                    out.flush()
                }
            }
            onProgress(downloaded, if (total > 0L) total else downloaded)
        }

        if (downloaded <= 0L) {
            destFile.delete()
            error("下载到的文件为空")
        }
        val actualSha = FormatUtils.bytesToHex(digest.digest())
        return StreamDownloadStats(bytes = downloaded, sha256 = actualSha)
    }

    private fun promotePartFile(partFile: File, targetFile: File) {
        if (targetFile.exists()) targetFile.delete()
        if (!partFile.renameTo(targetFile)) {
            partFile.copyTo(targetFile, overwrite = true)
            partFile.delete()
        }
    }

    /**
     * 扫描本机真正可接收 APK 的安装器（与吉听一致：优先发现 EVCC `com.kooo.evcc` 与系统 PackageInstaller）。
     */
    fun discoverInstallerTargets(context: Context, apkFile: File? = null): List<ApkInstallerTarget> {
        val pm = context.packageManager
        val probeUri = runCatching {
            if (apkFile != null && apkFile.isFile) {
                FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apkFile)
            } else {
                Uri.parse("content://${context.packageName}.fileprovider/apk_updates/probe.apk")
            }
        }.getOrElse { Uri.parse("content://${context.packageName}.fileprovider/apk_updates/probe.apk") }

        val probeIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(probeUri, APK_MIME)
        }
        val resolved = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.queryIntentActivities(
                    probeIntent,
                    PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_DEFAULT_ONLY.toLong()),
                )
            } else {
                @Suppress("DEPRECATION")
                pm.queryIntentActivities(probeIntent, PackageManager.MATCH_DEFAULT_ONLY)
            }
        }.getOrDefault(emptyList())

        val seen = LinkedHashSet<ComponentName>()
        val targets = ArrayList<ApkInstallerTarget>()

        for (ri in resolved) {
            val ai = ri.activityInfo ?: continue
            if (!ai.exported || !ai.enabled || !ai.applicationInfo.enabled) continue
            val perm = ai.permission
            if (perm != null &&
                perm != "android.permission.REQUEST_INSTALL_PACKAGES" &&
                context.checkSelfPermission(perm) != PackageManager.PERMISSION_GRANTED
            ) {
                continue
            }

            val pkg = ai.packageName
            val isEvcc = pkg == EVCC_PACKAGE
            val isSystemApp = (ai.applicationInfo.flags and
                (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) != 0
            val isKnownPkgInstaller = pkg.contains("packageinstaller", ignoreCase = true) ||
                pkg in PERMISSION_CONTROLLER_PKGS
            val isPrivilegedInstallerSuffix = KNOWN_INSTALLER_SUFFIXES.any { pkg.endsWith(it, ignoreCase = true) } &&
                pm.checkPermission("android.permission.INSTALL_PACKAGES", pkg) == PackageManager.PERMISSION_GRANTED

            if (isEvcc || (isSystemApp && (isKnownPkgInstaller || isPrivilegedInstallerSuffix))) {
                val comp = ComponentName(pkg, ai.name)
                if (seen.add(comp)) {
                    targets += ApkInstallerTarget(
                        component = comp,
                        label = if (isEvcc) "EVCC 安装" else "系统安装器",
                        isEvcc = isEvcc,
                    )
                }
            }
        }

        // EVCC 优先排在系统安装器前面（领克车机更友好）
        return targets.sortedBy { if (it.isEvcc) 0 else 1 }
    }

    private val adbWatchdogExecutor by lazy {
        Executors.newSingleThreadScheduledExecutor { r ->
            Thread(r, "qqmusic-adb-watchdog").apply { isDaemon = true }
        }
    }

    /**
     * 通道 A：通过本机回环 ADB（127.0.0.1:5555）直接覆盖安装（参考吉听车机核心方案）。
     * - 持久化 RSA 密钥对存放在 `noBackupFilesDir/adb_update_key`，首次授权一次后后续免确认；
     * - 自动读取当前 Android 多用户 ID（`Process.myUid() / 100000`），避免车机多用户装错用户空间；
     * - 优先走 `abb_exec` → `cmd` 流式免落盘安装，失败或不支持时自动回落 `sync` 推送（显式 0644 权限绕过 unix:mode 兼容坑）+ `pm install`；
     * - 配备 120s 独立看门狗强关连接，避免车机异常断流导致卡死。
     */
    fun installViaLocalAdb(context: Context, apkFile: File): Result<String> {
        return runCatching {
            if (!apkFile.isFile) error("安装包文件不存在，请重新下载")
            val userId = Process.myUid() / 100000
            val keyPair = loadOrGenerateAdbKeyPair(context)

            Dadb.create(
                host = ADB_HOST,
                port = ADB_PORT,
                keyPair = keyPair,
                connectTimeout = 5_000,
                socketTimeout = 120_000,
            ).use { dadb ->
                val watchdog = adbWatchdogExecutor.schedule(
                    { runCatching { dadb.close() } },
                    120L,
                    TimeUnit.SECONDS,
                )
                try {
                    val options = arrayOf("-r", "--user", userId.toString())
                    var installed = false
                    var lastReason = ""

                    // 1. 优先 abb_exec 流式免落盘安装
                    if (!installed && dadb.supportsFeature("abb_exec")) {
                        val args = arrayOf(
                            "package",
                            "install",
                            "-S",
                            apkFile.length().toString(),
                            *options,
                        )
                        runCatching {
                            dadb.abbExec(*args).use { stream ->
                                apkFile.source().use { src ->
                                    stream.sink.writeAll(src)
                                    stream.sink.flush()
                                }
                                val output = stream.source.readString(Charsets.UTF_8).trim()
                                if (output.startsWith("Success")) {
                                    installed = true
                                } else {
                                    lastReason = output
                                }
                            }
                        }.onFailure { err ->
                            lastReason = err.message.orEmpty()
                        }
                    }

                    // 2. 次选 cmd 流式免落盘安装
                    if (!installed && dadb.supportsFeature("cmd")) {
                        runCatching {
                            when (val res = dadb.install(apkFile, *options)) {
                                is InstallResult.Success -> installed = true
                                is InstallResult.Failure -> lastReason = res.reason
                            }
                        }.onFailure { err ->
                            lastReason = err.message.orEmpty()
                        }
                    }

                    // 3. 兜底 sync 推送 + pm install（显式 0644 mode，避免 Android FUSE 下 Files.getAttribute("unix:mode") 异常）
                    if (!installed) {
                        val remotePath = "/data/local/tmp/${context.packageName}-update-u$userId.apk"
                        try {
                            when (val pushRes = dadb.push(apkFile, remotePath, mode = 0x1A4, lastModifiedMs = apkFile.lastModified())) {
                                is SyncResult.Success -> Unit
                                is SyncResult.Failure -> error("ADB 推送安装包失败：${pushRes.reason}")
                            }
                            val resp = dadb.shell("pm install -r --user $userId \"$remotePath\"")
                            val out = resp.allOutput.trim()
                            if (resp.exitCode == 0 && out.startsWith("Success")) {
                                installed = true
                            } else {
                                lastReason = out.ifBlank { "exit=${resp.exitCode}" }
                            }
                        } finally {
                            runCatching { dadb.shell("rm -f \"$remotePath\"") }
                        }
                    }

                    if (!installed) {
                        error("ADB 安装返回失败：${lastReason.ifBlank { "未知错误" }}")
                    }
                } finally {
                    watchdog.cancel(false)
                }
            }
            "ADB 覆盖安装成功，应用即将重启更新"
        }.recoverCatching { err ->
            val friendly = when (err) {
                is ConnectException ->
                    "无法连接本机 ADB（127.0.0.1:5555），请先在车机开启 ADB 调试，或改用下方 EVCC / 系统安装器 / Download 安装"
                is SocketTimeoutException ->
                    "等待车机 ADB 调试授权超时：若屏幕弹出「允许调试」弹窗，请勾选始终允许并确认后重试"
                else -> err.message ?: "ADB 安装失败，请改用其他方式"
            }
            throw IllegalStateException(friendly, err)
        }
    }

    /**
     * 通道 B / C：显式拉起 EVCC 或系统安装器（含 Component + ClipData + URI 显式授权）。
     * - EVCC 通道跳过 `canRequestPackageInstalls()`，解决 Flyme Auto 无未知来源开关的问题；
     * - 系统安装器未授未知来源权限时安全跳转设置页，若车机阉割设置页则友好降级提示不崩溃。
     */
    fun launchInstallerTarget(
        context: Context,
        apkFile: File,
        target: ApkInstallerTarget?,
        savedDownloadName: String = "",
    ): Result<String> {
        return runCatching {
            if (!apkFile.isFile) error("安装包文件不存在，请重新下载")

            val useEvcc = target?.isEvcc == true
            if (!useEvcc && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !context.packageManager.canRequestPackageInstalls()) {
                val opened = openUnknownSourcesSettings(context)
                val dlTip = if (savedDownloadName.isNotBlank()) "，或前往 Download 手动覆盖安装" else ""
                val msg = if (opened) {
                    "请先开启「七天」的安装未知应用权限，返回后重试；也可选择 ADB 安装$dlTip"
                } else {
                    "当前车机未开放「安装未知应用」设置页，请优先选择「ADB 安装」或「EVCC 安装」$dlTip"
                }
                return@runCatching msg
            }

            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                apkFile,
            )

            val installIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, APK_MIME)
                if (target != null) {
                    component = target.component
                }
                clipData = ClipData.newRawUri("七天更新包", uri)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                putExtra(Intent.EXTRA_RETURN_RESULT, true)
            }

            if (target != null) {
                runCatching {
                    context.grantUriPermission(
                        target.component.packageName,
                        uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION,
                    )
                }
            }

            context.startActivity(installIntent)
            if (useEvcc) {
                "已交由 EVCC 安装器处理，请在弹窗中确认升级"
            } else {
                "已唤起系统安装器，请确认完成升级"
            }
        }
    }

    /**
     * 通道 D：将校验通过的 APK 免权限另存至公共 `Download/` 目录（Android 10+ MediaStore.Downloads），
     * 便于在封闭车机上通过文件管理器或车机助手手动点击覆盖安装。
     */
    fun saveApkToPublicDownloads(
        context: Context,
        apkFile: File,
        versionName: String,
    ): Result<String> {
        return runCatching {
            if (!apkFile.isFile) error("安装包文件不存在")
            val safeVer = versionName.removePrefix("v").replace(SAFE_VER_REGEX, "_")
            val displayName = "七天-v$safeVer.apk"
            val resolver = context.contentResolver

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                // 清理同名旧记录（仅限本应用创建的条目），避免产生 (1)(2) 重复文件
                runCatching {
                    resolver.delete(
                        MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                        "${MediaStore.MediaColumns.DISPLAY_NAME} = ?",
                        arrayOf(displayName),
                    )
                }

                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
                    put(MediaStore.MediaColumns.MIME_TYPE, APK_MIME)
                    put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/")
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                }
                val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    ?: error("无法写入 Download 目录")
                try {
                    resolver.openOutputStream(uri)?.use { out ->
                        FileInputStream(apkFile).use { input ->
                            val buf = ByteArray(64 * 1024)
                            while (true) {
                                val n = input.read(buf)
                                if (n < 0) break
                                out.write(buf, 0, n)
                            }
                            out.flush()
                        }
                    } ?: error("无法打开 Download 输出流")

                    val done = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
                    resolver.update(uri, done, null, null)
                } catch (e: Throwable) {
                    runCatching { resolver.delete(uri, null, null) }
                    throw e
                }
                "Download/$displayName"
            } else {
                @Suppress("DEPRECATION")
                val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                if (!dir.exists()) dir.mkdirs()
                val dst = File(dir, displayName)
                apkFile.copyTo(dst, overwrite = true)
                "Download/$displayName"
            }
        }
    }

    private fun openUnknownSourcesSettings(context: Context): Boolean {
        val withPkg = Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${context.packageName}"),
        ).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }

        val openedWithPkg = runCatching {
            context.startActivity(withPkg)
            true
        }.getOrElse { err ->
            if (err is ActivityNotFoundException || err is SecurityException) false else false
        }
        if (openedWithPkg) return true

        val fallback = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(fallback)
            true
        }.getOrDefault(false)
    }

    internal fun runLocalAdbShell(
        context: Context,
        command: String,
        timeoutMs: Long = 6_000L,
    ): Result<String> = runCatching {
        val keyPair = loadOrGenerateAdbKeyPair(context)
        Dadb.create(
            host = ADB_HOST,
            port = ADB_PORT,
            keyPair = keyPair,
            connectTimeout = 3_000,
            socketTimeout = timeoutMs.toInt().coerceIn(2_000, 30_000),
        ).use { dadb ->
            val watchdog = adbWatchdogExecutor.schedule(
                { runCatching { dadb.close() } },
                (timeoutMs / 1000L).coerceAtLeast(3L),
                TimeUnit.SECONDS,
            )
            try {
                val resp = dadb.shell(command)
                val out = resp.allOutput.trim()
                if (resp.exitCode != 0 && out.isBlank()) {
                    error("ADB exit=${resp.exitCode}")
                }
                out
            } finally {
                watchdog.cancel(false)
            }
        }
    }

    internal fun loadOrGenerateAdbKeyPair(context: Context): AdbKeyPair = synchronized(adbKeyLock) {
        val dir = File(context.noBackupFilesDir, "adb_update_key").apply { mkdirs() }
        val priv = File(dir, "adbkey")
        val pub = File(dir, "adbkey.pub")
        if (!priv.isFile || !pub.isFile) {
            runCatching { priv.delete() }
            runCatching { pub.delete() }
            AdbKeyPair.generate(priv, pub)
        }
        AdbKeyPair.read(priv, pub)
    }

    private fun sha256OfFile(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(32 * 1024)
            while (true) {
                val read = input.read(buf)
                if (read < 0) break
                digest.update(buf, 0, read)
            }
        }
        return FormatUtils.bytesToHex(digest.digest())
    }
}

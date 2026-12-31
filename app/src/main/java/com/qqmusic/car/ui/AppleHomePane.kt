package com.qqmusic.car.ui

import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import android.graphics.LinearGradient as AndroidLinearGradient
import android.graphics.Paint as AndroidPaint
import android.graphics.RadialGradient as AndroidRadialGradient
import android.graphics.Shader as AndroidShader
import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.LocalOverscrollFactory
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qqmusic.car.cache.AppMemoryCacheRegistry
import com.qqmusic.car.data.AlbumArea
import com.qqmusic.car.data.AlbumSummary
import com.qqmusic.car.data.ChartInfo
import com.qqmusic.car.data.PlaylistSummary
import com.qqmusic.car.data.RecommendEntryCard
import com.qqmusic.car.data.Song
import com.qqmusic.car.ui.components.SongQualityBadge
import kotlinx.coroutines.launch
import java.util.Calendar
import kotlin.math.roundToInt

/**
 * Apple Music 风格「主页（Home）」× Emil Kowalski 设计工程精工版：
 * - 顶层采用纵向杂志策展画廊：大标题页眉 → 为你精选大海报卡横滑架 → 今日精选多列 4 行单曲架 → 无框大封面精选歌单 → 艺术渐变排行榜 → 你的资料库；
 * - 点击任意大海报、歌单、专辑、排行榜或「查看全部」统一弹出 iOS 风格压屏窗（底层主页稳态常驻，零切换重绘）。
 */
@Composable
internal fun AppleHomePane(
    ui: CarUiState,
    isLoggedIn: Boolean,
    nickname: String,
    currentSong: Song?,
    isRadioMode: Boolean,
    isPlaying: Boolean,
    onSelectSection: (DiscoverSection) -> Unit,
    onSelectChart: (Int) -> Unit,
    onOpenSquareTab: () -> Unit,
    onOpenNewAlbumSquare: () -> Unit,
    onOpenPublicPlaylist: (PlaylistSummary) -> Unit,
    onOpenAlbum: (AlbumSummary) -> Unit,
    onOpenCollectedAlbumsLibrary: () -> Unit,
    onOpenMyPlaylistDetail: (String) -> Unit,
    onCreatePlaylist: () -> Unit,
    onRefreshAll: () -> Unit,
    onRefreshForYou: () -> Unit,
    onOpenEntryCard: (RecommendEntryCard) -> Unit,
    onOpenLoginDialog: () -> Unit,
    onPlaySongs: (List<Song>, Int) -> Unit,
    onTogglePlayPause: () -> Unit = {},
    onPlayGuessRadio: (Int) -> Unit,
    onToggleFavorite: (Song) -> Unit,
) {
    AppleHomeGalleryFeed(
        ui = ui,
        isLoggedIn = isLoggedIn,
        nickname = nickname,
        currentSong = currentSong,
        isRadioMode = isRadioMode,
        isPlaying = isPlaying,
        onSelectSection = onSelectSection,
        onOpenSquareTab = onOpenSquareTab,
        onOpenNewAlbumSquare = onOpenNewAlbumSquare,
        onOpenChart = { topId ->
            onSelectChart(topId)
            onSelectSection(DiscoverSection.CHARTS)
        },
        onOpenPublicPlaylist = onOpenPublicPlaylist,
        onOpenAlbum = onOpenAlbum,
        onOpenCollectedAlbumsLibrary = onOpenCollectedAlbumsLibrary,
        onOpenMyPlaylist = onOpenMyPlaylistDetail,
        onCreatePlaylist = onCreatePlaylist,
        onOpenLoginDialog = onOpenLoginDialog,
        onRefreshAll = onRefreshAll,
        onRefreshForYou = onRefreshForYou,
        onOpenEntryCard = onOpenEntryCard,
        onPlaySongs = onPlaySongs,
        onTogglePlayPause = onTogglePlayPause,
        onPlayGuessRadio = onPlayGuessRadio,
        onToggleFavorite = onToggleFavorite,
    )
}

/**
 * 首页合集 / 榜单 / 推荐专题 / 我的资料库 / 我的歌单详情统一压屏窗内容宿主。
 */
@Composable
internal fun AppleDiscoverDetailSheetContent(
    ui: CarUiState,
    isLoggedIn: Boolean,
    currentSong: Song?,
    isPlaying: Boolean,
    pullScope: PullDismissScope,
    onSelectSection: (DiscoverSection) -> Unit,
    onSelectChart: (Int) -> Unit,
    onOpenAlbum: (AlbumSummary) -> Unit,
    onOpenMyPlaylistDetail: (String) -> Unit,
    onSelectLibraryFilter: (LibraryFilter) -> Unit,
    onLibrarySearchChange: (String) -> Unit,
    onCreatePlaylist: () -> Unit,
    onDeletePlaylist: (PlaylistSummary) -> Unit,
    onUncollectPlaylist: (PlaylistSummary) -> Unit,
    onRemoveFromPlaylist: (PlaylistSummary, Song) -> Unit,
    onRefreshMyPlaylists: () -> Unit,
    onRefreshAll: () -> Unit,
    onRefreshGuess: () -> Unit,
    onRefreshForYou: () -> Unit,
    onOpenLoginDialog: () -> Unit,
    onPlaySongs: (List<Song>, Int) -> Unit,
    onShuffleSongs: (List<Song>) -> Unit,
    onPlayGuessRadio: (Int) -> Unit,
    onToggleFavorite: (Song) -> Unit,
    onPlayNext: (Song) -> Unit,
    onAddToPlaylist: (Song) -> Unit,
) {
    val currentSongMid = currentSong?.mid
    CompositionLocalProvider(LocalInOverlayDrawer provides true) {
        when (ui.discoverSection) {
            DiscoverSection.HOME -> Unit

                    DiscoverSection.DAILY_30 -> {
                        val dailySongs = ui.daily30Songs
                        val coverList = remember(dailySongs) { dailySongs.mapNotNull { it.coverUrl.takeIf(String::isNotBlank) }.distinct().take(4) }
                        AppleCollectionDetailPane(
                            eyebrow = "DAILY MIX",
                            title = ui.daily30Title.ifBlank { "每日30首" },
                            subtitle = buildArtistPreview(dailySongs, fallback = "根据你的近期听歌品味每日更新"),
                            coverUrl = ui.daily30CoverUrl.ifBlank { coverList.firstOrNull().orEmpty() },
                            mosaicCovers = if (ui.daily30CoverUrl.isBlank()) coverList else emptyList(),
                            accentColor = CarColors.AccentGreen,
                            songs = dailySongs,
                            isLoading = ui.isLoadingDaily30,
                            loadingText = "正在拉取今日专属 30 首…",
                            error = ui.daily30Error,
                            needsLogin = !isLoggedIn,
                            loginPrompt = "登录后解锁你的专属「每日 30 首」",
                            showRank = true,
                            currentSongMid = currentSongMid,
                            isPlaying = isPlaying,
                            favoriteSongMids = ui.favoriteSongMids,
                            secondaryActionLabel = "刷新",
                            pullScope = pullScope,
                            onGoLogin = onOpenLoginDialog,
                            onPlayAll = { onPlaySongs(dailySongs, 0) },
                            onShuffleAll = { onShuffleSongs(dailySongs) },
                            onSecondaryAction = if (isLoggedIn) onRefreshAll else null,
                            onPlaySong = { idx -> onPlaySongs(dailySongs, idx) },
                            onToggleFavorite = onToggleFavorite,
                            onPlayNext = onPlayNext,
                            onAddToPlaylist = onAddToPlaylist,
                        )
                    }

                    DiscoverSection.GUESS_RADIO -> {
                        val guessSongs = ui.guessSongs
                        val coverList = remember(guessSongs) { guessSongs.mapNotNull { it.coverUrl.takeIf(String::isNotBlank) }.distinct().take(4) }
                        AppleCollectionDetailPane(
                            eyebrow = "INFINITE RADIO",
                            title = "猜你喜欢电台",
                            subtitle = buildArtistPreview(guessSongs, fallback = "无限漫游电台 · 播完自动续拉下一批"),
                            coverUrl = coverList.firstOrNull().orEmpty(),
                            mosaicCovers = coverList,
                            accentColor = CarColors.AccentViolet,
                            songs = guessSongs,
                            isLoading = ui.isLoadingGuess,
                            loadingText = "正在为你调频「猜你喜欢」…",
                            error = ui.guessError,
                            needsLogin = !isLoggedIn,
                            loginPrompt = "登录后开启「猜你喜欢」无限漫游电台",
                            showRank = false,
                            primaryActionLabel = "开播电台",
                            secondaryActionLabel = "换一批",
                            currentSongMid = currentSongMid,
                            isPlaying = isPlaying,
                            favoriteSongMids = ui.favoriteSongMids,
                            pullScope = pullScope,
                            onGoLogin = onOpenLoginDialog,
                            onPlayAll = { onPlayGuessRadio(0) },
                            onShuffleAll = null,
                            onSecondaryAction = if (isLoggedIn) onRefreshGuess else null,
                            onPlaySong = { idx -> onPlayGuessRadio(idx) },
                            onToggleFavorite = onToggleFavorite,
                            onPlayNext = onPlayNext,
                            onAddToPlaylist = onAddToPlaylist,
                        )
                    }

                    DiscoverSection.FOR_YOU -> {
                        val forYouSongs = ui.forYouSongs
                        val coverList = remember(forYouSongs) { forYouSongs.mapNotNull { it.coverUrl.takeIf(String::isNotBlank) }.distinct().take(4) }
                        AppleCollectionDetailPane(
                            eyebrow = "FOR YOU",
                            title = ui.forYouTitle.ifBlank { "为你推荐" },
                            subtitle = buildArtistPreview(forYouSongs, fallback = "实时精选的个性化单曲流"),
                            coverUrl = coverList.firstOrNull().orEmpty(),
                            mosaicCovers = coverList,
                            accentColor = CarColors.AccentSky,
                            songs = forYouSongs,
                            isLoading = ui.isLoadingForYou,
                            loadingText = "正在加载个性推荐曲目…",
                            error = ui.forYouError,
                            needsLogin = false,
                            loginPrompt = "",
                            showRank = false,
                            secondaryActionLabel = "换一批",
                            currentSongMid = currentSongMid,
                            isPlaying = isPlaying,
                            favoriteSongMids = ui.favoriteSongMids,
                            pullScope = pullScope,
                            onGoLogin = onOpenLoginDialog,
                            onPlayAll = { onPlaySongs(forYouSongs, 0) },
                            onShuffleAll = { onShuffleSongs(forYouSongs) },
                            onSecondaryAction = onRefreshForYou,
                            onPlaySong = { idx -> onPlaySongs(forYouSongs, idx) },
                            onToggleFavorite = onToggleFavorite,
                            onPlayNext = onPlayNext,
                            onAddToPlaylist = onAddToPlaylist,
                        )
                    }

                    DiscoverSection.ENTRY_CARD -> {
                        val card = ui.selectedEntryCard
                        val cardSongs = ui.entryCardSongs
                        val coverList = remember(cardSongs) { cardSongs.mapNotNull { it.coverUrl.takeIf(String::isNotBlank) }.distinct().take(4) }
                        AppleCollectionDetailPane(
                            eyebrow = "CURATED",
                            title = card?.title ?: "推荐专题",
                            subtitle = card?.subtitle?.takeIf { it.isNotBlank() }
                                ?: buildArtistPreview(cardSongs, fallback = "编辑精选专题歌单"),
                            coverUrl = card?.coverUrl?.takeIf { it.isNotBlank() } ?: coverList.firstOrNull().orEmpty(),
                            mosaicCovers = if (card?.coverUrl.isNullOrBlank()) coverList else emptyList(),
                            accentColor = CarColors.AccentRose,
                            songs = cardSongs,
                            isLoading = ui.isLoadingEntryCard,
                            loadingText = "正在加载「${card?.title.orEmpty()}」…",
                            error = ui.entryCardError,
                            needsLogin = false,
                            loginPrompt = "",
                            showRank = false,
                            currentSongMid = currentSongMid,
                            isPlaying = isPlaying,
                            favoriteSongMids = ui.favoriteSongMids,
                            pullScope = pullScope,
                            onGoLogin = onOpenLoginDialog,
                            onPlayAll = { onPlaySongs(cardSongs, 0) },
                            onShuffleAll = { onShuffleSongs(cardSongs) },
                            onSecondaryAction = null,
                            onPlaySong = { idx -> onPlaySongs(cardSongs, idx) },
                            onToggleFavorite = onToggleFavorite,
                            onPlayNext = onPlayNext,
                            onAddToPlaylist = onAddToPlaylist,
                        )
                    }

                    DiscoverSection.CHARTS -> {
                        val activeChart = ui.charts.firstOrNull { it.topId == ui.selectedChartId } ?: ui.charts.firstOrNull()
                        val chartIndex = ui.charts.indexOfFirst { it.topId == ui.selectedChartId }.coerceAtLeast(0)
                        val chartSongs = ui.chartSongs
                        AppleChartsDetailPane(
                            charts = ui.charts,
                            selectedChartId = ui.selectedChartId,
                            activeChart = activeChart,
                            paletteIndex = chartIndex,
                            songs = chartSongs,
                            isLoading = ui.isLoadingChart,
                            error = ui.chartError,
                            currentSongMid = currentSongMid,
                            isPlaying = isPlaying,
                            favoriteSongMids = ui.favoriteSongMids,
                            pullScope = pullScope,
                            onSelectChart = onSelectChart,
                            onPlayAll = { onPlaySongs(chartSongs, 0) },
                            onShuffleAll = { onShuffleSongs(chartSongs) },
                            onPlaySong = { idx -> onPlaySongs(chartSongs, idx) },
                            onToggleFavorite = onToggleFavorite,
                            onPlayNext = onPlayNext,
                            onAddToPlaylist = onAddToPlaylist,
                        )
                    }

                    DiscoverSection.MY_LIBRARY -> AppleMyLibraryGridPane(
                        ui = ui,
                        isLoggedIn = isLoggedIn,
                        pullScope = pullScope,
                        onOpenLoginDialog = onOpenLoginDialog,
                        onSelectFilter = onSelectLibraryFilter,
                        onCreatePlaylist = onCreatePlaylist,
                        onRefresh = onRefreshMyPlaylists,
                        onOpenPlaylist = onOpenMyPlaylistDetail,
                        onOpenAlbum = onOpenAlbum,
                    )

                    DiscoverSection.MY_PLAYLIST_DETAIL -> AppleMyPlaylistDetailPane(
                        ui = ui,
                        currentSongMid = currentSongMid,
                        isPlaying = isPlaying,
                        pullScope = pullScope,
                        onOpenAllPlaylists = { onSelectSection(DiscoverSection.MY_LIBRARY) },
                        onSearchQueryChange = onLibrarySearchChange,
                        onPlaySongs = onPlaySongs,
                        onShuffleSongs = onShuffleSongs,
                        onDeletePlaylist = onDeletePlaylist,
                        onUncollectPlaylist = onUncollectPlaylist,
                        onToggleFavorite = onToggleFavorite,
                        onPlayNext = onPlayNext,
                        onAddToPlaylist = onAddToPlaylist,
                        onRemoveFromPlaylist = onRemoveFromPlaylist,
                    )
        }
    }
}

// ---- Apple Music 主画廊（Home Gallery Feed）----------------------------------

@Composable
private fun AppleHomeGalleryFeed(
    ui: CarUiState,
    isLoggedIn: Boolean,
    nickname: String,
    currentSong: Song?,
    isRadioMode: Boolean,
    isPlaying: Boolean,
    onSelectSection: (DiscoverSection) -> Unit,
    onOpenSquareTab: () -> Unit,
    onOpenNewAlbumSquare: () -> Unit,
    onOpenChart: (Int) -> Unit,
    onOpenPublicPlaylist: (PlaylistSummary) -> Unit,
    onOpenAlbum: (AlbumSummary) -> Unit,
    onOpenCollectedAlbumsLibrary: () -> Unit,
    onOpenMyPlaylist: (String) -> Unit,
    onCreatePlaylist: () -> Unit,
    onOpenLoginDialog: () -> Unit,
    onRefreshAll: () -> Unit,
    onRefreshForYou: () -> Unit,
    onOpenEntryCard: (RecommendEntryCard) -> Unit,
    onPlaySongs: (List<Song>, Int) -> Unit,
    onTogglePlayPause: () -> Unit,
    onPlayGuessRadio: (Int) -> Unit,
    onToggleFavorite: (Song) -> Unit,
) {
    val dateLabel = remember {
        val cal = Calendar.getInstance()
        val m = cal.get(Calendar.MONTH) + 1
        val d = cal.get(Calendar.DAY_OF_MONTH)
        val week = when (cal.get(Calendar.DAY_OF_WEEK)) {
            Calendar.SUNDAY -> "星期日"
            Calendar.MONDAY -> "星期一"
            Calendar.TUESDAY -> "星期二"
            Calendar.WEDNESDAY -> "星期三"
            Calendar.THURSDAY -> "星期四"
            Calendar.FRIDAY -> "星期五"
            else -> "星期六"
        }
        "${m}月${d}日 $week"
    }
    val greeting = remember(isLoggedIn, nickname) {
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        val period = when (hour) {
            in 5..11 -> "早上好"
            in 12..17 -> "下午好"
            in 18..22 -> "晚上好"
            else -> "夜深了"
        }
        if (isLoggedIn && nickname.isNotBlank()) "$period，$nickname" else "$period，发现好音乐"
    }

    val currentSongMid = currentSong?.mid
    val dailyCovers = remember(ui.daily30Songs, ui.forYouSongs) {
        val src = if (ui.daily30Songs.isNotEmpty()) ui.daily30Songs else ui.forYouSongs
        src.mapNotNull { it.coverUrl.takeIf(String::isNotBlank) }.distinct().take(3)
    }
    // 私人漫游处于活跃会话时（含切歌缓冲瞬间、暂停及后续续拉新歌），始终锁定当前漫游歌曲封面与名称，绝不闪回第 1 首
    val inRoamSession = isRadioMode && currentSong != null
    val roamPlaying = inRoamSession && isPlaying
    val roamSong = remember(inRoamSession, currentSong, ui.guessSongs, ui.forYouSongs) {
        if (inRoamSession) {
            currentSong
        } else {
            ui.guessSongs.firstOrNull() ?: ui.forYouSongs.firstOrNull()
        }
    }
    val spec = currentAppThemeSpec
    val roamCoverUrl = roamSong?.coverUrl.orEmpty()
    // 使用离散目标色替代 180ms 逐帧动画色，配合下方 drawWithCache 彻底消灭滑屏与切歌时的每帧 Brush 重建
    val roamAmbientState = rememberCoverAmbientTargetColor(roamCoverUrl, fallback = Color(0xFF5A1E46))

    // 顶部小屏 Hero 横滑与各货架各自独立的横向滚动状态（全部纳入封面预热滚动态自动退让）
    val compactHeroRowState = rememberLazyListState()
    val compactHeroSnapFling = rememberSnapFlingBehavior(lazyListState = compactHeroRowState)
    val moodRowState = rememberLazyListState()
    val playlistRowState = rememberLazyListState()
    val quickPickRowState = rememberLazyListState()
    val newAlbumRowState = rememberLazyListState()
    val chartRowState = rememberLazyListState()
    val myPlaylistRowState = rememberLazyListState()
    val collectedAlbumRowState = rememberLazyListState()
    val uiScope = rememberCoroutineScope()
    val verticalScrollState = rememberScrollState()

    // 预缓存所有货架切片，避免状态刷新时重复分配 ArrayList 破坏跳过重组
    val featuredPlaylists = remember(ui.homeFeaturedPlaylists, ui.squarePlaylists) {
        (ui.homeFeaturedPlaylists.ifEmpty { ui.squarePlaylists }).take(18)
    }
    val homeNewAlbums14 = remember(ui.homeNewAlbums) { ui.homeNewAlbums.take(14) }
    val myPlaylists16 = remember(ui.playlists) { ui.playlists.take(16) }
    val collectedAlbums16 = remember(ui.collectedAlbums) { ui.collectedAlbums.take(16) }

    // 「今日精选单曲」多列 4 行横向架数据源
    val quickPickSongs = remember(ui.daily30Songs, ui.forYouSongs, ui.chartSongs) {
        val primary = if (ui.daily30Songs.isNotEmpty()) ui.daily30Songs else ui.forYouSongs
        val secondary = if (ui.daily30Songs.isNotEmpty()) ui.forYouSongs else ui.chartSongs
        (primary + secondary).distinctBy { it.mid }.take(16)
    }
    val quickPickColumns = remember(quickPickSongs) { quickPickSongs.chunked(4) }
    val quickPickTargetSection = if (ui.daily30Songs.isNotEmpty()) DiscoverSection.DAILY_30 else DiscoverSection.FOR_YOU

    // 预热紧随各横滑货架初始可见区（前 3 项）之后的未显示封面（最多 9 张，静止 2.5s 后滴灌入队，滑屏立刻退让），
    // 避免与首屏 AsyncImage 重复请求同一批可见封面，也避免一次性向显存推入大量 AHardwareBuffer。
    val hostContext = LocalContext.current
    val warmTileUrls = remember(featuredPlaylists, homeNewAlbums14, myPlaylists16) {
        buildList(9) {
            featuredPlaylists.drop(3).take(3).forEach { if (it.coverUrl.isNotBlank()) add(it.coverUrl) }
            homeNewAlbums14.drop(3).take(3).forEach { if (it.effectiveCoverUrl.isNotBlank()) add(it.effectiveCoverUrl) }
            myPlaylists16.drop(3).take(3).forEach { if (it.coverUrl.isNotBlank()) add(it.coverUrl) }
        }.distinct()
    }
    LaunchedEffect(warmTileUrls) {
        if (warmTileUrls.isEmpty()) return@LaunchedEffect
        kotlinx.coroutines.delay(2_500L)
        val isScrolling: () -> Boolean = {
            verticalScrollState.isScrollInProgress ||
                compactHeroRowState.isScrollInProgress ||
                moodRowState.isScrollInProgress ||
                playlistRowState.isScrollInProgress ||
                quickPickRowState.isScrollInProgress ||
                newAlbumRowState.isScrollInProgress ||
                chartRowState.isScrollInProgress ||
                myPlaylistRowState.isScrollInProgress ||
                collectedAlbumRowState.isScrollInProgress
        }
        preloadCarCoversToGpu(
            context = hostContext,
            urls = warmTileUrls,
            bucketPx = 320,
            maxCount = 10,
            staggerMs = 120L,
            isBusyProvider = isScrolling,
        )
    }
    val dailyHeroMaskBrush = remember(spec) {
        val m = spec.heroCardMaskSolid
        Brush.horizontalGradient(
            0f to m,
            0.52f to m.copy(alpha = 0.92f),
            0.78f to m.copy(alpha = 0.22f),
            1f to Color.Transparent,
        )
    }
    val compactDailyBgBrush = remember(spec) {
        if (spec.isFrosted) {
            Brush.verticalGradient(
                0f to Color(0xFF363C49),
                0.48f to Color(0xFF262B35),
                1f to Color(0xFF1D212B),
            )
        } else {
            Brush.verticalGradient(
                0f to Color(0xFF283A5A),
                0.48f to Color(0xFF172032),
                1f to Color(0xFF0E121B),
            )
        }
    }
    val compactDailyBottomScrim = remember(spec) {
        if (spec.isFrosted) {
            Brush.verticalGradient(
                0f to Color.Transparent,
                0.38f to Color(0x221E222C),
                0.72f to Color(0xBA1E222C),
                1f to Color(0xEB1C2029),
            )
        } else {
            Brush.verticalGradient(
                0f to Color.Transparent,
                0.36f to Color(0x280D111A),
                0.70f to Color(0xCC0D111A),
                1f to Color(0xF60C1018),
            )
        }
    }

    // 推荐漫游专题画报卡（优先 QQ 音乐官方全部专题卡如歌手漫游/深夜频道/百万收藏，不足 3 张自动补齐）
    data class QuickMoodChip(
        val id: String,
        val title: String,
        val subtitle: String,
        val coverUrl: String,
        val onClick: () -> Unit,
    )
    val moodChips = remember(ui.entryCards, ui.forYouSongs, ui.chartSongs, ui.homeFeaturedPlaylists) {
        val out = ArrayList<QuickMoodChip>(6)
        ui.entryCards.take(6).forEach { card ->
            out += QuickMoodChip(
                id = "mood_${card.id}",
                title = card.title,
                subtitle = card.subtitle.ifBlank { "编辑精选漫游频道" },
                coverUrl = card.coverUrl,
                onClick = { onOpenEntryCard(card) },
            )
        }
        if (out.size < 3) {
            out += QuickMoodChip(
                id = "mood_foryou",
                title = ui.forYouTitle.ifBlank { "随便走走" },
                subtitle = ui.forYouSongs.firstOrNull()?.let { "从「${it.title}」开始探索" } ?: "从你没听过的歌开始",
                coverUrl = ui.forYouSongs.firstOrNull()?.coverUrl.orEmpty(),
                onClick = {
                    if (ui.forYouSongs.isNotEmpty()) onPlaySongs(ui.forYouSongs, 0)
                    else onSelectSection(DiscoverSection.FOR_YOU)
                },
            )
        }
        if (out.size < 3) {
            out += QuickMoodChip(
                id = "mood_hotchart",
                title = "热歌风向标",
                subtitle = ui.chartSongs.firstOrNull()?.let { "榜首：${it.title} - ${it.artists}" } ?: "实时热门单曲精选",
                coverUrl = ui.chartSongs.firstOrNull()?.coverUrl.orEmpty(),
                onClick = { onOpenChart(26) },
            )
        }
        if (out.size < 3) {
            out += QuickMoodChip(
                id = "mood_square",
                title = "精选歌单广场",
                subtitle = "按心情与语种发现好歌单",
                coverUrl = ui.homeFeaturedPlaylists.firstOrNull()?.coverUrl.orEmpty(),
                onClick = onOpenSquareTab,
            )
        }
        out
    }

    // （滚动状态与各货架预切片已在上方统一初始化）

    // 首页仅固定 8 个货架，采用 Column + verticalScroll 承载横向 LazyRow：
    // 实测对比外层 LazyColumn 反复销毁/Subcompose 嵌套 LazyRow 引发的 25ms measureAndLayout 尖峰，
    // Column + verticalScroll 配合 Compose 1.10.6 语义缓存可将每帧布局/重绘稳定锁在 0.3ms 级；
    // 并在首帧按三阶段无感错峰挂载屏外货架，兼顾冷启首帧速度与滚动零重建。
    val inOverlayDrawer = LocalInOverlayDrawer.current
    var shelfStage by remember(inOverlayDrawer) { mutableIntStateOf(if (inOverlayDrawer) 1 else 2) }
    LaunchedEffect(inOverlayDrawer) {
        if (inOverlayDrawer) {
            withFrameNanos { }
            withFrameNanos { }
            shelfStage = 2
            withFrameNanos { }
            withFrameNanos { }
            shelfStage = 3
        } else {
            withFrameNanos { }
            withFrameNanos { }
            shelfStage = 3
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val homeMaxWidth = maxWidth
        val isCompactHome = homeMaxWidth < 680.dp
        val hPad = if (isCompactHome) 14.dp else 28.dp
        val bottomPad = if (inOverlayDrawer) 24.dp else if (isCompactHome) 124.dp else 104.dp
        val featuredTileSize = if (isCompactHome) 142.dp else 168.dp
        val galleryTileSize = if (isCompactHome) 134.dp else 148.dp
        val chartTileSize = if (isCompactHome) 138.dp else 160.dp
        val quickPickColWidth = if (isCompactHome) {
            (homeMaxWidth - hPad * 2 - 22.dp).coerceIn(260.dp, 322.dp)
        } else {
            322.dp
        }
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(verticalScrollState)
                .padding(top = if (isCompactHome) 4.dp else 18.dp, bottom = bottomPad),
            verticalArrangement = Arrangement.spacedBy(if (isCompactHome) 14.dp else 22.dp),
        ) {
            // 宽屏独立主页保留日期与问候页眉；小区域/压屏窗直接释放顶部空间优先展示音乐内容
            if (!isCompactHome) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = hPad),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Bottom,
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Text(
                            text = dateLabel,
                            color = CarColors.TextMuted,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Medium,
                        )
                        Text(
                            text = greeting,
                            color = CarColors.TextPrimary,
                            fontSize = 31.sp,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = (-0.6).sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Box(
                        modifier = Modifier
                            .size(PlayerChromeTokens.TopControlHeight)
                            .background(spec.glassFill, CircleShape)
                            .frostedSatinSheen(spec, topAlpha = 0.05f)
                            .border(0.75.dp, spec.borderSubtle, CircleShape)
                            .tactileClickable(pressedScale = 0.90f, haptic = true, onClick = onRefreshAll),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "刷新主页",
                            tint = CarColors.TextSecondary,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }

            // 货架 1：双巨头 Hero 卡（宽屏左右并排 / 小窗口上下两张全宽大卡）
            val dailyList = if (ui.daily30Songs.isNotEmpty()) ui.daily30Songs else ui.forYouSongs
            val dailyLeadSong = dailyList.firstOrNull()
            val dailyActivePlaying = isPlaying && dailyList.any { it.mid == currentSongMid }
            val heroCardHeight = if (isCompactHome) 144.dp else 184.dp

            val dailyHeroCard: @Composable (Modifier) -> Unit = { cardMod ->
                val heroRadius = if (isCompactHome) 18.dp else 20.dp
                Box(
                    modifier = cardMod
                        .height(heroCardHeight)
                        .graphicsLayer {
                            shape = if (isCompactHome) RoundedCornerShape(18.dp) else HomeHeroCardShape
                            clip = true
                        }
                        .background(spec.heroCardBase)
                        .fastRoundRectBorder(0.85.dp, spec.borderSubtle, heroRadius)
                        .frostedSatinSheen(spec, topAlpha = 0.065f)
                        .tactileClickable(pressedScale = 0.985f, haptic = true) {
                            onSelectSection(DiscoverSection.DAILY_30)
                        },
                ) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.CenterEnd)
                                .padding(end = if (isCompactHome) 14.dp else 26.dp)
                                .size(width = if (isCompactHome) 144.dp else 196.dp, height = if (isCompactHome) 114.dp else 148.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            val fanConfigs = if (isCompactHome) {
                                listOf(Triple(0, -8f, (-28).dp), Triple(1, 1f, 0.dp), Triple(2, 8f, 28.dp))
                            } else {
                                listOf(Triple(0, -10f, (-44).dp), Triple(1, 1f, 0.dp), Triple(2, 10f, 44.dp))
                            }
                            fanConfigs.forEach { (idx, deg, xOff) ->
                                val url = dailyCovers.getOrNull(idx).orEmpty()
                                val boxSz = if (isCompactHome) (if (idx == 1) 86.dp else 76.dp) else (if (idx == 1) 114.dp else 102.dp)
                                Box(
                                    modifier = Modifier
                                        .size(boxSz)
                                        .graphicsLayer {
                                            rotationZ = deg
                                            translationX = xOff.toPx()
                                            shape = HomeFanCoverShape
                                            clip = true
                                        }
                                        .then(if (url.isBlank()) Modifier.background(Color(0xFF1E222E)) else Modifier)
                                        .fastRoundRectBorder(
                                            width = if (idx == 1) 1.25.dp else 1.dp,
                                            color = if (idx == 1) Color.White.copy(alpha = 0.24f) else Color.Black.copy(alpha = 0.45f),
                                            radius = 12.dp,
                                        ),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    if (url.isNotBlank()) {
                                        CarCoverImage(
                                            url = url,
                                            decodeSizeDp = 114.dp,
                                            contentDescription = null,
                                            placeholderColor = Color(0xFF1E222E),
                                            modifier = Modifier.fillMaxSize(),
                                        )
                                    } else {
                                        Icon(Icons.Rounded.Album, contentDescription = null, tint = CarColors.TextMuted, modifier = Modifier.size(26.dp))
                                    }
                                }
                            }
                        }

                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(dailyHeroMaskBrush),
                        )

                        Column(
                            modifier = Modifier
                                .fillMaxHeight()
                                .fillMaxWidth(if (isCompactHome) 0.64f else 0.58f)
                                .padding(horizontal = if (isCompactHome) 16.dp else 24.dp, vertical = if (isCompactHome) 14.dp else 22.dp),
                            verticalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    text = if (isLoggedIn) "每天 6:00 更新" else "登录后解锁个人推荐",
                                    color = CarColors.TextMuted,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Medium,
                                )
                                Text(
                                    text = ui.daily30Title.ifBlank { "每日推荐" },
                                    color = CarColors.TextPrimary,
                                    fontSize = if (isCompactHome) 20.sp else 24.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    letterSpacing = (-0.5).sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = when {
                                        dailyLeadSong != null -> "从「${dailyLeadSong.title}」听起"
                                        ui.isLoadingDaily30 -> "正在调制今日专属歌单…"
                                        else -> "为你精选 30 首贴合口味的好歌"
                                    },
                                    color = CarColors.TextSecondary,
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }

                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = spec.heroActionBg,
                                modifier = Modifier
                                    .height(PlayerChromeTokens.CardActionSize)
                                    .tactileClickable(pressedScale = 0.94f, haptic = true) {
                                        if (dailyActivePlaying) {
                                            onTogglePlayPause()
                                        } else if (dailyList.isNotEmpty()) {
                                            val curIdx = dailyList.indexOfFirst { it.mid == currentSongMid }
                                            if (curIdx >= 0 && !isRadioMode) {
                                                onTogglePlayPause()
                                            } else {
                                                onPlaySongs(dailyList, 0)
                                            }
                                        } else if (!isLoggedIn) {
                                            onOpenLoginDialog()
                                        } else {
                                            onSelectSection(DiscoverSection.DAILY_30)
                                        }
                                    },
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 16.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Icon(
                                        imageVector = if (dailyActivePlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                        contentDescription = null,
                                        tint = spec.heroActionFg,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Text(
                                        text = if (dailyActivePlaying) "播放中" else "播放",
                                        color = spec.heroActionFg,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
                            }
                        }
                }
            }

            val shownRoamSong = roamSong
            val roamHeroCard: @Composable (Modifier) -> Unit = { cardMod ->
                val heroRadius = if (isCompactHome) 18.dp else 20.dp
                Box(
                    modifier = cardMod
                        .height(heroCardHeight)
                        .graphicsLayer {
                            shape = if (isCompactHome) RoundedCornerShape(18.dp) else HomeHeroCardShape
                            clip = true
                        }
                        .background(spec.heroCardBase)
                        .fastRoundRectBorder(0.85.dp, spec.borderSubtle, heroRadius)
                        .tactileClickable(pressedScale = 0.985f, haptic = true) {
                            onSelectSection(DiscoverSection.GUESS_RADIO)
                        },
                ) {
                        if (roamCoverUrl.isNotBlank()) {
                            CarCoverImage(
                                url = roamCoverUrl,
                                decodeSizeDp = 184.dp,
                                contentDescription = null,
                                modifier = Modifier
                                    .align(Alignment.CenterEnd)
                                    .fillMaxHeight()
                                    .fillMaxWidth(0.58f),
                            )
                        }
                        val roamColor = roamAmbientState.value
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .drawWithCache {
                                    val maskBase = spec.heroCardMaskSolid
                                    val maskBrush = Brush.horizontalGradient(
                                        0f to maskBase,
                                        0.38f to maskBase.copy(alpha = 0.96f),
                                        0.64f to if (spec.isFrosted) lerp(roamColor, maskBase, 0.42f).copy(alpha = 0.58f) else roamColor.copy(alpha = 0.55f),
                                        1f to roamColor.copy(alpha = 0.18f),
                                    )
                                    onDrawBehind { drawRect(brush = maskBrush) }
                                }
                                .frostedSatinSheen(spec, topAlpha = 0.055f),
                        )

                        Column(
                            modifier = Modifier
                                .fillMaxHeight()
                                .fillMaxWidth(0.68f)
                                .padding(horizontal = if (isCompactHome) 16.dp else 24.dp, vertical = if (isCompactHome) 14.dp else 22.dp),
                            verticalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.GraphicEq,
                                        contentDescription = null,
                                        tint = CarColors.AccentViolet,
                                        modifier = Modifier.size(14.dp),
                                    )
                                    Text(
                                        text = "私人漫游",
                                        color = CarColors.TextSecondary,
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }
                                Text(
                                    text = shownRoamSong?.title ?: "猜你喜欢电台",
                                    color = CarColors.TextPrimary,
                                    fontSize = if (isCompactHome) 20.sp else 24.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    letterSpacing = (-0.5).sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = shownRoamSong?.artists ?: if (isLoggedIn) "无限续拉个性化电台" else "登录后开启专属电台",
                                    color = CarColors.TextSecondary,
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }

                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = spec.heroActionBg,
                                modifier = Modifier
                                    .height(PlayerChromeTokens.CardActionSize)
                                    .tactileClickable(pressedScale = 0.94f, haptic = true) {
                                        if (ui.guessSongs.isNotEmpty() || ui.forYouSongs.isNotEmpty()) {
                                            onPlayGuessRadio(-1)
                                        } else if (!isLoggedIn) {
                                            onOpenLoginDialog()
                                        } else {
                                            onSelectSection(DiscoverSection.GUESS_RADIO)
                                        }
                                    },
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 16.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Icon(
                                        imageVector = if (roamPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                        contentDescription = null,
                                        tint = spec.heroActionFg,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Text(
                                        text = if (roamPlaying) "漫游中" else "漫游",
                                        color = spec.heroActionFg,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
                            }
                        }
                }
            }

            if (isCompactHome) {
                // 小屏方案 B（Apple Music 杂志海报横向露边轮播）：
                // - 窄屏/1/3 车机分屏/手机竖屏：单卡约占 68% 宽（高 186dp），右侧「私人漫游」大方露出 ~30% 提示可继续横滑；
                // - 较宽半屏（>= 560dp）：自动平滑拉成对称双卡完整并排。
                val compactHeroHeight = 186.dp
                val compactHeroCardWidth = if (homeMaxWidth >= 560.dp) {
                    ((homeMaxWidth - hPad * 2 - 12.dp) / 2f).coerceAtLeast(248.dp)
                } else {
                    ((homeMaxWidth - hPad * 2 - 12.dp) * 0.68f).coerceIn(228.dp, 296.dp)
                }

                CompositionLocalProvider(LocalOverscrollFactory provides null) {
                    LazyRow(
                        state = compactHeroRowState,
                        flingBehavior = compactHeroSnapFling,
                        contentPadding = PaddingValues(horizontal = hPad),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                    // 方案 B 左卡：每日30首（深蓝曜石底 + 居中扇形三封面浮起 + 左下标题 + 右下纯白圆钮；单层 graphicsLayer + 零模板描边）
                    item(key = "compact_hero_daily30") {
                        Box(
                            modifier = Modifier
                                .width(compactHeroCardWidth)
                                .height(compactHeroHeight)
                                .semantics(mergeDescendants = true) {}
                                .graphicsLayer {
                                    shape = HomeHeroCardShape
                                    clip = true
                                }
                                .background(compactDailyBgBrush)
                                .frostedSatinSheen(spec, topAlpha = 0.055f)
                                .fastRoundRectBorder(0.75.dp, spec.borderSubtle, 20.dp)
                                .tactileClickable(pressedScale = 0.98f, haptic = true) {
                                    onSelectSection(DiscoverSection.DAILY_30)
                                },
                        ) {
                                // 上半幅居中扇形三封面舞台
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.TopCenter)
                                        .padding(top = 12.dp)
                                        .size(width = 214.dp, height = 104.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    val compactFan = listOf(
                                        Triple(0, -9f, (-54).dp),
                                        Triple(2, 9f, 54.dp),
                                        Triple(1, 0f, 0.dp),
                                    )
                                    compactFan.forEach { (idx, deg, xOff) ->
                                        val url = dailyCovers.getOrNull(idx).orEmpty()
                                        val isCenter = idx == 1
                                        val boxSz = if (isCenter) 94.dp else 78.dp
                                        val yOff = if (isCenter) 0.dp else 5.dp
                                        Box(
                                            modifier = Modifier
                                                .size(boxSz)
                                                .graphicsLayer {
                                                    rotationZ = deg
                                                    translationX = xOff.toPx()
                                                    translationY = yOff.toPx()
                                                    shape = HomeFanCoverShape
                                                    clip = true
                                                }
                                                .then(if (url.isBlank()) Modifier.background(Color(0xFF1F2738)) else Modifier)
                                                .fastRoundRectBorder(
                                                    width = if (isCenter) 1.25.dp else 0.85.dp,
                                                    color = if (isCenter) Color.White.copy(alpha = 0.28f) else Color.Black.copy(alpha = 0.42f),
                                                    radius = 12.dp,
                                                ),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            if (url.isNotBlank()) {
                                                CarCoverImage(
                                                    url = url,
                                                    decodeSizeDp = 96.dp,
                                                    contentDescription = null,
                                                    placeholderColor = Color(0xFF1F2738),
                                                    modifier = Modifier.fillMaxSize(),
                                                )
                                            } else {
                                                Icon(
                                                    Icons.Rounded.Album,
                                                    contentDescription = null,
                                                    tint = CarColors.TextMuted,
                                                    modifier = Modifier.size(24.dp),
                                                )
                                            }
                                        }
                                    }
                                }

                                // 仅在下半幅绘制暗渐变遮罩（避开上方全透明区像素混合，视觉与整卡渐变完全一致）
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.BottomCenter)
                                        .fillMaxWidth()
                                        .fillMaxHeight(0.68f)
                                        .background(compactDailyBottomScrim),
                                )

                                // 下半部：左侧眉标/大标题/副标 + 右下角纯白圆形播放按钮
                                Row(
                                    modifier = Modifier
                                        .align(Alignment.BottomStart)
                                        .fillMaxWidth()
                                        .padding(start = 15.dp, end = 14.dp, bottom = 14.dp),
                                    verticalAlignment = Alignment.Bottom,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(2.dp),
                                    ) {
                                        Text(
                                            text = if (isLoggedIn) "每天 6:00 更新" else "登录后解锁个人推荐",
                                            color = Color.White.copy(alpha = 0.62f),
                                            fontSize = 10.5.sp,
                                            fontWeight = FontWeight.Medium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = ui.daily30Title.ifBlank { "每日30首" },
                                            color = Color.White,
                                            fontSize = 20.sp,
                                            fontWeight = FontWeight.ExtraBold,
                                            letterSpacing = (-0.5).sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = when {
                                                dailyLeadSong != null -> "从「${dailyLeadSong.title}」听起"
                                                ui.isLoadingDaily30 -> "正在调制今日专属歌单…"
                                                else -> "为你精选 30 首贴合口味的好歌"
                                            },
                                            color = Color.White.copy(alpha = 0.72f),
                                            fontSize = 11.5.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }

                                    Box(
                                        modifier = Modifier
                                            .size(40.dp)
                                            .background(spec.heroActionBg, CircleShape)
                                            .tactileClickable(pressedScale = 0.92f, haptic = true) {
                                                if (dailyActivePlaying) {
                                                    onTogglePlayPause()
                                                } else if (dailyList.isNotEmpty()) {
                                                    val curIdx = dailyList.indexOfFirst { it.mid == currentSongMid }
                                                    if (curIdx >= 0 && !isRadioMode) {
                                                        onTogglePlayPause()
                                                    } else {
                                                        onPlaySongs(dailyList, 0)
                                                    }
                                                } else if (!isLoggedIn) {
                                                    onOpenLoginDialog()
                                                } else {
                                                    onSelectSection(DiscoverSection.DAILY_30)
                                                }
                                            },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(
                                            imageVector = if (dailyActivePlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                            contentDescription = if (dailyActivePlaying) "暂停每日30首" else "播放每日30首",
                                            tint = spec.heroActionFg,
                                            modifier = Modifier.size(22.dp),
                                        )
                                    }
                                }
                        }
                    }

                    // 方案 B 右卡：私人漫游（全幅封面溶入紫玫深曜石 + 紫色声波微标 + 当前漫游歌名 + 换一首/播放圆钮）
                    item(key = "compact_hero_roam") {
                        val roamCardFallback = if (spec.isFrosted) spec.heroCardBase else Color(0xFF191322)
                        Box(
                            modifier = Modifier
                                .width(compactHeroCardWidth)
                                .height(compactHeroHeight)
                                .semantics(mergeDescendants = true) {}
                                .graphicsLayer {
                                    shape = HomeHeroCardShape
                                    clip = true
                                }
                                .then(if (roamCoverUrl.isBlank()) Modifier.background(roamCardFallback) else Modifier)
                                .fastRoundRectBorder(0.75.dp, spec.borderSubtle, 20.dp)
                                .tactileClickable(pressedScale = 0.98f, haptic = true) {
                                    onSelectSection(DiscoverSection.GUESS_RADIO)
                                },
                        ) {
                                if (roamCoverUrl.isNotBlank()) {
                                    CarCoverImage(
                                        url = roamCoverUrl,
                                        decodeSizeDp = 240.dp,
                                        contentDescription = null,
                                        placeholderColor = roamCardFallback,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                }
                                // 紫玫封面氛围向下溶解渐隐（drawWithCache 预缓存着色器，滑屏 0 Brush 分配）
                                val compactRoamColor = roamAmbientState.value
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .drawWithCache {
                                            val c = lerp(compactRoamColor, Color(0xFF6B2358), 0.38f)
                                            val grad = Brush.verticalGradient(
                                                0f to c.copy(alpha = 0.24f),
                                                0.38f to c.copy(alpha = 0.42f),
                                                0.72f to lerp(c, Color(0xFF120F1B), 0.78f).copy(alpha = 0.90f),
                                                1f to Color(0xFA100E17),
                                            )
                                            onDrawBehind { drawRect(brush = grad) }
                                        },
                                )

                                Row(
                                    modifier = Modifier
                                        .align(Alignment.BottomStart)
                                        .fillMaxWidth()
                                        .padding(start = 15.dp, end = 14.dp, bottom = 14.dp),
                                    verticalAlignment = Alignment.Bottom,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        // 纤巧紫色磨砂微光「私人漫游」胶囊徽标（纯原生背景+圆角描边，零多余裁剪层与 Path 模板）
                                        Row(
                                            modifier = Modifier
                                                .height(19.dp)
                                                .background(Color(0xFF6D28D9).copy(alpha = 0.42f), CircleShape)
                                                .fastRoundRectBorder(0.75.dp, Color(0xFFC4B5FD).copy(alpha = 0.34f), 9.5.dp)
                                                .padding(horizontal = 6.5.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(3.5.dp),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.GraphicEq,
                                                contentDescription = null,
                                                tint = Color(0xFFD8B4FE),
                                                modifier = Modifier.size(11.dp),
                                            )
                                            Text(
                                                text = if (roamPlaying) "漫游中" else "私人漫游",
                                                style = TextStyle(
                                                    color = Color.White.copy(alpha = 0.92f),
                                                    fontSize = 10.sp,
                                                    lineHeight = 11.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    platformStyle = PlatformTextStyle(includeFontPadding = false),
                                                ),
                                                maxLines = 1,
                                            )
                                        }
                                        Text(
                                            text = shownRoamSong?.title ?: "猜你喜欢电台",
                                            color = Color.White,
                                            fontSize = 20.sp,
                                            fontWeight = FontWeight.ExtraBold,
                                            letterSpacing = (-0.5).sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = shownRoamSong?.artists ?: if (isLoggedIn) "无限续拉个性化电台" else "登录后开启专属电台",
                                            color = Color.White.copy(alpha = 0.72f),
                                            fontSize = 11.5.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }

                                    Box(
                                        modifier = Modifier
                                            .size(40.dp)
                                            .background(spec.heroActionBg, CircleShape)
                                            .tactileClickable(pressedScale = 0.92f, haptic = true) {
                                                if (ui.guessSongs.isNotEmpty() || ui.forYouSongs.isNotEmpty()) {
                                                    onPlayGuessRadio(-1)
                                                } else if (!isLoggedIn) {
                                                    onOpenLoginDialog()
                                                } else {
                                                    onSelectSection(DiscoverSection.GUESS_RADIO)
                                                }
                                            },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(
                                            imageVector = if (roamPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                            contentDescription = if (roamPlaying) "暂停私人漫游" else "开启私人漫游",
                                            tint = spec.heroActionFg,
                                            modifier = Modifier.size(22.dp),
                                        )
                                    }
                                }
                        }
                    }
                    }
                }
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = hPad),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    dailyHeroCard(Modifier.weight(1f))
                    roamHeroCard(Modifier.weight(1f))
                }
            }

            // 货架 2：推荐心情画报卡
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = hPad),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    AppleSectionHeader(
                        title = "推荐心情",
                        modifier = Modifier.weight(1f),
                    )
                    if (moodChips.size > 3 || isCompactHome) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Box(
                                modifier = Modifier
                                    .size(30.dp)
                                    .clip(CircleShape)
                                    .background(spec.glassFill)
                                    .border(0.75.dp, spec.borderSubtle, CircleShape)
                                    .tactileClickable(pressedScale = 0.90f, haptic = true) {
                                        uiScope.launch {
                                            val step = if (isCompactHome) 2 else 3
                                            val target = (moodRowState.firstVisibleItemIndex - step).coerceAtLeast(0)
                                            moodRowState.animateScrollToItem(target)
                                        }
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                                    contentDescription = "上一组心情",
                                    tint = CarColors.TextSecondary,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .size(30.dp)
                                    .clip(CircleShape)
                                    .background(spec.glassFill)
                                    .border(0.75.dp, spec.borderSubtle, CircleShape)
                                    .tactileClickable(pressedScale = 0.90f, haptic = true) {
                                        uiScope.launch {
                                            val step = if (isCompactHome) 2 else 3
                                            val target = (moodRowState.firstVisibleItemIndex + step)
                                                .coerceAtMost((moodChips.size - 1).coerceAtLeast(0))
                                            moodRowState.animateScrollToItem(target)
                                        }
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                    contentDescription = "下一组心情",
                                    tint = CarColors.TextSecondary,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }

                val moodCardWidth = if (isCompactHome) {
                    ((homeMaxWidth - hPad * 2 - 20.dp) / 2.95f).coerceIn(108.dp, 158.dp)
                } else {
                    ((homeMaxWidth - hPad * 2 - 28.dp) / 3f).coerceIn(210.dp, 310.dp)
                }
                val moodCoverHeight = if (isCompactHome) 82.dp else 120.dp
                val moodCoverRadius = if (isCompactHome) 12.dp else 14.dp
                val moodCoverShape = if (isCompactHome) HomeFanCoverShape else HomeTileCoverShape

                LazyRow(
                    state = moodRowState,
                    contentPadding = PaddingValues(horizontal = hPad),
                    horizontalArrangement = Arrangement.spacedBy(if (isCompactHome) 10.dp else 14.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    items(moodChips, key = { it.id }, contentType = { "mood_chip" }) { chip ->
                        Column(
                            modifier = Modifier
                                .width(moodCardWidth)
                                .semantics(mergeDescendants = true) {}
                                .tactileClickable(pressedScale = 0.965f, haptic = true, onClick = chip.onClick),
                            verticalArrangement = Arrangement.spacedBy(if (isCompactHome) 6.dp else 8.dp),
                        ) {
                            val hasChipCover = chip.coverUrl.isNotBlank()
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(moodCoverHeight)
                                    .graphicsLayer {
                                        shape = moodCoverShape
                                        clip = true
                                    }
                                    .then(if (!hasChipCover) Modifier.background(spec.coverPlaceholderBg) else Modifier)
                                    .then(if (!spec.isLight) Modifier.fastRoundRectBorder(0.5.dp, spec.borderSubtle, moodCoverRadius) else Modifier),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (hasChipCover) {
                                    CarCoverImage(
                                        url = chip.coverUrl,
                                        decodeSizeDp = if (isCompactHome) 160.dp else 240.dp,
                                        contentDescription = null,
                                        placeholderColor = spec.coverPlaceholderBg,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                } else {
                                    Icon(
                                        Icons.Rounded.AutoAwesome,
                                        contentDescription = null,
                                        tint = CarColors.AccentGreen,
                                        modifier = Modifier.size(24.dp),
                                    )
                                }
                                if (!isCompactHome) {
                                    // 宽屏在右下角附一枚克制半透播放微标，强化一键漫游直觉
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.BottomEnd)
                                            .padding(10.dp)
                                            .size(30.dp)
                                            .background(Color.Black.copy(alpha = 0.44f), CircleShape)
                                            .border(0.75.dp, Color.White.copy(alpha = 0.22f), CircleShape),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.PlayArrow,
                                            contentDescription = null,
                                            tint = Color.White,
                                            modifier = Modifier.size(16.dp),
                                        )
                                    }
                                }
                            }
                            Text(
                                text = chip.title,
                                color = CarColors.TextPrimary,
                                fontSize = if (isCompactHome) 13.sp else 14.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }

            // 货架 3：推荐歌单（抽屉内第 2 批错峰挂载）
            if (shelfStage >= 2) {
            Column(
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = hPad),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                    AppleSectionHeader(
                        title = "推荐歌单",
                        actionLabel = "歌单广场",
                        onAction = onOpenSquareTab,
                        modifier = Modifier.weight(1f),
                    )
                    if (!isCompactHome && featuredPlaylists.size > 6) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Box(
                                modifier = Modifier
                                    .size(30.dp)
                                    .clip(CircleShape)
                                    .background(spec.glassFill)
                                    .border(0.75.dp, spec.borderSubtle, CircleShape)
                                    .tactileClickable(pressedScale = 0.90f, haptic = true) {
                                        uiScope.launch {
                                            val target = (playlistRowState.firstVisibleItemIndex - 4).coerceAtLeast(0)
                                            playlistRowState.animateScrollToItem(target)
                                        }
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, contentDescription = "上一页", tint = CarColors.TextSecondary, modifier = Modifier.size(18.dp))
                            }
                            Box(
                                modifier = Modifier
                                    .size(30.dp)
                                    .clip(CircleShape)
                                    .background(spec.glassFill)
                                    .border(0.75.dp, spec.borderSubtle, CircleShape)
                                    .tactileClickable(pressedScale = 0.90f, haptic = true) {
                                        uiScope.launch {
                                            val maxIdx = (featuredPlaylists.take(18).size - 1).coerceAtLeast(0)
                                            val target = (playlistRowState.firstVisibleItemIndex + 4).coerceAtMost(maxIdx)
                                            playlistRowState.animateScrollToItem(target)
                                        }
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = "下一页", tint = CarColors.TextSecondary, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
                if (featuredPlaylists.isNotEmpty()) {
                    LazyRow(
                        state = playlistRowState,
                        contentPadding = PaddingValues(horizontal = hPad),
                        horizontalArrangement = Arrangement.spacedBy(if (isCompactHome) 12.dp else 16.dp),
                    ) {
                        items(
                            items = featuredPlaylists,
                            key = { "sq_${it.id}" },
                            contentType = { "playlist_tile" },
                        ) { pl ->
                            AppleSquarePlaylistTile(
                                playlist = pl,
                                size = featuredTileSize,
                                onClick = { onOpenPublicPlaylist(pl) },
                            )
                        }
                    }
                } else {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = spec.cardSurface,
                        border = BorderStroke(0.85.dp, spec.borderSubtle),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = hPad)
                            .tactileClickable(pressedScale = 0.985f, onClick = onOpenSquareTab),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 18.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = if (ui.isLoadingSquare) "正在加载推荐歌单…" else "点击进入歌单广场浏览全部分类歌单",
                                color = CarColors.TextSecondary,
                                fontSize = 13.sp,
                                modifier = Modifier.weight(1f),
                            )
                            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = CarColors.TextMuted, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }

            // 货架 4~8（屏外区域，首帧上屏后经 withFrameNanos 无感挂载）
            if (shelfStage >= 3) {
            // 货架 4：每日精选单曲（Apple Music 标志性多列 × 4 行紧凑横滑架）
            if (quickPickColumns.isNotEmpty()) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = hPad),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AppleSectionHeader(
                        title = if (ui.daily30Songs.isNotEmpty()) "每日精选单曲" else "今日精选单曲",
                        actionLabel = "查看全部",
                        onAction = { onSelectSection(quickPickTargetSection) },
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(10.dp))
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = spec.glassFill,
                        border = BorderStroke(0.85.dp, spec.borderSubtle),
                        modifier = Modifier
                            .height(30.dp)
                            .tactileClickable(pressedScale = 0.94f, haptic = true, onClick = onRefreshForYou),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(Icons.Rounded.Refresh, contentDescription = null, tint = CarColors.TextSecondary, modifier = Modifier.size(13.dp))
                            Text("换一批", color = CarColors.TextSecondary, fontSize = 11.5.sp, fontWeight = FontWeight.Medium)
                        }
                    }
                }

                LazyRow(
                    state = quickPickRowState,
                    contentPadding = PaddingValues(horizontal = hPad),
                    horizontalArrangement = Arrangement.spacedBy(if (isCompactHome) 14.dp else 20.dp),
                ) {
                    itemsIndexed(
                        items = quickPickColumns,
                        key = { colIdx, _ -> "col_$colIdx" },
                        contentType = { _, _ -> "quick_pick_col" },
                    ) { colIdx, colSongs ->
                        Column(
                            modifier = Modifier.width(quickPickColWidth),
                        ) {
                            colSongs.forEachIndexed { rowIdx, song ->
                                val globalIdx = colIdx * 4 + rowIdx
                                val active = song.mid == currentSongMid
                                val isLiked = song.mid in ui.favoriteSongMids
                                AppleQuickPickRow(
                                    song = song,
                                    active = active,
                                    isPlaying = isPlaying,
                                    isLiked = isLiked,
                                    onClick = { onPlaySongs(quickPickSongs, globalIdx) },
                                    onToggleFavorite = { onToggleFavorite(song) },
                                )
                                if (rowIdx < colSongs.lastIndex) {
                                    HorizontalDivider(
                                        color = CarColors.DividerFaint,
                                        thickness = 0.75.dp,
                                        modifier = Modifier.padding(start = 56.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
            }

            // 货架 5：新碟首发（QQ 音乐新碟横滑画廊）
            if (homeNewAlbums14.isNotEmpty()) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                AppleSectionHeader(
                    title = "新碟首发",
                    actionLabel = "全部新碟",
                    onAction = onOpenNewAlbumSquare,
                    modifier = Modifier.padding(horizontal = hPad),
                )
                LazyRow(
                    state = newAlbumRowState,
                    contentPadding = PaddingValues(horizontal = hPad),
                    horizontalArrangement = Arrangement.spacedBy(if (isCompactHome) 12.dp else 16.dp),
                ) {
                    items(
                        items = homeNewAlbums14,
                        key = { "new_alb_${it.mid}" },
                        contentType = { "album_tile" },
                    ) { album ->
                        AppleSquareAlbumTile(
                            album = album,
                            size = galleryTileSize,
                            onClick = { onOpenAlbum(album) },
                        )
                    }
                }
            }
            }

            // 货架 6：热门排行榜（Apple Music 艺术渐变榜单方砖）
            if (ui.charts.isNotEmpty()) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                AppleSectionHeader(
                    title = "热门排行榜",
                    actionLabel = "全部榜单",
                    onAction = { onSelectSection(DiscoverSection.CHARTS) },
                    modifier = Modifier.padding(horizontal = hPad),
                )
                LazyRow(
                    state = chartRowState,
                    contentPadding = PaddingValues(horizontal = hPad),
                    horizontalArrangement = Arrangement.spacedBy(if (isCompactHome) 12.dp else 16.dp),
                ) {
                    itemsIndexed(
                        items = ui.charts,
                        key = { _, ch -> "ch_${ch.topId}" },
                        contentType = { _, _ -> "chart_tile" },
                    ) { idx, chart ->
                        AppleChartTile(
                            chart = chart,
                            paletteIndex = idx,
                            size = chartTileSize,
                            onClick = { onOpenChart(chart.topId) },
                        )
                    }
                }
            }
            }

            // 货架 7：我的歌单
            Column(
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = hPad),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AppleSectionHeader(
                    title = "我的歌单",
                    actionLabel = if (isLoggedIn) "全部 (${ui.playlists.size})" else null,
                    onAction = if (isLoggedIn) {
                        { onSelectSection(DiscoverSection.MY_LIBRARY) }
                    } else null,
                    modifier = Modifier.weight(1f),
                )
                if (isLoggedIn) {
                    Spacer(Modifier.width(10.dp))
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = spec.glassFill,
                        border = BorderStroke(1.dp, CarColors.AccentGreen.copy(alpha = 0.40f)),
                        modifier = Modifier
                            .height(30.dp)
                            .tactileClickable(pressedScale = 0.94f, haptic = true, onClick = onCreatePlaylist),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = null, tint = CarColors.AccentGreen, modifier = Modifier.size(14.dp))
                            Text("新建", color = CarColors.AccentGreen, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }

            if (!isLoggedIn) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = spec.cardSurface,
                    border = BorderStroke(0.85.dp, spec.borderSubtle),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = hPad)
                        .tactileClickable(pressedScale = 0.99f, haptic = true, onClick = onOpenLoginDialog),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = if (isCompactHome) 14.dp else 18.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(RoundedCornerShape(11.dp))
                                .background(CarColors.AccentGreenSoft),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Icons.Rounded.LibraryMusic, contentDescription = null, tint = CarColors.AccentGreen, modifier = Modifier.size(19.dp))
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text("同步你的红心与自建歌单", color = CarColors.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("扫码登录 QQ 音乐后自动展示个人资料库", color = CarColors.TextMuted, fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = CarColors.AccentGreen,
                            modifier = Modifier.height(34.dp),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(Icons.Rounded.QrCode2, contentDescription = null, tint = Color(0xFF042211), modifier = Modifier.size(15.dp))
                                Text("去登录", color = Color(0xFF042211), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            } else if (myPlaylists16.isNotEmpty()) {
                LazyRow(
                    state = myPlaylistRowState,
                    contentPadding = PaddingValues(horizontal = hPad),
                    horizontalArrangement = Arrangement.spacedBy(if (isCompactHome) 12.dp else 16.dp),
                ) {
                    items(
                        items = myPlaylists16,
                        key = { "lib_${it.id}" },
                        contentType = { "playlist_tile" },
                    ) { pl ->
                        AppleSquarePlaylistTile(
                            playlist = pl,
                            size = galleryTileSize,
                            onClick = { onOpenMyPlaylist(pl.id) },
                        )
                    }
                }
            } else {
                Text(
                    text = if (ui.isLoadingPlaylists) "正在同步你的歌单…" else "暂无歌单，点右上角「新建」创建一个专属歌单",
                    color = CarColors.TextMuted,
                    fontSize = 12.5.sp,
                    modifier = Modifier.padding(horizontal = hPad),
                )
            }
            }

            // 货架 8：收藏的专辑
            if (isLoggedIn && collectedAlbums16.isNotEmpty()) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                AppleSectionHeader(
                    title = "收藏的专辑",
                    actionLabel = "全部 (${ui.collectedAlbums.size})",
                    onAction = onOpenCollectedAlbumsLibrary,
                    modifier = Modifier.padding(horizontal = hPad),
                )
                LazyRow(
                    state = collectedAlbumRowState,
                    contentPadding = PaddingValues(horizontal = hPad),
                    horizontalArrangement = Arrangement.spacedBy(if (isCompactHome) 12.dp else 16.dp),
                ) {
                    items(
                        items = collectedAlbums16,
                        key = { "fav_alb_${it.mid}" },
                        contentType = { "album_tile" },
                    ) { album ->
                        AppleSquareAlbumTile(
                            album = album,
                            size = galleryTileSize,
                            onClick = { onOpenAlbum(album) },
                        )
                    }
                }
            }
            }
            }
            }
        }
    }
}

// ---- Apple Music 视觉原子组件 ------------------------------------------------

@Composable
private fun AppleSectionHeader(
    title: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            color = CarColors.TextPrimary,
            fontSize = 18.5.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = (-0.35).sp,
        )
        if (!actionLabel.isNullOrBlank() && onAction != null) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .tactileClickable(pressedScale = 0.95f, haptic = true, onClick = onAction)
                    .padding(horizontal = 4.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = actionLabel,
                    color = CarColors.TextSecondary,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Medium,
                )
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                    contentDescription = null,
                    tint = CarColors.TextMuted,
                    modifier = Modifier.size(17.dp),
                )
            }
        }
    }
}

@Composable
private fun ArtworkOrMosaic(
    coverUrl: String,
    mosaicCovers: List<String>,
    fallbackTint: Color,
    isRadio: Boolean = false,
    modifier: Modifier = Modifier,
) {
    when {
        mosaicCovers.size >= 4 -> {
            Column(modifier = modifier) {
                Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    CarCoverImage(
                        url = mosaicCovers[0],
                        decodeSizeDp = 130.dp,
                        contentDescription = null,
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                    )
                    CarCoverImage(
                        url = mosaicCovers[1],
                        decodeSizeDp = 130.dp,
                        contentDescription = null,
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                    )
                }
                Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    CarCoverImage(
                        url = mosaicCovers[2],
                        decodeSizeDp = 130.dp,
                        contentDescription = null,
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                    )
                    CarCoverImage(
                        url = mosaicCovers[3],
                        decodeSizeDp = 130.dp,
                        contentDescription = null,
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                    )
                }
            }
        }

        coverUrl.isNotBlank() -> {
            CarCoverImage(
                url = coverUrl,
                decodeSizeDp = 260.dp,
                contentDescription = null,
                modifier = modifier,
            )
        }

        else -> {
            Box(
                modifier = modifier.background(
                    Brush.linearGradient(
                        listOf(fallbackTint, Color(0xFF14161F))
                    )
                ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = if (isRadio) Icons.Rounded.Radio else Icons.Rounded.AutoAwesome,
                    contentDescription = null,
                    tint = Color.White.copy(alpha = 0.28f),
                    modifier = Modifier.size(56.dp),
                )
            }
        }
    }
}

/** Apple Music 紧凑多列单曲行（无边框，带微小封面与实时电平）。 */
@Composable
private fun AppleQuickPickRow(
    song: Song,
    active: Boolean,
    isPlaying: Boolean,
    isLiked: Boolean,
    onClick: () -> Unit,
    onToggleFavorite: () -> Unit,
) {
    val hasSongCover = song.coverUrl.isNotBlank()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(56.dp)
            .semantics(mergeDescendants = true) {}
            .then(if (active) Modifier.background(CarColors.BgCardSelected, HomeQuickRowShape) else Modifier)
            .tactileClickable(pressedScale = 0.985f, haptic = true, onClick = onClick)
            .padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .graphicsLayer {
                    shape = HomeQuickCoverShape
                    clip = true
                }
                .then(if (!hasSongCover) Modifier.background(CarColors.BgCardSolid) else Modifier),
            contentAlignment = Alignment.Center,
        ) {
            if (hasSongCover) {
                CarCoverImage(
                    url = song.coverUrl,
                    decodeSizeDp = 44.dp,
                    contentDescription = null,
                    placeholderColor = CarColors.BgCardSolid,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Icon(Icons.Rounded.Album, contentDescription = null, tint = CarColors.TextMuted, modifier = Modifier.size(20.dp))
            }
        }

        Spacer(Modifier.width(10.dp))

        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(
                    text = song.title,
                    color = if (active) CarColors.AccentGreen else CarColors.TextPrimary,
                    fontSize = 14.sp,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                    letterSpacing = (-0.15).sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                song.topQualityBadge?.let { badge ->
                    SongQualityBadge(badge = badge, fontSize = 8.5.sp)
                }
            }
            Text(
                text = song.artists,
                color = CarColors.TextSecondary,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        if (active) {
            Box(
                modifier = Modifier.padding(horizontal = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                LiveAudioBars(
                    isPlaying = isPlaying,
                    color = CarColors.AccentGreen,
                    modifier = Modifier.size(15.dp),
                )
            }
        } else {
            Box(
                modifier = Modifier
                    .size(30.dp)
                    .tactileClickable(pressedScale = 0.86f, haptic = true, onClick = onToggleFavorite),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = if (isLiked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                    contentDescription = if (isLiked) "取消喜欢" else "喜欢",
                    tint = if (isLiked) CarColors.AccentRose else CarColors.TextMuted.copy(alpha = 0.7f),
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}

private val HomeHeroCardShape = RoundedCornerShape(20.dp)
private val HomeFanCoverShape = RoundedCornerShape(12.dp)
private val HomeQuickRowShape = RoundedCornerShape(10.dp)
private val HomeQuickCoverShape = RoundedCornerShape(8.dp)
private val HomeTileCoverShape = RoundedCornerShape(14.dp)
private val HomeTileBadgeShape = RoundedCornerShape(6.dp)
private val HomeTileBorderColor = Color.White.copy(alpha = 0.12f)
private val HomeTileBadgeBg = Color.Black.copy(alpha = 0.56f)
private val HomeTileBadgeFg = Color.White.copy(alpha = 0.92f)

/** Apple Music 经典无边框大正方形封面方砖（单层 GPU graphicsLayer 圆角裁剪 + 零模板描边 + 语义合并）。 */
@Composable
private fun AppleSquarePlaylistTile(
    playlist: PlaylistSummary,
    size: Dp,
    onClick: () -> Unit,
) {
    val sub = remember(playlist.isFavorite, playlist.creatorName, playlist.songCount, playlist.subtitle) {
        when {
            playlist.isFavorite -> "红心歌单"
            playlist.creatorName.isNotBlank() -> playlist.creatorName
            playlist.songCount > 0 -> "${playlist.songCount} 首"
            else -> playlist.subtitle
        }
    }
    val spec = currentAppThemeSpec
    val hasCover = playlist.coverUrl.isNotBlank()
    Column(
        modifier = Modifier
            .width(size)
            .semantics(mergeDescendants = true) {}
            .tactileClickable(pressedScale = 0.96f, haptic = true, onClick = onClick),
    ) {
        Box(
            modifier = Modifier
                .size(size)
                .graphicsLayer {
                    shape = HomeTileCoverShape
                    clip = true
                }
                .then(if (!hasCover) Modifier.background(CarColors.BgCardSolid) else Modifier)
                .then(if (!spec.isLight) Modifier.fastRoundRectBorder(0.75.dp, HomeTileBorderColor, 14.dp) else Modifier),
            contentAlignment = Alignment.Center,
        ) {
            if (hasCover) {
                CarCoverImage(
                    url = playlist.coverUrl,
                    decodeSizeDp = size,
                    maxDecodePx = 320,
                    contentDescription = null,
                    placeholderColor = spec.coverPlaceholderBg,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Icon(
                    imageVector = when {
                        playlist.isFavorite -> Icons.Rounded.Favorite
                        playlist.isCollected -> Icons.Rounded.Bookmark
                        else -> Icons.Rounded.LibraryMusic
                    },
                    contentDescription = null,
                    tint = when {
                        playlist.isFavorite -> CarColors.AccentRose
                        playlist.isCollected -> CarColors.AccentSky
                        else -> CarColors.AccentGreen
                    },
                    modifier = Modifier.size(40.dp),
                )
            }
            if (playlist.playCountText.isNotBlank()) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(7.dp)
                        .background(HomeTileBadgeBg, HomeTileBadgeShape)
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                ) {
                    Text(
                        text = playlist.playCountText,
                        color = HomeTileBadgeFg,
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }
            }
        }
        Spacer(Modifier.height(7.dp))
        Text(
            text = playlist.title,
            color = CarColors.TextPrimary,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            lineHeight = 16.5.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        if (sub.isNotBlank()) {
            Spacer(Modifier.height(2.dp))
            Text(
                text = sub,
                color = CarColors.TextMuted,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

private val AppleChartGradients: List<Pair<Color, Color>> = listOf(
    Color(0xFFCC2B5E) to Color(0xFF4A1942), // 苹果音乐经典莓红
    Color(0xFF0F8B6D) to Color(0xFF0A3229), // 深翠绿
    Color(0xFF2563EB) to Color(0xFF172554), // 晴空深蓝
    Color(0xFF7C3AED) to Color(0xFF2E1065), // 霓虹紫罗兰
    Color(0xFFD97706) to Color(0xFF451A03), // 暖琥珀金
    Color(0xFFE11D48) to Color(0xFF4C0519), // 珊瑚深红
)
private val AppleChartTileBorderColor = Color.White.copy(alpha = 0.16f)

/** 6 张榜单渐变方砖预烘焙 64×64 HARDWARE 显存纹理（共 < 96KB，将双层线性+径向着色合并为单次 GPU 硬件贴图）。 */
private val AppleChartTextureCache: Array<ImageBitmap?> = arrayOfNulls<ImageBitmap>(AppleChartGradients.size).also { arr ->
    AppMemoryCacheRegistry.register(
        name = "home_chart_tile_hw_textures",
        isImageCache = true,
        trimToFraction = { },
        clearAll = { arr.fill(null) },
    )
}

private fun obtainChartTileTexture(paletteIndex: Int): ImageBitmap {
    val idx = ((paletteIndex % AppleChartGradients.size) + AppleChartGradients.size) % AppleChartGradients.size
    AppleChartTextureCache[idx]?.let { return it }
    val (c1, c2) = AppleChartGradients[idx]
    val sz = 64
    val szF = sz.toFloat()
    val softBmp = Bitmap.createBitmap(sz, sz, Bitmap.Config.ARGB_8888)
    val canvas = AndroidCanvas(softBmp)
    val paint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG or AndroidPaint.DITHER_FLAG)
    paint.shader = AndroidLinearGradient(
        0f, 0f, szF, szF,
        intArrayOf(c1.toArgb(), c2.toArgb()),
        floatArrayOf(0f, 1f),
        AndroidShader.TileMode.CLAMP,
    )
    canvas.drawRect(0f, 0f, szF, szF, paint)
    paint.shader = AndroidRadialGradient(
        szF * 0.82f, szF * 0.18f, szF * 0.85f,
        intArrayOf(Color.White.copy(alpha = 0.18f).toArgb(), 0x00000000),
        floatArrayOf(0f, 1f),
        AndroidShader.TileMode.CLAMP,
    )
    canvas.drawRect(0f, 0f, szF, szF, paint)
    val finalBmp = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        val hw = runCatching { softBmp.copy(Bitmap.Config.HARDWARE, false) }.getOrNull()
        if (hw != null) {
            softBmp.recycle()
            hw
        } else {
            softBmp
        }
    } else {
        softBmp
    }
    return finalBmp.asImageBitmap().also { AppleChartTextureCache[idx] = it }
}

/** Apple Music 艺术渐变榜单方砖（单张 GPU HARDWARE 纹理硬件缩放 + 单层 graphicsLayer 裁剪，零着色器重算）。 */
@Composable
private fun AppleChartTile(
    chart: ChartInfo,
    paletteIndex: Int,
    size: Dp,
    onClick: () -> Unit,
) {
    val tileTex = remember(paletteIndex) { obtainChartTileTexture(paletteIndex) }
    Column(
        modifier = Modifier
            .width(size)
            .semantics(mergeDescendants = true) {}
            .tactileClickable(pressedScale = 0.96f, haptic = true, onClick = onClick),
    ) {
        Box(
            modifier = Modifier
                .size(size)
                .graphicsLayer {
                    shape = HomeTileCoverShape
                    clip = true
                }
                .drawBehind {
                    drawImage(
                        image = tileTex,
                        dstOffset = IntOffset.Zero,
                        dstSize = IntSize(this.size.width.roundToInt().coerceAtLeast(1), this.size.height.roundToInt().coerceAtLeast(1)),
                        filterQuality = FilterQuality.Low,
                    )
                }
                .fastRoundRectBorder(0.75.dp, AppleChartTileBorderColor, 14.dp)
                .padding(12.dp),
        ) {
            Text(
                text = "TOP CHART",
                color = Color.White.copy(alpha = 0.78f),
                fontSize = 9.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 1.2.sp,
                modifier = Modifier.align(Alignment.TopStart),
            )
            Column(modifier = Modifier.align(Alignment.BottomStart)) {
                Text(
                    text = chart.title,
                    color = Color.White,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = (-0.4).sp,
                    maxLines = 2,
                    lineHeight = 21.sp,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = "QQ 音乐官方榜",
                    color = Color.White.copy(alpha = 0.72f),
                    fontSize = 10.sp,
                )
            }
        }
        Spacer(Modifier.height(7.dp))
        Text(
            text = chart.title,
            color = CarColors.TextPrimary,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = chart.subtitle.ifBlank { "每日更新" },
            color = CarColors.TextMuted,
            fontSize = 11.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

// ---- Apple Music 合集 / 榜单 / 个人资料库统一压屏窗详情页 -------------------

/** 详情压屏窗统一顶栏（整栏支持下拉关闭 + 右上全站一致圆形 ✕ 关闭钮）。 */
@Composable
private fun AppleDetailSheetTopBar(
    pullScope: PullDismissScope,
    title: String = "",
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    val spec = currentAppThemeSpec
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(pullScope.pullHandleModifier),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leading != null) {
            leading()
        }
        if (title.isNotBlank()) {
            Text(
                text = title,
                color = CarColors.TextPrimary,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-0.4).sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        } else {
            Spacer(Modifier.weight(1f))
        }
        trailing?.invoke()
        Box(
            modifier = Modifier
                .size(PlayerChromeTokens.TopControlHeight)
                .clip(CircleShape)
                .background(spec.glassFillStrong)
                .border(0.75.dp, spec.borderSubtle, CircleShape)
                .tactileClickable(pressedScale = 0.90f, haptic = true, onClick = pullScope.dismissAnimated),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = "关闭",
                tint = CarColors.TextPrimary,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@Composable
private fun AppleCollectionDetailPane(
    eyebrow: String,
    title: String,
    subtitle: String,
    coverUrl: String,
    mosaicCovers: List<String>,
    accentColor: Color,
    songs: List<Song>,
    isLoading: Boolean,
    loadingText: String,
    error: String,
    needsLogin: Boolean,
    loginPrompt: String,
    showRank: Boolean,
    currentSongMid: String?,
    isPlaying: Boolean,
    favoriteSongMids: Set<String>,
    primaryActionLabel: String = "播放",
    secondaryActionLabel: String? = null,
    pullScope: PullDismissScope,
    onGoLogin: () -> Unit,
    onPlayAll: () -> Unit,
    onShuffleAll: (() -> Unit)?,
    onSecondaryAction: (() -> Unit)?,
    onPlaySong: (Int) -> Unit,
    onToggleFavorite: (Song) -> Unit,
    onPlayNext: (Song) -> Unit,
    onAddToPlaylist: (Song) -> Unit,
) {
    val totalMinutes = remember(songs) { (songs.sumOf { it.durationSec } / 60).coerceAtLeast(0) }
    val leadCover = coverUrl.ifBlank { mosaicCovers.firstOrNull().orEmpty() }
    val detailAmbientState = rememberCoverAmbientColor(leadCover, fallback = accentColor)
    val detailSpec = currentAppThemeSpec

    Column(
        modifier = Modifier
            .fillMaxSize()
            .drawBehind {
                val c = detailAmbientState.value
                drawRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            c.copy(alpha = if (detailSpec.isLight) 0.14f else 0.26f),
                            c.copy(alpha = if (detailSpec.isLight) 0.04f else 0.08f),
                            Color.Transparent,
                        )
                    )
                )
            },
    ) {
        PullDismissGrabber(scope = pullScope)
        BoxWithConstraints(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) {
        val wideLayout = maxWidth >= 660.dp
        if (wideLayout) {
        // YesPlayMusic 经典双栏压屏窗：左固定 260dp 大封面 + 高对比主控，右全宽极简曲目区 + 圆形 ✕
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = 28.dp, end = 28.dp, top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(32.dp),
        ) {
            Column(
                modifier = Modifier
                    .width(276.dp)
                    .fillMaxHeight()
                    .verticalScroll(rememberScrollState())
                    .padding(bottom = if (LocalInOverlayDrawer.current) 24.dp else 104.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(260.dp)
                        .then(pullScope.pullHandleModifier)
                        .clip(RoundedCornerShape(18.dp))
                        .background(CarColors.BgCardSolid)
                        .border(1.dp, detailSpec.borderSubtle, RoundedCornerShape(18.dp)),
                ) {
                    ArtworkOrMosaic(
                        coverUrl = coverUrl,
                        mosaicCovers = mosaicCovers,
                        fallbackTint = accentColor.copy(alpha = 0.3f),
                        isRadio = eyebrow == "INFINITE RADIO",
                        modifier = Modifier.fillMaxSize(),
                    )
                }

                Text(
                    text = eyebrow,
                    style = CarType.Overline,
                    color = accentColor,
                )
                Text(
                    text = title,
                    color = CarColors.TextPrimary,
                    fontSize = 26.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = (-0.6).sp,
                    lineHeight = 30.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = subtitle,
                    color = CarColors.TextSecondary,
                    fontSize = 12.5.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )

                Spacer(Modifier.height(2.dp))

                val canPlayCollection = songs.isNotEmpty() && !isLoading && error.isBlank()
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = if (canPlayCollection) detailSpec.heroActionBg else CarColors.GlassFill,
                        modifier = Modifier
                            .height(42.dp)
                            .tactileClickable(enabled = canPlayCollection, pressedScale = 0.95f, haptic = true, onClick = onPlayAll),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 20.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Icon(
                                Icons.Rounded.PlayArrow,
                                contentDescription = null,
                                tint = if (canPlayCollection) detailSpec.heroActionFg else CarColors.TextMuted,
                                modifier = Modifier.size(20.dp),
                            )
                            Text(
                                primaryActionLabel,
                                color = if (canPlayCollection) detailSpec.heroActionFg else CarColors.TextMuted,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }

                    if (onShuffleAll != null) {
                        Box(
                            modifier = Modifier
                                .size(42.dp)
                                .clip(CircleShape)
                                .background(detailSpec.glassFill)
                                .border(0.75.dp, detailSpec.borderSubtle, CircleShape)
                                .tactileClickable(enabled = songs.isNotEmpty(), pressedScale = 0.92f, haptic = true, onClick = onShuffleAll),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Icons.Rounded.Shuffle, contentDescription = "随机播放", tint = CarColors.TextPrimary, modifier = Modifier.size(19.dp))
                        }
                    }

                    if (!secondaryActionLabel.isNullOrBlank() && onSecondaryAction != null) {
                        Box(
                            modifier = Modifier
                                .size(42.dp)
                                .clip(CircleShape)
                                .background(detailSpec.glassFill)
                                .border(0.75.dp, detailSpec.borderSubtle, CircleShape)
                                .tactileClickable(pressedScale = 0.92f, haptic = true, onClick = onSecondaryAction),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Icons.Rounded.Refresh, contentDescription = secondaryActionLabel, tint = CarColors.TextPrimary, modifier = Modifier.size(19.dp))
                        }
                    }
                }
            }

            // 右侧全宽曲目区（顶栏支持下拉关闭 + 右上圆形 ✕）
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(pullScope.pullHandleModifier)
                        .padding(top = 4.dp, bottom = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = "曲目",
                        color = CarColors.TextPrimary,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = if (songs.isNotEmpty()) {
                            buildString {
                                append("${songs.size} 首")
                                if (totalMinutes > 0) append(" · $totalMinutes 分钟")
                            }
                        } else "",
                        style = CarType.TabularSmall.copy(color = CarColors.TextMuted, fontSize = 12.5.sp),
                        modifier = Modifier.weight(1f),
                    )
                    Box(
                        modifier = Modifier
                            .size(PlayerChromeTokens.TopControlHeight)
                            .clip(CircleShape)
                            .background(detailSpec.glassFillStrong)
                            .border(0.75.dp, detailSpec.borderSubtle, CircleShape)
                            .tactileClickable(pressedScale = 0.90f, haptic = true, onClick = pullScope.dismissAnimated),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "关闭",
                            tint = CarColors.TextPrimary,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }

                when {
                    needsLogin -> NeedLoginRecommendPrompt(title = loginPrompt, onGoLogin = onGoLogin)
                    isLoading -> CenteredLoading(loadingText)
                    error.isNotBlank() -> CenteredMessage(error, isError = true)
                    else -> SongListView(
                        songs = songs,
                        currentSongMid = currentSongMid,
                        isPlaying = isPlaying,
                        favoriteSongMids = favoriteSongMids,
                        showRank = showRank,
                        onSongClick = onPlaySong,
                        onToggleFavorite = onToggleFavorite,
                        onPlayNext = onPlayNext,
                        onAddToPlaylist = onAddToPlaylist,
                    )
                }
            }
        }
        } else {
            // 小窗口 / 竖分屏专属上下排布：紧凑合集头卡（整块支持下拉关闭 + 右上圆形 ✕）+ 全宽曲目列表
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(pullScope.pullHandleModifier),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(64.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(CarColors.BgCardSolid)
                            .border(0.75.dp, detailSpec.borderSubtle, RoundedCornerShape(12.dp)),
                    ) {
                        ArtworkOrMosaic(
                            coverUrl = coverUrl,
                            mosaicCovers = mosaicCovers,
                            fallbackTint = accentColor.copy(alpha = 0.3f),
                            isRadio = eyebrow == "INFINITE RADIO",
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(eyebrow, style = CarType.Overline, color = accentColor)
                        Text(title, color = CarColors.TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            text = buildString {
                                if (songs.isNotEmpty()) append("${songs.size} 首")
                                if (totalMinutes > 0) append(" · $totalMinutes 分钟")
                                if (isEmpty()) append(subtitle)
                            },
                            color = CarColors.TextMuted,
                            fontSize = 11.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Box(
                        modifier = Modifier
                            .size(PlayerChromeTokens.TopControlHeight)
                            .clip(CircleShape)
                            .background(detailSpec.glassFillStrong)
                            .border(0.75.dp, detailSpec.borderSubtle, CircleShape)
                            .tactileClickable(pressedScale = 0.90f, haptic = true, onClick = pullScope.dismissAnimated),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "关闭",
                            tint = CarColors.TextPrimary,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }

                val canPlayCompact = songs.isNotEmpty() && !isLoading && error.isBlank()
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = if (canPlayCompact) detailSpec.heroActionBg else CarColors.GlassFill,
                        modifier = Modifier
                            .height(36.dp)
                            .tactileClickable(enabled = canPlayCompact, pressedScale = 0.95f, haptic = true, onClick = onPlayAll),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                Icons.Rounded.PlayArrow,
                                contentDescription = null,
                                tint = if (canPlayCompact) detailSpec.heroActionFg else CarColors.TextMuted,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                primaryActionLabel,
                                color = if (canPlayCompact) detailSpec.heroActionFg else CarColors.TextMuted,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                    if (onShuffleAll != null) {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(detailSpec.glassFill)
                                .border(0.75.dp, detailSpec.borderSubtle, CircleShape)
                                .tactileClickable(enabled = canPlayCompact, pressedScale = 0.92f, haptic = true, onClick = onShuffleAll),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Icons.Rounded.Shuffle, contentDescription = "随机播放", tint = CarColors.TextPrimary, modifier = Modifier.size(17.dp))
                        }
                    }
                    if (!secondaryActionLabel.isNullOrBlank() && onSecondaryAction != null) {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(detailSpec.glassFill)
                                .border(0.75.dp, detailSpec.borderSubtle, CircleShape)
                                .tactileClickable(pressedScale = 0.92f, haptic = true, onClick = onSecondaryAction),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Icons.Rounded.Refresh, contentDescription = secondaryActionLabel, tint = CarColors.TextPrimary, modifier = Modifier.size(17.dp))
                        }
                    }
                }

                Box(modifier = Modifier.weight(1f)) {
                    when {
                        needsLogin -> NeedLoginRecommendPrompt(title = loginPrompt, onGoLogin = onGoLogin)
                        isLoading -> CenteredLoading(loadingText)
                        error.isNotBlank() -> CenteredMessage(error, isError = true)
                        else -> SongListView(
                            songs = songs,
                            currentSongMid = currentSongMid,
                            isPlaying = isPlaying,
                            favoriteSongMids = favoriteSongMids,
                            showRank = showRank,
                            onSongClick = onPlaySong,
                            onToggleFavorite = onToggleFavorite,
                            onPlayNext = onPlayNext,
                            onAddToPlaylist = onAddToPlaylist,
                            bottomPadding = if (LocalInOverlayDrawer.current) 24.dp else 124.dp,
                        )
                    }
                }
            }
        }
        }
    }
}

@Composable
private fun AppleChartsDetailPane(
    charts: List<ChartInfo>,
    selectedChartId: Int,
    activeChart: ChartInfo?,
    paletteIndex: Int,
    songs: List<Song>,
    isLoading: Boolean,
    error: String,
    currentSongMid: String?,
    isPlaying: Boolean,
    favoriteSongMids: Set<String>,
    pullScope: PullDismissScope,
    onSelectChart: (Int) -> Unit,
    onPlayAll: () -> Unit,
    onShuffleAll: () -> Unit,
    onPlaySong: (Int) -> Unit,
    onToggleFavorite: (Song) -> Unit,
    onPlayNext: (Song) -> Unit,
    onAddToPlaylist: (Song) -> Unit,
) {
    val (c1, c2) = AppleChartGradients[paletteIndex % AppleChartGradients.size]
    val chartSpec = currentAppThemeSpec
    Column(
        modifier = Modifier
            .fillMaxSize()
            .drawBehind {
                drawRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            c1.copy(alpha = if (chartSpec.isLight) 0.13f else 0.24f),
                            c2.copy(alpha = if (chartSpec.isLight) 0.04f else 0.07f),
                            Color.Transparent,
                        ),
                    ),
                )
            },
    ) {
        PullDismissGrabber(scope = pullScope)
        BoxWithConstraints(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) {
            val isCompactChart = maxWidth < 600.dp
            val hPad = if (isCompactChart) 16.dp else 28.dp
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = hPad, vertical = if (isCompactChart) 6.dp else 10.dp),
            ) {
            AppleDetailSheetTopBar(
                pullScope = pullScope,
                title = "热门排行榜",
            )

            Spacer(Modifier.height(10.dp))

            // 榜单头图
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(if (isCompactChart) 12.dp else 16.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(if (isCompactChart) 78.dp else 96.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(Brush.linearGradient(listOf(c1, c2)))
                        .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(16.dp))
                        .padding(10.dp),
                ) {
                    Text(
                        text = "CHART",
                        color = Color.White.copy(alpha = 0.78f),
                        fontSize = 8.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 1.sp,
                        modifier = Modifier.align(Alignment.TopStart),
                    )
                    Text(
                        text = activeChart?.title ?: "排行榜",
                        color = Color.White,
                        fontSize = if (isCompactChart) 13.5.sp else 15.sp,
                        fontWeight = FontWeight.Bold,
                        lineHeight = 17.sp,
                        maxLines = 2,
                        modifier = Modifier.align(Alignment.BottomStart),
                    )
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = activeChart?.title ?: "热门排行榜",
                        color = CarColors.TextPrimary,
                        fontSize = if (isCompactChart) 18.sp else 21.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = (-0.45).sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = activeChart?.subtitle?.takeIf { it.isNotBlank() } ?: "QQ 音乐官方实时榜单 · ${songs.size} 首",
                        color = CarColors.TextSecondary,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(3.dp))
                    val canPlayChart = songs.isNotEmpty() && !isLoading && error.isBlank()
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Surface(
                            shape = RoundedCornerShape(11.dp),
                            color = if (canPlayChart) CarColors.AccentGreen else CarColors.GlassFill,
                            modifier = Modifier
                                .height(34.dp)
                                .tactileClickable(enabled = canPlayChart, pressedScale = 0.955f, haptic = true, onClick = onPlayAll),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(Icons.Rounded.PlayArrow, contentDescription = null, tint = Color(0xFF042211), modifier = Modifier.size(17.dp))
                                Text("播放榜单", color = Color(0xFF042211), fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                        Surface(
                            shape = RoundedCornerShape(11.dp),
                            color = CarColors.GlassFill,
                            border = BorderStroke(1.dp, CarColors.BorderSubtle),
                            modifier = Modifier
                                .height(34.dp)
                                .tactileClickable(enabled = canPlayChart, pressedScale = 0.955f, haptic = true, onClick = onShuffleAll),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(Icons.Rounded.Shuffle, contentDescription = null, tint = CarColors.TextPrimary, modifier = Modifier.size(15.dp))
                                Text("随机", color = CarColors.TextPrimary, fontSize = 12.5.sp, fontWeight = FontWeight.Medium)
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(12.dp))

            // 榜单切换胶囊
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(charts, key = { it.topId }) { chart ->
                    FrostedPillChip(
                        label = chart.title,
                        selected = chart.topId == selectedChartId,
                        onClick = { onSelectChart(chart.topId) },
                    )
                }
            }

            Spacer(Modifier.height(10.dp))

            when {
                isLoading -> CenteredLoading("正在加载榜单曲目…")
                error.isNotBlank() -> CenteredMessage(error, isError = true)
                else -> SongListView(
                    songs = songs,
                    currentSongMid = currentSongMid,
                    isPlaying = isPlaying,
                    favoriteSongMids = favoriteSongMids,
                    showRank = true,
                    onSongClick = onPlaySong,
                    onToggleFavorite = onToggleFavorite,
                    onPlayNext = onPlayNext,
                    onAddToPlaylist = onAddToPlaylist,
                    bottomPadding = if (LocalInOverlayDrawer.current) 24.dp else if (isCompactChart) 124.dp else 96.dp,
                )
            }
        }
        }
    }
}

/**
 * 常驻侧边栏一级入口：「发现广场」（支持「精选歌单 | 新碟首发」顶部双切，兼顾流派歌单与分地区新碟）。
 */
@Composable
internal fun ApplePlaylistSquareTabPane(
    subMode: SquareSubMode,
    categories: List<com.qqmusic.car.data.PlaylistCategory>,
    selectedCategoryId: Int,
    playlists: List<PlaylistSummary>,
    isLoadingPlaylists: Boolean,
    playlistsError: String,
    albumAreas: List<AlbumArea>,
    selectedAlbumAreaId: Int,
    albums: List<AlbumSummary>,
    isLoadingAlbums: Boolean,
    albumsError: String,
    onSelectSubMode: (SquareSubMode) -> Unit,
    onSelectCategory: (Int) -> Unit,
    onSelectAlbumArea: (Int) -> Unit,
    onRefresh: () -> Unit,
    onOpenPlaylist: (PlaylistSummary) -> Unit,
    onOpenAlbum: (AlbumSummary) -> Unit,
) {
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isCompactSquare = maxWidth < 580.dp
        val hPad = if (isCompactSquare) 14.dp else 28.dp

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(
                    start = hPad,
                    end = hPad,
                    top = if (isCompactSquare) 4.dp else 14.dp,
                    bottom = if (isCompactSquare) 10.dp else 20.dp,
                ),
        ) {
            val squareSpec = currentAppThemeSpec
            val modeSwitchAndRefresh: @Composable (Boolean) -> Unit = { fillSeg ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = if (fillSeg) Arrangement.spacedBy(8.dp) else Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Surface(
                        modifier = if (fillSeg) Modifier.weight(1f) else Modifier,
                        shape = RoundedCornerShape(12.dp),
                        color = squareSpec.segmentTrackBg,
                        border = BorderStroke(0.85.dp, squareSpec.borderSubtle),
                    ) {
                        Row(
                            modifier = Modifier.padding(3.dp),
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            SquareSubMode.entries.forEach { mode ->
                                val sel = subMode == mode
                                val segBg by animateColorAsState(
                                    targetValue = if (sel) squareSpec.glassFillStrong else Color.Transparent,
                                    animationSpec = CarMotion.enterTween(160),
                                    label = "squareSubModeBg",
                                )
                                Box(
                                    modifier = (if (fillSeg) Modifier.weight(1f) else Modifier)
                                        .clip(RoundedCornerShape(9.dp))
                                        .background(segBg)
                                        .tactileClickable(pressedScale = 0.96f, haptic = true) { onSelectSubMode(mode) }
                                        .padding(horizontal = 14.dp, vertical = 7.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = mode.title,
                                        color = if (sel) CarColors.TextPrimary else CarColors.TextMuted,
                                        fontSize = 13.sp,
                                        fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Medium,
                                        maxLines = 1,
                                    )
                                }
                            }
                        }
                    }

                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(squareSpec.glassFill)
                            .border(0.85.dp, squareSpec.borderSubtle, CircleShape)
                            .tactileClickable(pressedScale = 0.90f, haptic = true, onClick = onRefresh),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "刷新", tint = CarColors.TextSecondary, modifier = Modifier.size(18.dp))
                    }
                }
            }

            modeSwitchAndRefresh(isCompactSquare)

            Spacer(Modifier.height(if (isCompactSquare) 8.dp else 12.dp))

            if (subMode == SquareSubMode.ALBUMS) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(albumAreas, key = { it.id }) { area ->
                        FrostedPillChip(
                            label = area.name,
                            selected = area.id == selectedAlbumAreaId,
                            onClick = { onSelectAlbumArea(area.id) },
                        )
                    }
                }

                Spacer(Modifier.height(12.dp))

                when {
                    isLoadingAlbums -> CenteredLoading("正在加载新碟首发…")
                    albumsError.isNotBlank() -> CenteredMessage(albumsError, isError = true)
                    albums.isEmpty() -> CenteredMessage("暂无新碟数据，请切换地区或刷新重试")
                    else -> AlbumCardGrid(
                        albums = albums,
                        onSelectAlbum = onOpenAlbum,
                    )
                }
            } else {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(categories, key = { it.id }) { cat ->
                        FrostedPillChip(
                            label = cat.name,
                            selected = cat.id == selectedCategoryId,
                            onClick = { onSelectCategory(cat.id) },
                        )
                    }
                }

                Spacer(Modifier.height(12.dp))

                when {
                    isLoadingPlaylists -> CenteredLoading("正在加载精选歌单…")
                    playlistsError.isNotBlank() -> CenteredMessage(playlistsError, isError = true)
                    else -> PlaylistCardGrid(
                        playlists = playlists,
                        onSelectPlaylist = onOpenPlaylist,
                    )
                }
            }
        }
    }
}

/** 从主页「我的歌单 / 收藏的专辑 → 全部」钻入的个人音乐资料库网格压屏窗（支持歌单筛选与收藏专辑）。 */
@Composable
private fun AppleMyLibraryGridPane(
    ui: CarUiState,
    isLoggedIn: Boolean,
    pullScope: PullDismissScope,
    onOpenLoginDialog: () -> Unit,
    onSelectFilter: (LibraryFilter) -> Unit,
    onCreatePlaylist: () -> Unit,
    onRefresh: () -> Unit,
    onOpenPlaylist: (String) -> Unit,
    onOpenAlbum: (AlbumSummary) -> Unit,
) {
    val createdCount = remember(ui.playlists) { ui.playlists.count { !it.isCollected } }
    val collectedCount = remember(ui.playlists) { ui.playlists.count { it.isCollected } }
    val visiblePlaylists = remember(ui.playlists, ui.libraryFilter) {
        when (ui.libraryFilter) {
            LibraryFilter.ALL -> ui.playlists
            LibraryFilter.CREATED -> ui.playlists.filter { !it.isCollected }
            LibraryFilter.COLLECTED -> ui.playlists.filter { it.isCollected }
            LibraryFilter.ALBUMS -> emptyList()
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        PullDismissGrabber(scope = pullScope)
        BoxWithConstraints(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) {
            val isCompactLib = maxWidth < 600.dp
            val hPad = if (isCompactLib) 16.dp else 28.dp

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = hPad, vertical = if (isCompactLib) 6.dp else 10.dp),
            ) {
            AppleDetailSheetTopBar(
                pullScope = pullScope,
                title = "我的资料库",
                trailing = if (isLoggedIn) {
                    {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Surface(
                                shape = RoundedCornerShape(11.dp),
                                color = CarColors.GlassFill,
                                border = BorderStroke(1.dp, CarColors.AccentGreen.copy(alpha = 0.45f)),
                                modifier = Modifier
                                    .height(34.dp)
                                    .tactileClickable(pressedScale = 0.95f, haptic = true, onClick = onCreatePlaylist),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 11.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                                ) {
                                    Icon(Icons.Rounded.Add, contentDescription = null, tint = CarColors.AccentGreen, modifier = Modifier.size(16.dp))
                                    Text("新建歌单", color = CarColors.AccentGreen, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                }
                            }
                            Surface(
                                shape = RoundedCornerShape(11.dp),
                                color = CarColors.GlassFill,
                                border = BorderStroke(1.dp, CarColors.BorderSubtle),
                                modifier = Modifier
                                    .size(34.dp)
                                    .tactileClickable(pressedScale = 0.94f, haptic = true, onClick = onRefresh),
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(Icons.Rounded.Refresh, contentDescription = "刷新", tint = CarColors.TextSecondary, modifier = Modifier.size(16.dp))
                                }
                            }
                        }
                    }
                } else null,
            )

            if (!isLoggedIn) {
                Spacer(Modifier.height(16.dp))
                NeedLoginRecommendPrompt(title = "登录后管理「我喜欢」、自建歌单与收藏专辑", onGoLogin = onOpenLoginDialog)
                return@BoxWithConstraints
            }

            Spacer(Modifier.height(10.dp))

            val libSpec = currentAppThemeSpec
            Surface(
                shape = RoundedCornerShape(11.dp),
                color = libSpec.segmentTrackBg,
                border = BorderStroke(0.85.dp, libSpec.borderSubtle),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(3.dp),
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    LibraryFilter.entries.forEach { f ->
                        val sel = ui.libraryFilter == f
                        val cnt = when (f) {
                            LibraryFilter.ALL -> ui.playlists.size
                            LibraryFilter.CREATED -> createdCount
                            LibraryFilter.COLLECTED -> collectedCount
                            LibraryFilter.ALBUMS -> ui.collectedAlbums.size
                        }
                        val segBg by animateColorAsState(
                            targetValue = if (sel) libSpec.glassFillStrong else Color.Transparent,
                            animationSpec = CarMotion.enterTween(160),
                            label = "homeLibFilterBg",
                        )
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(34.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(segBg)
                                .tactileClickable(pressedScale = 0.97f) { onSelectFilter(f) },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "${f.title}($cnt)",
                                color = if (sel) CarColors.TextPrimary else CarColors.TextMuted,
                                fontSize = if (isCompactLib) 11.sp else 12.sp,
                                fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Medium,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(12.dp))

            if (ui.libraryFilter == LibraryFilter.ALBUMS) {
                when {
                    ui.isLoadingCollectedAlbums -> CenteredLoading("正在同步收藏专辑…")
                    ui.collectedAlbums.isEmpty() -> CenteredMessage("暂无收藏的专辑，可在「新碟首发」或「搜索 → 专辑」中收藏")
                    else -> AlbumCardGrid(
                        albums = ui.collectedAlbums,
                        onSelectAlbum = onOpenAlbum,
                    )
                }
            } else {
                when {
                    ui.isLoadingPlaylists -> CenteredLoading("正在同步我的歌单…")
                    visiblePlaylists.isEmpty() -> CenteredMessage(
                        if (ui.libraryFilter == LibraryFilter.COLLECTED) "暂无收藏的公开歌单，可在「歌单广场」或「搜索」中收藏"
                        else "暂未读取到歌单"
                    )
                    else -> PlaylistCardGrid(
                        playlists = visiblePlaylists,
                        selectedPlaylistId = ui.selectedPlaylistId,
                        onSelectPlaylist = { pl -> onOpenPlaylist(pl.id) },
                    )
                }
            }
        }
        }
    }
}

/** 从主页点击任意个人歌单进入的 Apple Music 风格压屏窗详情与管理页（完整保留搜歌/删单/取消收藏/移除曲目）。 */
@Composable
private fun AppleMyPlaylistDetailPane(
    ui: CarUiState,
    currentSongMid: String?,
    isPlaying: Boolean,
    pullScope: PullDismissScope,
    onOpenAllPlaylists: () -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onPlaySongs: (List<Song>, Int) -> Unit,
    onShuffleSongs: (List<Song>) -> Unit,
    onDeletePlaylist: (PlaylistSummary) -> Unit,
    onUncollectPlaylist: (PlaylistSummary) -> Unit,
    onToggleFavorite: (Song) -> Unit,
    onPlayNext: (Song) -> Unit,
    onAddToPlaylist: (Song) -> Unit,
    onRemoveFromPlaylist: (PlaylistSummary, Song) -> Unit,
) {
    var pendingDelete by remember { mutableStateOf<PlaylistSummary?>(null) }
    val playlist = remember(ui.playlists, ui.selectedPlaylistId) {
        ui.playlists.firstOrNull { it.id == ui.selectedPlaylistId }
    }
    val filteredSongs = remember(ui.playlistSongs, ui.librarySearchQuery) {
        val q = ui.librarySearchQuery.trim()
        if (q.isEmpty()) ui.playlistSongs
        else ui.playlistSongs.filter { s ->
            s.title.contains(q, ignoreCase = true) ||
                s.artists.contains(q, ignoreCase = true) ||
                s.albumName.contains(q, ignoreCase = true)
        }
    }

    val myPlAmbientState = rememberCoverAmbientColor(
        playlist?.coverUrl.orEmpty(),
        fallback = when {
            playlist?.isFavorite == true -> CarColors.AccentRose
            playlist?.isCollected == true -> CarColors.AccentSky
            else -> CarColors.AccentGreen
        },
    )
    val myPlSpec = currentAppThemeSpec

    Column(
        modifier = Modifier
            .fillMaxSize()
            .drawBehind {
                val c = myPlAmbientState.value
                drawRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            c.copy(alpha = if (myPlSpec.isLight) 0.14f else 0.26f),
                            c.copy(alpha = if (myPlSpec.isLight) 0.04f else 0.08f),
                            Color.Transparent,
                        ),
                    ),
                )
            },
    ) {
        PullDismissGrabber(scope = pullScope)
        BoxWithConstraints(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) {
            val isCompactMyPl = maxWidth < 600.dp
            val hPad = if (isCompactMyPl) 16.dp else 28.dp

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = hPad, vertical = if (isCompactMyPl) 6.dp else 10.dp),
            ) {
            AppleDetailSheetTopBar(
                pullScope = pullScope,
                leading = {
                    Surface(
                        shape = RoundedCornerShape(11.dp),
                        color = CarColors.GlassFill,
                        border = BorderStroke(1.dp, CarColors.BorderSubtle),
                        modifier = Modifier
                            .height(34.dp)
                            .tactileClickable(pressedScale = 0.95f, haptic = true, onClick = onOpenAllPlaylists),
                    ) {
                        Box(modifier = Modifier.padding(horizontal = 12.dp), contentAlignment = Alignment.Center) {
                            Text("全部歌单", color = CarColors.TextSecondary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                        }
                    }
                },
            )

            Spacer(Modifier.height(if (isCompactMyPl) 8.dp else 12.dp))

            if (playlist != null) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(if (isCompactMyPl) 12.dp else 16.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(if (isCompactMyPl) 82.dp else 124.dp)
                                .clip(RoundedCornerShape(if (isCompactMyPl) 14.dp else 16.dp))
                                .background(CarColors.BgCardSolid)
                                .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(if (isCompactMyPl) 14.dp else 16.dp)),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (playlist.coverUrl.isNotBlank()) {
                                CarCoverImage(
                                    url = playlist.coverUrl,
                                    decodeSizeDp = 124.dp,
                                    contentDescription = playlist.title,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            } else {
                                Icon(
                                    imageVector = when {
                                        playlist.isFavorite -> Icons.Rounded.Favorite
                                        playlist.isCollected -> Icons.Rounded.Bookmark
                                        else -> Icons.Rounded.LibraryMusic
                                    },
                                    contentDescription = null,
                                    tint = when {
                                        playlist.isFavorite -> CarColors.AccentRose
                                        playlist.isCollected -> CarColors.AccentSky
                                        else -> CarColors.AccentGreen
                                    },
                                    modifier = Modifier.size(if (isCompactMyPl) 32.dp else 44.dp),
                                )
                            }
                        }

                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Text(
                                text = when {
                                    playlist.isFavorite -> "FAVORITES"
                                    playlist.isCollected -> "COLLECTED PLAYLIST"
                                    else -> "MY PLAYLIST"
                                },
                                style = CarType.Overline,
                                color = when {
                                    playlist.isFavorite -> CarColors.AccentRose
                                    playlist.isCollected -> CarColors.AccentSky
                                    else -> CarColors.AccentGreen
                                },
                            )
                            Text(
                                text = playlist.title,
                                color = CarColors.TextPrimary,
                                fontSize = if (isCompactMyPl) 18.sp else 22.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = (-0.5).sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "${ui.playlistSongs.size.takeIf { it > 0 } ?: playlist.songCount} 首曲目",
                                color = CarColors.TextSecondary,
                                fontSize = 12.sp,
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(11.dp),
                                    color = if (filteredSongs.isNotEmpty()) CarColors.AccentGreen else CarColors.GlassFill,
                                    modifier = Modifier
                                        .height(36.dp)
                                        .tactileClickable(enabled = filteredSongs.isNotEmpty(), pressedScale = 0.955f, haptic = true) {
                                            onPlaySongs(filteredSongs, 0)
                                        },
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 14.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        Icon(Icons.Rounded.PlayArrow, contentDescription = null, tint = Color(0xFF042211), modifier = Modifier.size(18.dp))
                                        Text("播放", color = Color(0xFF042211), fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                    }
                                }
                                Surface(
                                    shape = RoundedCornerShape(11.dp),
                                    color = CarColors.GlassFill,
                                    border = BorderStroke(1.dp, CarColors.BorderSubtle),
                                    modifier = Modifier
                                        .height(36.dp)
                                        .tactileClickable(enabled = filteredSongs.isNotEmpty(), pressedScale = 0.955f, haptic = true) {
                                            onShuffleSongs(filteredSongs)
                                        },
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        Icon(Icons.Rounded.Shuffle, contentDescription = null, tint = CarColors.TextPrimary, modifier = Modifier.size(16.dp))
                                        Text("随机", color = CarColors.TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                                    }
                                }
                                if (!isCompactMyPl) {
                                    CompactSearchInput(
                                        value = ui.librarySearchQuery,
                                        onValueChange = onSearchQueryChange,
                                        placeholder = "筛歌名 / 歌手",
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                                if (playlist.isOwnCreated) {
                                    Surface(
                                        shape = RoundedCornerShape(11.dp),
                                        color = CarColors.GlassFill,
                                        border = BorderStroke(1.dp, CarColors.StatusWarn.copy(alpha = 0.40f)),
                                        modifier = Modifier
                                            .height(36.dp)
                                            .tactileClickable(pressedScale = 0.95f) { pendingDelete = playlist },
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 10.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                                        ) {
                                            Icon(Icons.Rounded.DeleteOutline, contentDescription = "删单", tint = CarColors.StatusWarn, modifier = Modifier.size(16.dp))
                                            Text("删单", color = CarColors.StatusWarn, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                        }
                                    }
                                } else if (playlist.isCollected) {
                                    Surface(
                                        shape = RoundedCornerShape(11.dp),
                                        color = CarColors.AccentSky.copy(alpha = 0.14f),
                                        border = BorderStroke(1.dp, CarColors.AccentSky.copy(alpha = 0.45f)),
                                        modifier = Modifier
                                            .height(36.dp)
                                            .tactileClickable(pressedScale = 0.95f) { onUncollectPlaylist(playlist) },
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 10.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                                        ) {
                                            Icon(Icons.Rounded.Bookmark, contentDescription = "取消收藏", tint = CarColors.AccentSky, modifier = Modifier.size(16.dp))
                                            Text("已收藏", color = CarColors.AccentSkyText, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                        }
                                    }
                                }
                            }
                        }
                    }
                    if (isCompactMyPl) {
                        CompactSearchInput(
                            value = ui.librarySearchQuery,
                            onValueChange = onSearchQueryChange,
                            placeholder = "筛歌名 / 歌手",
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
                Spacer(Modifier.height(14.dp))
            }

            when {
                ui.isLoadingPlaylistSongs -> CenteredLoading("正在加载歌单曲目…")
                ui.libraryError.isNotBlank() -> CenteredMessage(ui.libraryError, isError = true)
                filteredSongs.isEmpty() && ui.librarySearchQuery.isNotBlank() -> CenteredMessage("歌单内未匹配到「${ui.librarySearchQuery}」")
                else -> SongListView(
                    songs = filteredSongs,
                    currentSongMid = currentSongMid,
                    isPlaying = isPlaying,
                    favoriteSongMids = ui.favoriteSongMids,
                    showRank = false,
                    onSongClick = { idx -> onPlaySongs(filteredSongs, idx) },
                    onToggleFavorite = onToggleFavorite,
                    onPlayNext = onPlayNext,
                    onAddToPlaylist = onAddToPlaylist,
                    onRemoveSong = if (playlist?.isOwnCreated == true) {
                        { _, song -> onRemoveFromPlaylist(playlist, song) }
                    } else null,
                    bottomPadding = if (LocalInOverlayDrawer.current) 24.dp else if (isCompactMyPl) 124.dp else 96.dp,
                )
            }
        }
        }
    }

    pendingDelete?.let { targetPl ->
        CarScaledAlertDialog(
            onDismissRequest = { pendingDelete = null },
            maxWidth = 500.dp,
            title = { Text("删除自建歌单", style = CarType.SectionTitle) },
            text = {
                Text(
                    "确定要删除自建歌单「${targetPl.title}」吗？该操作会同步到 QQ 音乐账号且不可恢复。",
                    color = CarColors.TextSecondary,
                    fontSize = 14.sp,
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        pendingDelete = null
                        onDeletePlaylist(targetPl)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = CarColors.StatusFail),
                ) {
                    Text("确认删除", color = Color.White, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) {
                    Text("取消", color = CarColors.TextSecondary)
                }
            },
        )
    }
}

private fun buildArtistPreview(songs: List<Song>, fallback: String): String {
    if (songs.isEmpty()) return fallback
    val names = songs
        .asSequence()
        .map { it.artists.substringBefore("/").substringBefore("、").trim() }
        .filter { it.isNotBlank() }
        .distinct()
        .take(3)
        .toList()
    return if (names.isNotEmpty()) {
        "${names.joinToString("、")} 等 ${songs.size} 首"
    } else {
        fallback
    }
}

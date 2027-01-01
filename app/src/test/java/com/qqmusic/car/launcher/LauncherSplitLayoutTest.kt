package com.qqmusic.car.launcher

import com.qqmusic.car.carplay.ui.CarPlayVideoViewportMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LauncherSplitLayoutTest {

    @Test
    fun splitArrangementRoundTripsStorageAndTogglesCleanly() {
        assertEquals(LauncherSplitArrangement.MUSIC_LEFT_MAP_RIGHT, LauncherSplitArrangement.fromStorage(null))
        assertEquals(LauncherSplitArrangement.MUSIC_LEFT_MAP_RIGHT, LauncherSplitArrangement.fromStorage("unknown"))
        assertEquals(
            LauncherSplitArrangement.MAP_LEFT_MUSIC_RIGHT,
            LauncherSplitArrangement.fromStorage(LauncherSplitArrangement.MAP_LEFT_MUSIC_RIGHT.storageValue),
        )
        assertEquals(
            LauncherSplitArrangement.MAP_LEFT_MUSIC_RIGHT,
            LauncherSplitArrangement.MUSIC_LEFT_MAP_RIGHT.toggled(),
        )
        assertEquals(
            LauncherSplitArrangement.MUSIC_LEFT_MAP_RIGHT,
            LauncherSplitArrangement.MAP_LEFT_MUSIC_RIGHT.toggled(),
        )
    }

    @Test
    fun threeColumnBoundsPreserveExactMapAndMusicWidthsAcrossSwap() {
        // 2023 款领克 08 15.4" (2560×1600, 160dpi/scaledDensity=2.0 -> 56dp 导航栏 = 112px)
        val totalW = 2560
        val railW = 112
        val musicFraction = 0.365f

        val normal = resolveThreeColumnPixelBounds(
            totalWidthPx = totalW,
            musicPaneFraction = musicFraction,
            railWidthPx = railW,
            arrangement = LauncherSplitArrangement.MUSIC_LEFT_MAP_RIGHT,
        )
        val swapped = resolveThreeColumnPixelBounds(
            totalWidthPx = totalW,
            musicPaneFraction = musicFraction,
            railWidthPx = railW,
            arrangement = LauncherSplitArrangement.MAP_LEFT_MUSIC_RIGHT,
        )

        // 左栏始终贴最左，地图与音乐宽度在左右互换前后 100% 恒定不变，且严丝合缝铺满整屏
        assertEquals(railW, normal.railWidthPx)
        assertEquals(railW, swapped.railWidthPx)
        assertEquals(normal.mapWidthPx, swapped.mapWidthPx)
        assertEquals(normal.musicWidthPx, swapped.musicWidthPx)
        assertEquals(totalW, normal.railWidthPx + normal.musicWidthPx + normal.mapWidthPx)
        assertEquals(totalW, swapped.railWidthPx + swapped.musicWidthPx + swapped.mapWidthPx)

        // 默认态：最左栏 -> 音乐 -> 地图/CarPlay
        assertEquals(railW, normal.musicStartPx)
        assertEquals(railW + normal.musicWidthPx, normal.mapStartPx)
        assertEquals(totalW, normal.mapStartPx + normal.mapWidthPx)

        // 换位态：最左栏 -> 地图/CarPlay -> 音乐
        assertEquals(railW, swapped.mapStartPx)
        assertEquals(railW + swapped.mapWidthPx, swapped.musicStartPx)
        assertEquals(totalW, swapped.musicStartPx + swapped.musicWidthPx)
    }

    @Test
    fun mediumHorizontalSplitAlsoSwapsWithoutOverlapOrGap() {
        val totalW = 1700
        val railW = 92
        val geo = resolveLauncherWindowGeometry(widthPx = totalW, heightPx = 1600, nativeDensity = 2.0f)
        assertEquals(LauncherWindowTier.MEDIUM_HORIZONTAL, geo.tier)

        val swapped = resolveThreeColumnPixelBounds(
            totalWidthPx = totalW,
            musicPaneFraction = geo.musicPaneFraction,
            railWidthPx = railW,
            arrangement = LauncherSplitArrangement.MAP_LEFT_MUSIC_RIGHT,
        )
        assertEquals(railW, swapped.mapStartPx)
        assertEquals(railW + swapped.mapWidthPx, swapped.musicStartPx)
        assertEquals(totalW, swapped.musicStartPx + swapped.musicWidthPx)
    }

    @Test
    fun narrowWindowWithSub320MapSlotFallsBackToCompactOverlayInsteadOfStallingMap() {
        // P2-13：520×520 @ 160dpi 窗口若进入三栏，地图宽度仅 ~272px < 320px 会导致 TaskOrganizer 永远不启动
        val narrow = resolveLauncherWindowGeometry(widthPx = 520, heightPx = 520, nativeDensity = 1.0f)
        assertTrue("地图槽位不足 320px 的窄窗必须自动回落紧凑全屏地图布局", narrow.useCompactTopNavAndCard)

        // 领克 08 2560×1600 与 2/3 横中屏 1700×1600 正常进入三栏
        val large = resolveLauncherWindowGeometry(widthPx = 2560, heightPx = 1600, nativeDensity = 1.0f)
        assertEquals(LauncherWindowTier.LARGE_WIDE, large.tier)
        assertFalse(large.useCompactTopNavAndCard)

        val medium = resolveLauncherWindowGeometry(widthPx = 1700, heightPx = 1600, nativeDensity = 1.0f)
        assertEquals(LauncherWindowTier.MEDIUM_HORIZONTAL, medium.tier)
        assertFalse(medium.useCompactTopNavAndCard)
    }

    @Test
    fun carPlayViewportMathPreservesFullScreenOnWideAndLetterboxesWithTouchGuardOnMedium() {
        // P2-06：2560×1600 主屏（1602×1330 vs 1632×1344，偏差 0.8% <= 5%）-> 保持全铺满零黑边
        val wideLayout = CarPlayVideoViewportMath.computeLayout(
            viewWidth = 1602,
            viewHeight = 1330,
            sourceWidth = 1632,
            sourceHeight = 1344,
        )
        assertFalse(wideLayout.letterboxed)
        assertEquals(1f, wideLayout.scaleX, 0.001f)
        assertEquals(1f, wideLayout.scaleY, 0.001f)

        // 1700×1600 横中屏（989×1331 vs 1632×1344，偏差 38.8% > 5%）-> Fit-Center 等比居中
        val mediumLayout = CarPlayVideoViewportMath.computeLayout(
            viewWidth = 989,
            viewHeight = 1331,
            sourceWidth = 1632,
            sourceHeight = 1344,
        )
        assertTrue(mediumLayout.letterboxed)
        assertEquals(989f, mediumLayout.contentWidth, 0.5f)
        val expectedContentH = 989f / (1632f / 1344f)
        assertEquals(expectedContentH, mediumLayout.contentHeight, 0.5f)
        assertEquals((1331f - expectedContentH) * 0.5f, mediumLayout.offsetY, 0.5f)

        // 点击上下留白黑边必须返回 null 拦截误触
        assertNull(CarPlayVideoViewportMath.mapTouchToContent(500f, 30f, mediumLayout, isDown = true))
        assertNull(CarPlayVideoViewportMath.mapTouchToContent(500f, 1300f, mediumLayout, isDown = true))

        // 点击视频有效中心应 1:1 映射到有效内容区正中
        val center = CarPlayVideoViewportMath.mapTouchToContent(989f * 0.5f, 1331f * 0.5f, mediumLayout, isDown = true)
        assertNotNull(center)
        assertEquals(mediumLayout.contentWidth * 0.5f, center!!.first, 0.5f)
        assertEquals(mediumLayout.contentHeight * 0.5f, center.second, 0.5f)
    }
}

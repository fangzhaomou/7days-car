package com.qqmusic.car.launcher

import org.junit.Assert.assertEquals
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
}

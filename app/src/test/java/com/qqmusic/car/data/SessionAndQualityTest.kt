package com.qqmusic.car.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionAndQualityTest {

    @Test
    fun nonSvipUsersConvergeToStandardQualities() {
        val freeState = SessionState(
            guid = "1234567890",
            uin = "10001",
            qmKeyst = "tok",
            vipTier = AccountVipTier.FREE,
            preferredQuality = AudioQuality.MASTER,
            secondaryQuality = AudioQuality.HIRES,
            tertiaryQuality = AudioQuality.ATMOS_2,
        )
        assertFalse(freeState.canUseSvipQuality)
        assertEquals(
            listOf(AudioQuality.FLAC, AudioQuality.HQ_320, AudioQuality.STANDARD_128),
            freeState.availableQualities,
        )
        assertEquals(
            listOf(AudioQuality.FLAC, AudioQuality.HQ_320, AudioQuality.STANDARD_128),
            freeState.qualityPriorityChain,
        )
        assertEquals(AudioQuality.FLAC, freeState.effectivePreferredQuality)

        // 用户若把 320k 排在首选，收敛后应保留 320k 在前
        val vipPref320 = freeState.copy(
            vipTier = AccountVipTier.VIP,
            preferredQuality = AudioQuality.HQ_320,
            secondaryQuality = AudioQuality.MASTER,
            tertiaryQuality = AudioQuality.FLAC,
        )
        assertEquals(
            listOf(AudioQuality.HQ_320, AudioQuality.FLAC, AudioQuality.STANDARD_128),
            vipPref320.qualityPriorityChain,
        )
    }

    @Test
    fun svipAndUnknownPreserveFullQualityChain() {
        val svip = SessionState(
            guid = "1234567890",
            uin = "10002",
            qmKeyst = "tok",
            vipTier = AccountVipTier.SVIP,
            preferredQuality = AudioQuality.MASTER,
            secondaryQuality = AudioQuality.HIRES,
            tertiaryQuality = AudioQuality.ATMOS_2,
        )
        assertTrue(svip.canUseSvipQuality)
        assertEquals(9, svip.availableQualities.size)
        assertEquals(
            listOf(AudioQuality.MASTER, AudioQuality.HIRES, AudioQuality.ATMOS_2),
            svip.qualityPriorityChain,
        )

        val fallbackNoDolby = AudioQuality.buildFallbackChain(
            priorityChain = listOf(AudioQuality.MASTER, AudioQuality.DOLBY, AudioQuality.ATMOS_2),
            includeDolby = false,
        )
        assertFalse(AudioQuality.DOLBY in fallbackNoDolby)
        assertEquals(
            listOf(
                AudioQuality.MASTER,
                AudioQuality.ATMOS_2,
                AudioQuality.FLAC,
                AudioQuality.HQ_320,
                AudioQuality.STANDARD_128,
            ),
            fallbackNoDolby,
        )
    }

    @Test
    fun fallbackChainDeduplicatesAndFillsBelowAnchor() {
        val chain = AudioQuality.buildFallbackChain(
            priorityChain = listOf(AudioQuality.ATMOS_71, AudioQuality.ATMOS_71, AudioQuality.MASTER),
            includeDolby = true,
        )
        assertEquals(AudioQuality.ATMOS_71, chain[0])
        assertEquals(AudioQuality.MASTER, chain[1])
        // anchorRank = MASTER(90)，下方应包含全部低于 90 且未出现档位
        assertEquals(chain.distinct().size, chain.size)
        assertTrue(AudioQuality.STANDARD_128 in chain)
    }

    @Test
    fun pendingCredentialsKeepLoggedInVisualStateWithoutExposingSecrets() {
        val bootState = SessionState(
            guid = "9876543210",
            uin = "88888",
            qmKeyst = "",
            hasPendingCredentials = true,
            vipTier = AccountVipTier.SVIP,
        )
        assertTrue(bootState.isLoggedIn)
        assertEquals(AccountVipTier.SVIP, bootState.effectiveVipTier)
        assertTrue(bootState.canUseSvipQuality)
    }
}

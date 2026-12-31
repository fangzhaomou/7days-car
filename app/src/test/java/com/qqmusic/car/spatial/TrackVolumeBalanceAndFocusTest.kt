package com.qqmusic.car.spatial

import android.media.AudioManager
import com.qqmusic.car.data.Song
import com.qqmusic.car.data.SongJsonCodec
import com.qqmusic.car.player.AudioFocusStateMachine
import com.qqmusic.car.player.FocusPlaybackAction
import com.qqmusic.car.player.FocusStateSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class TrackVolumeBalanceAndFocusTest {

    @Test
    fun `volume balance defaults to off and survives codec roundtrip and mode reset`() {
        val def = EqConfig()
        assertFalse("曲目音量均衡默认必须关闭", def.volumeBalanceEnabled)
        assertEquals(-14.0f, def.volumeBalanceTargetLufs, 0.001f)
        assertFalse("默认全关闭时不应激活任何 DSP 处理", def.isAnyProcessingActive())

        val enabledOnly = def.copy(
            enabled = false,
            loudnessEnabled = false,
            volumeBalanceEnabled = true,
            volumeBalanceTargetLufs = -12.0f,
        )
        assertTrue("仅开启曲目音量均衡时应标记有激活处理", enabledOnly.isAnyProcessingActive())
        assertEquals("音量均衡", enabledOnly.buildLiveBadge(genre = null, isBypassAudition = false).eqShortLabel)

        val encoded = EqConfigCodec.encode(enabledOnly)
        val decoded = EqConfigCodec.decode(encoded)
        assertTrue(decoded.volumeBalanceEnabled)
        assertEquals(-12.0f, decoded.volumeBalanceTargetLufs, 0.001f)

        // 重置当前 EQ 曲线不得误关独立的曲目音量均衡开关
        val afterReset = enabledOnly.resetCurrentMode()
        assertTrue(afterReset.volumeBalanceEnabled)
        assertEquals(-12.0f, afterReset.volumeBalanceTargetLufs, 0.001f)

        // 老版本未包含 volumeBalanceEnabled 字段的 JSON 必须默认回落为关闭
        val legacyDecoded = EqConfigCodec.decode("""{"v":2,"enabled":false,"loudnessEnabled":false}""")
        assertFalse(legacyDecoded.volumeBalanceEnabled)
        assertEquals(-14.0f, legacyDecoded.volumeBalanceTargetLufs, 0.001f)
    }

    @Test
    fun `TrackVolumeBalancer levels loud and quiet tracks while preventing peak clipping`() {
        // 1. 极响电音曲（原曲约 -8.0 LUFS，gain=-9.98, peak=1.0）在 -14 LUFS 目标下应衰减 -5.98 dB
        val loudMeta = TrackVolumeMeta(gainDb = -9.976f, peak = 1.0f, lra = 2.287f)
        val loudRes = TrackVolumeBalancer.compute(
            enabled = true,
            targetLufs = -14.0f,
            meta = loudMeta,
            hasCurrentTrack = true,
            isMultichannelSource = false,
        )
        assertEquals(TrackVolumeBalanceReason.APPLIED, loudRes.reason)
        assertEquals(-5.976f, loudRes.appliedGainDb, 0.02f)
        assertFalse(loudRes.peakLimited)
        assertEquals(-8.024f, loudRes.estimatedTrackLufs!!, 0.05f)

        // 2. 低电平轻柔曲（原曲约 -18.7 LUFS，gain=+0.724, peak=0.622）理论需 +4.724 dB，
        //    但受 -0.5 dBFS 峰值防削顶限制（20*log10(0.94406/0.622) ≈ +3.62 dB），必须安全钳位零破音
        val quietMeta = TrackVolumeMeta(gainDb = 0.724f, peak = 0.622f, lra = 2.881f)
        val quietRes = TrackVolumeBalancer.compute(
            enabled = true,
            targetLufs = -14.0f,
            meta = quietMeta,
            hasCurrentTrack = true,
            isMultichannelSource = false,
        )
        assertEquals(TrackVolumeBalanceReason.APPLIED, quietRes.reason)
        assertTrue("应触发峰值防削顶保护", quietRes.peakLimited)
        assertEquals(3.62f, quietRes.appliedGainDb, 0.05f)
        // 两首歌原本差 10.7 dB，均衡后落差收敛至 ~1.1 dB 且整曲固定不压缩内部动态
        val residualDiffDb = abs((loudMeta.estimatedIntegratedLufs + loudRes.appliedGainDb) -
            (quietMeta.estimatedIntegratedLufs + quietRes.appliedGainDb))
        assertTrue("均衡后两曲响度差应 < 1.5 dB，实际=$residualDiffDb", residualDiffDb < 1.5f)

        // 3. 开关关闭时永远返回 0 dB
        val offRes = TrackVolumeBalancer.compute(
            enabled = false,
            targetLufs = -14.0f,
            meta = loudMeta,
            hasCurrentTrack = true,
            isMultichannelSource = false,
        )
        assertEquals(TrackVolumeBalanceReason.DISABLED, offRes.reason)
        assertEquals(0f, offRes.appliedGainDb, 0.0001f)
    }

    @Test
    fun `TrackVolumeBalancer preserves native multichannel dynamics and rejects zero placeholder metadata`() {
        val loudMeta = TrackVolumeMeta(gainDb = -10.948f, peak = 0.94f, lra = 2.43f)
        val mchRes = TrackVolumeBalancer.compute(
            enabled = true,
            targetLufs = -14.0f,
            meta = loudMeta,
            hasCurrentTrack = true,
            isMultichannelSource = true,
        )
        assertEquals(TrackVolumeBalanceReason.MULTICHANNEL_PRESERVED, mchRes.reason)
        assertEquals(0f, mchRes.appliedGainDb, 0.0001f)

        // 全 0 占位元数据必须被判为无效
        val zeroPlaceholder = TrackVolumeMeta(gainDb = 0f, peak = 0f, lra = 0f)
        assertFalse(zeroPlaceholder.isValid)
        val noMetaRes = TrackVolumeBalancer.compute(
            enabled = true,
            targetLufs = -14.0f,
            meta = zeroPlaceholder,
            hasCurrentTrack = true,
            isMultichannelSource = false,
        )
        assertEquals(TrackVolumeBalanceReason.NO_METADATA, noMetaRes.reason)
        assertEquals(0f, noMetaRes.appliedGainDb, 0.0001f)
    }

    @Test
    fun `SongJsonCodec roundtrips official volume metadata and stays backward compatible`() {
        val songWithVol = Song(
            mid = "0039MnYb0qxYhV",
            title = "晴天",
            artists = "周杰伦",
            volumeGainDb = -7.603f,
            volumePeak = 0.946f,
            volumeLra = 3.712f,
            hasVolumeMeta = true,
        )
        val decoded = SongJsonCodec.decode(SongJsonCodec.encode(songWithVol))
        assertNotNull(decoded)
        assertTrue(decoded!!.hasVolumeMeta)
        assertEquals(-7.603f, decoded.volumeGainDb, 0.001f)
        assertEquals(0.946f, decoded.volumePeak, 0.001f)
        assertEquals(3.712f, decoded.volumeLra, 0.001f)
        assertNotNull(TrackVolumeMeta.fromSong(decoded))

        val legacySong = Song(mid = "legacy1", title = "老缓存", artists = "未知")
        val legacyEncoded = SongJsonCodec.encode(legacySong)
        assertFalse(legacyEncoded.has("vm"))
        val legacyDecoded = SongJsonCodec.decode(legacyEncoded)!!
        assertFalse(legacyDecoded.hasVolumeMeta)
        assertNull(TrackVolumeMeta.fromSong(legacyDecoded))
    }

    @Test
    fun `AudioFocusStateMachine transitions smoothly through ducking, transient loss, and permanent loss`() {
        // 1. 正在播放时收到导航 CAN_DUCK -> 柔和压低，随后 GAIN -> 平滑恢复音量
        val playingState = FocusStateSnapshot(hasFocus = true, isDucked = false, resumeOnFocusGain = false)
        val ducked = AudioFocusStateMachine.onFocusChange(
            current = playingState,
            focusChange = AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK,
            isCurrentlyPlaying = true,
        )
        assertEquals(FocusPlaybackAction.DUCK_SMOOTH, ducked.action)
        assertTrue(ducked.nextState.isDucked)
        assertFalse(ducked.nextState.resumeOnFocusGain)

        val restored = AudioFocusStateMachine.onFocusChange(
            current = ducked.nextState,
            focusChange = AudioManager.AUDIOFOCUS_GAIN,
            isCurrentlyPlaying = true,
        )
        assertEquals(FocusPlaybackAction.RESTORE_VOLUME_SMOOTH, restored.action)
        assertFalse(restored.nextState.isDucked)
        assertTrue(restored.nextState.hasFocus)

        // 2. 临时失焦（电话/语音）暂停 -> 收到 GAIN 自动淡入续播
        val transientLoss = AudioFocusStateMachine.onFocusChange(
            current = playingState,
            focusChange = AudioManager.AUDIOFOCUS_LOSS_TRANSIENT,
            isCurrentlyPlaying = true,
        )
        assertEquals(FocusPlaybackAction.PAUSE_TRANSIENT, transientLoss.action)
        assertTrue(transientLoss.nextState.resumeOnFocusGain)

        val resumed = AudioFocusStateMachine.onFocusChange(
            current = transientLoss.nextState,
            focusChange = AudioManager.AUDIOFOCUS_GAIN,
            isCurrentlyPlaying = false,
        )
        assertEquals(FocusPlaybackAction.RESUME_WITH_FADE_IN, resumed.action)
        assertTrue(resumed.nextState.hasFocus)
        assertFalse(resumed.nextState.resumeOnFocusGain)

        // 3. 永久失焦（CarPlay / 系统 FM 接管）-> 暂停并释放，后续不应自动续播
        val permLoss = AudioFocusStateMachine.onFocusChange(
            current = playingState,
            focusChange = AudioManager.AUDIOFOCUS_LOSS,
            isCurrentlyPlaying = true,
        )
        assertEquals(FocusPlaybackAction.PAUSE_AND_ABANDON, permLoss.action)
        assertFalse(permLoss.nextState.hasFocus)
        assertFalse(permLoss.nextState.resumeOnFocusGain)

        // 4. 自身 CarPlay 纯混音导航触发的 CAN_DUCK 应跳过压低保持原声，外部导航照常平滑压低
        val suppressedDuck = AudioFocusStateMachine.onFocusChange(
            current = playingState,
            focusChange = AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK,
            isCurrentlyPlaying = true,
            suppressDuck = true,
        )
        assertEquals(FocusPlaybackAction.NONE, suppressedDuck.action)
        assertFalse(suppressedDuck.nextState.isDucked)
        assertTrue(suppressedDuck.nextState.hasFocus)

        // 5. 余弦平滑曲线单调无突变
        val v0 = AudioFocusStateMachine.computeCosineRampVolume(0.32f, 1.0f, 0L, 550L)
        val vMid = AudioFocusStateMachine.computeCosineRampVolume(0.32f, 1.0f, 275L, 550L)
        val vEnd = AudioFocusStateMachine.computeCosineRampVolume(0.32f, 1.0f, 550L, 550L)
        assertEquals(0.32f, v0, 0.001f)
        assertEquals(0.66f, vMid, 0.01f)
        assertEquals(1.0f, vEnd, 0.001f)
    }
}

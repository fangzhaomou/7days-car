package com.qqmusic.car.player

import android.content.Context
import android.media.AudioAttributes as PlatformAudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos

/**
 * 焦点回调纯状态决策（无 Android 依赖，供 JVM 单元测试 100% 覆盖全部边界）。
 */
internal enum class FocusPlaybackAction {
    NONE,
    PAUSE_AND_ABANDON,
    PAUSE_TRANSIENT,
    DUCK_SMOOTH,
    RESTORE_VOLUME_SMOOTH,
    RESUME_WITH_FADE_IN,
}

internal data class FocusStateSnapshot(
    val hasFocus: Boolean = false,
    val isDucked: Boolean = false,
    val resumeOnFocusGain: Boolean = false,
)

internal data class FocusTransitionResult(
    val nextState: FocusStateSnapshot,
    val action: FocusPlaybackAction,
)

internal object AudioFocusStateMachine {
    const val NORMAL_VOLUME: Float = 1.0f
    const val DUCK_VOLUME: Float = 0.32f
    const val RESUME_START_VOLUME: Float = 0.18f
    const val DUCK_FADE_OUT_MS: Long = 160L
    const val DUCK_RESTORE_FADE_IN_MS: Long = 550L
    const val TRANSIENT_RESUME_FADE_IN_MS: Long = 350L

    fun onFocusChange(
        current: FocusStateSnapshot,
        focusChange: Int,
        isCurrentlyPlaying: Boolean,
        suppressDuck: Boolean = false,
    ): FocusTransitionResult = when (focusChange) {
        AudioManager.AUDIOFOCUS_LOSS -> FocusTransitionResult(
            nextState = FocusStateSnapshot(
                hasFocus = false,
                isDucked = false,
                resumeOnFocusGain = false,
            ),
            action = FocusPlaybackAction.PAUSE_AND_ABANDON,
        )

        AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> FocusTransitionResult(
            nextState = current.copy(
                hasFocus = false,
                isDucked = false,
                resumeOnFocusGain = current.resumeOnFocusGain || isCurrentlyPlaying,
            ),
            action = FocusPlaybackAction.PAUSE_TRANSIENT,
        )

        AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> if (suppressDuck && !current.isDucked) {
            FocusTransitionResult(
                nextState = current,
                action = FocusPlaybackAction.NONE,
            )
        } else {
            FocusTransitionResult(
                nextState = current.copy(isDucked = true),
                action = FocusPlaybackAction.DUCK_SMOOTH,
            )
        }

        AudioManager.AUDIOFOCUS_GAIN -> when {
            current.resumeOnFocusGain -> FocusTransitionResult(
                nextState = FocusStateSnapshot(
                    hasFocus = true,
                    isDucked = false,
                    resumeOnFocusGain = false,
                ),
                action = FocusPlaybackAction.RESUME_WITH_FADE_IN,
            )
            current.isDucked -> FocusTransitionResult(
                nextState = current.copy(hasFocus = true, isDucked = false),
                action = FocusPlaybackAction.RESTORE_VOLUME_SMOOTH,
            )
            else -> FocusTransitionResult(
                nextState = current.copy(hasFocus = true, isDucked = false),
                action = FocusPlaybackAction.RESTORE_VOLUME_SMOOTH,
            )
        }

        else -> FocusTransitionResult(current, FocusPlaybackAction.NONE)
    }

    /** 余弦缓动平滑音量插值（起点/终点一阶导数为 0，杜绝压低/恢复瞬间产生听感突跳）。 */
    fun computeCosineRampVolume(
        startVolume: Float,
        targetVolume: Float,
        elapsedMs: Long,
        durationMs: Long,
    ): Float {
        val s = startVolume.coerceIn(0f, 1f)
        val t = targetVolume.coerceIn(0f, 1f)
        if (durationMs <= 0L || elapsedMs >= durationMs) return t
        if (elapsedMs <= 0L) return s
        val p = (elapsedMs.toDouble() / durationMs.toDouble()).coerceIn(0.0, 1.0)
        val eased = 0.5 - 0.5 * cos(PI * p)
        return (s + (t - s) * eased).toFloat().coerceIn(0f, 1f)
    }
}

/**
 * 车机专用平滑 AudioFocus 控制器（替代 Media3 默认硬切 `0.2f -> 1.0f` 爆响式 Ducking）：
 * - 导航/电子眼/系统提示音短暂触发 `CAN_DUCK` 时，160ms 柔和压低至 32%（-10 dB）；
 * - 提示音结束收到 `AUDIOFOCUS_GAIN` 时，550ms 余弦平滑淡入回 100%，彻底消除“突然大声炸响”；
 * - 永久失焦（CarPlay 媒体接管 / 系统 FM）立即暂停并归还焦点；
 * - 临时失焦（电话 / 语音助手）暂停并在恢复后 350ms 平滑淡入续播；若期间用户手动暂停则不再自动续播。
 */
internal class CarAudioFocusManager(
    context: Context,
    private val scope: CoroutineScope,
    private val isPlayerPlaying: () -> Boolean,
    private val getPlayerVolume: () -> Float,
    private val setPlayerVolume: (Float) -> Unit,
    private val pausePlayerForFocusLoss: () -> Unit,
    private val resumePlayerAfterTransientLoss: () -> Unit,
    private val shouldSuppressDuck: () -> Boolean = { false },
) {
    private val audioManager = context.applicationContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private val mainHandler = Handler(Looper.getMainLooper())
    private var focusState = FocusStateSnapshot()
    private var activeFocusRequest: AudioFocusRequest? = null
    private var volumeRampJob: Job? = null

    /** 区分「本管理器因失焦触发的暂停」与「用户主动暂停」，避免误清 `resumeOnFocusGain`。 */
    var isInternalFocusPauseInProgress: Boolean = false
        private set

    private val focusListener = AudioManager.OnAudioFocusChangeListener { change ->
        if (Looper.myLooper() == Looper.getMainLooper()) {
            handleFocusChangeOnMain(change)
        } else {
            mainHandler.post { handleFocusChangeOnMain(change) }
        }
    }

    /** 起播/复播前调用：申请 `AUDIOFOCUS_GAIN` 并在获批时确保音量恢复正常。 */
    fun ensureFocusForPlay(): Boolean {
        val am = audioManager ?: return true
        if (focusState.hasFocus) {
            focusState = focusState.copy(resumeOnFocusGain = false)
            if (focusState.isDucked) {
                focusState = focusState.copy(isDucked = false)
            }
            if (getPlayerVolume() < AudioFocusStateMachine.NORMAL_VOLUME - 0.01f && volumeRampJob?.isActive != true) {
                rampVolumeTo(AudioFocusStateMachine.NORMAL_VOLUME, AudioFocusStateMachine.TRANSIENT_RESUME_FADE_IN_MS)
            }
            return true
        }
        val granted = requestPlatformFocus(am)
        if (granted) {
            focusState = FocusStateSnapshot(hasFocus = true, isDucked = false, resumeOnFocusGain = false)
            cancelVolumeRamp()
            setPlayerVolume(AudioFocusStateMachine.NORMAL_VOLUME)
            return true
        }
        Log.w(TAG, "requestAudioFocus denied by head-unit audio policy")
        return false
    }

    /** 用户手动点击暂停时调用：清除“失焦自动续播”标记，避免提示音结束后擅自开播。 */
    fun onUserPaused() {
        if (isInternalFocusPauseInProgress) return
        if (focusState.resumeOnFocusGain) {
            focusState = focusState.copy(resumeOnFocusGain = false)
        }
    }

    /** 彻底停止播放、切给 CarPlay 媒体或释放引擎时调用：归还焦点并复原音量。 */
    fun abandonFocus() {
        cancelVolumeRamp()
        focusState = FocusStateSnapshot()
        setPlayerVolume(AudioFocusStateMachine.NORMAL_VOLUME)
        val am = audioManager ?: return
        abandonPlatformFocus(am)
    }

    fun release() {
        abandonFocus()
        mainHandler.removeCallbacksAndMessages(null)
    }

    private fun handleFocusChangeOnMain(focusChange: Int) {
        val suppressDuck = focusChange == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK &&
            shouldSuppressDuck()
        val res = AudioFocusStateMachine.onFocusChange(
            current = focusState,
            focusChange = focusChange,
            isCurrentlyPlaying = isPlayerPlaying(),
            suppressDuck = suppressDuck,
        )
        focusState = res.nextState
        when (res.action) {
            FocusPlaybackAction.NONE -> Unit

            FocusPlaybackAction.PAUSE_AND_ABANDON -> {
                cancelVolumeRamp()
                setPlayerVolume(AudioFocusStateMachine.NORMAL_VOLUME)
                audioManager?.let { abandonPlatformFocus(it) }
                pauseSafely()
            }

            FocusPlaybackAction.PAUSE_TRANSIENT -> {
                cancelVolumeRamp()
                pauseSafely()
            }

            FocusPlaybackAction.DUCK_SMOOTH -> {
                rampVolumeTo(
                    targetVolume = AudioFocusStateMachine.DUCK_VOLUME,
                    durationMs = AudioFocusStateMachine.DUCK_FADE_OUT_MS,
                )
            }

            FocusPlaybackAction.RESTORE_VOLUME_SMOOTH -> {
                rampVolumeTo(
                    targetVolume = AudioFocusStateMachine.NORMAL_VOLUME,
                    durationMs = AudioFocusStateMachine.DUCK_RESTORE_FADE_IN_MS,
                )
            }

            FocusPlaybackAction.RESUME_WITH_FADE_IN -> {
                cancelVolumeRamp()
                setPlayerVolume(AudioFocusStateMachine.RESUME_START_VOLUME)
                resumePlayerAfterTransientLoss()
                rampVolumeTo(
                    targetVolume = AudioFocusStateMachine.NORMAL_VOLUME,
                    durationMs = AudioFocusStateMachine.TRANSIENT_RESUME_FADE_IN_MS,
                )
            }
        }
    }

    private fun pauseSafely() {
        isInternalFocusPauseInProgress = true
        try {
            pausePlayerForFocusLoss()
        } finally {
            isInternalFocusPauseInProgress = false
        }
    }

    private fun rampVolumeTo(targetVolume: Float, durationMs: Long) {
        val clampedTarget = targetVolume.coerceIn(0f, 1f)
        val startVol = getPlayerVolume().coerceIn(0f, 1f)
        cancelVolumeRamp()
        if (abs(startVol - clampedTarget) < 0.01f || durationMs <= 0L) {
            setPlayerVolume(clampedTarget)
            return
        }
        val startMs = SystemClock.elapsedRealtime()
        volumeRampJob = scope.launch {
            while (isActive) {
                val elapsed = SystemClock.elapsedRealtime() - startMs
                val nextVol = AudioFocusStateMachine.computeCosineRampVolume(
                    startVolume = startVol,
                    targetVolume = clampedTarget,
                    elapsedMs = elapsed,
                    durationMs = durationMs,
                )
                setPlayerVolume(nextVol)
                if (elapsed >= durationMs) break
                delay(RAMP_STEP_MS)
            }
            setPlayerVolume(clampedTarget)
        }
    }

    private fun cancelVolumeRamp() {
        volumeRampJob?.cancel()
        volumeRampJob = null
    }

    @Suppress("DEPRECATION")
    private fun requestPlatformFocus(am: AudioManager): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val attrs = PlatformAudioAttributes.Builder()
                .setUsage(PlatformAudioAttributes.USAGE_MEDIA)
                .setContentType(PlatformAudioAttributes.CONTENT_TYPE_MUSIC)
                .build()
            val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(attrs)
                .setAcceptsDelayedFocusGain(false)
                .setWillPauseWhenDucked(false)
                .setOnAudioFocusChangeListener(focusListener, mainHandler)
                .build()
            val result = runCatching { am.requestAudioFocus(req) }
                .getOrDefault(AudioManager.AUDIOFOCUS_REQUEST_FAILED)
            if (result == AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
                activeFocusRequest = req
                true
            } else {
                false
            }
        } else {
            val result = runCatching {
                am.requestAudioFocus(
                    focusListener,
                    AudioManager.STREAM_MUSIC,
                    AudioManager.AUDIOFOCUS_GAIN,
                )
            }.getOrDefault(AudioManager.AUDIOFOCUS_REQUEST_FAILED)
            result == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        }
    }

    @Suppress("DEPRECATION")
    private fun abandonPlatformFocus(am: AudioManager) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            activeFocusRequest?.let { req ->
                runCatching { am.abandonAudioFocusRequest(req) }
                activeFocusRequest = null
            }
        } else {
            runCatching { am.abandonAudioFocus(focusListener) }
        }
    }

    companion object {
        private const val TAG = "CarAudioFocusManager"
        private const val RAMP_STEP_MS = 16L
    }
}

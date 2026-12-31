package com.qqmusic.car.launcher

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.Looper
import android.os.MessageQueue
import android.view.MotionEvent
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import com.qqmusic.car.CarMusicApp
import com.qqmusic.car.player.CarMusicService
import com.qqmusic.car.ui.CarGlobalModalHostState
import com.qqmusic.car.ui.CarMusicTheme
import com.qqmusic.car.ui.CarMusicViewModel
import com.qqmusic.car.ui.GlobalModalHostOverlay
import com.qqmusic.car.ui.LocalGlobalModalHost
import com.qqmusic.car.ui.LocalHideSystemNavigationBar
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * 车机桌面模式（实验性 · 方案 B1 左侧无界羽化融雾版）真实 `HOME` Launcher 入口。
 * - 在 `AndroidManifest.xml` 中默认 `android:enabled="false"`，仅在用户在设置页主动开启后启用；
 * - 触摸抬手脉冲通过 `StateFlow<Int>` 直达叶子地图宿主，彻底消除每次点击引发整棵桌面树重组。
 */
open class CarLauncherActivity : ComponentActivity() {
    private val viewModel: CarMusicViewModel by viewModels()
    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var isActivityStarted = false
    private var mediaBindObserverJob: Job? = null
    private var idleBindHandler: MessageQueue.IdleHandler? = null
    private val isActivityVisible = mutableStateOf(true)
    /** 独立流承载触摸结束脉冲，不参与顶层 Compose 树重组。 */
    private val touchInteractionNonceFlow = MutableStateFlow(0)
    private val homeResetNonce = mutableIntStateOf(0)
    private val hideBottomNavBar = mutableStateOf(false)
    private var launcherPrefs: SharedPreferences? = null
    private val launcherPrefsListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == null || key == "launcher_hide_bottom_nav_bar") {
            val next = LauncherModeController.isHideBottomNavBar(this)
            if (hideBottomNavBar.value != next) {
                hideBottomNavBar.value = next
                runOnUiThread { applyImmersiveNavigationBar() }
            }
        }
    }

    protected open val isPreviewMode: Boolean = false

    private fun bindCarMusicServiceIfNeeded() {
        if (!isActivityStarted || controllerFuture != null) return
        val token = SessionToken(this, ComponentName(this, CarMusicService::class.java))
        controllerFuture = MediaController.Builder(this, token).buildAsync()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            @Suppress("DEPRECATION")
            window.isStatusBarContrastEnforced = false
            window.isNavigationBarContrastEnforced = false
        }
        hideBottomNavBar.value = LauncherModeController.isHideBottomNavBar(this)
        launcherPrefs = getSharedPreferences("qqmusic_car_launcher_exp", Context.MODE_PRIVATE).also {
            it.registerOnSharedPreferenceChangeListener(launcherPrefsListener)
        }
        applyImmersiveNavigationBar()
        setContent {
            val globalModalHost = remember { CarGlobalModalHostState() }
            val hasActiveGlobalModal = globalModalHost.entries.isNotEmpty()
            CompositionLocalProvider(
                LocalHideSystemNavigationBar provides hideBottomNavBar.value,
                LocalGlobalModalHost provides globalModalHost,
            ) {
                CarMusicTheme {
                    Box(modifier = Modifier.fillMaxSize()) {
                        B1FeatherLauncherScreen(
                            viewModel = viewModel,
                            isPreviewMode = isPreviewMode,
                            homeResetNonce = homeResetNonce.intValue,
                            isActivityVisible = isActivityVisible.value,
                            hasActiveGlobalModal = hasActiveGlobalModal,
                            touchInteractionNonceFlow = touchInteractionNonceFlow,
                            launcherTaskId = taskId,
                            onExitPreview = { finish() },
                        )
                        GlobalModalHostOverlay(host = globalModalHost)
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        applyImmersiveNavigationBar()
        (application as? CarMusicApp)?.perfMonitor?.attachWindow(window)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            applyImmersiveNavigationBar()
        }
    }

    private fun applyImmersiveNavigationBar() {
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        if (hideBottomNavBar.value) {
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.navigationBars())
        } else {
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_DEFAULT
            controller.show(WindowInsetsCompat.Type.navigationBars())
        }
    }

    override fun onDestroy() {
        (application as? CarMusicApp)?.perfMonitor?.detachWindow(window)
        launcherPrefs?.unregisterOnSharedPreferenceChangeListener(launcherPrefsListener)
        launcherPrefs = null
        super.onDestroy()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        homeResetNonce.intValue += 1
    }

    override fun onStart() {
        super.onStart()
        isActivityStarted = true
        isActivityVisible.value = true
        val perf = (application as? CarMusicApp)?.perfMonitor
        perf?.setForeground(true, this)
        perf?.attachWindow(window)

        val engine = (application as? CarMusicApp)?.playbackEngine ?: return
        mediaBindObserverJob?.cancel()
        mediaBindObserverJob = lifecycleScope.launch {
            engine.state.collectLatest { st ->
                if ((st.isPlaying || st.isLoading || engine.isExoInitialized) && controllerFuture == null) {
                    val handler = MessageQueue.IdleHandler {
                        idleBindHandler = null
                        bindCarMusicServiceIfNeeded()
                        false
                    }
                    idleBindHandler = handler
                    Looper.myQueue().addIdleHandler(handler)
                }
            }
        }
    }

    override fun onStop() {
        isActivityStarted = false
        isActivityVisible.value = false
        mediaBindObserverJob?.cancel()
        mediaBindObserverJob = null
        idleBindHandler?.let {
            Looper.myQueue().removeIdleHandler(it)
            idleBindHandler = null
        }
        val perf = (application as? CarMusicApp)?.perfMonitor
        perf?.detachWindow(window)
        perf?.setForeground(false, this)
        (application as? CarMusicApp)?.playbackEngine?.let { eng ->
            eng.flushPlaybackSnapshot(sync = false)
            eng.flushEqConfig(sync = false)
        }
        controllerFuture?.let { MediaController.releaseFuture(it) }
        controllerFuture = null
        super.onStop()
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        val handled = super.dispatchTouchEvent(ev)
        val action = ev.actionMasked
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            touchInteractionNonceFlow.value = touchInteractionNonceFlow.value + 1
        }
        return handled
    }
}

/**
 * 独立预览入口（不声明 `CATEGORY_HOME`）：
 * 供用户在未启用系统默认桌面的情况下，随时在车机或平板上抢先体验方案 B1 融合桌面。
 */
class CarLauncherPreviewActivity : CarLauncherActivity() {
    override val isPreviewMode: Boolean = true
}

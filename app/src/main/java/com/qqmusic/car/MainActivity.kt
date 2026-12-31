package com.qqmusic.car

import android.content.ComponentName
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.Looper
import android.os.MessageQueue
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.lifecycle.lifecycleScope
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import com.qqmusic.car.player.CarMusicService
import com.qqmusic.car.ui.CarGlobalModalHostState
import com.qqmusic.car.ui.CarMusicRoot
import com.qqmusic.car.ui.CarMusicTheme
import com.qqmusic.car.ui.CarMusicViewModel
import com.qqmusic.car.ui.GlobalModalHostOverlay
import com.qqmusic.car.ui.LocalGlobalModalHost
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val viewModel: CarMusicViewModel by viewModels()
    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var isActivityStarted = false
    private var mediaBindObserverJob: Job? = null
    private var idleBindHandler: MessageQueue.IdleHandler? = null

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
        setContent {
            val globalModalHost = remember { CarGlobalModalHostState() }
            CompositionLocalProvider(LocalGlobalModalHost provides globalModalHost) {
                CarMusicTheme {
                    Box(modifier = Modifier.fillMaxSize()) {
                        CarMusicRoot(viewModel = viewModel)
                        GlobalModalHostOverlay(host = globalModalHost)
                    }
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        isActivityStarted = true
        val perf = (application as? CarMusicApp)?.perfMonitor
        perf?.setForeground(true, this)
        perf?.attachWindow(window)

        // 按需零阻塞绑定 MediaSessionService：
        // - 未登录/未播歌状态下不提前拉起 ExoPlayer、SimpleCache SQLite 与 3 条媒体线程，冷启零额外负担；
        // - 一旦开始播放/加载（或后台恢复出活跃播放意图），立即在主线程空闲帧绑定服务以承接方向盘与仪表盘控制。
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

    override fun onResume() {
        super.onResume()
        (application as? CarMusicApp)?.perfMonitor?.attachWindow(window)
    }

    override fun onStop() {
        isActivityStarted = false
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

    override fun onDestroy() {
        (application as? CarMusicApp)?.perfMonitor?.detachWindow(window)
        super.onDestroy()
    }
}

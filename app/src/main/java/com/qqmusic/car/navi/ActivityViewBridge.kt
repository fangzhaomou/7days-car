package com.qqmusic.car.navi

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.hardware.display.VirtualDisplay
import android.os.Build
import android.util.Log
import android.view.View
import androidx.compose.runtime.Immutable
import java.lang.reflect.Constructor
import java.lang.reflect.Method
import java.lang.reflect.Proxy

@Immutable
data class ActivityViewCapability(
    val sdkInt: Int,
    val isAndroid11: Boolean,
    val classAvailable: Boolean,
    val isSystemApp: Boolean,
    val isPrivilegedApp: Boolean,
    val hasActivityEmbedding: Boolean,
    val hasInjectEvents: Boolean,
    val hasInternalSystemWindow: Boolean,
    val mapInstalled: Boolean,
) {
    val canEmbedLiveMap: Boolean
        get() = classAvailable &&
            mapInstalled &&
            hasActivityEmbedding &&
            hasInjectEvents &&
            hasInternalSystemWindow

    val summaryReason: String
        get() = when {
            !mapInstalled -> "未检测到领克原车地图（com.flyme.auto.map），当前为模拟演示视图"
            !classAvailable -> "当前系统 Android ${Build.VERSION.RELEASE}（API $sdkInt）不含 Android 11 ActivityView 接口"
            !hasActivityEmbedding || !hasInjectEvents || !hasInternalSystemWindow -> {
                val missing = buildList {
                    if (!hasActivityEmbedding) add("ACTIVITY_EMBEDDING")
                    if (!hasInjectEvents) add("INJECT_EVENTS")
                    if (!hasInternalSystemWindow) add("INTERNAL_SYSTEM_WINDOW")
                }.joinToString(" / ")
                "尚未挂载系统特权（缺 $missing），已自动降级为原车导航实况联动"
            }
            else -> "特权已就绪，可通过 ActivityView 直接嵌入原车 3D 地图"
        }
}

/**
 * Android 11（API 30）隐藏 API `android.app.ActivityView` 反射安全封装。
 * - 使用纯反射适配 `compileSdk 35` 编译环境，无需打包任何 framework stub；
 * - 任何系统版本不匹配、权限缺失或 ROM 差异均被安全捕获并回调降级，绝不引发崩溃。
 */
class ActivityViewHostHandle private constructor(
    val view: View,
    private val startActivityMethod: Method,
    private val releaseMethod: Method,
    private val setCallbackMethod: Method,
) {
    @Volatile
    var virtualDisplayId: Int = -1
        private set

    @Volatile
    private var released: Boolean = false

    fun attachCallback(
        onReady: (displayId: Int) -> Unit,
        onDestroyed: () -> Unit,
        onTaskRemoved: () -> Unit,
        onError: (String) -> Unit,
    ): Boolean {
        return runCatching {
            val callbackClass = Class.forName("android.app.ActivityView\$StateCallback")
            // StateCallback 是抽象类（非接口），Android 11 上通过动态查找或子类适配器构造较为繁琐；
            // 优先直接尝试通过预声明兼容桥或降级为 postDelayed 检测 mVirtualDisplay 就绪。
            val isInterface = callbackClass.isInterface
            if (isInterface) {
                val proxy = Proxy.newProxyInstance(
                    callbackClass.classLoader,
                    arrayOf(callbackClass),
                ) { _, method, _ ->
                    when (method.name) {
                        "onActivityViewReady" -> {
                            virtualDisplayId = readVirtualDisplayId(view)
                            onReady(virtualDisplayId)
                        }
                        "onActivityViewDestroyed" -> onDestroyed()
                        "onTaskRemovalStarted" -> onTaskRemoved()
                    }
                    null
                }
                setCallbackMethod.invoke(view, proxy)
            } else {
                // Android 11 标准 AOSP 中 ActivityView$StateCallback 是 abstract class：
                // 监听 View attach + VirtualDisplay 轮询就绪（避免依赖 DexMaker / ByteBuddy），稳定且零额外依赖。
                scheduleReadyWatchdog(onReady = onReady, onError = onError)
            }
            true
        }.getOrElse { err ->
            Log.w(TAG, "attachCallback failed: ${err.message}")
            onError("ActivityView 回调初始化失败：${err.message}")
            false
        }
    }

    private fun scheduleReadyWatchdog(
        onReady: (Int) -> Unit,
        onError: (String) -> Unit,
    ) {
        var attempts = 0
        val checker = object : Runnable {
            override fun run() {
                if (released) return
                val id = readVirtualDisplayId(view)
                if (id > 0) {
                    virtualDisplayId = id
                    onReady(id)
                    return
                }
                attempts += 1
                if (attempts < 40) {
                    view.postDelayed(this, 100L)
                } else {
                    onError("等待 ActivityView VirtualDisplay 超时（请确认已授予 priv-app 权限）")
                }
            }
        }
        view.postDelayed(checker, 120L)
    }

    fun startActivity(intent: Intent): Result<Unit> = runCatching {
        if (released) error("ActivityView 已释放")
        startActivityMethod.invoke(view, intent)
    }

    fun release() {
        if (released) return
        released = true
        runCatching { releaseMethod.invoke(view) }
    }

    companion object {
        private const val TAG = "ActivityViewBridge"
        private const val PERM_ACTIVITY_EMBEDDING = "android.permission.ACTIVITY_EMBEDDING"
        private const val PERM_INJECT_EVENTS = "android.permission.INJECT_EVENTS"
        private const val PERM_INTERNAL_SYSTEM_WINDOW = "android.permission.INTERNAL_SYSTEM_WINDOW"

        fun probeCapability(context: Context): ActivityViewCapability {
            val pm = context.packageManager
            val appInfo = context.applicationInfo
            val isSystem = (appInfo.flags and
                (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) != 0
            val isPrivileged = detectPrivilegedFlag(appInfo) ||
                (pm.checkPermission(PERM_ACTIVITY_EMBEDDING, context.packageName) == PackageManager.PERMISSION_GRANTED)

            val classAvailable = runCatching {
                Class.forName("android.app.ActivityView")
                true
            }.getOrDefault(false)

            return ActivityViewCapability(
                sdkInt = Build.VERSION.SDK_INT,
                isAndroid11 = Build.VERSION.SDK_INT == Build.VERSION_CODES.R,
                classAvailable = classAvailable,
                isSystemApp = isSystem,
                isPrivilegedApp = isPrivileged,
                hasActivityEmbedding = pm.checkPermission(PERM_ACTIVITY_EMBEDDING, context.packageName) == PackageManager.PERMISSION_GRANTED,
                hasInjectEvents = pm.checkPermission(PERM_INJECT_EVENTS, context.packageName) == PackageManager.PERMISSION_GRANTED,
                hasInternalSystemWindow = pm.checkPermission(PERM_INTERNAL_SYSTEM_WINDOW, context.packageName) == PackageManager.PERMISSION_GRANTED,
                mapInstalled = FlymeNaviBridge.isMapInstalled(context),
            )
        }

        private fun detectPrivilegedFlag(appInfo: ApplicationInfo): Boolean {
            return runCatching {
                val method = ApplicationInfo::class.java.getMethod("isPrivilegedApp")
                (method.invoke(appInfo) as? Boolean) == true
            }.getOrDefault(false)
        }

        /**
         * 必须传入保持原始 `160 dpi` 的 Activity Context（严禁传被 Compose 等比缩放覆盖的密度 Context）。
         */
        fun create(activityContext: Context): Result<ActivityViewHostHandle> = runCatching {
            val clazz = Class.forName("android.app.ActivityView")
            val ctor: Constructor<*> = clazz.getConstructor(Context::class.java)
            val view = ctor.newInstance(activityContext) as View
            val startMethod = clazz.getMethod("startActivity", Intent::class.java)
            val releaseMethod = clazz.getMethod("release")
            val callbackClass = Class.forName("android.app.ActivityView\$StateCallback")
            val setCallbackMethod = clazz.getMethod("setCallback", callbackClass)
            ActivityViewHostHandle(
                view = view,
                startActivityMethod = startMethod,
                releaseMethod = releaseMethod,
                setCallbackMethod = setCallbackMethod,
            )
        }

        private fun readVirtualDisplayId(activityView: View): Int {
            return runCatching {
                val cls = activityView.javaClass
                // 方式 1：AOSP ActivityView.getVirtualDisplayId()
                runCatching {
                    val m = cls.getMethod("getVirtualDisplayId")
                    val id = (m.invoke(activityView) as? Int) ?: -1
                    if (id > 0) return id
                }
                // 方式 2：读取内部 mVirtualDisplay 字段
                val f = cls.getDeclaredField("mVirtualDisplay")
                f.isAccessible = true
                val vd = f.get(activityView) as? VirtualDisplay
                vd?.display?.displayId ?: -1
            }.getOrDefault(-1)
        }
    }
}

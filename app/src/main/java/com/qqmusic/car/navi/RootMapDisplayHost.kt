package com.qqmusic.car.navi

import android.annotation.SuppressLint
import android.content.AttributionSource
import android.content.Context
import android.content.ContextWrapper
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.os.Binder
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.os.Looper
import android.os.Parcel
import android.os.Process
import android.os.SystemClock
import android.view.InputDevice
import android.view.InputEvent
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.Surface
import kotlin.system.exitProcess

internal object RootMapIpcContract {
    const val DESCRIPTOR = "com.qqmusic.car.navi.IRootMapHost"
    const val METHOD_REGISTER = "register_host"
    const val EXTRA_HOST_BINDER = "host_binder"
    const val EXTRA_CLIENT_ALIVE_BINDER = "client_alive_binder"
    const val EXTRA_ERROR = "error"

    const val TX_ATTACH_SURFACE = IBinder.FIRST_CALL_TRANSACTION + 0
    const val TX_RESIZE = IBinder.FIRST_CALL_TRANSACTION + 1
    const val TX_LAUNCH_TARGET = IBinder.FIRST_CALL_TRANSACTION + 2
    const val TX_INJECT_MOTION = IBinder.FIRST_CALL_TRANSACTION + 3
    const val TX_SEND_BACK = IBinder.FIRST_CALL_TRANSACTION + 4
    const val TX_GET_DISPLAY_ID = IBinder.FIRST_CALL_TRANSACTION + 5
    const val TX_RELEASE = IBinder.FIRST_CALL_TRANSACTION + 6
}

/**
 * 跨 Android 11（23 款领克 08）~ Android 16（Redmi Pad Pro / HyperOS 3.0）通吃的
 * Root 虚拟屏真地图宿主进程（通过 `su -c "CLASSPATH=<apk> app_process64 /system/bin com.qqmusic.car.navi.RootDisplayHostMain ..."` 启动）：
 * - 通过 `IActivityManager.getContentProviderExternal`（无需注册为 AMS App 进程）与 App 完成安全 Binder 握手；
 * - 以 UID=0 身份创建 `VIRTUAL_DISPLAY_FLAG_TRUSTED` 系统级 `VirtualDisplay` 直接渲染到 App 传来的 `Surface`（零拷帧、硬件 60fps）；
 * - 将真实地图 App（领克 08 `com.flyme.auto.map` / 高德车机版 / Pad `com.autonavi.minimap`）以全屏模式启动进该虚拟屏；
 * - 接收 App 经 `FLAG_ONEWAY` Binder 透传的相对坐标重映射多指 `MotionEvent`，设上 `displayId` 后经 `InputManagerGlobal` / `InputManager` 实时注入；
 * - 绑定 App 存活 `linkToDeath`，App 退出或崩溃时自动释放虚拟屏并退出，杜绝僵尸进程与虚拟屏泄漏。
 */
object RootDisplayHostMain {
    private const val VD_FLAG_PUBLIC = 1 shl 0
    private const val VD_FLAG_OWN_CONTENT_ONLY = 1 shl 3
    private const val VD_FLAG_SUPPORTS_TOUCH = 1 shl 6
    private const val VD_FLAG_ROTATES_WITH_CONTENT = 1 shl 7
    private const val VD_FLAG_DESTROY_CONTENT_ON_REMOVAL = 1 shl 8
    private const val VD_FLAG_TRUSTED = 1 shl 10
    private const val VD_FLAG_OWN_DISPLAY_GROUP = 1 shl 11
    private const val VD_FLAG_ALWAYS_UNLOCKED = 1 shl 12
    private const val VD_FLAG_TOUCH_FEEDBACK_DISABLED = 1 shl 13

    @Volatile
    private var virtualDisplay: VirtualDisplay? = null

    @Volatile
    private var attachedSurface: Surface? = null

    @Volatile
    private var displayId: Int = -1

    @Volatile
    private var hostUserId: Int = 0

    @Volatile
    private var systemContext: Context? = null

    @Volatile
    private var released: Boolean = false

    @JvmStatic
    fun main(args: Array<String>) {
        if (args.size < 3) {
            System.err.println("RootDisplayHostMain: missing args <authority> <token> <userId>")
            exitProcess(2)
        }
        val authority = args[0]
        val token = args[1]
        hostUserId = args[2].toIntOrNull() ?: 0

        try {
            exemptHiddenApis()
            @Suppress("DEPRECATION")
            Looper.prepareMainLooper()
            val sysCtx = obtainSystemContext()
            systemContext = sysCtx

            val hostBinder = HostBinderImpl()
            val reqBundle = Bundle().apply {
                putBinder(RootMapIpcContract.EXTRA_HOST_BINDER, hostBinder)
            }
            val resp = callProviderExternal(
                sysCtx = sysCtx,
                authority = authority,
                userId = hostUserId,
                method = RootMapIpcContract.METHOD_REGISTER,
                arg = token,
                extras = reqBundle,
            )
            val aliveBinder = resp?.getBinder(RootMapIpcContract.EXTRA_CLIENT_ALIVE_BINDER)
            if (aliveBinder == null) {
                System.err.println("RootDisplayHostMain: client handshake rejected or returned null")
                exitProcess(3)
            }
            aliveBinder.linkToDeath(
                {
                    cleanupAndExit(0)
                },
                0,
            )
            Looper.loop()
        } catch (t: Throwable) {
            t.printStackTrace(System.err)
            cleanupAndExit(4)
        }
    }

    /** 解除非 SDK 隐藏 API 反射限制，兼容 Android 11 ~ Android 16。 */
    @SuppressLint("PrivateApi", "DiscouragedPrivateApi")
    private fun exemptHiddenApis() {
        runCatching {
            val vmRuntimeClass = Class.forName("dalvik.system.VMRuntime")
            val getRuntime = vmRuntimeClass.getDeclaredMethod("getRuntime")
            val runtime = getRuntime.invoke(null)
            val setExemptions = vmRuntimeClass.getDeclaredMethod("setHiddenApiExemptions", Array<String>::class.java)
            setExemptions.invoke(runtime, arrayOf("L"))
        }
    }

    /**
     * 通过 `IActivityManager.getContentProviderExternal` 获取目标 ContentProvider（无需进程注册在 AMS `mProcessList`），
     * 彻底解决 `app_process64` 调用 `ContentResolver.call` 在 Android 14/15/16 报 `Unable to find app for caller` 的问题。
     */
    @SuppressLint("PrivateApi")
    private fun callProviderExternal(
        sysCtx: Context,
        authority: String,
        userId: Int,
        method: String,
        arg: String,
        extras: Bundle,
    ): Bundle? {
        val amClass = Class.forName("android.app.ActivityManager")
        val iAm = amClass.getMethod("getService").invoke(null)
            ?: error("ActivityManager.getService() returned null")
        val iAmClass = iAm.javaClass
        val token = Binder()

        val holder = runCatching {
            iAmClass.getMethod(
                "getContentProviderExternal",
                String::class.java,
                Int::class.javaPrimitiveType,
                IBinder::class.java,
                String::class.java,
            ).invoke(iAm, authority, userId, token, "qqmusic-rootmap")
        }.recoverCatching {
            iAmClass.getMethod(
                "getContentProviderExternal",
                String::class.java,
                Int::class.javaPrimitiveType,
                IBinder::class.java,
            ).invoke(iAm, authority, userId, token)
        }.getOrThrow() ?: error("getContentProviderExternal returned null for $authority (user=$userId)")

        try {
            val provider = holder.javaClass.getField("provider").get(holder)
                ?: error("ContentProviderHolder.provider is null for $authority")
            return invokeIContentProviderCall(sysCtx, provider, authority, method, arg, extras)
        } finally {
            runCatching {
                iAmClass.getMethod(
                    "removeContentProviderExternalAsUser",
                    String::class.java,
                    IBinder::class.java,
                    Int::class.javaPrimitiveType,
                ).invoke(iAm, authority, token, userId)
            }.recoverCatching {
                iAmClass.getMethod(
                    "removeContentProviderExternal",
                    String::class.java,
                    IBinder::class.java,
                ).invoke(iAm, authority, token)
            }
        }
    }

    private fun invokeIContentProviderCall(
        sysCtx: Context,
        provider: Any,
        authority: String,
        method: String,
        arg: String,
        extras: Bundle,
    ): Bundle? {
        val providerClass = provider.javaClass
        val errors = ArrayList<String>()

        val myUid = Process.myUid()
        val myAppId = myUid % 100000
        val isSystemUid = myAppId == Process.SYSTEM_UID
        val isShellUid = myAppId == Process.SHELL_UID
        val preferredPkg = when {
            isSystemUid -> "android"
            isShellUid -> "com.android.shell"
            else -> "root"
        }

        // 1. Android 12 ~ Android 16 (API 31+)：call(AttributionSource, String authority, String method, String arg, Bundle extras)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val callMethod = runCatching {
                providerClass.getMethod(
                    "call",
                    AttributionSource::class.java,
                    String::class.java,
                    String::class.java,
                    String::class.java,
                    Bundle::class.java,
                )
            }.getOrNull()
            if (callMethod != null) {
                val sources = buildList {
                    // 优先按当前 UID 匹配合法包名（uid=1000 -> android，uid=2000 -> com.android.shell，uid=0 -> null/root）
                    if (isSystemUid || isShellUid) {
                        runCatching { AttributionSource.Builder(myUid).setPackageName(preferredPkg).build() }.getOrNull()?.let { add(it) }
                    }
                    runCatching { AttributionSource.Builder(myUid).build() }.getOrNull()?.let { add(it) }
                    runCatching { AttributionSource.Builder(myUid).setPackageName(preferredPkg).build() }.getOrNull()?.let { add(it) }
                    runCatching { sysCtx.attributionSource }.getOrNull()?.let { add(it) }
                }
                for (src in sources) {
                    val res = runCatching {
                        callMethod.invoke(provider, src, authority, method, arg, extras) as? Bundle
                    }
                    if (res.isSuccess) return res.getOrNull()
                    errors += "api31(${src.packageName}):${res.exceptionOrNull()?.cause?.message ?: res.exceptionOrNull()?.message}"
                }
            }
        }

        // 2. Android 11 (API 30，领克 08)：call(String callingPkg, String featureId, String authority, String method, String arg, Bundle extras)
        val api30Method = runCatching {
            providerClass.getMethod(
                "call",
                String::class.java,
                String::class.java,
                String::class.java,
                String::class.java,
                String::class.java,
                Bundle::class.java,
            )
        }.getOrNull()
        if (api30Method != null) {
            val callingPkgs: List<String?> = when {
                isSystemUid -> listOf("android", null, "com.android.shell")
                isShellUid -> listOf("com.android.shell", null, "android")
                else -> listOf(null, "root", "android", "com.android.shell")
            }
            for (pkg in callingPkgs) {
                val res = runCatching {
                    api30Method.invoke(provider, pkg, null, authority, method, arg, extras) as? Bundle
                }
                if (res.isSuccess) return res.getOrNull()
                errors += "api30($pkg):${res.exceptionOrNull()?.cause?.message ?: res.exceptionOrNull()?.message}"
            }
        }

        // 3. Android 10 (API 29)：call(String callingPkg, String authority, String method, String arg, Bundle extras)
        val api29Method = runCatching {
            providerClass.getMethod(
                "call",
                String::class.java,
                String::class.java,
                String::class.java,
                String::class.java,
                Bundle::class.java,
            )
        }.getOrNull()
        if (api29Method != null) {
            val callingPkgs: List<String?> = when {
                isSystemUid -> listOf("android", null)
                isShellUid -> listOf("com.android.shell", null)
                else -> listOf(null, "root", "android", "com.android.shell")
            }
            for (pkg in callingPkgs) {
                val res = runCatching {
                    api29Method.invoke(provider, pkg, authority, method, arg, extras) as? Bundle
                }
                if (res.isSuccess) return res.getOrNull()
                errors += "api29($pkg):${res.exceptionOrNull()?.cause?.message ?: res.exceptionOrNull()?.message}"
            }
        }

        error("IContentProvider.call failed: ${errors.joinToString(" | ")}")
    }

    private class HostBinderImpl : Binder() {
        override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
            if (code == INTERFACE_TRANSACTION) {
                reply?.writeString(RootMapIpcContract.DESCRIPTOR)
                return true
            }
            when (code) {
                RootMapIpcContract.TX_ATTACH_SURFACE -> {
                    data.enforceInterface(RootMapIpcContract.DESCRIPTOR)
                    val surface = if (data.readInt() != 0) Surface.CREATOR.createFromParcel(data) else null
                    val width = data.readInt().coerceAtLeast(320)
                    val height = data.readInt().coerceAtLeast(320)
                    val dpi = data.readInt().coerceIn(120, 480)
                    val result = attachOrUpdateSurface(surface, width, height, dpi)
                    reply?.writeNoException()
                    reply?.writeInt(result.first)
                    reply?.writeString(result.second)
                    return true
                }

                RootMapIpcContract.TX_RESIZE -> {
                    data.enforceInterface(RootMapIpcContract.DESCRIPTOR)
                    val width = data.readInt().coerceAtLeast(320)
                    val height = data.readInt().coerceAtLeast(320)
                    val dpi = data.readInt().coerceIn(120, 480)
                    runCatching { virtualDisplay?.resize(width, height, dpi) }
                    reply?.writeNoException()
                    return true
                }

                RootMapIpcContract.TX_LAUNCH_TARGET -> {
                    data.enforceInterface(RootMapIpcContract.DESCRIPTOR)
                    val pkg = data.readString().orEmpty()
                    val activity = data.readString().orEmpty()
                    val forceRestart = data.readInt() != 0
                    val res = launchTargetOnVirtualDisplay(pkg, activity, forceRestart)
                    reply?.writeNoException()
                    reply?.writeInt(if (res.first) 1 else 0)
                    reply?.writeString(res.second)
                    return true
                }

                RootMapIpcContract.TX_INJECT_MOTION -> {
                    data.enforceInterface(RootMapIpcContract.DESCRIPTOR)
                    val ev = MotionEvent.CREATOR.createFromParcel(data)
                    try {
                        injectInputEventToVirtualDisplay(ev)
                    } finally {
                        ev.recycle()
                    }
                    return true
                }

                RootMapIpcContract.TX_SEND_BACK -> {
                    data.enforceInterface(RootMapIpcContract.DESCRIPTOR)
                    sendBackKeyToVirtualDisplay()
                    reply?.writeNoException()
                    return true
                }

                RootMapIpcContract.TX_GET_DISPLAY_ID -> {
                    data.enforceInterface(RootMapIpcContract.DESCRIPTOR)
                    reply?.writeNoException()
                    reply?.writeInt(displayId)
                    return true
                }

                RootMapIpcContract.TX_RELEASE -> {
                    data.enforceInterface(RootMapIpcContract.DESCRIPTOR)
                    reply?.writeNoException()
                    Thread {
                        SystemClock.sleep(30L)
                        cleanupAndExit(0)
                    }.start()
                    return true
                }
            }
            return super.onTransact(code, data, reply, flags)
        }
    }

    /** 伪装 `packageName`/`opPackageName` 供 Android 14~16 `DisplayManagerService` AppOps 校验放行 UID 0。 */
    private class RootPackageContext(
        base: Context,
        private val fakePkg: String,
    ) : ContextWrapper(base) {
        override fun getPackageName(): String = fakePkg
        override fun getOpPackageName(): String = fakePkg
        override fun getApplicationContext(): Context = this
    }

    private fun buildDisplayManagerCandidates(sysCtx: Context): List<Pair<String, DisplayManager>> {
        val list = ArrayList<Pair<String, DisplayManager>>(4)
        val myAppId = Process.myUid() % 100000
        val sysDm = sysCtx.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager

        // UID 1000 (system) 优先使用原生 systemContext (packageName="android")，100% 满足 Android 11 validatePackageName
        if (myAppId == Process.SYSTEM_UID && sysDm != null) {
            list += "sys(android)" to sysDm
        }

        val dmCtor = runCatching {
            DisplayManager::class.java.getDeclaredConstructor(Context::class.java).apply { isAccessible = true }
        }.getOrNull()
        if (dmCtor != null) {
            val pkgOrder = when (myAppId) {
                Process.SYSTEM_UID -> listOf("android", "com.android.shell")
                Process.SHELL_UID -> listOf("com.android.shell", "android", "root")
                else -> listOf("root", "android", "com.android.shell")
            }
            for (pkg in pkgOrder) {
                runCatching {
                    dmCtor.newInstance(RootPackageContext(sysCtx, pkg))
                }.getOrNull()?.let { dm ->
                    list += pkg to dm
                }
            }
        }
        // 非 UID 1000 时把原生 systemContext 放末尾兜底
        if (myAppId != Process.SYSTEM_UID && sysDm != null) {
            list += "sys" to sysDm
        }
        return list
    }

    @Synchronized
    private fun attachOrUpdateSurface(
        surface: Surface?,
        width: Int,
        height: Int,
        dpi: Int,
    ): Pair<Int, String> {
        if (released) return -1 to "Host 已释放"
        val existing = virtualDisplay
        if (existing != null) {
            return runCatching {
                existing.resize(width, height, dpi)
                val old = attachedSurface
                existing.surface = surface
                attachedSurface = surface
                if (old != null && old !== surface) {
                    runCatching { old.release() }
                }
                displayId to "OK"
            }.getOrElse { err ->
                -1 to "更新 VirtualDisplay 失败：${err.message}"
            }
        }
        val ctx = systemContext ?: return -1 to "systemContext 未就绪"
        val dmCandidates = buildDisplayManagerCandidates(ctx)
        if (dmCandidates.isEmpty()) return -1 to "无法获取 DisplayManager"

        val flagLevels = listOf(
            "full" to buildVirtualDisplayFlags(level = 2),
            "basic" to buildVirtualDisplayFlags(level = 1),
            "minimal" to buildVirtualDisplayFlags(level = 0),
            "shell_compat" to buildVirtualDisplayFlags(level = -1),
            "shell_minimal" to buildVirtualDisplayFlags(level = -2),
        )
        var vd: VirtualDisplay? = null
        val errors = ArrayList<String>()
        outer@ for ((dmTag, dm) in dmCandidates) {
            for ((flagTag, flags) in flagLevels) {
                val attempt = runCatching {
                    dm.createVirtualDisplay("qqmusic-car-map", width, height, dpi, surface, flags)
                }
                val res = attempt.getOrNull()
                if (res != null) {
                    vd = res
                    break@outer
                } else {
                    val err = attempt.exceptionOrNull()
                    errors += "$dmTag/$flagTag:${err?.javaClass?.simpleName}:${err?.message}"
                    // 若是包名/UID 不匹配或 AppOps 异常直接切换下一个 DisplayManager 候选，不浪费尝试低级别 flags
                    if (err is SecurityException && (
                            err.message?.contains("does not belong", ignoreCase = true) == true ||
                                err.message?.contains("must match the calling uid", ignoreCase = true) == true
                            )
                    ) {
                        break
                    }
                }
            }
        }
        if (vd == null) {
            return -1 to "创建 VirtualDisplay 失败(uid=${Process.myUid()})：${errors.take(6).joinToString(" | ")}"
        }

        virtualDisplay = vd
        attachedSurface = surface
        displayId = vd.display?.displayId ?: -1
        return if (displayId > 0) {
            displayId to "OK"
        } else {
            -1 to "VirtualDisplay 未分配有效 displayId"
        }
    }

    private fun buildVirtualDisplayFlags(level: Int): Int {
        // 严禁添加 PRESENTATION 标志：部分 ROM（HyperOS/车载）会阻止在 PRESENTATION 屏启动常规 Activity 或派发焦点
        if (level <= -2) {
            return VD_FLAG_PUBLIC or VD_FLAG_SUPPORTS_TOUCH
        }
        if (level == -1) {
            // 纯 ADB shell (uid=2000) 无 ADD_TRUSTED_DISPLAY 时的兼容降级档
            return VD_FLAG_PUBLIC or
                VD_FLAG_OWN_CONTENT_ONLY or
                VD_FLAG_SUPPORTS_TOUCH
        }
        if (level == 0) {
            return VD_FLAG_PUBLIC or
                VD_FLAG_OWN_CONTENT_ONLY or
                VD_FLAG_SUPPORTS_TOUCH or
                VD_FLAG_TRUSTED
        }
        var flags = VD_FLAG_PUBLIC or
            VD_FLAG_OWN_CONTENT_ONLY or
            VD_FLAG_SUPPORTS_TOUCH or
            VD_FLAG_DESTROY_CONTENT_ON_REMOVAL or
            VD_FLAG_TRUSTED
        if (level >= 2) {
            flags = flags or VD_FLAG_ROTATES_WITH_CONTENT
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                flags = flags or VD_FLAG_OWN_DISPLAY_GROUP
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                flags = flags or VD_FLAG_ALWAYS_UNLOCKED or VD_FLAG_TOUCH_FEEDBACK_DISABLED
            }
        }
        return flags
    }

    private fun launchTargetOnVirtualDisplay(
        pkg: String,
        activity: String,
        forceRestart: Boolean,
    ): Pair<Boolean, String> {
        val id = displayId
        if (id <= 0) return false to "VirtualDisplay 尚未创建"
        if (pkg.isBlank()) return false to "目标地图包名为空"

        // 若目标地图之前已停留在主屏 display 0 且要求强制搬迁，先温和结束旧实例确保准确拉进目标虚拟屏
        if (forceRestart && pkg != FlymeMapConstants.MAP_PACKAGE) {
            execShell("am force-stop --user $hostUserId $pkg")
            SystemClock.sleep(160L)
        }

        val comp = if (activity.isNotBlank()) "$pkg/$activity" else ""
        val extraArgs = if (pkg == FlymeMapConstants.MAP_PACKAGE) {
            "--ei virtual_display_id $id"
        } else {
            ""
        }
        // 热切（forceRestart = false）附加 FLAG_ACTIVITY_REORDER_TO_FRONT (0x00020000)，保活双方进程与导航/CarPlay 会话
        val intentFlags = if (forceRestart) "0x10000000" else "0x10020000"
        val cmd = if (comp.isNotBlank()) {
            "am start --user $hostUserId --display $id --windowingMode 1 -f $intentFlags $extraArgs -n $comp"
        } else {
            "am start --user $hostUserId --display $id --windowingMode 1 -f $intentFlags -a android.intent.action.MAIN -c android.intent.category.LAUNCHER $pkg"
        }

        val (exitCode, out) = execShell(cmd)
        if (exitCode == 0 && !out.contains("Error:", ignoreCase = true)) {
            return true to out.ifBlank { "已启动至 display #$id" }
        }
        // 部分 ROM 不支持 --windowingMode，自动去掉重试
        val fallbackCmd = if (comp.isNotBlank()) {
            "am start --user $hostUserId --display $id -f $intentFlags $extraArgs -n $comp"
        } else {
            "am start --user $hostUserId --display $id -f $intentFlags -a android.intent.action.MAIN -c android.intent.category.LAUNCHER $pkg"
        }
        val (fbExit, fbOut) = execShell(fallbackCmd)
        return (fbExit == 0 && !fbOut.contains("Error:", ignoreCase = true)) to fbOut
    }

    private fun injectInputEventToVirtualDisplay(event: InputEvent) {
        val id = displayId
        if (id <= 0 || released) return
        runCatching {
            if (event is MotionEvent) {
                event.source = InputDevice.SOURCE_TOUCHSCREEN
            }
            setEventDisplayId(event, id)
            injectEvent(event)
        }
    }

    private fun sendBackKeyToVirtualDisplay() {
        val id = displayId
        if (id <= 0 || released) return
        val now = SystemClock.uptimeMillis()
        val down = KeyEvent(
            now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK, 0, 0,
            KeyCharacterMap.VIRTUAL_KEYBOARD, 0, 0, InputDevice.SOURCE_KEYBOARD,
        )
        val up = KeyEvent(
            now, now + 15L, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK, 0, 0,
            KeyCharacterMap.VIRTUAL_KEYBOARD, 0, 0, InputDevice.SOURCE_KEYBOARD,
        )
        injectInputEventToVirtualDisplay(down)
        injectInputEventToVirtualDisplay(up)
    }

    private var cachedSetDisplayIdMethod: java.lang.reflect.Method? = null
    private var cachedInputManagerObj: Any? = null
    private var cachedInjectMethod: java.lang.reflect.Method? = null

    private fun setEventDisplayId(event: InputEvent, targetDisplayId: Int) {
        val method = cachedSetDisplayIdMethod ?: runCatching {
            InputEvent::class.java.getMethod("setDisplayId", Int::class.javaPrimitiveType)
        }.getOrNull().also { cachedSetDisplayIdMethod = it }
        method?.invoke(event, targetDisplayId)
    }

    private fun injectEvent(event: InputEvent) {
        var mgr = cachedInputManagerObj
        var method = cachedInjectMethod
        if (mgr == null || method == null) {
            // Android 14/15/16：InputManagerGlobal.getInstance().injectInputEvent(InputEvent, int)
            val resolved = runCatching {
                val cls = Class.forName("android.hardware.input.InputManagerGlobal")
                val inst = cls.getMethod("getInstance").invoke(null)
                val m = cls.getMethod("injectInputEvent", InputEvent::class.java, Int::class.javaPrimitiveType)
                inst to m
            }.recoverCatching {
                // Android 11/12/13：InputManager.getInstance().injectInputEvent(InputEvent, int)
                val cls = Class.forName("android.hardware.input.InputManager")
                val inst = cls.getMethod("getInstance").invoke(null)
                val m = cls.getMethod("injectInputEvent", InputEvent::class.java, Int::class.javaPrimitiveType)
                inst to m
            }.getOrNull()
            if (resolved != null) {
                mgr = resolved.first
                method = resolved.second
                cachedInputManagerObj = mgr
                cachedInjectMethod = method
            }
        }
        if (mgr != null && method != null) {
            // 0 = INJECT_INPUT_EVENT_MODE_ASYNC
            method.invoke(mgr, event, 0)
        }
    }

    @SuppressLint("PrivateApi")
    private fun obtainSystemContext(): Context {
        val atClass = Class.forName("android.app.ActivityThread")
        val primary = runCatching {
            val at = atClass.getMethod("systemMain").invoke(null)
            atClass.getMethod("getSystemContext").invoke(at) as Context
        }
        primary.getOrNull()?.let { return it }

        // 兜底：部分 Android 15/16 ROM 上直接构造 ActivityThread 避免 systemMain 附加校验
        val ctor = atClass.getDeclaredConstructor().apply { isAccessible = true }
        val at = ctor.newInstance()
        runCatching {
            val field = atClass.getDeclaredField("sCurrentActivityThread").apply { isAccessible = true }
            field.set(null, at)
        }
        return atClass.getMethod("getSystemContext").invoke(at) as Context
    }

    private fun execShell(cmd: String): Pair<Int, String> = runCatching {
        val proc = ProcessBuilder("/system/bin/sh", "-c", cmd)
            .redirectErrorStream(true)
            .start()
        val out = proc.inputStream.bufferedReader().readText().trim()
        val code = proc.waitFor()
        code to out
    }.getOrElse { err ->
        -1 to (err.message ?: "exec error")
    }

    @Synchronized
    private fun cleanupAndExit(code: Int) {
        if (released) exitProcess(code)
        released = true
        runCatching {
            virtualDisplay?.surface = null
            virtualDisplay?.release()
        }
        runCatching { attachedSurface?.release() }
        attachedSurface = null
        virtualDisplay = null
        displayId = -1
        exitProcess(code)
    }
}

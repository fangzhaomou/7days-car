package com.qqmusic.car.navi

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.os.IBinder
import android.os.Process
import kotlinx.coroutines.CompletableDeferred
import java.util.concurrent.ConcurrentHashMap

/**
 * 仅供本应用启动的虚拟屏守护进程（`UID 0` Root、`UID 1000` System 或 `UID 2000` ADB Shell）回传 `IRootMapHost` Binder 的安全握手桥梁。
 * - 严格强制调用方 AppId ∈ {0 (root), 1000 (system), 2000 (shell)}（兼容车机多用户如 User 11 与 Android 11 `DisplayManager` UID 1000 包名校验）+ 一次性随机 UUID `sessionToken` 双重校验；
 * - 任何其他普通第三方进程调用立即抛 `SecurityException`，零数据查询与写入暴露面。
 */
class RootMapBinderProvider : ContentProvider() {
    override fun onCreate(): Boolean = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        val callingAppId = Binder.getCallingUid() % 100000
        if (callingAppId != 0 && callingAppId != Process.SYSTEM_UID && callingAppId != Process.SHELL_UID) {
            throw SecurityException("RootMapBinderProvider only accepts UID 0/1000/2000 (got ${Binder.getCallingUid()})")
        }
        if (method != RootMapIpcContract.METHOD_REGISTER || arg.isNullOrBlank() || extras == null) {
            return null
        }
        val hostBinder = extras.getBinder(RootMapIpcContract.EXTRA_HOST_BINDER) ?: return null
        val aliveBinder = RootMapHandshakeRegistry.completeHandshake(arg, hostBinder) ?: return null
        return Bundle().apply {
            putBinder(RootMapIpcContract.EXTRA_CLIENT_ALIVE_BINDER, aliveBinder)
        }
    }

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?,
    ): Cursor? = null

    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0
}

internal object RootMapHandshakeRegistry {
    internal data class HandshakeTicket(
        val deferred: CompletableDeferred<IBinder>,
        val clientAliveBinder: Binder,
    )

    private val pending = ConcurrentHashMap<String, HandshakeTicket>()

    fun registerPending(token: String): HandshakeTicket {
        val ticket = HandshakeTicket(
            deferred = CompletableDeferred(),
            clientAliveBinder = Binder(),
        )
        pending[token] = ticket
        return ticket
    }

    fun cancelPending(token: String) {
        pending.remove(token)?.deferred?.cancel()
    }

    fun completeHandshake(token: String, hostBinder: IBinder): IBinder? {
        val entry = pending.remove(token) ?: return null
        entry.deferred.complete(hostBinder)
        return entry.clientAliveBinder
    }
}

package com.qqmusic.car.carplay.wifi

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import com.qqmusic.car.BuildConfig

/**
 * Advertises `_carplay._tcp.` via Android NsdManager (backed by system mdnsd).
 * Matches Lynk & Co 08 wireless CarPlay discovery TXT parameters.
 */
class CarPlayMdnsAdvertiser(
    context: Context,
    private val log: (String) -> Unit,
) {
    private val nsdManager = context.getSystemService(Context.NSD_SERVICE) as NsdManager
    private var listener: NsdManager.RegistrationListener? = null
    @Volatile
    var isRegistered: Boolean = false
        private set

    fun start(
        serviceName: String,
        port: Int,
        deviceMac: String,
        pairingUuid: String,
        srcvers: String = "475.8.2",
    ) {
        stop()
        val info = NsdServiceInfo().apply {
            this.serviceName = serviceName
            this.serviceType = "_carplay._tcp."
            this.port = port
            // Standard CarPlay / AirPlay TXT records
            setAttribute("deviceid", deviceMac.uppercase())
            setAttribute("features", "0x5A7FFFF7,0x1E")
            setAttribute("flags", "0x4")
            setAttribute("model", BuildConfig.CARPLAY_MODEL.ifBlank { "CarHeadUnit" })
            setAttribute("pi", pairingUuid)
            setAttribute("srcvers", srcvers)
            setAttribute("vv", "2")
        }

        val regListener = object : NsdManager.RegistrationListener {
            override fun onRegistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                isRegistered = false
                log("[mDNS] 注册 _carplay._tcp 失败 errorCode=$errorCode")
            }

            override fun onUnregistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                log("[mDNS] 注销失败 errorCode=$errorCode")
            }

            override fun onServiceRegistered(serviceInfo: NsdServiceInfo) {
                isRegistered = true
                log("[mDNS] 已广播 _carplay._tcp name=${serviceInfo.serviceName} port=$port deviceid=${deviceMac.uppercase()}")
            }

            override fun onServiceUnregistered(serviceInfo: NsdServiceInfo) {
                isRegistered = false
                log("[mDNS] 已停止广播 _carplay._tcp")
            }
        }
        listener = regListener
        try {
            nsdManager.registerService(info, NsdManager.PROTOCOL_DNS_SD, regListener)
        } catch (t: Throwable) {
            log("[mDNS] registerService 异常: ${t.message}")
        }
    }

    fun stop() {
        val l = listener ?: return
        listener = null
        try {
            nsdManager.unregisterService(l)
        } catch (_: Throwable) {
        }
        isRegistered = false
    }
}

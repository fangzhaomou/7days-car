package com.qqmusic.car.carplay.rtsp

import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * Dual-stack UDP AirPlay/CarPlay NTP timing server + active sync client.
 *
 * Responds to incoming NTP requests (0xD2 -> 0xD3) on local `timingPort` (7011)
 * AND actively sends NTP requests (0xD2) to iPhone's `timingPort` reported in SETUP Phase 1.
 */
class NtpTimingServer(
    private val port: Int = 7011,
    private val log: (String) -> Unit,
) {
    private val running = AtomicBoolean(false)
    private var socket: DatagramSocket? = null
    private var rxThread: Thread? = null
    private var txThread: Thread? = null
    private val txGen = AtomicLong(0L)
    private val epochStartNanos = System.nanoTime()

    fun start(peerAddress: InetAddress? = null, peerTimingPort: Int = 0): Int {
        if (running.getAndSet(true)) {
            if (peerAddress != null && peerTimingPort > 0) {
                startClientSync(peerAddress, peerTimingPort)
            }
            return socket?.localPort ?: port
        }
        return try {
            val ds = DatagramSocket(null).apply {
                reuseAddress = true
                bind(InetSocketAddress(InetAddress.getByName("::"), port))
            }
            socket = ds
            val boundPort = ds.localPort
            log("[Timing] UDP NTP 校时服务已启动 [::]:$boundPort (peerPort=$peerTimingPort)")

            rxThread = Thread({
                val buf = ByteArray(128)
                val pkt = DatagramPacket(buf, buf.size)
                var reqCount = 0
                var respCount = 0
                while (running.get()) {
                    try {
                        pkt.length = buf.size
                        ds.receive(pkt)
                        if (pkt.length >= 32) {
                            val ptype = buf[1].toInt() and 0xFF
                            if (ptype == 0xD2) {
                                val resp = buildNtpReply(buf)
                                ds.send(DatagramPacket(resp, resp.size, pkt.address, pkt.port))
                                reqCount++
                                if (reqCount <= 2 || reqCount % 50 == 0) {
                                    log("[Timing] 响应 iPhone NTP 请求 #$reqCount")
                                }
                            } else if (ptype == 0xD3) {
                                respCount++
                                if (respCount <= 2 || respCount % 50 == 0) {
                                    log("[Timing] ✅ 收到 iPhone NTP 校时应答 #$respCount")
                                }
                            }
                        }
                    } catch (_: Throwable) {
                        if (!running.get()) break
                    }
                }
            }, "carplay-ntp-rx").apply { start() }

            if (peerAddress != null && peerTimingPort > 0) {
                startClientSync(peerAddress, peerTimingPort)
            }
            boundPort
        } catch (t: Throwable) {
            running.set(false)
            log("[Timing] 启动失败: ${t.message}")
            -1
        }
    }

    private fun startClientSync(peerAddr: InetAddress, peerPort: Int) {
        val myGen = txGen.incrementAndGet()
        txThread?.interrupt()
        txThread = Thread({
            var n = 0
            while (running.get() && txGen.get() == myGen) {
                try {
                    val ds = socket ?: break
                    val req = buildNtpRequest()
                    ds.send(DatagramPacket(req, req.size, peerAddr, peerPort))
                    n++
                    if (n == 1) {
                        log("[Timing] 已向 iPhone ${peerAddr.hostAddress}:$peerPort 发送 NTP 同步请求")
                    }
                    Thread.sleep(if (n < 3) 250L else 3000L)
                } catch (_: InterruptedException) {
                    break
                } catch (_: Throwable) {
                    if (!running.get() || txGen.get() != myGen) break
                    try {
                        Thread.sleep(1000L)
                    } catch (_: InterruptedException) {
                        break
                    }
                }
            }
        }, "carplay-ntp-tx-$myGen").apply { start() }
    }

    fun stop() {
        if (!running.getAndSet(false)) return
        txGen.incrementAndGet()
        txThread?.interrupt()
        txThread = null
        rxThread?.interrupt()
        rxThread = null
        runCatching { socket?.close() }
        socket = null
    }

    private fun buildNtpRequest(): ByteArray {
        val req = ByteArray(32)
        req[0] = 0x80.toByte()
        req[1] = 0xD2.toByte() // Timing request
        req[2] = 0x00
        req[3] = 0x07
        val bb = ByteBuffer.wrap(req).order(ByteOrder.BIG_ENDIAN)
        bb.putLong(24, currentNtpTimestamp())
        return req
    }

    private fun buildNtpReply(req: ByteArray): ByteArray {
        val resp = ByteArray(32)
        resp[0] = 0x80.toByte()
        resp[1] = 0xD3.toByte() // Timing response
        resp[2] = 0x00
        resp[3] = 0x07
        System.arraycopy(req, 24, resp, 8, 8)
        val ntpNow = currentNtpTimestamp()
        val bb = ByteBuffer.wrap(resp).order(ByteOrder.BIG_ENDIAN)
        bb.putLong(16, ntpNow)
        bb.putLong(24, ntpNow)
        return resp
    }

    private fun currentNtpTimestamp(): Long {
        val elapsedNanos = System.nanoTime() - epochStartNanos
        val sec = (elapsedNanos / 1_000_000_000L) + 2208988800L
        val remNanos = elapsedNanos % 1_000_000_000L
        val frac = (remNanos shl 32) / 1_000_000_000L
        return (sec shl 32) or (frac and 0xFFFFFFFFL)
    }
}

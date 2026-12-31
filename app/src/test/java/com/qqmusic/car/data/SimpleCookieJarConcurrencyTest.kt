package com.qqmusic.car.data

import okhttp3.Cookie
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class SimpleCookieJarConcurrencyTest {

    @Test
    fun subdomainOverridesParentDomain() {
        val jar = SimpleCookieJar()
        val parentUrl = "https://qq.com/".toHttpUrl()
        val subUrl = "https://graph.qq.com/oauth".toHttpUrl()

        jar.saveFromResponse(
            parentUrl,
            listOf(
                Cookie.Builder().name("skey").value("parent_val").domain("qq.com").path("/").build(),
                Cookie.Builder().name("p_uin").value("12345").domain("qq.com").path("/").build(),
            ),
        )
        jar.saveFromResponse(
            subUrl,
            listOf(
                Cookie.Builder().name("skey").value("sub_val").domain("graph.qq.com").path("/").build(),
            ),
        )

        val loaded = jar.loadForRequest(subUrl).associate { it.name to it.value }
        assertEquals("sub_val", loaded["skey"])
        assertEquals("12345", loaded["p_uin"])
        assertEquals("sub_val", jar.findCookie("skey"))

        // 过期 Cookie 应自动删除
        jar.saveFromResponse(
            subUrl,
            listOf(
                Cookie.Builder().name("skey").value("").domain("graph.qq.com").path("/").build(),
            ),
        )
        assertEquals("parent_val", jar.findCookie("skey"))

        jar.clear()
        assertNull(jar.findCookie("skey"))
    }

    @Test
    fun highConcurrencyReadWriteStressHasZeroFailures() {
        val jar = SimpleCookieJar()
        val urls = listOf(
            "https://y.qq.com/api".toHttpUrl(),
            "https://u.y.qq.com/cgi-bin/musicu.fcg".toHttpUrl(),
            "https://graph.qq.com/oauth2.0/authorize".toHttpUrl(),
            "https://ptlogin2.qq.com/check".toHttpUrl(),
        )
        val pool = Executors.newFixedThreadPool(12)
        try {
            val tasks = (0 until 12).map { tid ->
                Callable {
                    for (i in 0 until 1_000) {
                        val u = urls[(tid + i) % urls.size]
                        when (i % 5) {
                            0, 1 -> jar.saveFromResponse(
                                u,
                                listOf(
                                    Cookie.Builder()
                                        .name("k_${i % 16}")
                                        .value("v_${tid}_$i")
                                        .domain(u.host)
                                        .path("/")
                                        .build(),
                                ),
                            )
                            2 -> jar.loadForRequest(u)
                            3 -> jar.snapshotFlatMap(u.host)
                            4 -> {
                                jar.findCookie("k_${i % 16}")
                                if (i % 250 == 0 && tid == 0) jar.clear()
                            }
                        }
                    }
                    true
                }
            }
            val futures = pool.invokeAll(tasks)
            futures.forEach { f ->
                assertTrue(f.get(15, TimeUnit.SECONDS))
            }
        } finally {
            pool.shutdownNow()
        }
    }
}

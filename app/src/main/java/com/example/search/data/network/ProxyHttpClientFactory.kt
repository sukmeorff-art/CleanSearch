package com.example.search.data.network

import com.example.search.data.local.ProxyConfig
import okhttp3.OkHttpClient
import java.net.InetSocketAddress
import java.net.Proxy
import java.util.concurrent.TimeUnit

/**
 * Shared OkHttpClient builder supporting optional SOCKS5 (e.g. Tor / Orbot 127.0.0.1:9050)
 * or HTTP proxy routing across search, crawling, previewing, and file downloads.
 */
object ProxyHttpClientFactory {

    @Volatile
    private var activeConfig: ProxyConfig = ProxyConfig()

    fun updateActiveConfig(config: ProxyConfig) {
        activeConfig = config
    }

    fun currentConfig(): ProxyConfig = activeConfig

    fun buildClient(
        config: ProxyConfig = activeConfig,
        connectTimeoutSeconds: Long = 15L,
        readTimeoutSeconds: Long = 30L,
        followRedirects: Boolean = true
    ): OkHttpClient {
        val builder = OkHttpClient.Builder()
            .connectTimeout(connectTimeoutSeconds, TimeUnit.SECONDS)
            .readTimeout(readTimeoutSeconds, TimeUnit.SECONDS)
            .followRedirects(followRedirects)
            .followSslRedirects(followRedirects)

        if (config.isValid) {
            val type = if (config.type.equals("HTTP", ignoreCase = true)) {
                Proxy.Type.HTTP
            } else {
                Proxy.Type.SOCKS
            }
            val addr = InetSocketAddress.createUnresolved(config.host.trim(), config.port)
            builder.proxy(Proxy(type, addr))
        }
        return builder.build()
    }
}

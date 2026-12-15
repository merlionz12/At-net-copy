package com.example.vpn

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.TimeUnit

data class PublicIpResult(
    val ip: String,
    val country: String = "",
    val isp: String = "",
)

object PublicIpChecker {
    private val client = OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(6, TimeUnit.SECONDS)
        .build()

    suspend fun fetchPublicIp(): PublicIpResult? = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder()
                .url("https://ipwho.is/")
                .header("Accept", "application/json")
                .build()
            client.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    val body = resp.body?.string().orEmpty()
                    val obj = JSONObject(body)
                    val ip = obj.optString("ip")
                    if (ip.isNotBlank()) {
                        return@withContext PublicIpResult(
                            ip = ip,
                            country = obj.optString("country_code"),
                            isp = obj.optJSONObject("connection")?.optString("isp").orEmpty(),
                        )
                    }
                }
            }
            null
        }.getOrNull() ?: runCatching {
            val req = Request.Builder()
                .url("https://api.ipify.org?format=json")
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val obj = JSONObject(resp.body?.string().orEmpty())
                val ip = obj.optString("ip")
                if (ip.isNotBlank()) PublicIpResult(ip = ip) else null
            }
        }.getOrNull()
    }

    suspend fun measureTcpLatency(host: String, port: Int, timeoutMs: Int = 3000): Long? =
        withContext(Dispatchers.IO) {
            runCatching {
                val start = System.currentTimeMillis()
                Socket().use { sock ->
                    sock.connect(InetSocketAddress(host, port), timeoutMs)
                }
                System.currentTimeMillis() - start
            }.getOrNull()
        }
}

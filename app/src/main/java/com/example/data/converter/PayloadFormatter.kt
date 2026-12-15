package com.example.data.converter

import com.example.data.model.ServerProfile
import com.example.data.model.TweakProfile

object PayloadFormatter {

    private const val DEFAULT_USER_AGENT =
        "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

    /**
     * Expands payload placeholders:
     * [host], [port], [host_port], [protocol], [ua], [crlf], [lf], [cr], [split],
     * [sni], [ws_host], [ws_path], [proxy], [raw], [real_raw]
     */
    fun formatPayloadSegments(
        template: String,
        server: ServerProfile,
        tweak: TweakProfile,
    ): List<ByteArray> {
        val raw = template.ifBlank {
            "CONNECT [host_port] HTTP/1.1[crlf]Host: ${tweak.sniHost.ifBlank { server.host }}[crlf]Connection: Keep-Alive[crlf][crlf]"
        }
        val effectivePort = if (server.tcpPort > 0) server.tcpPort else server.port
        val rawConnect = "CONNECT ${server.host}:$effectivePort HTTP/1.1\r\n\r\n"
        val proxyHost = if (tweak.useDefaultProxy || tweak.remoteProxyHost.isBlank()) {
            server.host
        } else {
            tweak.remoteProxyHost
        }

        val expanded = raw
            .replace("[host_port]", "${server.host}:$effectivePort")
            .replace("[host]", server.host)
            .replace("[port]", effectivePort.toString())
            .replace("[protocol]", "HTTP/1.1")
            .replace("[ua]", DEFAULT_USER_AGENT)
            .replace("[proxy]", "$proxyHost:${tweak.remoteProxyPort}")
            .replace("[raw]", rawConnect)
            .replace("[real_raw]", rawConnect)
            .replace("[netdata]", rawConnect)
            .replace("[crlf]", "\r\n")
            .replace("[lf]", "\n")
            .replace("[cr]", "\r")
            .replace("[sni]", tweak.sniHost.ifBlank { server.host })
            .replace("[ws_host]", tweak.wsHost.ifBlank { tweak.sniHost.ifBlank { server.host } })
            .replace("[ws_path]", tweak.wsPath.ifBlank { "/" })

        val segments = expanded.split("[split]")
            .map { it.toByteArray(Charsets.ISO_8859_1) }
            .filter { it.isNotEmpty() }

        return if (segments.isEmpty()) listOf(expanded.toByteArray(Charsets.ISO_8859_1)) else segments
    }
}

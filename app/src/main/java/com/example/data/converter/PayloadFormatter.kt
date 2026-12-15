package com.example.data.converter

import com.example.data.model.ServerProfile
import com.example.data.model.TweakProfile

object PayloadFormatter {

    /**
     * Expands payload placeholders:
     * [host], [port], [host_port], [protocol], [crlf], [split]
     */
    fun formatPayloadSegments(
        template: String,
        server: ServerProfile,
        tweak: TweakProfile,
    ): List<ByteArray> {
        val raw = template.ifBlank {
            "CONNECT [host_port] HTTP/1.1[crlf]Host: ${tweak.sniHost.ifBlank { server.host }}[crlf]Connection: Keep-Alive[crlf][crlf]"
        }

        val expanded = raw
            .replace("[host_port]", "${server.host}:${server.port}")
            .replace("[host]", server.host)
            .replace("[port]", server.port.toString())
            .replace("[protocol]", "HTTP/1.1")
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

package com.example.vpn

import com.example.data.model.ProtocolType
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class ConnectionStatus {
    DISCONNECTED,
    CONNECTING,
    RECONNECTING,
    CONNECTED,
    DISCONNECTING,
    ERROR,
    ;

    val displayLabel: String
        get() = when (this) {
            CONNECTED -> "Connected"
            CONNECTING -> "Connecting..."
            RECONNECTING -> "Reconnecting..."
            DISCONNECTING -> "Disconnecting..."
            ERROR -> "Error"
            DISCONNECTED -> "Disconnected"
        }
}

enum class LogLevel {
    INFO,
    PROTOCOL,
    WARN,
    ERROR,
}

enum class LogStyle {
    DEFAULT,
    BOLD,
    SUCCESS_GREEN,
    READY_ORANGE,
    WARNING,
    ERROR,
}

data class VpnLogEntry(
    val id: Long,
    val timestamp: String,
    val level: LogLevel,
    val message: String,
    val style: LogStyle = LogStyle.DEFAULT,
)

data class BinaryValidationInfo(
    val name: String,
    val isValid: Boolean,
    val sizeBytes: Long = 0L,
    val detectedArch: String = "",
    val detail: String = "",
)

data class NativeCapabilities(
    val hasHevSocks5Tunnel: Boolean = false,
    val hasTun2Socks: Boolean = false,
    val hasPdnsd: Boolean = false,
    val hasSystemBridge: Boolean = false,
    val hasXrayAar: Boolean = false,
    val hasOpenVpn: Boolean = false,
    val hasDnstt: Boolean = false,
    val hasHysteria2: Boolean = false,
    val xrayCoreVersion: String = "",
    val validations: List<BinaryValidationInfo> = emptyList(),
)

data class VpnTelemetryState(
    val status: ConnectionStatus = ConnectionStatus.DISCONNECTED,
    val activeProtocol: ProtocolType = ProtocolType.HYSTERIA2,
    val activeServerName: String = "Auto Select Server",
    val activeTweakName: String = "Wifi & Mobile DATA",
    val tunnelIp: String = "10.245.240.101",
    val publicIp: String = "Checking...",
    val publicLocation: String = "",
    val latencyMs: Long? = null,
    val bytesUp: Long = 0L,
    val bytesDown: Long = 0L,
    val upSpeedBps: Long = 0L,
    val downSpeedBps: Long = 0L,
    val durationSeconds: Long = 0L,
    val remainingTimeMillis: Long? = null,
    val statusDetail: String = "Disconnected",
    val nativeCapabilities: NativeCapabilities = NativeCapabilities(),
)

data class ConnectionNotice(
    val id: Long,
    val protocol: ProtocolType,
    val latencyMs: Long?,
)

object VpnRuntimeState {
    private val timeFormat = SimpleDateFormat("hh:mm:ss a", Locale.US)
    private var logCounter = 0L
    private var noticeCounter = 0L

    @Volatile
    private var sensitiveTerms: List<String> = emptyList()

    @Volatile
    private var sensitiveSecrets: List<String> = emptyList()

    @Volatile
    private var sensitivePorts: Set<Int> = emptySet()

    private val _telemetry = MutableStateFlow(VpnTelemetryState())
    val telemetry: StateFlow<VpnTelemetryState> = _telemetry.asStateFlow()

    private val _logs = MutableStateFlow<List<VpnLogEntry>>(emptyList())
    val logs: StateFlow<List<VpnLogEntry>> = _logs.asStateFlow()

    private val _connectionNotice = MutableStateFlow<ConnectionNotice?>(null)
    val connectionNotice: StateFlow<ConnectionNotice?> = _connectionNotice.asStateFlow()

    private val NON_SECRET_COMMON_WORDS = setOf(
        "vpn", "ssh", "ssl", "tls", "tcp", "udp", "dns", "http", "https",
        "proxy", "server", "host", "port", "user", "pass", "none", "test",
        "true", "false", "auto", "open", "connect", "connected", "root",
    )

    private fun extractExpandedTerms(terms: List<String>): List<String> {
        return terms
            .flatMap { raw ->
                val trimmed = raw.trim()
                if (trimmed.isBlank()) {
                    emptyList()
                } else {
                    val singleLine = trimmed
                        .replace("\r\n", " ")
                        .replace("\n", " ")
                        .replace("\r", " ")
                        .trim()
                    val tildeSplit = trimmed.split('~').map { it.trim() }
                    val semicolonSplit = trimmed
                        .replace("[rotate=", "")
                        .replace("]", "")
                        .split(';', ',')
                        .map { it.trim() }
                    val lineParts = trimmed
                        .replace("[crlf]", "\n")
                        .replace("[lf]", "\n")
                        .replace("[split]", "\n")
                        .replace("[split_delay]", "\n")
                        .lines()
                        .map { it.trim() }
                    val hostOnlyParts = (tildeSplit + semicolonSplit).mapNotNull { candidate ->
                        if (candidate.count { it == ':' } == 1) {
                            candidate.substringBefore(':').trim().takeIf { it.isNotBlank() }
                        } else {
                            null
                        }
                    }
                    listOf(trimmed, singleLine) + tildeSplit + semicolonSplit + lineParts + hostOnlyParts
                }
            }
            .map { it.trim() }
            .filter { token ->
                token.length >= 3 &&
                    !token.startsWith("[") &&
                    token != "127.0.0.1" &&
                    token.lowercase() !in setOf(
                        "http/1.0",
                        "http/1.1",
                        "http/2",
                        "get /",
                        "post /",
                        "connection:",
                        "connection: keep-alive",
                        "connection: upgrade",
                        "upgrade: websocket",
                        "host:",
                        "keep-alive",
                    )
            }
            .distinct()
            .sortedByDescending { it.length }
    }

    fun setSensitiveTerms(
        terms: List<String>,
        ports: Collection<Int> = emptyList(),
        credentials: Collection<String> = emptyList(),
    ) {
        sensitiveTerms = extractExpandedTerms(terms)
        sensitivePorts = ports.filter { it in 1..65535 }.toSet()
        sensitiveSecrets = credentials
            .map { it.trim() }
            .filter { cred ->
                cred.length >= 2 && cred.lowercase() !in NON_SECRET_COMMON_WORDS
            }
            .distinct()
            .sortedByDescending { it.length }
    }

    fun addSensitiveTerms(terms: Collection<String>) {
        if (terms.isEmpty()) return
        val merged = (sensitiveTerms + extractExpandedTerms(terms.toList()))
            .distinct()
            .sortedByDescending { it.length }
        sensitiveTerms = merged
    }

    fun clearSensitiveTerms() {
        sensitiveTerms = emptyList()
        sensitiveSecrets = emptyList()
        sensitivePorts = emptySet()
    }

    internal fun redactSensitiveMessage(message: String): String {
        if (message.isBlank()) return message
        var out = message
        val terms = sensitiveTerms
        for (term in terms) {
            if (out.contains(term, ignoreCase = true)) {
                val mask = "*".repeat(term.length.coerceIn(6, 24))
                out = out.replace(term, mask, ignoreCase = true)
            }
        }
        val secrets = sensitiveSecrets
        for (secret in secrets) {
            val pattern = Regex("(?i)(?<![A-Za-z0-9])${Regex.escape(secret)}(?![A-Za-z0-9])")
            if (pattern.containsMatchIn(out)) {
                val mask = "*".repeat(secret.length.coerceIn(4, 14))
                out = pattern.replace(out, mask)
            }
        }
        val ports = sensitivePorts
        for (port in ports) {
            val portStr = port.toString()
            // Mask host:port or ****:port (excluding 127.0.0.1 local loopback)
            val colonPortRegex = Regex("(?<!127\\.0\\.0\\.1)(?<!\\d\\.\\d{1,3}\\.\\d{1,3}):$portStr\\b")
            out = colonPortRegex.replace(out, ":****")
            val labelPortRegex = Regex("(?i)\\b(proxy\\s*port|port)\\s*[:=]?\\s*$portStr\\b")
            out = labelPortRegex.replace(out) { m -> "${m.groupValues[1]} ****" }
        }
        return out
    }

    fun maskDisplayValue(raw: String, minStars: Int = 8, maxStars: Int = 48): String {
        val len = raw.trim().length
        if (len <= 0) return ""
        return "*".repeat(len.coerceIn(minStars, maxStars))
    }

    fun updateTelemetry(transform: (VpnTelemetryState) -> VpnTelemetryState) {
        _telemetry.update(transform)
    }

    fun emitConnectionNotice(protocol: ProtocolType, latencyMs: Long?) {
        _connectionNotice.value = ConnectionNotice(
            id = ++noticeCounter,
            protocol = protocol,
            latencyMs = latencyMs,
        )
    }

    fun consumeConnectionNotice(id: Long) {
        _connectionNotice.update { current ->
            if (current?.id == id) null else current
        }
    }

    fun log(
        level: LogLevel,
        message: String,
        style: LogStyle = when (level) {
            LogLevel.ERROR -> LogStyle.ERROR
            LogLevel.WARN -> LogStyle.WARNING
            else -> LogStyle.DEFAULT
        },
    ) {
        val maskedMessage = redactSensitiveMessage(message)
        val entry = VpnLogEntry(
            id = ++logCounter,
            timestamp = timeFormat.format(Date()),
            level = level,
            message = maskedMessage,
            style = style,
        )
        _logs.update { current ->
            (current + entry).takeLast(350)
        }
    }

    private val pendingAddedMillis = java.util.concurrent.atomic.AtomicLong(0L)

    fun addPendingTimeMillis(deltaMillis: Long) {
        if (deltaMillis > 0L) {
            pendingAddedMillis.addAndGet(deltaMillis)
        }
    }

    fun consumePendingTimeMillis(): Long = pendingAddedMillis.getAndSet(0L)

    fun computeNextRemainingMillis(
        currentRemainingMillis: Long,
        pendingAddedMillis: Long,
        status: ConnectionStatus,
        tickMillis: Long = 1000L,
    ): Long {
        val withAdBonus = (currentRemainingMillis.coerceAtLeast(0L)) + pendingAddedMillis.coerceAtLeast(0L)
        return if (status == ConnectionStatus.CONNECTED) {
            (withAdBonus - tickMillis.coerceAtLeast(0L)).coerceAtLeast(0L)
        } else {
            withAdBonus
        }
    }

    fun clearLogs() {
        _logs.value = emptyList()
    }
}

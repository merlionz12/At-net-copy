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
    CONNECTED,
    DISCONNECTING,
    ERROR,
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

    private val _telemetry = MutableStateFlow(VpnTelemetryState())
    val telemetry: StateFlow<VpnTelemetryState> = _telemetry.asStateFlow()

    private val _logs = MutableStateFlow<List<VpnLogEntry>>(emptyList())
    val logs: StateFlow<List<VpnLogEntry>> = _logs.asStateFlow()

    private val _connectionNotice = MutableStateFlow<ConnectionNotice?>(null)
    val connectionNotice: StateFlow<ConnectionNotice?> = _connectionNotice.asStateFlow()

    fun setSensitiveTerms(terms: List<String>) {
        val cleaned = terms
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
                    val splitParts = trimmed
                        .replace("[rotate=", "")
                        .replace("]", "")
                        .split(';')
                        .map { it.trim() }
                    listOf(trimmed, singleLine) + splitParts
                }
            }
            .map { it.trim() }
            .filter { it.length >= 3 && !it.startsWith("[") && it != "127.0.0.1" }
            .distinct()
            .sortedByDescending { it.length }
        sensitiveTerms = cleaned
    }

    fun clearSensitiveTerms() {
        sensitiveTerms = emptyList()
    }

    internal fun redactSensitiveMessage(message: String): String {
        val terms = sensitiveTerms
        if (terms.isEmpty() || message.isBlank()) return message
        var out = message
        for (term in terms) {
            if (out.contains(term, ignoreCase = true)) {
                val mask = "*".repeat(term.length.coerceIn(6, 24))
                out = out.replace(term, mask, ignoreCase = true)
            }
        }
        return out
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

    fun clearLogs() {
        _logs.value = emptyList()
    }
}

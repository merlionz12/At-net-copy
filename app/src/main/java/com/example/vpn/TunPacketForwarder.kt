package com.example.vpn

import android.net.VpnService
import android.os.ParcelFileDescriptor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.ByteBuffer
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * Pure-Kotlin IPv4 TUN-to-Socket/SOCKS5 Packet Forwarder.
 * Handles DNS/UDP datagrams and TCP streams over VpnService.protect() sockets
 * or upstream local SOCKS5 (127.0.0.1:10808) when Xray/SSH/Hysteria/DNSTT is active.
 */
class TunPacketForwarder(
    private val vpnService: VpnService,
    private val tunFd: ParcelFileDescriptor,
    private val upstreamSocksPort: Int?,
    private val primaryDns: String,
    private val scope: CoroutineScope,
    private val onTrafficBytes: (upDelta: Long, downDelta: Long) -> Unit,
    private val onLog: (LogLevel, String) -> Unit,
) {
    private data class TcpKey(
        val srcIp: Int,
        val srcPort: Int,
        val dstIp: Int,
        val dstPort: Int,
    )

    private inner class TcpRelay(
        val key: TcpKey,
        clientInitialSeq: Long,
    ) {
        @Volatile var closed = false
        var serverSeq: Long = (System.nanoTime() and 0x7FFFFFFFL)
        var clientAckExpected: Long = (clientInitialSeq + 1L) and 0xFFFFFFFFL
        var socket: Socket? = null
        var socketOut: OutputStream? = null

        fun start() {
            scope.launch(Dispatchers.IO) {
                try {
                    val dstAddr = intToInetAddress(key.dstIp)
                    val s = Socket()
                    vpnService.protect(s)
                    s.tcpNoDelay = true
                    s.soTimeout = 30_000

                    if (upstreamSocksPort != null) {
                        s.connect(InetSocketAddress("127.0.0.1", upstreamSocksPort), 10_000)
                        performSocks5Connect(s, dstAddr.address, key.dstPort)
                    } else {
                        s.connect(InetSocketAddress(dstAddr, key.dstPort), 10_000)
                    }

                    socket = s
                    socketOut = s.getOutputStream()

                    // Reply SYN-ACK to Android TCP stack
                    sendTcpControlPacket(
                        key = key,
                        seq = serverSeq,
                        ack = clientAckExpected,
                        flags = TCP_SYN or TCP_ACK,
                    )
                    serverSeq = (serverSeq + 1L) and 0xFFFFFFFFL

                    val inp: InputStream = s.getInputStream()
                    val buf = ByteArray(1400)
                    while (!closed && isActive) {
                        val read = inp.read(buf)
                        if (read <= 0) break
                        sendTcpDataPacket(
                            key = key,
                            seq = serverSeq,
                            ack = clientAckExpected,
                            payload = buf,
                            length = read,
                        )
                        serverSeq = (serverSeq + read.toLong()) and 0xFFFFFFFFL
                        downBytes.addAndGet(read.toLong())
                        onTrafficBytes(0L, read.toLong())
                    }

                    if (!closed) {
                        sendTcpControlPacket(
                            key = key,
                            seq = serverSeq,
                            ack = clientAckExpected,
                            flags = TCP_FIN or TCP_ACK,
                        )
                    }
                } catch (_: Exception) {
                    if (!closed) {
                        sendTcpControlPacket(
                            key = key,
                            seq = serverSeq,
                            ack = clientAckExpected,
                            flags = TCP_RST or TCP_ACK,
                        )
                    }
                } finally {
                    close()
                }
            }
        }

        fun onClientPacket(flags: Int, seq: Long, payload: ByteArray) {
            if (closed) return
            if ((flags and TCP_RST) != 0) {
                close()
                return
            }
            if (payload.isNotEmpty()) {
                val expectedEnd = (seq + payload.size.toLong()) and 0xFFFFFFFFL
                clientAckExpected = expectedEnd
                upBytes.addAndGet(payload.size.toLong())
                onTrafficBytes(payload.size.toLong(), 0L)

                scope.launch(Dispatchers.IO) {
                    runCatching {
                        socketOut?.write(payload)
                        socketOut?.flush()
                    }.onFailure { close() }
                }

                sendTcpControlPacket(
                    key = key,
                    seq = serverSeq,
                    ack = clientAckExpected,
                    flags = TCP_ACK,
                )
            }
            if ((flags and TCP_FIN) != 0) {
                clientAckExpected = (clientAckExpected + 1L) and 0xFFFFFFFFL
                sendTcpControlPacket(
                    key = key,
                    seq = serverSeq,
                    ack = clientAckExpected,
                    flags = TCP_FIN or TCP_ACK,
                )
                close()
            }
        }

        fun close() {
            if (closed) return
            closed = true
            tcpSessions.remove(key)
            runCatching { socket?.close() }
        }
    }

    private val tcpSessions = ConcurrentHashMap<TcpKey, TcpRelay>()
    private val upBytes = AtomicLong(0L)
    private val downBytes = AtomicLong(0L)
    private val writeLock = Any()
    private var readerJob: Job? = null
    private lateinit var tunOut: FileOutputStream

    fun start() {
        tunOut = FileOutputStream(tunFd.fileDescriptor)
        val tunIn = FileInputStream(tunFd.fileDescriptor)
        onLog(
            LogLevel.INFO,
            if (upstreamSocksPort != null) {
                "TUN router active -> upstream SOCKS5 127.0.0.1:$upstreamSocksPort"
            } else {
                "TUN router active -> protected direct sockets (DNS $primaryDns)"
            },
        )

        readerJob = scope.launch(Dispatchers.IO) {
            val buffer = ByteArray(32767)
            while (isActive) {
                val len = runCatching { tunIn.read(buffer) }.getOrElse { -1 }
                if (len <= 0) break
                handleIpPacket(buffer, len)
            }
        }
    }

    private fun handleIpPacket(packet: ByteArray, length: Int) {
        if (length < 20) return
        val version = (packet[0].toInt() ushr 4) and 0x0F
        if (version != 4) return

        val ihl = (packet[0].toInt() and 0x0F) * 4
        if (ihl < 20 || length < ihl) return

        val protocol = packet[9].toInt() and 0xFF
        val srcIp = readInt(packet, 12)
        val dstIp = readInt(packet, 16)

        when (protocol) {
            17 -> handleUdpPacket(packet, length, ihl, srcIp, dstIp)
            6 -> handleTcpPacket(packet, length, ihl, srcIp, dstIp)
            1 -> handleIcmpEcho(packet, length, ihl, srcIp, dstIp)
        }
    }

    private fun handleUdpPacket(
        packet: ByteArray,
        length: Int,
        ihl: Int,
        srcIp: Int,
        dstIp: Int,
    ) {
        if (length < ihl + 8) return
        val srcPort = readUShort(packet, ihl)
        val dstPort = readUShort(packet, ihl + 2)
        val udpLen = readUShort(packet, ihl + 4)
        val payloadLen = (udpLen - 8).coerceAtMost(length - ihl - 8)
        if (payloadLen <= 0) return

        val payload = packet.copyOfRange(ihl + 8, ihl + 8 + payloadLen)
        upBytes.addAndGet(payloadLen.toLong())
        onTrafficBytes(payloadLen.toLong(), 0L)

        scope.launch(Dispatchers.IO) {
            runCatching {
                val targetAddress = if (dstPort == 53) {
                    InetAddress.getByName(primaryDns)
                } else {
                    intToInetAddress(dstIp)
                }
                DatagramSocket().use { udpSocket ->
                    vpnService.protect(udpSocket)
                    udpSocket.soTimeout = 4500
                    udpSocket.send(DatagramPacket(payload, payload.size, targetAddress, dstPort))

                    val respBuf = ByteArray(4096)
                    val respPacket = DatagramPacket(respBuf, respBuf.size)
                    udpSocket.receive(respPacket)

                    val respData = respBuf.copyOf(respPacket.length)
                    downBytes.addAndGet(respData.size.toLong())
                    onTrafficBytes(0L, respData.size.toLong())

                    sendUdpResponsePacket(
                        srcIp = dstIp,
                        srcPort = dstPort,
                        dstIp = srcIp,
                        dstPort = srcPort,
                        payload = respData,
                    )
                }
            }
        }
    }

    private fun handleTcpPacket(
        packet: ByteArray,
        length: Int,
        ihl: Int,
        srcIp: Int,
        dstIp: Int,
    ) {
        if (length < ihl + 20) return
        val srcPort = readUShort(packet, ihl)
        val dstPort = readUShort(packet, ihl + 2)
        val seq = readUInt(packet, ihl + 4)
        val dataOffset = ((packet[ihl + 12].toInt() ushr 4) and 0x0F) * 4
        if (dataOffset < 20 || length < ihl + dataOffset) return

        val flags = packet[ihl + 13].toInt() and 0x3F
        val payloadOffset = ihl + dataOffset
        val payload = if (length > payloadOffset) {
            packet.copyOfRange(payloadOffset, length)
        } else {
            ByteArray(0)
        }

        val key = TcpKey(srcIp, srcPort, dstIp, dstPort)
        if ((flags and TCP_SYN) != 0 && (flags and TCP_ACK) == 0) {
            tcpSessions.remove(key)?.close()
            val relay = TcpRelay(key, seq)
            tcpSessions[key] = relay
            relay.start()
        } else {
            tcpSessions[key]?.onClientPacket(flags, seq, payload)
        }
    }

    private fun handleIcmpEcho(
        packet: ByteArray,
        length: Int,
        ihl: Int,
        srcIp: Int,
        dstIp: Int,
    ) {
        if (length < ihl + 8) return
        val icmpType = packet[ihl].toInt() and 0xFF
        if (icmpType != 8) return // Echo request

        val reply = packet.copyOf(length)
        // Swap src and dst IPs
        writeInt(reply, 12, dstIp)
        writeInt(reply, 16, srcIp)
        // Type 0 = Echo reply
        reply[ihl] = 0
        // Recompute ICMP checksum
        reply[ihl + 2] = 0
        reply[ihl + 3] = 0
        val icmpSum = onesComplementChecksum(reply, ihl, length - ihl)
        writeUShort(reply, ihl + 2, icmpSum)
        // Recompute IPv4 header checksum
        reply[10] = 0
        reply[11] = 0
        val ipSum = onesComplementChecksum(reply, 0, ihl)
        writeUShort(reply, 10, ipSum)
        writeTun(reply)
    }

    private fun performSocks5Connect(socket: Socket, ipv4: ByteArray, port: Int) {
        val out = socket.getOutputStream()
        val inp = socket.getInputStream()
        out.write(byteArrayOf(0x05, 0x01, 0x00))
        out.flush()
        val greeting = ByteArray(2)
        readExact(inp, greeting)
        if (greeting[0].toInt() != 0x05 || greeting[1].toInt() != 0x00) {
            throw IllegalStateException("SOCKS5 auth negotiation failed")
        }

        val req = byteArrayOf(
            0x05, 0x01, 0x00, 0x01,
            ipv4[0], ipv4[1], ipv4[2], ipv4[3],
            ((port ushr 8) and 0xFF).toByte(),
            (port and 0xFF).toByte(),
        )
        out.write(req)
        out.flush()

        val respHead = ByteArray(4)
        readExact(inp, respHead)
        if (respHead[1].toInt() != 0x00) {
            throw IllegalStateException("SOCKS5 connect rejected: ${respHead[1]}")
        }
        val addrLen = when (respHead[3].toInt()) {
            0x01 -> 4
            0x03 -> inp.read().coerceAtLeast(0)
            0x04 -> 16
            else -> 0
        }
        if (addrLen > 0) readExact(inp, ByteArray(addrLen))
        readExact(inp, ByteArray(2))
    }

    private fun readExact(inp: InputStream, dest: ByteArray) {
        var off = 0
        while (off < dest.size) {
            val r = inp.read(dest, off, dest.size - off)
            if (r < 0) throw IllegalStateException("Unexpected EOF")
            off += r
        }
    }

    private fun sendUdpResponsePacket(
        srcIp: Int,
        srcPort: Int,
        dstIp: Int,
        dstPort: Int,
        payload: ByteArray,
    ) {
        val udpLen = 8 + payload.size
        val totalLen = 20 + udpLen
        val pkt = ByteArray(totalLen)

        buildIpHeader(pkt, totalLen, protocol = 17, srcIp = srcIp, dstIp = dstIp)
        writeUShort(pkt, 20, srcPort)
        writeUShort(pkt, 22, dstPort)
        writeUShort(pkt, 24, udpLen)
        writeUShort(pkt, 26, 0)
        System.arraycopy(payload, 0, pkt, 28, payload.size)

        val udpSum = transportChecksum(pkt, srcIp, dstIp, protocol = 17, offset = 20, len = udpLen)
        writeUShort(pkt, 26, if (udpSum == 0) 0xFFFF else udpSum)
        writeTun(pkt)
    }

    private fun sendTcpControlPacket(key: TcpKey, seq: Long, ack: Long, flags: Int) {
        sendTcpDataPacket(key, seq, ack, flags = flags, payload = ByteArray(0), length = 0)
    }

    private fun sendTcpDataPacket(
        key: TcpKey,
        seq: Long,
        ack: Long,
        payload: ByteArray,
        length: Int,
        flags: Int = TCP_PSH or TCP_ACK,
    ) {
        val tcpLen = 20 + length
        val totalLen = 20 + tcpLen
        val pkt = ByteArray(totalLen)

        // Reverse direction: dst -> src
        val outSrcIp = key.dstIp
        val outDstIp = key.srcIp
        buildIpHeader(pkt, totalLen, protocol = 6, srcIp = outSrcIp, dstIp = outDstIp)

        writeUShort(pkt, 20, key.dstPort)
        writeUShort(pkt, 22, key.srcPort)
        writeInt(pkt, 24, seq.toInt())
        writeInt(pkt, 28, ack.toInt())
        pkt[32] = 0x50.toByte() // 20-byte TCP header
        pkt[33] = flags.toByte()
        writeUShort(pkt, 34, 65535) // window size
        writeUShort(pkt, 36, 0) // checksum placeholder
        writeUShort(pkt, 38, 0) // urgent pointer
        if (length > 0) {
            System.arraycopy(payload, 0, pkt, 40, length)
        }

        val tcpSum = transportChecksum(pkt, outSrcIp, outDstIp, protocol = 6, offset = 20, len = tcpLen)
        writeUShort(pkt, 36, tcpSum)
        writeTun(pkt)
    }

    private fun buildIpHeader(pkt: ByteArray, totalLen: Int, protocol: Int, srcIp: Int, dstIp: Int) {
        pkt[0] = 0x45.toByte()
        pkt[1] = 0
        writeUShort(pkt, 2, totalLen)
        writeUShort(pkt, 4, (System.nanoTime() and 0xFFFF).toInt())
        writeUShort(pkt, 6, 0x4000) // Don't Fragment
        pkt[8] = 64.toByte() // TTL
        pkt[9] = protocol.toByte()
        writeUShort(pkt, 10, 0)
        writeInt(pkt, 12, srcIp)
        writeInt(pkt, 16, dstIp)
        val ipSum = onesComplementChecksum(pkt, 0, 20)
        writeUShort(pkt, 10, ipSum)
    }

    private fun transportChecksum(
        pkt: ByteArray,
        srcIp: Int,
        dstIp: Int,
        protocol: Int,
        offset: Int,
        len: Int,
    ): Int {
        var sum = 0L
        sum += ((srcIp ushr 16) and 0xFFFF).toLong()
        sum += (srcIp and 0xFFFF).toLong()
        sum += ((dstIp ushr 16) and 0xFFFF).toLong()
        sum += (dstIp and 0xFFFF).toLong()
        sum += protocol.toLong()
        sum += len.toLong()

        var i = 0
        while (i + 1 < len) {
            val word = ((pkt[offset + i].toInt() and 0xFF) shl 8) or (pkt[offset + i + 1].toInt() and 0xFF)
            sum += word.toLong()
            i += 2
        }
        if (i < len) {
            sum += ((pkt[offset + i].toInt() and 0xFF) shl 8).toLong()
        }
        while ((sum ushr 16) != 0L) {
            sum = (sum and 0xFFFFL) + (sum ushr 16)
        }
        return (sum.inv() and 0xFFFFL).toInt()
    }

    private fun onesComplementChecksum(buf: ByteArray, offset: Int, len: Int): Int {
        var sum = 0L
        var i = 0
        while (i + 1 < len) {
            val word = ((buf[offset + i].toInt() and 0xFF) shl 8) or (buf[offset + i + 1].toInt() and 0xFF)
            sum += word.toLong()
            i += 2
        }
        if (i < len) {
            sum += ((buf[offset + i].toInt() and 0xFF) shl 8).toLong()
        }
        while ((sum ushr 16) != 0L) {
            sum = (sum and 0xFFFFL) + (sum ushr 16)
        }
        return (sum.inv() and 0xFFFFL).toInt()
    }

    private fun writeTun(packet: ByteArray) {
        synchronized(writeLock) {
            runCatching {
                tunOut.write(packet)
            }
        }
    }

    fun stop() {
        readerJob?.cancel()
        readerJob = null
        tcpSessions.values.toList().forEach { it.close() }
        tcpSessions.clear()
    }

    private fun readUShort(b: ByteArray, off: Int): Int =
        ((b[off].toInt() and 0xFF) shl 8) or (b[off + 1].toInt() and 0xFF)

    private fun writeUShort(b: ByteArray, off: Int, value: Int) {
        b[off] = ((value ushr 8) and 0xFF).toByte()
        b[off + 1] = (value and 0xFF).toByte()
    }

    private fun readInt(b: ByteArray, off: Int): Int =
        ((b[off].toInt() and 0xFF) shl 24) or
            ((b[off + 1].toInt() and 0xFF) shl 16) or
            ((b[off + 2].toInt() and 0xFF) shl 8) or
            (b[off + 3].toInt() and 0xFF)

    private fun readUInt(b: ByteArray, off: Int): Long = readInt(b, off).toLong() and 0xFFFFFFFFL

    private fun writeInt(b: ByteArray, off: Int, value: Int) {
        b[off] = ((value ushr 24) and 0xFF).toByte()
        b[off + 1] = ((value ushr 16) and 0xFF).toByte()
        b[off + 2] = ((value ushr 8) and 0xFF).toByte()
        b[off + 3] = (value and 0xFF).toByte()
    }

    private fun intToInetAddress(ip: Int): InetAddress {
        val bytes = ByteBuffer.allocate(4).putInt(ip).array()
        return InetAddress.getByAddress(bytes)
    }

    companion object {
        private const val TCP_FIN = 0x01
        private const val TCP_SYN = 0x02
        private const val TCP_RST = 0x04
        private const val TCP_PSH = 0x08
        private const val TCP_ACK = 0x10
    }
}

package com.example.vpn

import java.math.BigInteger
import java.util.PriorityQueue
import java.util.TreeSet

/**
 * Kotlin port of schwabe/ics-openvpn NetworkSpace + CIDRIP (referenced in TRP Tunnel).
 * Splits 0.0.0.0/0 (or custom included routes) around `route ... net_gateway` exclusions
 * so Android VpnService.Builder receives only non-overlapping positive CIDR routes.
 */
object OpenVpnNetworkSpace {

    data class CidrEntry(
        val ip: String,
        val prefixLength: Int,
        val include: Boolean,
    )

    private data class IpRange(
        val netAddress: BigInteger,
        val networkMask: Int,
        val included: Boolean,
    ) : Comparable<IpRange> {

        val firstAddress: BigInteger by lazy { maskedAddress(ones = false) }
        val lastAddress: BigInteger by lazy { maskedAddress(ones = true) }

        private fun maskedAddress(ones: Boolean): BigInteger {
            var num = netAddress
            val hostBits = 32 - networkMask
            for (i in 0 until hostBits) {
                num = if (ones) num.setBit(i) else num.clearBit(i)
            }
            return num
        }

        fun split(): Pair<IpRange, IpRange> {
            val firstHalf = IpRange(firstAddress, networkMask + 1, included)
            val secondHalf = IpRange(firstHalf.lastAddress.add(BigInteger.ONE), networkMask + 1, included)
            return firstHalf to secondHalf
        }

        fun toIpv4String(): String {
            val ip = netAddress.toLong()
            return "${(ip ushr 24) and 0xFF}.${(ip ushr 16) and 0xFF}.${(ip ushr 8) and 0xFF}.${ip and 0xFF}"
        }

        override fun compareTo(other: IpRange): Int {
            val cmp = firstAddress.compareTo(other.firstAddress)
            if (cmp != 0) return cmp
            return other.networkMask.compareTo(networkMask)
        }

        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is IpRange) return false
            return networkMask == other.networkMask && firstAddress == other.firstAddress
        }

        override fun hashCode(): Int {
            var result = networkMask
            result = 31 * result + firstAddress.hashCode()
            return result
        }
    }

    fun resolvePositiveIpv4Routes(
        includedRoutes: List<Pair<String, Int>>,
        excludedRoutes: List<Pair<String, Int>>,
    ): List<Pair<String, Int>> {
        val baseIncluded = if (includedRoutes.isEmpty()) {
            listOf("0.0.0.0" to 0)
        } else {
            includedRoutes
        }
        if (excludedRoutes.isEmpty()) {
            return baseIncluded.distinct()
        }

        val allEntries = TreeSet<IpRange>()
        baseIncluded.forEach { (ip, prefix) ->
            ipv4ToLong(ip)?.let { raw ->
                val range = IpRange(BigInteger.valueOf(raw), prefix.coerceIn(0, 32), included = true)
                if (prefix == 0) {
                    val (a, b) = range.split()
                    allEntries += a
                    allEntries += b
                } else {
                    allEntries += range
                }
            }
        }
        excludedRoutes.forEach { (ip, prefix) ->
            ipv4ToLong(ip)?.let { raw ->
                val p = prefix.coerceIn(0, 32)
                if (p > 0) {
                    allEntries += IpRange(BigInteger.valueOf(raw), p, included = false)
                }
            }
        }

        val done = generateIpList(allEntries)
        return done
            .filter { it.included }
            .map { it.toIpv4String() to it.networkMask }
            .distinct()
    }

    private fun generateIpList(input: TreeSet<IpRange>): TreeSet<IpRange> {
        val queue = PriorityQueue<IpRange>(input)
        val ipsDone = TreeSet<IpRange>()
        var currentNet = queue.poll() ?: return ipsDone

        while (true) {
            val nextNet = queue.poll()
            if (nextNet == null || currentNet.lastAddress < nextNet.firstAddress) {
                ipsDone.add(currentNet)
                if (nextNet == null) break
                currentNet = nextNet
            } else if (currentNet.firstAddress == nextNet.firstAddress && currentNet.networkMask >= nextNet.networkMask) {
                if (currentNet.included == nextNet.included) {
                    currentNet = nextNet
                } else {
                    val (low, high) = nextNet.split()
                    if (!queue.contains(high)) queue.add(high)
                    if (low.lastAddress != currentNet.lastAddress && !queue.contains(low)) {
                        queue.add(low)
                    }
                }
            } else {
                if (currentNet.included != nextNet.included) {
                    val (low, high) = currentNet.split()
                    if (high.networkMask == nextNet.networkMask) {
                        queue.add(nextNet)
                    } else {
                        queue.add(high)
                        queue.add(nextNet)
                    }
                    currentNet = low
                }
            }
        }
        return ipsDone
    }

    private fun ipv4ToLong(ip: String): Long? {
        val parts = ip.trim().split('.')
        if (parts.size != 4) return null
        val octets = parts.map { it.toIntOrNull() ?: return null }
        if (octets.any { it !in 0..255 }) return null
        return ((octets[0].toLong() and 0xFFL) shl 24) or
            ((octets[1].toLong() and 0xFFL) shl 16) or
            ((octets[2].toLong() and 0xFFL) shl 8) or
            (octets[3].toLong() and 0xFFL)
    }
}

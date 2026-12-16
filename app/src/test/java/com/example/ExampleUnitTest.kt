package com.example

import com.example.data.converter.PayloadFormatter
import com.example.data.model.ProtocolType
import com.example.data.model.ServerProfile
import com.example.data.model.SetupMode
import com.example.data.model.TweakProfile
import com.example.vpn.InterfaceIpInfo
import com.example.vpn.IpHunterTool
import com.example.vpn.NativeBinaryLocator
import com.example.vpn.OpenVpnManagementEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.io.path.createTempDirectory

class ExampleUnitTest {
    @Test
    fun payloadFormatter_expandsAllTokensAndSplitsSegments() {
        val server = ServerProfile(
            id = "srv_1",
            name = "SG SSH",
            countryCode = "SG",
            protocol = ProtocolType.SSH,
            host = "198.51.100.10",
            port = 443,
        )
        val tweak = TweakProfile(
            id = "twk_1",
            name = "Split Payload",
            networkTag = "Universal",
            supportedProtocols = listOf(ProtocolType.SSH),
            setupMode = SetupMode.HTTP_PAYLOAD,
            customPayload = "CONNECT [host_port] [protocol][crlf][split]Host: [host]:[port][crlf][crlf]",
        )

        val segments = PayloadFormatter.formatPayloadSegments(tweak.customPayload, server, tweak)
        assertEquals(2, segments.size)
        assertEquals("CONNECT 198.51.100.10:443 HTTP/1.1\r\n", String(segments[0]))
        assertEquals("Host: 198.51.100.10:443\r\n\r\n", String(segments[1]))
    }

    @Test
    fun payloadFormatter_expandsUaProxyAndServerTcpPort() {
        val server = ServerProfile(
            id = "srv_2",
            name = "SG WS",
            countryCode = "SG",
            protocol = ProtocolType.OPENVPN,
            serverType = "WS Server",
            host = "sg.example.com",
            port = 110,
            tcpPort = 8080,
        )
        val tweak = TweakProfile(
            id = "twk_2",
            name = "WS Tweak",
            networkTag = "Cloudfront",
            tunnelType = "Http/Ws Proxy",
            serverNeed = "Cloudfront",
            useDefaultProxy = true,
            remoteProxyPort = 80,
            supportedProtocols = listOf(ProtocolType.OPENVPN),
            setupMode = SetupMode.HTTP_PAYLOAD,
            customPayload = "GET / HTTP/1.1[crlf]Host: [host][crlf]X-Proxy: [proxy][crlf]User-Agent: [ua][crlf][crlf]",
        )

        val rendered = String(PayloadFormatter.formatPayloadSegments(tweak.customPayload, server, tweak).single())
        assertTrue(rendered.contains("Host: sg.example.com\r\n"))
        assertTrue(rendered.contains("X-Proxy: sg.example.com:80\r\n"))
        assertTrue(rendered.contains("User-Agent: Mozilla/5.0"))
        assertFalse(rendered.contains("[ua]"))
        assertFalse(rendered.contains("[proxy]"))
    }

    @Test
    fun protocolAndTunnelEnums_matchAtNetVpnSpec() {
        assertEquals(5, ProtocolType.entries.size)
        assertEquals("OVPN", ProtocolType.OPENVPN.badgeLabel)
        assertEquals("SSH", ProtocolType.SSH.badgeLabel)
        assertEquals("DNSTT", ProtocolType.DNSTT.badgeLabel)
        assertEquals("UDP Hysteria", ProtocolType.HYSTERIA2.badgeLabel)
        assertEquals("V2ray", ProtocolType.V2RAY.badgeLabel)
        assertEquals(7, com.example.data.model.TunnelType.entries.size)
        assertEquals(6, com.example.data.model.V2rayNetworkType.entries.size)
        assertEquals("xhttp", com.example.data.model.V2rayNetworkType.XHTTP.xrayNetwork)
        assertEquals("httpupgrade", com.example.data.model.V2rayNetworkType.HTTP_UPGRADE.xrayNetwork)
    }

    @Test
    fun ipHunter_matchesLocalInterfaceAndPublicIpPrefixes() {
        val ifaces = listOf(
            InterfaceIpInfo("rmnet_data0", "10.245.240.101"),
            InterfaceIpInfo("wlan0", "192.168.1.44"),
        )
        assertEquals(
            "10.245.240.101 (rmnet_data0)",
            IpHunterTool.findMatchingPrefix(ifaces, "185.199.108.1", "10.245., 100.64."),
        )
        assertEquals(
            "100.64.12.9 (Public IP)",
            IpHunterTool.findMatchingPrefix(ifaces, "100.64.12.9", "100.64."),
        )
        assertNull(IpHunterTool.findMatchingPrefix(ifaces, "185.199.108.1", "172.16."))
    }

    @Test
    fun openVpnManagementHelpers_convertNetmaskAndEscapeCredentials() {
        assertEquals(24, OpenVpnManagementEngine.netmaskToPrefixLength("255.255.255.0"))
        assertEquals(16, OpenVpnManagementEngine.netmaskToPrefixLength("255.255.0.0"))
        assertEquals(0, OpenVpnManagementEngine.netmaskToPrefixLength("0.0.0.0"))
        assertEquals("\"user\\\"name\\\\1\"", OpenVpnManagementEngine.escapeOpenVpnToken("user\"name\\1"))
    }

    @Test
    fun nativeBinaryValidator_verifiesElfMagicAndAllBundledSoBinaries() {
        val tempDir = createTempDirectory("elf_test").toFile()
        try {
            val corrupt = File(tempDir, "libcorrupt.so")
            corrupt.writeBytes(ByteArray(2048) { 0x41 })
            val badResult = NativeBinaryLocator.validateElfBinary(
                file = corrupt,
                requiresExecutable = false,
                supportedAbis = listOf("arm64-v8a"),
            )
            assertFalse(badResult.isValid)
            assertTrue(badResult.detail.contains("ELF magic"))

            val jniRoot = File("src/main/jniLibs").takeIf { it.exists() }
                ?: File("app/src/main/jniLibs")
            val abis = listOf("arm64-v8a", "armeabi-v7a", "x86_64")
            val libs = listOf(
                "libhev-socks5-tunnel.so",
                "libgojni.so",
                "libdnstt.so",
                "libhysteria.so",
                "libopenvpn.so",
                "libovpnexec.so",
            )
            for (abi in abis) {
                for (lib in libs) {
                    val file = File(jniRoot, "$abi/$lib")
                    assertTrue("Missing $abi/$lib", file.exists())
                    val result = NativeBinaryLocator.validateElfBinary(
                        file = file,
                        requiresExecutable = false,
                        supportedAbis = listOf(abi),
                    )
                    assertTrue("Invalid ELF $abi/$lib: ${result.detail}", result.isValid)
                    assertEquals(abi, result.detectedArch)
                }
            }
        } finally {
            tempDir.deleteRecursively()
        }
    }
}

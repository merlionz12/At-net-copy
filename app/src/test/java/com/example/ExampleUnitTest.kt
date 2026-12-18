package com.example

import com.example.data.converter.OpenVpnConfigNormalizer
import com.example.data.converter.PayloadFormatter
import com.example.data.model.ProtocolType
import com.example.data.model.ServerProfile
import com.example.data.model.SetupMode
import com.example.data.model.TweakProfile
import com.example.vpn.InterfaceIpInfo
import com.example.vpn.IpHunterTool
import com.example.vpn.NativeBinaryLocator
import com.example.vpn.OpenVpnManagementEngine
import com.example.vpn.OpenVpnNetworkSpace
import com.example.vpn.SshTunnelEngine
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

            val aarFile = File("libs/libv2ray.aar").takeIf { it.exists() }
                ?: File("app/libs/libv2ray.aar")
            if (aarFile.exists()) {
                java.util.zip.ZipFile(aarFile).use { zip ->
                    for (abi in abis) {
                        val entry = zip.getEntry("jni/$abi/libgojni.so")
                        assertTrue("Missing jni/$abi/libgojni.so in libv2ray.aar", entry != null)
                        val magic = zip.getInputStream(entry).use { inp ->
                            ByteArray(4).also { inp.read(it) }
                        }
                        assertEquals(0x7F.toByte(), magic[0])
                        assertEquals('E'.code.toByte(), magic[1])
                        assertEquals('L'.code.toByte(), magic[2])
                        assertEquals('F'.code.toByte(), magic[3])
                    }
                }
            }
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun openVpnConfigNormalizer_parsesConcatenatedSingleLineAndBuildsValid26Config() {
        val rawSingleLine = "clientdev tunproto tcpremote ServerIP 1194cipher noneauth none" +
            "auth-user-passping-timer-remredirect-gateway def1setenv CLIENT_CERT 0verb 3" +
            "<ca>-----BEGIN CERTIFICATE-----MIICMTCCAZqgAwIBAgIUAaQBApMS2dYBqYPcA3Pa7cjjw7cw" +
            "DQYJKoZIhvcNAQELBQAwDzENMAsGA1UEAwwES29iWjAeFw0yMDA3MjIyMjIzMzNaFw0zMDA3MjAyMjIz" +
            "MzNaMA8xDTALBgNVBAMMBEtvYlowgZ8wDQYJKoZIhvcNAQEBBQADgY0AMIGJAoGBAMF46UVi2O5pZpdd" +
            "OPyzU2EyIrr8NrpXqs8BlYhUjxOcCrkMjFu2G9hk7QIZ4qO0GWVZpPhYk5qWk+LxCsryrSoe0a5HaqIy" +
            "e8BFJmXV0k+O/3e6k06UGNii3gxBWQpF7r/2CyQLus9OSpQPYszByBvtkwiBAo/V98jdpm+EVu6tAgMB" +
            "AAGjgYkwgYYwHQYDVR0OBBYEFGRJMm/+ZmLxV027kahdvSY+UaTSMEoGA1UdIwRDMEGAFGRJMm/+ZmLx" +
            "V027kahdvSY+UaTSoROkETAPMQ0wCwYDVQQDDARLb2JaghQBpAECkxLZ1gGpg9wDc9rtyOPDtzAMBgNV" +
            "HRMEBTADAQH/MAsGA1UdDwQEAwIBBjANBgkqhkiG9w0BAQsFAAOBgQC0f8wb5hyEOEEX64l8QCNpyd/W" +
            "LjoeE5bE+xnIcKE+XpEoDRZwugLoyQdcHKa3aRHNqKpR7H696XJReo4+pocDeyj7rATbO5dZmSMNmMzb" +
            "sjQeXux0XjwmZIHueDKMefDi0ZfiZmnU2njmTncyZKxv18Ikjws0Myc8PtAxy2qdcA==-----END CERTIFICATE-----</ca>"

        val normalized = OpenVpnConfigNormalizer.normalizeConfigOrCert(rawSingleLine)
        val lines = normalized.lines()
        assertTrue(lines.contains("client"))
        assertTrue(lines.contains("dev tun"))
        assertTrue(lines.contains("proto tcp"))
        assertTrue(lines.contains("remote ServerIP 1194"))
        assertTrue(lines.contains("cipher none"))
        assertTrue(lines.contains("auth none"))
        assertTrue(lines.contains("auth-user-pass"))
        assertTrue(lines.contains("ping-timer-rem"))
        assertTrue(lines.contains("redirect-gateway def1"))
        assertTrue(lines.contains("setenv CLIENT_CERT 0"))
        assertTrue(lines.contains("verb 3"))
        assertTrue(lines.contains("<ca>"))
        assertTrue(lines.contains("-----BEGIN CERTIFICATE-----"))
        assertTrue(lines.contains("-----END CERTIFICATE-----"))
        assertTrue(lines.contains("</ca>"))

        val server = ServerProfile(
            id = "ovpn_1",
            name = "SG OVPN",
            countryCode = "SG",
            protocol = ProtocolType.OPENVPN,
            host = "103.55.10.20",
            port = 1194,
            tcpPort = 1194,
            ovpnRawContent = rawSingleLine,
        )
        val tweak = TweakProfile(
            id = "twk_direct",
            name = "Direct",
            networkTag = "Universal",
            supportedProtocols = listOf(ProtocolType.OPENVPN),
            setupMode = SetupMode.DIRECT,
        )
        val effective = OpenVpnConfigNormalizer.buildEffectiveOvpnConfig(server, tweak)
        assertTrue(effective.contains("remote 103.55.10.20 1194"))
        assertFalse(effective.contains("ServerIP"))
        assertTrue(effective.contains("data-ciphers none:AES-256-GCM:AES-128-GCM:CHACHA20-POLY1305"))
        assertTrue(effective.contains("data-ciphers-fallback none"))
    }

    @Test
    fun openVpnConfigNormalizer_wrapsBarePemAndInjectsClientDirectives() {
        val barePem = "-----BEGIN CERTIFICATE-----MIICMTCCAZqgAwIBAgIUAaQBApMS2dYBqYPcA3Pa7cjjw7cw" +
            "DQYJKoZIhvcNAQELBQAwDzENMAsGA1UEAwwES29iWg==-----END CERTIFICATE-----"
        val server = ServerProfile(
            id = "ovpn_bare",
            name = "Bare CA",
            countryCode = "US",
            protocol = ProtocolType.OPENVPN,
            host = "vpn.example.org",
            port = 443,
            tcpPort = 443,
            sslPort = 443,
            username = "u1",
            password = "p1",
            ovpnRawContent = barePem,
        )
        val tweak = TweakProfile(
            id = "twk_ssl",
            name = "SSL",
            networkTag = "Universal",
            supportedProtocols = listOf(ProtocolType.OPENVPN),
            setupMode = SetupMode.SSL_SNI,
        )
        val effective = OpenVpnConfigNormalizer.buildEffectiveOvpnConfig(server, tweak)
        assertTrue(effective.contains("client\n"))
        assertTrue(effective.contains("dev tun\n"))
        assertTrue(effective.contains("proto tcp-client\n"))
        assertTrue(effective.contains("remote vpn.example.org 443\n"))
        assertTrue(effective.contains("<ca>\n-----BEGIN CERTIFICATE-----\n"))
        assertTrue(effective.contains("-----END CERTIFICATE-----\n</ca>"))
        assertTrue(effective.contains("auth-user-pass\n"))
    }

    @Test
    fun openVpnConfigNormalizer_rewritesUdpAndStripsIncompatibleDirectivesForHttpAndSslRelays() {
        val udpDesktopProfile = """
            client
            dev tun
            proto udp
            remote 45.77.10.20 1194
            explicit-exit-notify 1
            ncp-disable
            block-outside-dns
            user nobody
            group nogroup
            auth-user-pass pass.txt
            cipher AES-128-CBC
        """.trimIndent()
        val server = ServerProfile(
            id = "ovpn_udp",
            name = "UDP Profile",
            countryCode = "SG",
            protocol = ProtocolType.OPENVPN,
            host = "45.77.10.20",
            port = 1194,
            tcpPort = 1194,
            sslPort = 443,
            ovpnRawContent = udpDesktopProfile,
        )

        val httpTweak = TweakProfile(
            id = "twk_http",
            name = "WS Proxy",
            networkTag = "Globe",
            supportedProtocols = listOf(ProtocolType.OPENVPN),
            setupMode = SetupMode.HTTP_PAYLOAD,
            remoteProxyPort = 80,
            customPayload = "GET / HTTP/1.1[crlf]Host: [host][crlf]Upgrade: websocket[crlf][crlf]",
        )
        val httpConfig = OpenVpnConfigNormalizer.buildEffectiveOvpnConfig(server, httpTweak, localRelayPort = 41234)
        assertTrue(httpConfig.contains("proto tcp-client\n"))
        assertTrue(httpConfig.contains("remote 45.77.10.20 1194\n"))
        assertTrue(httpConfig.contains("http-proxy 127.0.0.1 41234\n"))
        assertTrue(httpConfig.contains("auth-user-pass\n"))
        assertFalse(httpConfig.contains("pass.txt"))
        assertFalse(httpConfig.contains("explicit-exit-notify"))
        assertFalse(httpConfig.contains("ncp-disable"))
        assertFalse(httpConfig.contains("block-outside-dns"))
        assertFalse(httpConfig.contains("user nobody"))

        val sslTweak = TweakProfile(
            id = "twk_ssl",
            name = "SSL SNI",
            networkTag = "Smart",
            supportedProtocols = listOf(ProtocolType.OPENVPN),
            setupMode = SetupMode.SSL_SNI,
            sniHost = "v.whatsapp.net",
        )
        val sslConfig = OpenVpnConfigNormalizer.buildEffectiveOvpnConfig(server, sslTweak, localRelayPort = 45678)
        assertTrue(sslConfig.contains("proto tcp-client\n"))
        assertTrue(sslConfig.contains("remote 45.77.10.20 443\n"))
        assertTrue(sslConfig.contains("http-proxy 127.0.0.1 45678\n"))
        assertTrue(sslConfig.contains("http-proxy-retry\n"))
        assertTrue(sslConfig.contains("connect-retry 1\n"))
        assertTrue(sslConfig.contains("connect-retry-max 4\n"))
        assertTrue(sslConfig.contains("tls-cert-profile insecure\n"))
        assertTrue(
            OpenVpnConfigNormalizer.buildEffectiveOvpnConfig(
                server.copy(allowInsecure = false),
                sslTweak,
                localRelayPort = 45678,
            ).contains("tls-cert-profile legacy\n"),
        )
        assertFalse(sslConfig.contains("http-retry-max"))

        assertEquals(
            "45.77.10.20" to 1194,
            com.example.vpn.OpenVpnTransportRelay.parseConnectTarget("CONNECT 45.77.10.20:1194 HTTP/1.0\r\n\r\n"),
        )
        assertEquals(101, com.example.vpn.OpenVpnTransportRelay.parseHttpStatusCode("HTTP/1.1 101 Switching Protocols"))
        assertEquals("10.8.0.0", com.example.vpn.OpenVpnManagementEngine.maskIpv4Network("10.8.0.5", 24))
    }

    @Test
    fun logFormatters_andRuntimeState_formatAtNetVpnLogsCorrectly() {
        assertEquals(
            "Status: 101 (Switching Protocols)",
            com.example.vpn.OpenVpnTransportRelay.formatStatusLogLine("HTTP/1.1 101 Switching Protocols"),
        )
        assertEquals(
            "Status: 100 (Continue)",
            com.example.vpn.OpenVpnTransportRelay.formatStatusLogLine("HTTP/1.1 100 Continue"),
        )
        assertEquals(
            "Control Channel: TLSv1.3, cipher TLS_AES_256_GCM_SHA384",
            OpenVpnManagementEngine.cleanMachineLogLine("1700000000.123456 1a Control Channel: TLSv1.3, cipher TLS_AES_256_GCM_SHA384"),
        )
        assertEquals(
            "TLS Handshake: peer certificate: CN=server",
            OpenVpnManagementEngine.formatOpenVpnProtocolMessage("Control Channel: peer certificate: CN=server"),
        )
        assertEquals(
            "Tunnel Options:V4,dev-type tun",
            OpenVpnManagementEngine.formatOpenVpnProtocolMessage("Local Options String (VER=V4): 'V4,dev-type tun'"),
        )
        assertEquals(
            "Sending Peer Info: IV_VER=3.12",
            OpenVpnManagementEngine.formatOpenVpnProtocolMessage("Sending Peer Info: IV_VER=3.12"),
        )
        assertEquals(
            "",
            OpenVpnManagementEngine.formatOpenVpnProtocolMessage(
                "Attempting to establish TCP connection with [AF_INET]127.0.0.1:8989 [nonblock]",
                targetPort = 443,
                viaHttpProxy = true,
            ),
        )
        assertEquals(
            "Connecting to [****************]:**** via TCPv4",
            OpenVpnManagementEngine.formatOpenVpnProtocolMessage(
                "Attempting to establish TCP connection with [AF_INET]127.0.0.1:8989 [nonblock]",
                targetPort = 443,
                viaHttpProxy = false,
            ),
        )
        assertEquals(
            "PROTOCOL OPTIONS: cipher AES-128-GCM, peer-id 4",
            OpenVpnManagementEngine.formatOpenVpnProtocolMessage("Data Channel: cipher AES-128-GCM, peer-id 4"),
        )
        assertEquals(
            "OPTIONS: 0 [route] [0.0.0.0] [0.0.0.0] [vpn_gateway] 1 [ping] [10]",
            OpenVpnManagementEngine.formatOpenVpnProtocolMessage(
                "PUSH: Received control message: 'PUSH_REPLY,route 0.0.0.0 0.0.0.0 vpn_gateway,ping 10'",
            ),
        )

        com.example.vpn.VpnRuntimeState.clearLogs()
        com.example.vpn.VpnRuntimeState.log(
            com.example.vpn.LogLevel.PROTOCOL,
            "CONNECTED",
            com.example.vpn.LogStyle.SUCCESS_GREEN,
        )
        val logged = com.example.vpn.VpnRuntimeState.logs.value.single()
        assertEquals("CONNECTED", logged.message)
        assertEquals(com.example.vpn.LogStyle.SUCCESS_GREEN, logged.style)
        assertTrue(Regex("^\\d{2}:\\d{2}:\\d{2} (AM|PM)$").matches(logged.timestamp))
    }

    @Test
    fun openVpnConfigNormalizer_supportsOpenVpnConnectMultiRemoteLegacyAndSummary() {
        val ovpnConnectProfile = """
            # OVPN_ACCESS_SERVER_PROFILE=corp-vpn.example.com
            client
            dev tun
            remote edge1.example.com 1194 udp
            remote edge2.example.com 443 tcp
            ns-cert-type server
            cipher BF-CBC
            comp-lzo
            auth-user-pass
            http-proxy 10.0.0.1 3128 proxy-creds.txt
            <ca>
            -----BEGIN CERTIFICATE-----
            MIICMTCCAZqgAwIBAgIUAaQBApMS2dYBqYPcA3Pa7cjjw7cwDQYJKoZIhvcNAQEL
            -----END CERTIFICATE-----
            </ca>
            <tls-crypt>
            -----BEGIN OpenVPN Static key V1-----
            00112233445566778899aabbccddeeff
            -----END OpenVPN Static key V1-----
            </tls-crypt>
        """.trimIndent()

        val summary = OpenVpnConfigNormalizer.summarizeProfile(ovpnConnectProfile)
        assertEquals("corp-vpn.example.com", summary.profileName)
        assertEquals(2, summary.remotes.size)
        assertEquals("edge1.example.com", summary.remotes[0].host)
        assertEquals(1194, summary.remotes[0].port)
        assertEquals("udp", summary.remotes[0].proto)
        assertEquals("edge2.example.com", summary.remotes[1].host)
        assertEquals(443, summary.remotes[1].port)
        assertEquals("tcp", summary.remotes[1].proto)
        assertTrue(summary.requiresCredentials)
        assertTrue(summary.hasCa)
        assertTrue(summary.hasTlsCrypt)
        assertEquals("BF-CBC", summary.cipher)
        assertEquals("lzo", summary.compression)

        val server = ServerProfile(
            id = "ovpn_connect",
            name = "Corp OVPN",
            countryCode = "US",
            protocol = ProtocolType.OPENVPN,
            host = "edge1.example.com",
            port = 1194,
            tcpPort = 110,
            ovpnRawContent = ovpnConnectProfile,
        )
        val directTweak = TweakProfile(
            id = "twk_direct",
            name = "Direct",
            networkTag = "Universal",
            supportedProtocols = listOf(ProtocolType.OPENVPN),
            setupMode = SetupMode.DIRECT,
        )
        val effective = OpenVpnConfigNormalizer.buildEffectiveOvpnConfig(server, directTweak)
        assertTrue(effective.contains("remote edge1.example.com 1194 udp"))
        assertTrue(effective.contains("remote edge2.example.com 443 tcp"))
        assertTrue(effective.contains("remote-cert-tls server"))
        assertFalse(effective.contains("ns-cert-type"))
        assertTrue(effective.contains("providers legacy default"))
        assertTrue(effective.contains("data-ciphers-fallback BF-CBC"))
        assertTrue(effective.contains("connect-timeout 10"))
        assertTrue(effective.contains("http-proxy 10.0.0.1 3128\n"))
        assertFalse(effective.contains("proxy-creds.txt"))

        assertTrue(OpenVpnManagementEngine.isIpv4Netmask("255.255.255.0"))
        assertFalse(OpenVpnManagementEngine.isIpv4Netmask("10.8.0.13"))
    }

    @Test
    fun payloadFormatter_supportsTrpSplitDelayRepeatersAndRotation() {
        val server = ServerProfile(
            id = "srv_trp",
            name = "OVPN Global",
            countryCode = "SG",
            protocol = ProtocolType.OPENVPN,
            host = "103.55.10.20",
            port = 443,
            tcpPort = 443,
        )
        val tweak = TweakProfile(
            id = "twk_trp",
            name = "Split Delay",
            networkTag = "Universal",
            supportedProtocols = listOf(ProtocolType.OPENVPN),
            setupMode = SetupMode.HTTP_PAYLOAD,
            customPayload = "GET / HTTP/1.1[crlf]Host: [rotate=a.example.com;b.example.com][crlf][split_delay]Upgrade: websocket[crlf*2]",
        )

        val actions1 = PayloadFormatter.formatPayloadActions(tweak.customPayload, server, tweak)
        val actions2 = PayloadFormatter.formatPayloadActions(tweak.customPayload, server, tweak)

        assertEquals(2, actions1.size)
        assertEquals(1500L, actions1[0].delayAfterMs)
        assertEquals(0L, actions1[1].delayAfterMs)
        assertTrue(String(actions1[1].bytes).endsWith("\r\n\r\n"))

        val sni1 = PayloadFormatter.resolveSniRotation("[rotate=google.com;cloudflare.com]", "fallback.com")
        val sni2 = PayloadFormatter.resolveSniRotation("[rotate=google.com;cloudflare.com]", "fallback.com")
        assertTrue(sni1 == "google.com" || sni1 == "cloudflare.com")
        assertTrue(sni2 == "google.com" || sni2 == "cloudflare.com")
        assertFalse(sni1 == sni2)
        assertFalse(String(actions1[0].bytes) == String(actions2[0].bytes))
    }

    @Test
    fun openVpnNetworkSpace_splitsDefaultRouteAroundNetGatewayExclusion() {
        val routes = OpenVpnNetworkSpace.resolvePositiveIpv4Routes(
            includedRoutes = listOf("0.0.0.0" to 0),
            excludedRoutes = listOf("103.55.10.20" to 32),
        )
        assertTrue(routes.isNotEmpty())
        assertFalse(routes.contains("0.0.0.0" to 0))
        assertFalse(routes.contains("103.55.10.20" to 32))
    }

    @Test
    fun sshTunnelEngine_formatsTrpMaskingStatusAndTunnelTypes() {
        assertEquals("***********", SshTunnelEngine.maskHost("example.com"))
        assertEquals("****", SshTunnelEngine.maskSecret("u1"))
        assertEquals("Status: HTTP/1.1 101 Switching Protocols", SshTunnelEngine.formatSshStatusLine("HTTP/1.1 101 Switching Protocols"))

        val proxyTweak = TweakProfile(
            id = "ssh_proxy",
            name = "WS Payload",
            networkTag = "Universal",
            supportedProtocols = listOf(ProtocolType.SSH),
            setupMode = SetupMode.HTTP_PAYLOAD,
        )
        assertEquals("HTTP PROXY > PAYLOAD", SshTunnelEngine.resolveSshTunnelType(proxyTweak, usesProxy = true))
        assertEquals("DIRECT > PAYLOAD", SshTunnelEngine.resolveSshTunnelType(proxyTweak, usesProxy = false))
    }

    @Test
    fun tlsVersionAndCustomProxyHelpers_applyExactTlsVersionsAndEndpoints() {
        assertEquals(
            4,
            com.example.data.model.TlsVersionOption.entries.size,
        )
        assertEquals(
            listOf("TLSv1", "TLSv1.1", "TLSv1.2", "TLSv1.3"),
            com.example.data.model.TlsVersionOption.entries.map { it.displayName },
        )

        val supported = arrayOf("TLSv1", "TLSv1.1", "TLSv1.2", "TLSv1.3")
        val defaults = arrayOf("TLSv1.2", "TLSv1.3")
        assertEquals(
            listOf("TLSv1.1"),
            com.example.vpn.OpenVpnTransportRelay.resolveEnabledTlsProtocols("TLSv1.1", supported, defaults).toList(),
        )
        assertEquals(
            listOf("TLSv1"),
            com.example.vpn.OpenVpnTransportRelay.resolveEnabledTlsProtocols("TLSv1", supported, defaults).toList(),
        )
        assertEquals(
            listOf("TLSv1.3"),
            com.example.vpn.OpenVpnTransportRelay.resolveEnabledTlsProtocols("TLSv1.3", supported, defaults).toList(),
        )

        assertEquals(
            "10.0.0.1" to 8080,
            com.example.vpn.OpenVpnTransportRelay.resolveCustomProxyEndpoint("10.0.0.1:8080", "fallback.net", 80, 443),
        )
        assertEquals(
            "sg.example.com" to 443,
            com.example.vpn.OpenVpnTransportRelay.resolveCustomProxyEndpoint("[host]:443", "sg.example.com", 80, 80),
        )
    }

    @Test
    fun v2rayTweakMode_detectsV2rayAndSslModesAndMapsVersions() {
        val v2rayTweak = TweakProfile(
            id = "twk_v2ray",
            name = "My VLESS WS",
            networkTag = "Custom",
            tunnelType = "V2ray",
            supportedProtocols = listOf(ProtocolType.V2RAY),
            setupMode = SetupMode.V2RAY_SNI_OVERRIDE,
            targetProtocol = ProtocolType.V2RAY,
            isCustom = true,
            v2rayUseUri = false,
            v2rayProtocol = "vless",
            v2rayUuid = "11111111-2222-3333-4444-555555555555",
            v2rayNetwork = "Websocket",
            v2rayTlsEnabled = true,
            tlsVersion = "TLSv1.3",
            v2rayAddress = "cdn.example.com",
            v2rayPort = 443,
            wsHost = "ws.example.com",
            wsPath = "/vless",
            sniHost = "sni.example.com",
        )
        assertTrue(v2rayTweak.isV2rayTweak())
        assertTrue(v2rayTweak.isSslMode())
        assertEquals("1.3", com.example.data.model.TlsVersionOption.fromString(v2rayTweak.tlsVersion).xrayVersion)
        assertEquals("1.1", com.example.data.model.TlsVersionOption.fromString("TLSv1.1").xrayVersion)
        assertEquals(
            com.example.data.model.V2rayProtocolOption.TROJAN,
            com.example.data.model.V2rayProtocolOption.fromString("trojan"),
        )

        val nonTlsV2ray = v2rayTweak.copy(v2rayTlsEnabled = false)
        assertTrue(nonTlsV2ray.isV2rayTweak())
        assertFalse(nonTlsV2ray.isSslMode())
    }

    @Test
    fun payloadFormatter_expandsSniTokenWhenSniIsHostPlaceholder() {
        val server = ServerProfile(
            id = "srv_sni",
            name = "SSH Node",
            countryCode = "SG",
            protocol = ProtocolType.SSH,
            host = "edge.example.com",
            port = 443,
            sslPort = 443,
        )
        val tweak = TweakProfile(
            id = "twk_sni",
            name = "SSL Payload",
            networkTag = "Universal",
            supportedProtocols = listOf(ProtocolType.SSH),
            setupMode = SetupMode.SSL_PAYLOAD,
            sniHost = "[host]",
            tlsVersion = "TLSv1.2",
            customPayload = "GET wss://[sni]/ HTTP/1.1[crlf]Host: [host][crlf][crlf]",
        )
        val rendered = String(PayloadFormatter.formatPayloadSegments(tweak.customPayload, server, tweak).single())
        assertTrue(rendered.contains("GET wss://edge.example.com/ HTTP/1.1"))
        assertFalse(rendered.contains("[sni]"))
    }

    @Test
    fun openVpnTransportRelay_detectsPlainTextErrorStreamsThatCauseBadEncapsulatedLength() {
        assertTrue(
            com.example.vpn.OpenVpnTransportRelay.looksLikeUnexpectedPlainTextStream(
                "Invalid HTTP request".toByteArray(Charsets.ISO_8859_1),
            ),
        )
        assertTrue(
            com.example.vpn.OpenVpnTransportRelay.looksLikeUnexpectedPlainTextStream(
                "HTTP/1.1 400 Bad Request\r\n\r\n".toByteArray(Charsets.ISO_8859_1),
            ),
        )
        assertTrue(
            com.example.vpn.OpenVpnTransportRelay.startsWithHttpResponse(
                "HTTP/1.1 101 Switching Protocols\r\n\r\n".toByteArray(Charsets.ISO_8859_1),
            ),
        )
        assertFalse(
            com.example.vpn.OpenVpnTransportRelay.looksLikeUnexpectedPlainTextStream(
                byteArrayOf(0x00, 0x2A, 0x38, 0x01, 0x10, 0x20),
            ),
        )
        assertFalse(
            com.example.vpn.OpenVpnTransportRelay.startsWithHttpResponse(
                byteArrayOf(0x00, 0x2A, 0x38, 0x01, 0x10, 0x20),
            ),
        )
    }

    @Test
    fun vpnRuntimeState_masksSniHostAndPayloadInLogs() {
        com.example.vpn.VpnRuntimeState.clearLogs()
        com.example.vpn.VpnRuntimeState.setSensitiveTerms(
            listOf(
                "secret-sni.example.net",
                "GET /ws-secret HTTP/1.1[crlf]Host: [host][crlf][crlf]",
            ),
        )
        try {
            com.example.vpn.VpnRuntimeState.log(
                com.example.vpn.LogLevel.PROTOCOL,
                "SNI: secret-sni.example.net | Payload: GET /ws-secret HTTP/1.1[crlf]Host: [host][crlf][crlf]",
            )
            val entry = com.example.vpn.VpnRuntimeState.logs.value.single()
            assertFalse(entry.message.contains("secret-sni.example.net"))
            assertFalse(entry.message.contains("ws-secret"))
            assertTrue(entry.message.contains("******"))
        } finally {
            com.example.vpn.VpnRuntimeState.clearSensitiveTerms()
        }
    }

    @Test
    fun openVpnConfigNormalizer_stripsFragmentAndMtuDiscOverTcpRelay() {
        val raw = """
            client
            dev tun
            proto udp
            remote 45.77.10.20 1194
            fragment 1300
            mtu-disc yes
            auth-user-pass
        """.trimIndent()
        val server = ServerProfile(
            id = "ovpn_frag",
            name = "Frag Node",
            countryCode = "SG",
            protocol = ProtocolType.OPENVPN,
            host = "45.77.10.20",
            port = 1194,
            tcpPort = 443,
            ovpnRawContent = raw,
        )
        val tweak = TweakProfile(
            id = "twk_http_frag",
            name = "HTTP Payload",
            networkTag = "Universal",
            supportedProtocols = listOf(ProtocolType.OPENVPN),
            setupMode = SetupMode.HTTP_PAYLOAD,
            customPayload = "GET / HTTP/1.1[crlf]Host: [host][crlf][crlf]",
        )
        val effective = OpenVpnConfigNormalizer.buildEffectiveOvpnConfig(server, tweak, localRelayPort = 41234)
        assertFalse(effective.contains("fragment"))
        assertFalse(effective.contains("mtu-disc"))
        assertTrue(effective.contains("proto tcp-client"))
    }

    @Test
    fun tweakProfile_compatibleProtocols_filtersStrictlyPerProtocol() {
        val ovpnTweak = TweakProfile(
            id = "t_ovpn",
            name = "1.3 SSL",
            networkTag = "Universal",
            supportedProtocols = listOf(ProtocolType.OPENVPN),
            targetProtocol = ProtocolType.OPENVPN,
            setupMode = SetupMode.SSL_SNI,
        )
        assertEquals(setOf(ProtocolType.OPENVPN), ovpnTweak.compatibleProtocols())

        val sshTweak = TweakProfile(
            id = "t_ssh",
            name = "SSH WS",
            networkTag = "Universal",
            supportedProtocols = listOf(ProtocolType.SSH),
            targetProtocol = ProtocolType.SSH,
            setupMode = SetupMode.HTTP_PAYLOAD,
        )
        assertEquals(setOf(ProtocolType.SSH), sshTweak.compatibleProtocols())

        val hy2Tweak = TweakProfile(
            id = "t_hy2",
            name = "UDP Hysteria",
            networkTag = "Universal",
            supportedProtocols = listOf(ProtocolType.HYSTERIA2),
            targetProtocol = ProtocolType.HYSTERIA2,
            setupMode = SetupMode.HYSTERIA_OBFS,
        )
        assertEquals(setOf(ProtocolType.HYSTERIA2), hy2Tweak.compatibleProtocols())

        val dnsttTweak = TweakProfile(
            id = "t_dnstt",
            name = "SlowDNS",
            networkTag = "Universal",
            supportedProtocols = listOf(ProtocolType.DNSTT),
            targetProtocol = ProtocolType.DNSTT,
            setupMode = SetupMode.DNSTT_UDP,
        )
        assertEquals(setOf(ProtocolType.DNSTT), dnsttTweak.compatibleProtocols())

        val v2rayTweak = TweakProfile(
            id = "t_v2",
            name = "V2Ray VLESS",
            networkTag = "Custom",
            tunnelType = "V2ray",
            supportedProtocols = listOf(ProtocolType.V2RAY),
            targetProtocol = ProtocolType.V2RAY,
            setupMode = SetupMode.V2RAY_SNI_OVERRIDE,
        )
        assertEquals(setOf(ProtocolType.V2RAY), v2rayTweak.compatibleProtocols())
    }

    @Test
    fun openVpnConfigNormalizer_injectsNobindStripsLocalPortsAndPreservesSslPayloadBackendPort() {
        val raw = """
            client
            dev tun
            proto tcp
            remote 45.77.10.20 1194
            lport 1194
            local 192.168.1.10
            fast-io
            <http-proxy-user-pass>
            proxyuser
            proxypass
            </http-proxy-user-pass>
            auth-user-pass
        """.trimIndent()
        val server = ServerProfile(
            id = "ovpn_ports",
            name = "OVPN Port Node",
            countryCode = "SG",
            protocol = ProtocolType.OPENVPN,
            host = "45.77.10.20",
            port = 1194,
            tcpPort = 1194,
            sslPort = 443,
            ovpnRawContent = raw,
        )

        val sslSniTweak = TweakProfile(
            id = "twk_sni",
            name = "SSL SNI",
            networkTag = "Universal",
            supportedProtocols = listOf(ProtocolType.OPENVPN),
            setupMode = SetupMode.SSL_SNI,
            sniHost = "cdn.example.com",
        )
        val sniEffective = OpenVpnConfigNormalizer.buildEffectiveOvpnConfig(server, sslSniTweak, localRelayPort = 8989)
        assertTrue(sniEffective.contains("nobind\n"))
        assertTrue(sniEffective.contains("persist-key\n"))
        assertFalse(sniEffective.contains("lport"))
        assertFalse(sniEffective.contains("local 192.168.1.10"))
        assertFalse(sniEffective.contains("fast-io"))
        assertFalse(sniEffective.contains("<http-proxy-user-pass>"))
        assertFalse(sniEffective.contains("proxyuser"))
        assertTrue(sniEffective.contains("remote 45.77.10.20 443\n"))

        val sslPayloadTweak = TweakProfile(
            id = "twk_ssl_payload",
            name = "SSL Payload",
            networkTag = "Universal",
            supportedProtocols = listOf(ProtocolType.OPENVPN),
            setupMode = SetupMode.SSL_PAYLOAD,
            remoteProxyPort = 443,
            customPayload = "GET /ws HTTP/1.1[crlf]Host: [host][crlf]Upgrade: websocket[crlf][crlf]",
        )
        val sslPayloadEffective = OpenVpnConfigNormalizer.buildEffectiveOvpnConfig(server, sslPayloadTweak, localRelayPort = 8989)
        assertTrue(sslPayloadEffective.contains("remote 45.77.10.20 1194\n"))
        assertFalse(sslPayloadEffective.contains("remote 45.77.10.20 443\n"))

        val httpPayloadTweak = TweakProfile(
            id = "twk_http_payload",
            name = "HTTP Payload",
            networkTag = "Universal",
            supportedProtocols = listOf(ProtocolType.OPENVPN),
            setupMode = SetupMode.HTTP_PAYLOAD,
            remoteProxyPort = 8080,
            customPayload = "CONNECT [host_port] HTTP/1.1[crlf][crlf]",
        )
        val httpEffective = OpenVpnConfigNormalizer.buildEffectiveOvpnConfig(server, httpPayloadTweak, localRelayPort = 8989)
        assertTrue(httpEffective.contains("remote 45.77.10.20 1194\n"))
    }

    @Test
    fun openVpnTransportRelay_detectsHttpPayloadAndSshBannerMismatch() {
        assertTrue(
            com.example.vpn.OpenVpnTransportRelay.payloadStartsLikeHttpRequest(
                "GET wss://cdn.example.com/ HTTP/1.1[crlf]Host: [host][crlf][crlf]",
            ),
        )
        assertFalse(
            com.example.vpn.OpenVpnTransportRelay.payloadStartsLikeHttpRequest(
                "\u0000\u0010raw-binary-prefix",
            ),
        )
        assertTrue(
            com.example.vpn.OpenVpnTransportRelay.looksLikeUnexpectedPlainTextStream(
                "SSH-2.0-OpenSSH_9.2p1 Debian-2+deb12u10\r\n".toByteArray(Charsets.ISO_8859_1),
            ),
        )
        assertEquals("****", com.example.vpn.OpenVpnTransportRelay.maskPort(443))
        assertEquals("****", SshTunnelEngine.maskPort(8080))
    }

    @Test
    fun multiHostServerProfile_parsesCandidatesAndOverridesOpenVpnRemote() {
        val multi = ServerProfile(
            id = "srv_multi",
            name = "Failover Node",
            countryCode = "SG",
            protocol = ProtocolType.OPENVPN,
            host = "server1.example.com:1194~server2.example.com:8443",
            port = 443,
            tcpPort = 443,
            ovpnRawContent = """
                client
                dev tun
                proto tcp
                remote original.example.org 443
                auth-user-pass
            """.trimIndent(),
        )
        assertTrue(multi.hasMultipleHosts())
        val parsed = multi.parseHostCandidates()
        assertEquals(2, parsed.size)
        assertEquals("server1.example.com" to 1194, parsed[0])
        assertEquals("server2.example.com" to 8443, parsed[1])

        val first = multi.withSelectedHostCandidate(0)
        val second = multi.withSelectedHostCandidate(1)
        assertEquals("server1.example.com", first.host)
        assertEquals(1194, first.tcpPort)
        assertEquals("server2.example.com", second.host)
        assertEquals(8443, second.tcpPort)

        val directTweak = TweakProfile(
            id = "twk_ovpn_direct",
            name = "Direct",
            networkTag = "Universal",
            supportedProtocols = listOf(ProtocolType.OPENVPN),
            setupMode = SetupMode.DIRECT,
        )
        val cfg1 = OpenVpnConfigNormalizer.buildEffectiveOvpnConfig(first, directTweak, forceTargetHost = true)
        val cfg2 = OpenVpnConfigNormalizer.buildEffectiveOvpnConfig(second, directTweak, forceTargetHost = true)
        assertTrue(cfg1.contains("remote server1.example.com 443"))
        assertTrue(cfg2.contains("remote server2.example.com 443"))
        assertFalse(cfg1.contains("original.example.org"))
        assertFalse(cfg2.contains("original.example.org"))
    }

    @Test
    fun vpnRuntimeState_masksServerIpProxyPortCredsSniAndPayloadWithoutCorruptingProtocols() {
        com.example.vpn.VpnRuntimeState.clearLogs()
        com.example.vpn.VpnRuntimeState.setSensitiveTerms(
            terms = listOf(
                "server1.secret.net~203.0.113.55",
                "proxy.secret.net:8080",
                "sni.hidden.com",
                "GET /secret-path HTTP/1.1[crlf]Host: [host][crlf][crlf]",
            ),
            ports = listOf(8080, 443, 80),
            credentials = listOf("myuser99", "SuperPass!42"),
        )
        com.example.vpn.VpnRuntimeState.addSensitiveTerms(listOf("198.51.100.77"))
        try {
            com.example.vpn.VpnRuntimeState.log(
                com.example.vpn.LogLevel.PROTOCOL,
                "Connecting server1.secret.net:443 (203.0.113.55) / 198.51.100.77 via Proxy Port 8080 proxy.secret.net:8080 | SNI sni.hidden.com | User myuser99 Pass SuperPass!42 | Payload GET /secret-path HTTP/1.1",
            )
            com.example.vpn.VpnRuntimeState.log(
                com.example.vpn.LogLevel.PROTOCOL,
                "Enabled Protocols: TLSv1.2 | HTTP/1.1 200 OK | 127.0.0.1:8080",
            )
            val logs = com.example.vpn.VpnRuntimeState.logs.value
            val masked = logs[0].message
            assertFalse(masked.contains("server1.secret.net"))
            assertFalse(masked.contains("203.0.113.55"))
            assertFalse(masked.contains("198.51.100.77"))
            assertFalse(masked.contains("proxy.secret.net"))
            assertFalse(masked.contains("8080"))
            assertFalse(masked.contains(":443"))
            assertFalse(masked.contains("sni.hidden.com"))
            assertFalse(masked.contains("myuser99"))
            assertFalse(masked.contains("SuperPass!42"))
            assertFalse(masked.contains("/secret-path"))

            val protocolMsg = logs[1].message
            assertTrue(protocolMsg.contains("TLSv1.2"))
            assertTrue(protocolMsg.contains("HTTP/1.1 200 OK"))
            assertTrue(protocolMsg.contains("127.0.0.1:8080"))
        } finally {
            com.example.vpn.VpnRuntimeState.clearSensitiveTerms()
        }
    }

    @Test
    fun splitCdnAclPayload_andAutoReplaceHeader_processChainedResponsesCleanly() {
        val server = ServerProfile(
            id = "srv_cdn_split",
            name = "WS Failover",
            countryCode = "SG",
            protocol = ProtocolType.SSH,
            host = "sg1.vps.example.com:443~sg2.vps.example.com:443",
            port = 443,
            tcpPort = 443,
        )
        val payload = "GET /cdn-cgi HTTP/1.1 [lf]Host: video.pscp.tv[lf][lf][split]ACL / HTTP/1.1 [lf]Host: [rlb][crlf]Connection:[lf]Upgrade: Websocket[lf][lf]"
        val tweak = TweakProfile(
            id = "twk_cdn_split",
            name = "CDN Split WS",
            networkTag = "Universal",
            supportedProtocols = listOf(ProtocolType.SSH, ProtocolType.OPENVPN),
            setupMode = SetupMode.HTTP_PAYLOAD,
            autoReplaceHeader = true,
            customPayload = payload,
        )

        val segments = PayloadFormatter.formatPayloadActions(payload, server, tweak)
        assertEquals(2, segments.size)
        assertEquals("GET /cdn-cgi HTTP/1.1 \nHost: video.pscp.tv\n\n", String(segments[0].bytes, Charsets.ISO_8859_1))
        assertEquals(
            "ACL / HTTP/1.1 \nHost: sg1.vps.example.com\r\nConnection:\nUpgrade: Websocket\n\n",
            String(segments[1].bytes, Charsets.ISO_8859_1),
        )
        assertTrue(com.example.vpn.OpenVpnTransportRelay.payloadStartsLikeHttpRequest(payload))

        // Upstream sends 301 with Content-Length body for GET /cdn-cgi, then 101 Switching Protocols for ACL /, then SSH banner
        val body1 = "<html>301</html>" // 16 bytes
        val wireBytes = (
            "HTTP/1.1 301 Moved Permanently\r\nContent-Length: ${body1.length}\r\n\r\n" +
                body1 +
                "HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n\r\n" +
                "SSH-2.0-OpenSSH_9.2p1\r\n"
            ).toByteArray(Charsets.ISO_8859_1)

        val res = com.example.vpn.OpenVpnTransportRelay.processUpstreamHttpHandshake(
            socket = null,
            input = java.io.ByteArrayInputStream(wireBytes),
            splitSegmentsSent = segments.size,
            autoReplaceHeader = true,
            stopOnSshBanner = true,
        )
        assertTrue(res.sawHttpResponse)
        assertTrue(res.accepted)
        assertTrue(res.autoReplaced)
        assertEquals(2, res.statusLines.size)
        assertEquals("HTTP/1.1 301 Moved Permanently", res.statusLines[0])
        assertEquals("HTTP/1.1 101 Switching Protocols", res.statusLines[1])
        assertEquals("SSH-2.0-OpenSSH_9.2p1\r\n", String(res.trailingBytes, Charsets.ISO_8859_1))

        // When autoReplaceHeader is false, a standalone 400 Bad Request is rejected; when true, it is auto-replaced
        val errWire = "HTTP/1.1 400 Bad Request\r\nContent-Length: 10\r\n\r\n0123456789".toByteArray(Charsets.ISO_8859_1)
        val strictRes = com.example.vpn.OpenVpnTransportRelay.processUpstreamHttpHandshake(
            socket = null,
            input = java.io.ByteArrayInputStream(errWire),
            splitSegmentsSent = 1,
            autoReplaceHeader = false,
        )
        assertFalse(strictRes.accepted)
        assertFalse(strictRes.autoReplaced)

        val replacedRes = com.example.vpn.OpenVpnTransportRelay.processUpstreamHttpHandshake(
            socket = null,
            input = java.io.ByteArrayInputStream(errWire),
            splitSegmentsSent = 1,
            autoReplaceHeader = true,
        )
        assertTrue(replacedRes.accepted)
        assertTrue(replacedRes.autoReplaced)
        assertEquals(0, replacedRes.trailingBytes.size)
    }

    @Test
    fun udpHysteriaEngine_parsesEndpointsAndResolvesIpv4Addresses() {
        assertEquals(
            "hy2.example.com" to "20000-50000",
            com.example.vpn.UdpHysteriaEngine.parseEndpointParts("hy2.example.com:20000-50000", 443),
        )
        assertEquals(
            "2001:db8::1" to "443",
            com.example.vpn.UdpHysteriaEngine.parseEndpointParts("[2001:db8::1]:443", 8443),
        )
        assertEquals(
            "203.0.113.44",
            com.example.vpn.UdpHysteriaEngine.resolveServerIpv4("203.0.113.44"),
        )
        val ipv6 = java.net.InetAddress.getByName("2001:db8::1")
        val ipv4 = java.net.InetAddress.getByName("198.51.100.77")
        val picked = com.example.vpn.UdpHysteriaEngine.resolveFirstIpv4Address(arrayOf(ipv6, ipv4))
        assertEquals("198.51.100.77", picked?.hostAddress)

        val tempDir = createTempDirectory("udpconfig_test").toFile()
        try {
            val first = com.example.vpn.UdpHysteriaEngine.writeUdpConfigFile(tempDir, "{\"a\":1}")
            assertTrue(first.exists())
            assertEquals("udpconfig.json", first.name)
            assertEquals("{\"a\":1}", first.readText())
            val second = com.example.vpn.UdpHysteriaEngine.writeUdpConfigFile(tempDir, "{\"a\":2}")
            assertEquals("{\"a\":2}", second.readText())
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun udpHysteriaEngine_classifiesReferenceStatusAndErrorLines() {
        assertEquals(
            com.example.vpn.UdpHysteriaEngine.HysteriaLogEvent.Connected,
            com.example.vpn.UdpHysteriaEngine.classifyHysteriaLogLine("INFO connected to server"),
        )
        assertEquals(
            com.example.vpn.UdpHysteriaEngine.HysteriaLogEvent.Connected,
            com.example.vpn.UdpHysteriaEngine.classifyHysteriaLogLine("SOCKS5 server listening on 127.0.0.1:10808"),
        )
        assertEquals(
            com.example.vpn.UdpHysteriaEngine.HysteriaLogEvent.UdpRunning,
            com.example.vpn.UdpHysteriaEngine.classifyHysteriaLogLine("UDP running"),
        )
        assertEquals(
            com.example.vpn.UdpHysteriaEngine.HysteriaLogEvent.AuthError,
            com.example.vpn.UdpHysteriaEngine.classifyHysteriaLogLine("failed to connect: authentication failed"),
        )
        assertEquals(
            com.example.vpn.UdpHysteriaEngine.HysteriaLogEvent.AuthError,
            com.example.vpn.UdpHysteriaEngine.classifyHysteriaLogLine("auth error"),
        )
        assertEquals(
            com.example.vpn.UdpHysteriaEngine.HysteriaLogEvent.Reconnecting,
            com.example.vpn.UdpHysteriaEngine.classifyHysteriaLogLine("reconnecting..."),
        )
        assertEquals(
            com.example.vpn.UdpHysteriaEngine.HysteriaLogEvent.NetworkUnreachable,
            com.example.vpn.UdpHysteriaEngine.classifyHysteriaLogLine("connect: network is unreachable"),
        )
        assertTrue(
            com.example.vpn.UdpHysteriaEngine.classifyHysteriaLogLine("exiting")
                is com.example.vpn.UdpHysteriaEngine.HysteriaLogEvent.FatalError,
        )
        assertTrue(
            com.example.vpn.UdpHysteriaEngine.classifyHysteriaLogLine("unknown command \"foo\"")
                is com.example.vpn.UdpHysteriaEngine.HysteriaLogEvent.FatalError,
        )
    }

    @Test
    fun serverProfile_andUdpHysteriaEngine_parsePortRangesAndEnDashAndUdpPreset() {
        val hy2Hyphen = ServerProfile(
            id = "srv_hy2_hyphen",
            name = "UDP TEST HYSTERIA",
            countryCode = "SG",
            protocol = ProtocolType.HYSTERIA2,
            host = "fudp1.focusapps.site:20000-50000",
            port = 443,
            udpPort = 443,
            portHoppingRange = "",
        )
        val detailedHyphen = hy2Hyphen.parseHostCandidatesDetailed()
        assertEquals(1, detailedHyphen.size)
        assertEquals("fudp1.focusapps.site", detailedHyphen[0].host)
        assertEquals(20000, detailedHyphen[0].port)
        assertEquals("20000-50000", detailedHyphen[0].portRange)

        val selectedHyphen = hy2Hyphen.withSelectedHostCandidate(0)
        assertEquals("fudp1.focusapps.site", selectedHyphen.host)
        assertEquals(20000, selectedHyphen.udpPort)
        assertEquals(20000, selectedHyphen.port)
        assertEquals("20000-50000", selectedHyphen.portHoppingRange)

        val hy2EnDash = hy2Hyphen.copy(host = "fudp1.focusapps.site:20000\u201350000")
        val selectedEnDash = hy2EnDash.withSelectedHostCandidate(0)
        assertEquals("fudp1.focusapps.site", selectedEnDash.host)
        assertEquals(20000, selectedEnDash.udpPort)
        assertEquals("20000-50000", selectedEnDash.portHoppingRange)

        val multiRange = hy2Hyphen.copy(host = "f1.example.com:20000-30000~f2.example.com:40000-50000")
        val detailedMulti = multiRange.parseHostCandidatesDetailed()
        assertEquals(2, detailedMulti.size)
        assertEquals("f1.example.com", detailedMulti[0].host)
        assertEquals("20000-30000", detailedMulti[0].portRange)
        assertEquals("f2.example.com", detailedMulti[1].host)
        assertEquals("40000-50000", detailedMulti[1].portRange)

        assertEquals(
            "fudp1.focusapps.site" to "20000-50000",
            com.example.vpn.UdpHysteriaEngine.parseEndpointParts("fudp1.focusapps.site:20000\u201350000", 443),
        )

        val udpPreset = TweakProfile(
            id = "twk_udp_preset",
            name = "UDP Fast 2/4",
            networkTag = "Universal",
            supportedProtocols = listOf(ProtocolType.HYSTERIA2),
            setupMode = SetupMode.HYSTERIA_OBFS,
            targetProtocol = ProtocolType.HYSTERIA2,
            udpUpMbps = 2,
            udpDownMbps = 4,
            udpRecvWindowConn = 196608L,
            isCustom = true,
        )
        assertEquals(2, udpPreset.udpUpMbps)
        assertEquals(4, udpPreset.udpDownMbps)
        assertEquals(196608L, udpPreset.udpRecvWindowConn)
        assertEquals(setOf(ProtocolType.HYSTERIA2), udpPreset.compatibleProtocols())
    }
}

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
            val abis = listOf("arm64-v8a", "x86_64")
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
        assertEquals(
            com.example.vpn.UdpHysteriaEngine.HysteriaLogEvent.Connected,
            com.example.vpn.UdpHysteriaEngine.classifyHysteriaLogLine("SOCKS5 server up and running"),
        )
        assertEquals(
            com.example.vpn.UdpHysteriaEngine.HysteriaLogEvent.Connected,
            com.example.vpn.UdpHysteriaEngine.classifyHysteriaLogLine("Client connected"),
        )
        assertEquals(
            com.example.vpn.UdpHysteriaEngine.HysteriaLogEvent.Reconnecting,
            com.example.vpn.UdpHysteriaEngine.classifyHysteriaLogLine("Connection to server lost, reconnecting..."),
        )
        assertTrue(
            com.example.vpn.UdpHysteriaEngine.classifyHysteriaLogLine("Out of retries, exiting...")
                is com.example.vpn.UdpHysteriaEngine.HysteriaLogEvent.FatalError,
        )
        assertTrue(
            com.example.vpn.UdpHysteriaEngine.classifyHysteriaLogLine("exiting")
                is com.example.vpn.UdpHysteriaEngine.HysteriaLogEvent.FatalError,
        )
        assertTrue(
            com.example.vpn.UdpHysteriaEngine.classifyHysteriaLogLine("unknown command \"foo\"")
                is com.example.vpn.UdpHysteriaEngine.HysteriaLogEvent.FatalError,
        )
        assertTrue(
            com.example.vpn.UdpHysteriaEngine.classifyHysteriaLogLine("unknown flag: --bad")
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

    @Test
    fun configRepository_fieldMaps_roundTripAllServerPayloadAndPreferenceFields() {
        val server = ServerProfile(
            id = "srv_prefs_1",
            name = "SG Multi",
            countryCode = "SG",
            isAutoSelect = false,
            isCustom = true,
            protocol = ProtocolType.HYSTERIA2,
            serverType = "UDP TEST",
            host = "fudp1.example.com:20000-50000~fudp2.example.com:20000-50000",
            port = 20000,
            tcpPort = 443,
            udpPort = 20000,
            sslPort = 8443,
            username = "user1",
            password = "pass1",
            ovpnRawContent = "client\ndev tun",
            dnsResolver = "1.1.1.1",
            dohUrl = "https://dns.google/dns-query",
            nameserverDomain = "ns.example.com",
            publicKey = "abcdef123456",
            portHoppingRange = "20000-50000",
            hopIntervalSeconds = 45,
            obfsPassword = "obfs!",
            upMbps = 12,
            downMbps = 34,
            allowInsecure = false,
            fastOpen = true,
            disableMtuDiscovery = true,
            udpConfigJson = "{\"up_mbps\":12}",
            v2rayRawUri = "vless://uuid@host:443",
            v2rayFullJson = "{\"outbounds\":[]}",
        )
        val serverMap = com.example.data.repository.ConfigRepository.serverFieldsToMap(server)
        assertEquals(com.example.data.repository.ConfigRepository.SERVER_FIELD_KEYS.toSet(), serverMap.keys)
        assertEquals(server, com.example.data.repository.ConfigRepository.serverFromFieldMap(serverMap))

        val defaultServer = com.example.data.repository.ConfigRepository.serverFromFieldMap(emptyMap())
        assertEquals(ProtocolType.HYSTERIA2, defaultServer.protocol)
        assertEquals("UN", defaultServer.countryCode)
        assertEquals("8.8.8.8", defaultServer.dnsResolver)
        assertEquals(30, defaultServer.hopIntervalSeconds)
        assertTrue(defaultServer.allowInsecure)

        val tweak = TweakProfile(
            id = "twk_prefs_1",
            name = "UDP Fast 2/4",
            networkTag = "Universal",
            tweakInfo = "Low latency UDP",
            tunnelType = "UDP Hysteria",
            serverNeed = "Normal Server",
            useDefaultProxy = true,
            targetProtocol = ProtocolType.HYSTERIA2,
            supportedProtocols = listOf(ProtocolType.HYSTERIA2, ProtocolType.SSH),
            isCustom = true,
            setupMode = SetupMode.HYSTERIA_OBFS,
            autoReplaceHeader = false,
            customPayload = "GET / HTTP/1.1[crlf]Host: [host][crlf][crlf]",
            remoteProxyHost = "proxy.example.com",
            remoteProxyPort = 8080,
            sniHost = "cdn.example.com",
            tlsVersion = "TLSv1.3",
            wsPath = "/ws",
            wsHost = "ws.example.com",
            v2rayUseUri = true,
            v2rayUri = "vless://id@edge:443",
            v2rayProtocol = "trojan",
            v2rayUuid = "11111111-2222-3333-4444-555555555555",
            v2rayNetwork = "gRPC",
            v2rayTlsEnabled = false,
            v2rayAddress = "edge.example.com",
            v2rayPort = 8443,
            bugDns = "1.0.0.1",
            udpUpMbps = 2,
            udpDownMbps = 4,
            udpRecvWindowConn = 196608L,
        )
        val tweakMap = com.example.data.repository.ConfigRepository.tweakFieldsToMap(tweak)
        assertEquals(com.example.data.repository.ConfigRepository.TWEAK_FIELD_KEYS.toSet(), tweakMap.keys)
        assertEquals(tweak, com.example.data.repository.ConfigRepository.tweakFromFieldMap(tweakMap))

        val legacyNegativeUdp = com.example.data.repository.ConfigRepository.tweakFromFieldMap(
            mapOf("udpUpMbps" to "-1", "udpDownMbps" to "-1", "udpRecvWindowConn" to "-1"),
        )
        assertNull(legacyNegativeUdp.udpUpMbps)
        assertNull(legacyNegativeUdp.udpDownMbps)
        assertNull(legacyNegativeUdp.udpRecvWindowConn)
        assertEquals(ProtocolType.entries, legacyNegativeUdp.supportedProtocols)
        assertEquals(SetupMode.DIRECT, legacyNegativeUdp.setupMode)

        val prefs = com.example.data.repository.AppPreferences(
            selectedServerId = "srv_prefs_1",
            selectedTweakId = "twk_prefs_1",
            configVersion = "6.21",
            remainingMillis = 123_456L,
            customDnsPrimary = "9.9.9.9",
            customDnsSecondary = "1.0.0.1",
            udpForwardingEnabled = false,
            wakeLockEnabled = false,
            splitTunnelDisallowedPackages = setOf("com.example.a", "com.example.b"),
            v2rayMuxEnabled = true,
            v2rayMuxConcurrency = 16,
            v2raySniffingEnabled = false,
            v2rayAllowInsecure = true,
            v2rayLocalSocksPort = 10999,
            v2rayRoutingMode = com.example.data.repository.V2rayRoutingMode.GLOBAL,
            v2rayDomainStrategy = "AsIs",
        )
        val prefsMap = com.example.data.repository.ConfigRepository.preferencesFieldsToMap(prefs)
        assertEquals(com.example.data.repository.ConfigRepository.PREF_FIELD_KEYS.toSet(), prefsMap.keys)
        assertEquals(prefs, com.example.data.repository.ConfigRepository.preferencesFromFieldMap(prefsMap))
    }

    @Test
    fun separatedVpnServices_and64BitElf16KbAlignment_matchSpec() {
        assertEquals(
            com.example.vpn.OpenVpnService::class.java,
            com.example.vpn.AtNetVpnService.serviceClassFor(ProtocolType.OPENVPN),
        )
        assertEquals(
            com.example.vpn.SshVpnService::class.java,
            com.example.vpn.AtNetVpnService.serviceClassFor(ProtocolType.SSH),
        )
        assertEquals(
            com.example.vpn.DnsttVpnService::class.java,
            com.example.vpn.AtNetVpnService.serviceClassFor(ProtocolType.DNSTT),
        )
        assertEquals(
            com.example.vpn.UdpHysteriaVpnService::class.java,
            com.example.vpn.AtNetVpnService.serviceClassFor(ProtocolType.HYSTERIA2),
        )
        assertEquals(
            com.example.vpn.V2rayVpnService::class.java,
            com.example.vpn.AtNetVpnService.serviceClassFor(ProtocolType.V2RAY),
        )

        val jniRoot = File("src/main/jniLibs").takeIf { it.exists() }
            ?: File("app/src/main/jniLibs")
        val alignedLibs = listOf(
            "arm64-v8a/libhev-socks5-tunnel.so",
            "arm64-v8a/libhysteria.so",
            "arm64-v8a/libopenvpn.so",
            "arm64-v8a/libovpnexec.so",
            "x86_64/libdnstt.so",
            "x86_64/libhev-socks5-tunnel.so",
            "x86_64/libopenvpn.so",
            "x86_64/libovpnexec.so",
        )
        for (rel in alignedLibs) {
            val f = File(jniRoot, rel)
            assertTrue("Missing $rel", f.exists())
            assertEquals("Expected 16KB ELF alignment for $rel", true, NativeBinaryLocator.isElf16KbAligned(f))
        }
        // arm64-v8a/libdnstt.so and replaced x86_64/libhysteria.so currently have overlapping 16KB pages
        assertEquals(false, NativeBinaryLocator.isElf16KbAligned(File(jniRoot, "arm64-v8a/libdnstt.so")))
        assertEquals(false, NativeBinaryLocator.isElf16KbAligned(File(jniRoot, "x86_64/libhysteria.so")))
    }

    @Test
    fun udpConfigValidator_validatesUserHysteriaJsonSetupAndEdgeCases() {
        val placeholderJson = """
            {
              "server": "serverip:port",
              "obfs": "",
              "auth_str": "username:password",
              "up_mbps": 1,
              "down_mbps": 2,
              "retry": 3,
              "retry_interval": 1,
              "socks5": {
                "listen": "127.0.0.1:1080"
              },
              "http": {
                "listen": "127.0.0.1:8989"
              },
              "insecure": true,
              "ca": "",
              "recv_window_conn": 196608,
              "recv_window": 491520
            }
        """.trimIndent()
        val placeholderRes = com.example.vpn.UdpConfigValidator.validateJson(placeholderJson)
        assertTrue(placeholderRes.isValid)
        assertEquals(3, placeholderRes.warnings.size) // serverip, port, username:password
        assertEquals(1, placeholderRes.upMbps)
        assertEquals(2, placeholderRes.downMbps)
        assertEquals(3, placeholderRes.retryPolicy.maxRetries)
        assertEquals(1, placeholderRes.retryPolicy.retryIntervalSeconds)
        assertEquals("127.0.0.1:1080", placeholderRes.socks5Listen)
        assertEquals("127.0.0.1:8989", placeholderRes.httpListen)
        assertEquals(true, placeholderRes.insecure)
        assertEquals("", placeholderRes.ca)
        assertEquals(196608L, placeholderRes.recvWindowConn)
        assertEquals(491520L, placeholderRes.recvWindow)

        val realJson = placeholderJson
            .replace("serverip:port", "203.0.113.10:20000-50000")
            .replace("username:password", "myuser:mypass")
        val realRes = com.example.vpn.UdpConfigValidator.validateJson(realJson)
        assertTrue(realRes.isValid)
        assertTrue(realRes.warnings.isEmpty())
        assertTrue(realRes.errors.isEmpty())
        assertEquals("203.0.113.10", realRes.serverHost)
        assertEquals("20000-50000", realRes.serverPortOrRange)
        assertEquals("myuser:mypass", realRes.auth)
        assertTrue(realRes.summary.contains("1/2 Mbps"))
        assertTrue(realRes.summary.contains("retry 3x/1s"))
        assertTrue(realRes.summary.contains("196608/491520"))
        assertTrue(realRes.summary.contains("HTTP proxy ready"))

        val badWindowAndPort = """
            {
              "server": "203.0.113.10:99999",
              "auth_str": "u:p",
              "up_mbps": 0,
              "down_mbps": 2,
              "socks5": { "listen": "127.0.0.1:1080" },
              "http": { "listen": "127.0.0.1:1080" },
              "recv_window_conn": 491520,
              "recv_window": 196608
            }
        """.trimIndent()
        val badRes = com.example.vpn.UdpConfigValidator.validateJson(badWindowAndPort)
        assertFalse(badRes.isValid)
        assertTrue(badRes.errors.any { it.contains("server port") })
        assertTrue(badRes.errors.any { it.contains("up_mbps") })
        assertTrue(badRes.errors.any { it.contains("http.listen") })
        assertTrue(badRes.errors.any { it.contains("recv_window") })

        assertEquals("******", com.example.vpn.UdpConfigPrefs.hide("secret"))
        assertEquals("00:00:00", com.example.vpn.UdpHysteriaVpnService.getTime())
    }

    @Test
    fun atNetVpnService_formatsNotificationLayoutAndBytes() {
        assertEquals("0 B", com.example.vpn.AtNetVpnService.formatNotificationBytes(-5L))
        assertEquals("512 B", com.example.vpn.AtNetVpnService.formatNotificationBytes(512L))
        assertEquals("2.0 KB", com.example.vpn.AtNetVpnService.formatNotificationBytes(2048L))
        assertEquals("1.50 MB", com.example.vpn.AtNetVpnService.formatNotificationBytes(1_572_864L))
        assertEquals("2.00 GB", com.example.vpn.AtNetVpnService.formatNotificationBytes(2_147_483_648L))

        val content = com.example.vpn.AtNetVpnService.buildNotificationContent(
            serverName = "UDP TEST HYSTERIA",
            bytesIn = 1_572_864L,
            bytesOut = 2048L,
            vpnStatus = "Connected",
        )
        assertEquals("UDP TEST HYSTERIA", content.title)
        assertEquals("Bytes In: 1.50 MB  |  Bytes Out: 2.0 KB", content.summaryText)
        assertEquals("VPN Status: Connected", content.subText)
        assertEquals(
            "Bytes In: 1.50 MB  |  Bytes Out: 2.0 KB\nVPN Status: Connected",
            content.expandedText,
        )

        val fallback = com.example.vpn.AtNetVpnService.buildNotificationContent(
            serverName = "   ",
            bytesIn = 0L,
            bytesOut = 0L,
            vpnStatus = "",
            fallbackTitle = "AT NET VPN • SSH",
        )
        assertEquals("AT NET VPN • SSH", fallback.title)
        assertEquals("VPN Status: Disconnected", fallback.subText)
    }

    @Test
    fun adsTimerAndLogsClipboard_formatAndAccumulateCorrectly() {
        val expired = com.example.vpn.AdsTimerNotificationHelper.formatTimerContent(0L)
        assertEquals("VPN Time Remaining", expired.title)
        assertEquals("Time expired", expired.hoursLeftText)
        assertEquals("00:00:00", expired.clockText)

        val underHour = com.example.vpn.AdsTimerNotificationHelper.formatTimerContent(1_815_000L) // 30m 15s
        assertEquals("Less than 1 hour left", underHour.hoursLeftText)
        assertEquals("00:30:15", underHour.clockText)

        val oneHour = com.example.vpn.AdsTimerNotificationHelper.formatTimerContent(3_600_000L)
        assertEquals("1 hour left", oneHour.hoursLeftText)
        assertEquals("1 hour left (01:00:00)", oneHour.summaryText)

        val threeHours = com.example.vpn.AdsTimerNotificationHelper.formatTimerContent(10_805_000L) // 3h 0m 5s
        assertEquals("3 hours left", threeHours.hoursLeftText)
        assertEquals("Time Left: 03:00:05\n3 hours left", threeHours.expandedText)

        com.example.vpn.VpnRuntimeState.consumePendingTimeMillis()
        com.example.vpn.VpnRuntimeState.addPendingTimeMillis(7_200_000L)
        com.example.vpn.VpnRuntimeState.addPendingTimeMillis(3_600_000L)
        assertEquals(10_800_000L, com.example.vpn.VpnRuntimeState.consumePendingTimeMillis())
        assertEquals(0L, com.example.vpn.VpnRuntimeState.consumePendingTimeMillis())

        val sampleLogs = listOf(
            com.example.vpn.VpnLogEntry(
                id = 1L,
                timestamp = "12:00:01 PM",
                level = com.example.vpn.LogLevel.INFO,
                message = "Starting UDP",
            ),
            com.example.vpn.VpnLogEntry(
                id = 2L,
                timestamp = "12:00:02 PM",
                level = com.example.vpn.LogLevel.PROTOCOL,
                message = "Connected",
            ),
        )
        assertEquals(
            "[12:00:01 PM] Starting UDP\n[12:00:02 PM] Connected",
            com.example.ui.components.formatLogsForClipboard(sampleLogs),
        )
    }

    @Test
    fun rawServersJson_containsValidSchemaAndSupportsAesHelperSpec() {
        val rawFile = File("src/main/res/raw/servers.json").takeIf { it.exists() }
            ?: File("app/src/main/res/raw/servers.json")
        assertTrue("Missing app/src/main/res/raw/servers.json", rawFile.exists())
        val plain = rawFile.readText(Charsets.UTF_8).trim()
        assertTrue("servers.json must be valid JSON object", plain.startsWith("{") && plain.endsWith("}"))
        assertTrue(plain.contains("\"configVersion\""))
        assertTrue(plain.contains("\"servers\""))
        assertTrue(plain.contains("\"tweaks\""))
        assertTrue(plain.contains("\"serverType\""))
        assertTrue(plain.contains("\"payloadType\""))
        assertTrue(plain.contains("\"v2rayType\""))

        // Verify AESHelper spec (SHA-256 key, 16-byte zero IV, AES/CBC/PKCS5Padding) round-trips cleanly
        val digest = java.security.MessageDigest.getInstance("SHA-256")
        val keyBytes = digest.digest(
            com.example.data.repository.EncryptedConfigLoader.DEFAULT_CONFIG_PASSWORD.toByteArray(Charsets.UTF_8),
        )
        val keySpec = javax.crypto.spec.SecretKeySpec(keyBytes, "AES")
        val ivSpec = javax.crypto.spec.IvParameterSpec(ByteArray(16))
        val encryptCipher = javax.crypto.Cipher.getInstance("AES/CBC/PKCS5Padding")
        encryptCipher.init(javax.crypto.Cipher.ENCRYPT_MODE, keySpec, ivSpec)
        val encryptedB64 = java.util.Base64.getEncoder().encodeToString(encryptCipher.doFinal(plain.toByteArray(Charsets.UTF_8)))
        val decryptCipher = javax.crypto.Cipher.getInstance("AES/CBC/PKCS5Padding")
        decryptCipher.init(javax.crypto.Cipher.DECRYPT_MODE, keySpec, ivSpec)
        val roundTripped = String(decryptCipher.doFinal(java.util.Base64.getDecoder().decode(encryptedB64)), Charsets.UTF_8)
        assertEquals(plain, roundTripped)
    }

    @Test
    fun addServerPills_andFormDraftMappers_coverAllScreenshotFields() {
        val pills = com.example.ui.components.ADD_SERVER_PROTOCOL_PILLS
        assertEquals(
            listOf(
                ProtocolType.SSH,
                ProtocolType.DNSTT,
                ProtocolType.HYSTERIA2,
                ProtocolType.OPENVPN,
            ),
            pills.map { it.first },
        )
        assertFalse(pills.any { it.first == ProtocolType.V2RAY })

        assertEquals(
            ProtocolType.SSH,
            com.example.ui.components.resolveAddServerInitialProtocol(
                editingServer = null,
                requestedProtocol = ProtocolType.V2RAY,
                draftProtocolName = ProtocolType.V2RAY.name,
                allowedProtocols = pills,
            ),
        )
        assertEquals(
            ProtocolType.DNSTT,
            com.example.ui.components.resolveAddServerInitialProtocol(
                editingServer = null,
                requestedProtocol = ProtocolType.SSH,
                draftProtocolName = ProtocolType.DNSTT.name,
                allowedProtocols = pills,
            ),
        )

        val serverDraft = mapOf(
            com.example.data.repository.FormDraftPrefs.SRV_PROTOCOL to ProtocolType.DNSTT.name,
            com.example.data.repository.FormDraftPrefs.SRV_NAME to "SG Node",
            com.example.data.repository.FormDraftPrefs.SRV_SUBNAME to "WS Server",
            com.example.data.repository.FormDraftPrefs.SRV_SERVER_TYPE to "CLOUDFRONT",
            com.example.data.repository.FormDraftPrefs.SRV_HOST to "sg.example.com",
            com.example.data.repository.FormDraftPrefs.SRV_USERNAME to "alice",
            com.example.data.repository.FormDraftPrefs.SRV_PASSWORD to "secret",
            com.example.data.repository.FormDraftPrefs.SRV_SSH_PORT to "2222",
            com.example.data.repository.FormDraftPrefs.SRV_SSL_PORT to "8443",
            com.example.data.repository.FormDraftPrefs.SRV_TCP_PORT to "1194",
            com.example.data.repository.FormDraftPrefs.SRV_UDP_PORT to "5353",
            com.example.data.repository.FormDraftPrefs.SRV_OVPN_RAW to "client\ndev tun",
            com.example.data.repository.FormDraftPrefs.SRV_DNSTT_NS_HOST to "ns.example.com",
            com.example.data.repository.FormDraftPrefs.SRV_DNSTT_KEY to "abcd1234",
            com.example.data.repository.FormDraftPrefs.SRV_UDP_DNS to "1.1.1.1",
            com.example.data.repository.FormDraftPrefs.SRV_DOH_URL to "https://dns.quad9.net/dns-query",
            com.example.data.repository.FormDraftPrefs.SRV_OBFS to "myobfs",
            com.example.data.repository.FormDraftPrefs.SRV_UDP_CONFIG_JSON to "{\"up_mbps\":1}",
        )
        assertEquals(com.example.data.repository.FormDraftPrefs.SERVER_DRAFT_KEYS.toSet(), serverDraft.keys)

        val baseServer = com.example.ui.components.InitialServerFields(
            serverName = "",
            subname = "WS Server",
            serverType = com.example.data.model.ServerNeedType.NORMAL,
            host = "",
            countryCode = "UN",
            tcpPortText = "110",
            udpPortText = "53",
            sslPortText = "443",
            sshPortText = "22",
            username = "",
            password = "",
            ovpnRaw = "",
            nameserverDomain = "",
            dnsttPubKey = "",
            dnsResolver = "8.8.8.8",
            dohUrl = "https://dns.google/dns-query",
            obfsPass = "",
            hysteriaPortText = "443",
            portHopping = "20000-50000",
            hopIntervalText = "30",
            upMbps = "50",
            downMbps = "100",
            allowInsecure = true,
            fastOpen = false,
            udpConfigJson = "",
            v2rayUri = "",
            v2rayJsonPreview = "",
        )
        val mergedServer = com.example.ui.components.applyServerDraftToInitialFields(baseServer, serverDraft)
        assertEquals("SG Node", mergedServer.serverName)
        assertEquals(com.example.data.model.ServerNeedType.CLOUDFRONT, mergedServer.serverType)
        assertEquals("sg.example.com", mergedServer.host)
        assertEquals("alice", mergedServer.username)
        assertEquals("secret", mergedServer.password)
        assertEquals("2222", mergedServer.sshPortText)
        assertEquals("8443", mergedServer.sslPortText)
        assertEquals("1194", mergedServer.tcpPortText)
        assertEquals("5353", mergedServer.udpPortText)
        assertEquals("client\ndev tun", mergedServer.ovpnRaw)
        assertEquals("ns.example.com", mergedServer.nameserverDomain)
        assertEquals("abcd1234", mergedServer.dnsttPubKey)
        assertEquals("1.1.1.1", mergedServer.dnsResolver)
        assertEquals("https://dns.quad9.net/dns-query", mergedServer.dohUrl)
        assertEquals("myobfs", mergedServer.obfsPass)
        assertEquals("{\"up_mbps\":1}", mergedServer.udpConfigJson)

        val tweakDraft = mapOf(
            com.example.data.repository.FormDraftPrefs.TWK_PROTOCOL to "V2RAY",
            com.example.data.repository.FormDraftPrefs.TWK_NAME to "My Payload",
            com.example.data.repository.FormDraftPrefs.TWK_INFO to "Fast CDN",
            com.example.data.repository.FormDraftPrefs.TWK_TUNNEL_MODE to "SSL_PAYLOAD_WS",
            com.example.data.repository.FormDraftPrefs.TWK_PAYLOAD_TYPE to "CLOUDFRONT",
            com.example.data.repository.FormDraftPrefs.TWK_SERVER_NEED to "CLOUDFRONT",
            com.example.data.repository.FormDraftPrefs.TWK_PROXY_PORT to "8080",
            com.example.data.repository.FormDraftPrefs.TWK_USE_DEFAULT_PROXY to "true",
            com.example.data.repository.FormDraftPrefs.TWK_CUSTOM_PROXY to "1.2.3.4",
            com.example.data.repository.FormDraftPrefs.TWK_PAYLOAD to "GET / HTTP/1.1[crlf][crlf]",
            com.example.data.repository.FormDraftPrefs.TWK_AUTO_REPLACE_HEADER to "false",
            com.example.data.repository.FormDraftPrefs.TWK_SNI_HOST to "sni.example.com",
            com.example.data.repository.FormDraftPrefs.TWK_TLS_VERSION to "TLSv1.3",
            com.example.data.repository.FormDraftPrefs.TWK_UDP_UP_MBPS to "3",
            com.example.data.repository.FormDraftPrefs.TWK_UDP_DOWN_MBPS to "6",
            com.example.data.repository.FormDraftPrefs.TWK_UDP_RECV_WINDOW to "491520",
            com.example.data.repository.FormDraftPrefs.TWK_BUG_DNS to "9.9.9.9",
            com.example.data.repository.FormDraftPrefs.TWK_V2RAY_USE_URI to "true",
            com.example.data.repository.FormDraftPrefs.TWK_V2RAY_URI to "vless://uuid@edge:443",
            com.example.data.repository.FormDraftPrefs.TWK_V2RAY_PROTOCOL to "trojan",
            com.example.data.repository.FormDraftPrefs.TWK_V2RAY_NETWORK to "gRPC",
            com.example.data.repository.FormDraftPrefs.TWK_V2RAY_UUID to "uuid-123",
            com.example.data.repository.FormDraftPrefs.TWK_V2RAY_TYPE to "V2ray + Proxy Payload",
            com.example.data.repository.FormDraftPrefs.TWK_V2RAY_ADDRESS to "edge.example.com",
            com.example.data.repository.FormDraftPrefs.TWK_V2RAY_PORT to "8443",
            com.example.data.repository.FormDraftPrefs.TWK_V2RAY_HOST to "ws.example.com",
            com.example.data.repository.FormDraftPrefs.TWK_V2RAY_PATH to "/grpc",
            com.example.data.repository.FormDraftPrefs.TWK_V2RAY_TLS_ENABLED to "false",
            com.example.data.repository.FormDraftPrefs.TWK_V2RAY_SNI to "v2sni.example.com",
        )
        assertEquals(com.example.data.repository.FormDraftPrefs.TWEAK_DRAFT_KEYS.toSet(), tweakDraft.keys)

        val baseTweak = com.example.ui.components.InitialTweakFields(
            tweakName = "",
            tweakInfo = "",
            tunnelType = com.example.data.model.TunnelType.HTTP_WS_PROXY,
            serverNeed = com.example.data.model.ServerNeedType.NORMAL,
            proxyPort = "80",
            useDefaultProxy = false,
            customProxy = "",
            payload = "",
            autoReplaceHeader = true,
            sniHost = "",
            tlsVersion = com.example.data.model.TlsVersionOption.TLS_V1_2,
            udpUpMbpsText = "2",
            udpDownMbpsText = "4",
            udpRecvWindowText = "196608",
            v2rayType = com.example.data.model.V2rayTypeOption.V2RAY_URL,
            v2rayUseUri = false,
            v2rayUri = "",
            v2rayProtocol = com.example.data.model.V2rayProtocolOption.VLESS,
            v2rayUuid = "",
            v2rayNetwork = com.example.data.model.V2rayNetworkType.WEBSOCKET,
            v2rayTlsEnabled = true,
            v2rayAddress = "",
            v2rayPort = "443",
            v2rayHost = "",
            v2rayPath = "/",
            v2raySni = "",
            bugDns = "",
        )
        val mergedTweak = com.example.ui.components.applyTweakDraftToInitialFields(baseTweak, tweakDraft)
        assertEquals("V2RAY", com.example.ui.components.resolveTweakDraftProtocolName(tweakDraft))
        assertEquals(com.example.data.model.V2rayTypeOption.V2RAY_PROXY_PAYLOAD, mergedTweak.v2rayType)
        assertEquals("My Payload", mergedTweak.tweakName)
        assertEquals("Fast CDN", mergedTweak.tweakInfo)
        assertEquals(com.example.data.model.TunnelType.SSL_PAYLOAD_WS, mergedTweak.tunnelType)
        assertEquals(com.example.data.model.ServerNeedType.CLOUDFRONT, mergedTweak.serverNeed)
        assertEquals("8080", mergedTweak.proxyPort)
        assertTrue(mergedTweak.useDefaultProxy)
        assertEquals("1.2.3.4", mergedTweak.customProxy)
        assertFalse(mergedTweak.autoReplaceHeader)
        assertEquals("3", mergedTweak.udpUpMbpsText)
        assertEquals("6", mergedTweak.udpDownMbpsText)
        assertEquals("491520", mergedTweak.udpRecvWindowText)
        assertEquals("9.9.9.9", mergedTweak.bugDns)
        assertTrue(mergedTweak.v2rayUseUri)
        assertEquals("vless://uuid@edge:443", mergedTweak.v2rayUri)
        assertEquals(com.example.data.model.V2rayProtocolOption.TROJAN, mergedTweak.v2rayProtocol)
        assertEquals(com.example.data.model.V2rayNetworkType.GRPC, mergedTweak.v2rayNetwork)
        assertEquals("uuid-123", mergedTweak.v2rayUuid)
        assertEquals("edge.example.com", mergedTweak.v2rayAddress)
        assertEquals("8443", mergedTweak.v2rayPort)
        assertEquals("ws.example.com", mergedTweak.v2rayHost)
        assertEquals("/grpc", mergedTweak.v2rayPath)
        assertFalse(mergedTweak.v2rayTlsEnabled)
        assertEquals("v2sni.example.com", mergedTweak.v2raySni)
    }

    @Test
    fun connectedTimerAndNotificationVisibility_behaveAsExpected() {
        // Countdown only decrements when CONNECTED
        assertEquals(
            10_000L,
            com.example.vpn.VpnRuntimeState.computeNextRemainingMillis(
                currentRemainingMillis = 10_000L,
                pendingAddedMillis = 0L,
                status = com.example.vpn.ConnectionStatus.DISCONNECTED,
                tickMillis = 1000L,
            ),
        )
        assertEquals(
            10_000L,
            com.example.vpn.VpnRuntimeState.computeNextRemainingMillis(
                currentRemainingMillis = 10_000L,
                pendingAddedMillis = 0L,
                status = com.example.vpn.ConnectionStatus.CONNECTING,
                tickMillis = 1000L,
            ),
        )
        assertEquals(
            9_000L,
            com.example.vpn.VpnRuntimeState.computeNextRemainingMillis(
                currentRemainingMillis = 10_000L,
                pendingAddedMillis = 0L,
                status = com.example.vpn.ConnectionStatus.CONNECTED,
                tickMillis = 1000L,
            ),
        )
        assertEquals(
            7_209_000L,
            com.example.vpn.VpnRuntimeState.computeNextRemainingMillis(
                currentRemainingMillis = 10_000L,
                pendingAddedMillis = 7_200_000L,
                status = com.example.vpn.ConnectionStatus.CONNECTED,
                tickMillis = 1000L,
            ),
        )
        assertEquals(
            0L,
            com.example.vpn.VpnRuntimeState.computeNextRemainingMillis(
                currentRemainingMillis = 500L,
                pendingAddedMillis = 0L,
                status = com.example.vpn.ConnectionStatus.CONNECTED,
                tickMillis = 1000L,
            ),
        )

        // Timer notification shows when connecting/reconnecting/connected/disconnecting and disappears when Disconnected/Error
        assertFalse(com.example.vpn.AdsTimerNotificationHelper.shouldShowTimerNotification(com.example.vpn.ConnectionStatus.DISCONNECTED))
        assertFalse(com.example.vpn.AdsTimerNotificationHelper.shouldShowTimerNotification(com.example.vpn.ConnectionStatus.ERROR))
        assertTrue(com.example.vpn.AdsTimerNotificationHelper.shouldShowTimerNotification(com.example.vpn.ConnectionStatus.CONNECTING))
        assertTrue(com.example.vpn.AdsTimerNotificationHelper.shouldShowTimerNotification(com.example.vpn.ConnectionStatus.RECONNECTING))
        assertTrue(com.example.vpn.AdsTimerNotificationHelper.shouldShowTimerNotification(com.example.vpn.ConnectionStatus.CONNECTED))
        assertTrue(com.example.vpn.AdsTimerNotificationHelper.shouldShowTimerNotification(com.example.vpn.ConnectionStatus.DISCONNECTING))

        // Reconnecting countdown stays paused and status text renders properly
        assertEquals(
            10_000L,
            com.example.vpn.VpnRuntimeState.computeNextRemainingMillis(
                currentRemainingMillis = 10_000L,
                pendingAddedMillis = 0L,
                status = com.example.vpn.ConnectionStatus.RECONNECTING,
                tickMillis = 1000L,
            ),
        )
        assertEquals("Reconnecting...", com.example.vpn.ConnectionStatus.RECONNECTING.displayLabel)
        assertEquals("Connecting...", com.example.vpn.ConnectionStatus.CONNECTING.displayLabel)
        assertEquals("Connected", com.example.vpn.ConnectionStatus.CONNECTED.displayLabel)
        assertEquals("Disconnecting...", com.example.vpn.ConnectionStatus.DISCONNECTING.displayLabel)
        assertEquals("Disconnected", com.example.vpn.ConnectionStatus.DISCONNECTED.displayLabel)
        assertEquals("Error", com.example.vpn.ConnectionStatus.ERROR.displayLabel)
    }

    @Test
    fun slowDnsStreamReader_swallowsInterruptedIoAndReadsLinesSafely() {
        val collected = mutableListOf<String>()
        val sample = "starting dnstt\npubkey ok\n".byteInputStream()
        com.example.vpn.AtNetVpnService.readProcessLinesSafely(
            input = sample,
            isStopping = { false },
        ) { line -> collected.add(line) }
        assertEquals(listOf("starting dnstt", "pubkey ok"), collected)

        val interruptedStream = object : java.io.InputStream() {
            override fun read(): Int {
                throw java.io.InterruptedIOException("read interrupted by close() on another thread")
            }
        }
        val afterInterrupt = mutableListOf<String>()
        com.example.vpn.AtNetVpnService.readProcessLinesSafely(
            input = interruptedStream,
            isStopping = { false },
        ) { line -> afterInterrupt.add(line) }
        assertTrue(afterInterrupt.isEmpty())
    }

    @Test
    fun tun2SocksAndPdnsd_binariesValidAndWiredPerProtocol() {
        val jniRoot = File("src/main/jniLibs").takeIf { it.exists() }
            ?: File("app/src/main/jniLibs")
        val allAbis = listOf("arm64-v8a", "armeabi-v7a", "x86_64")
        val libs = listOf("libtun2socks.so", "libpdnsd.so", "libsystem.so")
        for (abi in allAbis) {
            for (lib in libs) {
                val file = File(jniRoot, "$abi/$lib")
                assertTrue("Missing $abi/$lib", file.exists())
                val info = NativeBinaryLocator.validateElfBinary(
                    file = file,
                    requiresExecutable = false,
                    supportedAbis = listOf(abi),
                )
                assertTrue("Invalid ELF $abi/$lib: ${info.detail}", info.isValid)
                assertEquals(abi, info.detectedArch)
                if (abi == "arm64-v8a" || abi == "x86_64") {
                    assertEquals(
                        "$abi/$lib must be 16KB page-size aligned",
                        true,
                        NativeBinaryLocator.isElf16KbAligned(file),
                    )
                }
            }
        }

        // Routing matrix: SSH + DNSTT use tun2socks + pdnsd; V2Ray uses tun2socks only; Hysteria/OVPN unchanged
        assertTrue(com.example.vpn.Tun2SocksEngine.usesTun2SocksForProtocol(ProtocolType.SSH))
        assertTrue(com.example.vpn.Tun2SocksEngine.requiresPdnsdForProtocol(ProtocolType.SSH))
        assertTrue(com.example.vpn.Tun2SocksEngine.usesTun2SocksForProtocol(ProtocolType.DNSTT))
        assertTrue(com.example.vpn.Tun2SocksEngine.requiresPdnsdForProtocol(ProtocolType.DNSTT))
        assertTrue(com.example.vpn.Tun2SocksEngine.usesTun2SocksForProtocol(ProtocolType.V2RAY))
        assertFalse(com.example.vpn.Tun2SocksEngine.requiresPdnsdForProtocol(ProtocolType.V2RAY))
        assertFalse(com.example.vpn.Tun2SocksEngine.usesTun2SocksForProtocol(ProtocolType.HYSTERIA2))
        assertFalse(com.example.vpn.Tun2SocksEngine.usesTun2SocksForProtocol(ProtocolType.OPENVPN))

        // SSH/DNSTT command includes --dnsgw pointing to pdnsd; V2Ray omits --dnsgw
        val sshCmd = com.example.vpn.Tun2SocksEngine.buildTun2SocksCommand(
            binaryPath = "/lib/libtun2socks.so",
            tunFd = 42,
            socksPort = 10808,
            pidFilePath = "/files/tun2socks.pid",
            enablePdnsdGateway = true,
        )
        assertTrue(sshCmd.contains("--dnsgw"))
        assertTrue(sshCmd.contains("10.245.240.101:8091"))
        assertTrue(sshCmd.contains("127.0.0.1:10808"))

        val v2rayCmd = com.example.vpn.Tun2SocksEngine.buildTun2SocksCommand(
            binaryPath = "/lib/libtun2socks.so",
            tunFd = 42,
            socksPort = 10808,
            pidFilePath = "/files/tun2socks.pid",
            enablePdnsdGateway = false,
        )
        assertFalse(v2rayCmd.contains("--dnsgw"))
        assertTrue(v2rayCmd.contains("127.0.0.1:10808"))

        val pdnsdConf = com.example.vpn.Tun2SocksEngine.buildPdnsdConfig(
            cacheDir = "/data/user/0/app/files",
            pidFilePath = "/data/user/0/app/files/pdnsd.pid",
            primaryDns = "1.1.1.1",
            secondaryDns = "8.8.8.8",
        )
        assertTrue(pdnsdConf.contains("query_method = tcp_only;"))
        assertTrue(pdnsdConf.contains("server_port = 8091;"))
        assertTrue(pdnsdConf.contains("ip = 1.1.1.1;"))
        assertTrue(pdnsdConf.contains("ip = 8.8.8.8;"))
        assertTrue(pdnsdConf.contains("pid_file = \"/data/user/0/app/files/pdnsd.pid\";"))
    }

    @Test
    fun locateRealBinary_checksPresenceWithoutElfValidation() {
        val tempDir = createTempDirectory("real_bin_test").toFile()
        try {
            val missing = File(tempDir, "libtun2socks.so")
            val missingRes = NativeBinaryLocator.locateRealBinary(missing, requiresExecutable = true)
            assertFalse(missingRes.isValid)
            assertTrue(missingRes.detail.contains("Missing"))

            // Even non-ELF placeholder bytes pass presence-only check so real .so files are never blocked by validation
            val present = File(tempDir, "libpdnsd.so")
            present.writeBytes(ByteArray(32) { 0x55 })
            val presentRes = NativeBinaryLocator.locateRealBinary(present, requiresExecutable = true)
            assertTrue(presentRes.isValid)
            assertTrue(presentRes.detail.contains("Present"))
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun v2rayProxyPayload_modelsPersistenceParsingAndMaskedLogsWork() {
        assertEquals(
            com.example.data.model.V2rayTypeOption.V2RAY_URL,
            com.example.data.model.V2rayTypeOption.fromString(null),
        )
        assertEquals(
            com.example.data.model.V2rayTypeOption.V2RAY_PROXY_PAYLOAD,
            com.example.data.model.V2rayTypeOption.fromString("V2ray + Proxy Payload"),
        )
        assertEquals(
            "203.0.113.10" to 8443,
            com.example.data.converter.V2RayJsonConverter.parseHostAndOptionalPort("203.0.113.10:8443", 443),
        )
        assertEquals(
            "203.0.113.10" to 443,
            com.example.data.converter.V2RayJsonConverter.parseHostAndOptionalPort("203.0.113.10", 443),
        )
        assertEquals(
            "2001:db8::1" to 443,
            com.example.data.converter.V2RayJsonConverter.parseHostAndOptionalPort("[2001:db8::1]:443", 80),
        )

        val tweak = TweakProfile(
            id = "twk_v2_pp",
            name = "V2Ray PP",
            networkTag = "Custom",
            tweakInfo = "Proxy payload test",
            tunnelType = "V2ray",
            targetProtocol = ProtocolType.V2RAY,
            supportedProtocols = listOf(ProtocolType.V2RAY),
            isCustom = true,
            setupMode = SetupMode.V2RAY_SNI_OVERRIDE,
            customPayload = "CONNECT [host_port] HTTP/1.1[crlf]Host: [sni][crlf][crlf]",
            remoteProxyHost = "proxy.hidden.net",
            remoteProxyPort = 8080,
            sniHost = "bug.hidden.net",
            v2rayType = com.example.data.model.V2rayTypeOption.V2RAY_PROXY_PAYLOAD.displayName,
            v2rayUseUri = true,
            v2rayUri = "vless://11111111-2222-3333-4444-555555555555@origin.hidden.net:443?type=ws&security=tls#test",
            v2rayAddress = "203.0.113.10",
            tlsVersion = "",
        )
        assertTrue(tweak.isV2rayTweak())
        assertTrue(tweak.isV2rayProxyPayloadMode())

        val map = com.example.data.repository.ConfigRepository.tweakFieldsToMap(tweak)
        assertEquals(com.example.data.repository.ConfigRepository.TWEAK_FIELD_KEYS.toSet(), map.keys)
        val restored = com.example.data.repository.ConfigRepository.tweakFromFieldMap(map)
        assertEquals(tweak.v2rayType, restored.v2rayType)
        assertEquals(tweak.v2rayUri, restored.v2rayUri)
        assertEquals(tweak.v2rayAddress, restored.v2rayAddress)
        assertEquals(tweak.sniHost, restored.sniHost)
        assertEquals(tweak.remoteProxyHost, restored.remoteProxyHost)
        assertEquals(tweak.remoteProxyPort, restored.remoteProxyPort)
        assertEquals(tweak.customPayload, restored.customPayload)

        val maskedIp = com.example.vpn.VpnRuntimeState.maskDisplayValue("203.0.113.10", minStars = 10, maxStars = 28)
        val maskedSni = com.example.vpn.VpnRuntimeState.maskDisplayValue("bug.hidden.net", minStars = 10, maxStars = 32)
        val maskedPayload = com.example.vpn.VpnRuntimeState.maskDisplayValue(tweak.customPayload, minStars = 24, maxStars = 96)
        assertTrue(maskedIp.all { it == '*' } && maskedIp.length >= 10)
        assertTrue(maskedSni.all { it == '*' } && maskedSni.length >= 10)
        assertTrue(maskedPayload.all { it == '*' } && maskedPayload.length >= 24)
    }

    @Test
    fun serverTypeAndPayloadType_matchingAndPersistenceWork() {
        val expectedLabels = listOf(
            "Normal Server",
            "Cloudfront",
            "Alibaba",
            "CF Worker",
            "GCP",
            "Fastly",
            "XHTTP",
        )
        assertEquals(
            expectedLabels,
            com.example.data.model.ServerNeedType.SELECTABLE_TYPES.map { it.displayName },
        )

        val ovpnNormal = ServerProfile(
            id = "s_ovpn_norm",
            name = "OVPN Normal",
            countryCode = "SG",
            protocol = ProtocolType.OPENVPN,
            serverType = "Normal Server",
            host = "1.1.1.1",
            port = 110,
        )
        val sshCf = ServerProfile(
            id = "s_ssh_cf",
            name = "SSH CF",
            countryCode = "SG",
            protocol = ProtocolType.SSH,
            serverType = "Cloudfront",
            host = "2.2.2.2",
            port = 22,
        )
        val sshLegacyWs = ServerProfile(
            id = "s_ssh_ws",
            name = "SSH Legacy",
            countryCode = "US",
            protocol = ProtocolType.SSH,
            serverType = "WS Server",
            host = "3.3.3.3",
            port = 22,
        )
        val dnstt = ServerProfile(
            id = "s_dnstt",
            name = "DNSTT",
            countryCode = "SG",
            protocol = ProtocolType.DNSTT,
            serverType = "",
            host = "4.4.4.4",
            port = 53,
        )
        val v2ray = ServerProfile(
            id = "s_v2",
            name = "V2Ray",
            countryCode = "SG",
            protocol = ProtocolType.V2RAY,
            serverType = "",
            host = "5.5.5.5",
            port = 443,
        )

        assertTrue(ovpnNormal.supportsServerType())
        assertTrue(sshCf.supportsServerType())
        assertFalse(dnstt.supportsServerType())
        assertFalse(v2ray.supportsServerType())

        assertTrue(ovpnNormal.matchesPayloadType("Normal Server"))
        assertFalse(ovpnNormal.matchesPayloadType("Cloudfront"))
        assertTrue(sshCf.matchesPayloadType("CloudFront"))
        assertFalse(sshCf.matchesPayloadType("Fastly"))
        assertTrue(sshLegacyWs.matchesPayloadType("Normal Server"))
        assertFalse(sshLegacyWs.matchesPayloadType("Alibaba"))
        assertTrue(dnstt.matchesPayloadType("Cloudfront"))
        assertTrue(v2ray.matchesPayloadType("XHTTP"))

        val cfTweak = TweakProfile(
            id = "t_cf",
            name = "CF SSH",
            networkTag = "Test",
            tunnelType = "Http/Ws Proxy",
            serverNeed = "Cloudfront",
            payloadType = "CF Worker",
            targetProtocol = ProtocolType.SSH,
            supportedProtocols = listOf(ProtocolType.SSH),
        )
        assertEquals("CF Worker", cfTweak.effectivePayloadType())
        assertTrue(cfTweak.requiresServerTypeMatch())

        val v2Tweak = TweakProfile(
            id = "t_v2",
            name = "V2Ray",
            networkTag = "Test",
            tunnelType = "V2ray",
            targetProtocol = ProtocolType.V2RAY,
            supportedProtocols = listOf(ProtocolType.V2RAY),
            setupMode = SetupMode.V2RAY_SNI_OVERRIDE,
        )
        assertFalse(v2Tweak.requiresServerTypeMatch())

        val twkMap = com.example.data.repository.ConfigRepository.tweakFieldsToMap(cfTweak)
        assertEquals("CF Worker", twkMap["payloadType"])
        assertEquals("CF Worker", twkMap["serverNeed"])
        val restoredTwk = com.example.data.repository.ConfigRepository.tweakFromFieldMap(twkMap)
        assertEquals("CF Worker", restoredTwk.payloadType)
        assertEquals("CF Worker", restoredTwk.serverNeed)

        // Legacy fallback from serverNeed when payloadType is absent
        val legacyMap = twkMap.toMutableMap().apply {
            remove("payloadType")
            put("serverNeed", "Fastly")
        }
        val legacyRestored = com.example.data.repository.ConfigRepository.tweakFromFieldMap(legacyMap)
        assertEquals("Fastly", legacyRestored.effectivePayloadType())

        val srvMap = com.example.data.repository.ConfigRepository.serverFieldsToMap(sshCf)
        assertEquals("Cloudfront", srvMap["serverType"])
        assertEquals("Cloudfront", com.example.data.repository.ConfigRepository.serverFromFieldMap(srvMap).serverType)
    }
}

package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

  @Test
  fun `read string from context`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val appName = context.getString(R.string.app_name)
    assertEquals("AT NET VPN", appName)
  }

  @Test
  fun `v2rayProxyPayload overrides Server IP and SNI Bughost and rewrites relay endpoint`() {
    val uri = "vless://11111111-2222-3333-4444-555555555555@origin.example.com:443?type=ws&security=tls&path=%2Fws&sni=old.example.com#Node"
    val tweak = com.example.data.model.TweakProfile(
      id = "twk_v2_pp",
      name = "V2Ray PP",
      networkTag = "Custom",
      tunnelType = "V2ray",
      targetProtocol = com.example.data.model.ProtocolType.V2RAY,
      supportedProtocols = listOf(com.example.data.model.ProtocolType.V2RAY),
      setupMode = com.example.data.model.SetupMode.V2RAY_SNI_OVERRIDE,
      v2rayType = com.example.data.model.V2rayTypeOption.V2RAY_PROXY_PAYLOAD.displayName,
      v2rayUseUri = true,
      v2rayUri = uri,
      v2rayAddress = "203.0.113.25:8443",
      sniHost = "bug.example.net",
      remoteProxyHost = "proxy.example.net",
      remoteProxyPort = 8080,
      customPayload = "CONNECT [host_port] HTTP/1.1[crlf]Host: [sni][crlf][crlf]",
      tlsVersion = "",
    )
    val baseJson = com.example.data.converter.V2RayJsonConverter.convertUriToJson(uri)
    val tweakedJson = com.example.data.converter.V2RayJsonConverter.applyTweakToXrayJson(baseJson, tweak)
    assertEquals(
      "203.0.113.25" to 8443,
      com.example.data.converter.V2RayJsonConverter.extractOutboundEndpoint(tweakedJson),
    )
    val parsed = org.json.JSONObject(tweakedJson)
    val stream = parsed.getJSONArray("outbounds").getJSONObject(0).getJSONObject("streamSettings")
    assertEquals("bug.example.net", stream.getJSONObject("tlsSettings").getString("serverName"))
    assertEquals("bug.example.net", stream.getJSONObject("wsSettings").getJSONObject("headers").getString("Host"))

    val relayed = com.example.data.converter.V2RayJsonConverter.rewriteOutboundEndpoint(tweakedJson, "127.0.0.1", 41234)
    assertEquals(
      "127.0.0.1" to 41234,
      com.example.data.converter.V2RayJsonConverter.extractOutboundEndpoint(relayed),
    )
    val relayedStream = org.json.JSONObject(relayed).getJSONArray("outbounds").getJSONObject(0).getJSONObject("streamSettings")
    assertEquals("bug.example.net", relayedStream.getJSONObject("tlsSettings").getString("serverName"))
    org.junit.Assert.assertFalse(relayedStream.getJSONObject("tlsSettings").has("minVersion"))
  }

  @Test
  fun `remoteConfigUpdater detects versions decodes payloads and parses aliases`() {
    assertEquals(
      "https://raw.githubusercontent.com/Jcacanog12/Config-Updater/refs/heads/main/version1",
      com.example.data.repository.RemoteConfigUpdater.DEFAULT_UPDATER_URL,
    )

    org.junit.Assert.assertTrue(com.example.data.repository.RemoteConfigUpdater.isNewerVersion("6.21", "6.20"))
    org.junit.Assert.assertTrue(com.example.data.repository.RemoteConfigUpdater.isNewerVersion("1.10", "1.9"))
    org.junit.Assert.assertTrue(com.example.data.repository.RemoteConfigUpdater.isNewerVersion("v6.20.1", "6.20"))
    org.junit.Assert.assertFalse(com.example.data.repository.RemoteConfigUpdater.isNewerVersion("6.20", "6.20"))
    org.junit.Assert.assertFalse(com.example.data.repository.RemoteConfigUpdater.isNewerVersion("6.19", "6.20"))

    val sampleJson = """
      {
        "version": "6.25",
        "changelog": "Updated SSH and OVPN servers",
        "configUrl": "https://raw.githubusercontent.com/Jcacanog12/Config-Updater/refs/heads/main/servers.json",
        "servers": [
          {
            "id": "srv_remote_1",
            "name": "SG Remote",
            "protocol": "SSH",
            "serverType": "Cloudfront",
            "host": "sg.example.com",
            "port": "443"
          }
        ],
        "payloads": [
          {
            "id": "twk_remote_1",
            "name": "CF Payload",
            "payloadType": "Cloudfront",
            "supportedProtocols": ["SSH"]
          }
        ]
      }
    """.trimIndent()

    val manifest = org.json.JSONObject(sampleJson)
    assertEquals("6.25", com.example.data.repository.RemoteConfigUpdater.extractVersion(manifest))
    assertEquals("Updated SSH and OVPN servers", com.example.data.repository.RemoteConfigUpdater.extractNotes(manifest))
    assertEquals(
      "https://raw.githubusercontent.com/Jcacanog12/Config-Updater/refs/heads/main/servers.json",
      com.example.data.repository.RemoteConfigUpdater.extractConfigUrl(manifest),
    )

    val plainDecoded = com.example.data.repository.RemoteConfigUpdater.decodePayload(sampleJson)
    assertEquals(sampleJson.trim(), plainDecoded)

    val encrypted = com.example.data.repository.EncryptedConfigLoader.encryptConfigJson(sampleJson)
    val encryptedDecoded = com.example.data.repository.RemoteConfigUpdater.decodePayload(encrypted)
    assertEquals(sampleJson.trim(), encryptedDecoded.trim())

    val parsed = com.example.data.repository.EncryptedConfigLoader.parseConfigPayloadJson(encryptedDecoded)
    assertEquals("6.25", parsed.configVersion)
    assertEquals(1, parsed.servers.size)
    assertEquals("srv_remote_1", parsed.servers[0].id)
    assertEquals("Cloudfront", parsed.servers[0].serverType)
    assertEquals(1, parsed.tweaks.size)
    assertEquals("twk_remote_1", parsed.tweaks[0].id)
    assertEquals("Cloudfront", parsed.tweaks[0].effectivePayloadType())
  }
}

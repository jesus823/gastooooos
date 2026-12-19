package com.example

import com.example.updater.PureJsonParser
import com.example.updater.ReleaseJsonParser
import com.example.updater.UpdateConfig
import com.example.updater.VersionComparator
import com.example.updater.asArrayOrNull
import com.example.updater.asBooleanOrNull
import com.example.updater.asLongOrNull
import com.example.updater.asObjectOrNull
import com.example.updater.asStringOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class AppUpdaterUnitTest {

  @Test
  fun `fixed github repository matches configured owner and repo`() {
    assertEquals("jesus823/gastooooos", UpdateConfig.GITHUB_REPOSITORY)
    assertEquals("https://github.com/jesus823/gastooooos/releases", UpdateConfig.GITHUB_RELEASES_URL)
    assertEquals(
      "https://api.github.com/repos/jesus823/gastooooos/releases/latest",
      UpdateConfig.GITHUB_LATEST_RELEASE_API_URL,
    )
    assertEquals(5, UpdateConfig.MAX_REDIRECTS)
  }

  @Test
  fun `version comparator compares numeric segments properly`() {
    assertTrue(VersionComparator.isNewerVersion("1.10", "1.2"))
    assertFalse(VersionComparator.isNewerVersion("1.2", "1.10"))
    assertTrue(VersionComparator.isNewerVersion("v6.2", "6.1"))
    assertTrue(VersionComparator.isNewerVersion("6.10", "6.9"))
    assertFalse(VersionComparator.isNewerVersion("6.1", "v6.1"))
    assertEquals(0, VersionComparator.compare("6.1", "6.1.0"))
    assertTrue(VersionComparator.isNewerVersion("2.0", "2.0-beta"))
  }

  @Test
  fun `pure json parser handles nested objects arrays escapes and unicode`() {
    val json =
      """
      {
        "text": "Hola \"mundo\"\n\u00A1OK!",
        "num": 123456,
        "flag": true,
        "empty": null,
        "arr": [1, 2, {"nested": "yes"}]
      }
      """.trimIndent()
    val obj = PureJsonParser.parse(json).asObjectOrNull()
    assertNotNull(obj)
    assertEquals("Hola \"mundo\"\n¡OK!", obj!!["text"]?.asStringOrNull())
    assertEquals(123456L, obj["num"]?.asLongOrNull())
    assertEquals(true, obj["flag"]?.asBooleanOrNull())
    assertEquals(3, obj["arr"]?.asArrayOrNull()?.size)
  }

  @Test(expected = IllegalArgumentException::class)
  fun `pure json parser rejects malformed json`() {
    PureJsonParser.parse("""{"broken": [1, 2}""")
  }

  @Test
  fun `release json parser extracts apk asset and ignores non-https assets`() {
    val payload =
      """
      {
        "tag_name": "v6.2",
        "name": "Gastos Leydy v6.2 (62)",
        "draft": false,
        "prerelease": false,
        "html_url": "https://github.com/jesus823/gastooooos/releases/tag/v6.2",
        "body": "Mejoras y correcciones",
        "assets": [
          {
            "name": "insecure.apk",
            "size": 1000,
            "browser_download_url": "http://example.com/insecure.apk"
          },
          {
            "name": "GastosLeydy-v6.2.apk",
            "size": 12582912,
            "browser_download_url": "https://github.com/jesus823/gastooooos/releases/download/v6.2/GastosLeydy-v6.2.apk"
          }
        ]
      }
      """.trimIndent()

    val info = ReleaseJsonParser.parseLatestRelease(payload)
    assertNotNull(info)
    assertEquals("v6.2", info!!.tagName)
    assertEquals("6.2", info.versionName)
    assertEquals("GastosLeydy-v6.2.apk", info.apkName)
    assertEquals(12582912L, info.apkSizeBytes)
    assertTrue(info.apkUrl.startsWith("https://"))
  }

  @Test
  fun `release json parser ignores drafts and prereleases`() {
    val draftPayload = """{"tag_name":"v9.0","draft":true,"assets":[]}"""
    val prePayload = """{"tag_name":"v9.0","prerelease":true,"assets":[]}"""
    assertNull(ReleaseJsonParser.parseLatestRelease(draftPayload))
    assertNull(ReleaseJsonParser.parseLatestRelease(prePayload))
  }

  @Test
  fun `https and redirect validators enforce https`() {
    assertTrue(ReleaseJsonParser.isHttpsUrl("https://api.github.com/repos/jesus823/gastooooos/releases/latest"))
    assertFalse(ReleaseJsonParser.isHttpsUrl("http://github.com/jesus823/gastooooos"))
    assertFalse(ReleaseJsonParser.isHttpsUrl("file:///sdcard/update.apk"))
    assertEquals(
      "https://objects.githubusercontent.com/file.apk",
      ReleaseJsonParser.resolveSafeRedirectUrl(
        "https://github.com/a/b",
        "https://objects.githubusercontent.com/file.apk",
      ),
    )
    assertEquals(
      "https://github.com/other/path",
      ReleaseJsonParser.resolveSafeRedirectUrl("https://github.com/a/b", "/other/path"),
    )
  }

  @Test(expected = SecurityException::class)
  fun `redirect validator blocks downgrade to http`() {
    ReleaseJsonParser.resolveSafeRedirectUrl(
      "https://github.com/jesus823/gastooooos",
      "http://evil.example.com/fake.apk",
    )
  }

  @Test
  fun `zip header validation accepts PK0304 and rejects non-zip files`() {
    val validFile = File.createTempFile("valid_apk", ".apk")
    val invalidFile = File.createTempFile("invalid_apk", ".apk")
    try {
      validFile.writeBytes(byteArrayOf(0x50, 0x4B, 0x03, 0x04, 0x14, 0x00))
      invalidFile.writeText("<html>not an apk</html>")
      assertTrue(ReleaseJsonParser.hasValidZipHeader(validFile))
      assertFalse(ReleaseJsonParser.hasValidZipHeader(invalidFile))
    } finally {
      validFile.delete()
      invalidFile.delete()
    }
  }
}

package com.flymeclose.s24.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReleaseUpdateParserTest {

    @Test
    fun `parses valid github latest release json and workflow sha256`() {
        val sampleJson = """
            {
              "tag_name": "v1.6.0",
              "html_url": "https://github.com/blooflyrich/flyme-freeform-close/releases/tag/v1.6.0",
              "draft": false,
              "prerelease": false,
              "published_at": "2026-12-17T04:00:00Z",
              "body": "### Changelog\n- Added in-app updates\n\n### Checksum\n- `flyme-freeform-close-v1.6.0.apk` SHA-256: `0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef`",
              "assets": [
                {
                  "name": "flyme-freeform-close-v1.6.0.apk",
                  "size": 3145728,
                  "browser_download_url": "https://github.com/blooflyrich/flyme-freeform-close/releases/download/v1.6.0/flyme-freeform-close-v1.6.0.apk"
                }
              ]
            }
        """.trimIndent()

        val release = ReleaseUpdateParser.parseLatestReleaseJson(sampleJson)
        assertEquals("v1.6.0", release.tagName)
        assertEquals("1.6.0", release.versionName)
        assertEquals("flyme-freeform-close-v1.6.0.apk", release.assetName)
        assertEquals(3145728L, release.apkSizeBytes)
        assertEquals(
            "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef",
            release.expectedSha256
        )
        assertTrue(release.body.contains("Added in-app updates"))
    }

    @Test
    fun `handles missing sha256 cleanly and skips sha256 sidecar assets`() {
        val sampleJson = """
            {
              "tag_name": "v1.5.2",
              "html_url": "https://github.com/blooflyrich/flyme-freeform-close/releases/tag/v1.5.2",
              "draft": false,
              "prerelease": false,
              "body": "Bug fixes",
              "assets": [
                {
                  "name": "flyme-freeform-close-v1.5.2.apk.sha256",
                  "size": 64,
                  "browser_download_url": "https://example.com/app.apk.sha256"
                },
                {
                  "name": "flyme-freeform-close-v1.5.2.apk",
                  "size": 2500000,
                  "browser_download_url": "https://github.com/blooflyrich/flyme-freeform-close/releases/download/v1.5.2/flyme-freeform-close-v1.5.2.apk"
                }
              ]
            }
        """.trimIndent()

        val release = ReleaseUpdateParser.parseLatestReleaseJson(sampleJson)
        assertEquals("flyme-freeform-close-v1.5.2.apk", release.assetName)
        assertNull(release.expectedSha256)
    }

    @Test(expected = ReleaseUpdateParser.NoApkAssetException::class)
    fun `throws when release contains no apk asset`() {
        val sampleJson = """
            {
              "tag_name": "v1.5.2",
              "draft": false,
              "prerelease": false,
              "body": "Source only",
              "assets": []
            }
        """.trimIndent()
        ReleaseUpdateParser.parseLatestReleaseJson(sampleJson)
    }

    @Test
    fun `mirror url builder and https validation work as expected`() {
        assertTrue(AppUpdateManager.isValidHttpsUrl("https://gh-proxy.com/"))
        assertFalse(AppUpdateManager.isValidHttpsUrl("http://gh-proxy.com/"))
        assertFalse(AppUpdateManager.isValidHttpsUrl("not-a-url"))
        assertEquals(
            "https://gh-proxy.com/https://github.com/a/b.apk",
            AppUpdateManager.buildMirrorUrl("https://gh-proxy.com", "https://github.com/a/b.apk")
        )
        assertEquals(
            "https://gh-proxy.com/https://github.com/a/b.apk",
            AppUpdateManager.buildMirrorUrl("https://gh-proxy.com/", "https://github.com/a/b.apk")
        )
    }
}

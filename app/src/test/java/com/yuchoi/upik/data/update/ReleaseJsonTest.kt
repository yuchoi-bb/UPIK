package com.yuchoi.upik.data.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReleaseJsonTest {

    @Test
    fun parsesGithubRelease() {
        val json = """
            {
              "tag_name": "v0.1.12",
              "html_url": "https://github.com/yuchoi-bb/UPIK/releases/tag/v0.1.12",
              "prerelease": false,
              "draft": false,
              "body": "Add stickers\n\nversionCode=12\n",
              "assets": [
                {"name": "notes.txt", "size": 10, "browser_download_url": "https://x/notes.txt"},
                {"name": "UPIK-0.1.12.apk", "size": 4321, "browser_download_url": "https://x/UPIK-0.1.12.apk"}
              ]
            }
        """.trimIndent()
        val r = parseRelease(json)
        assertEquals("v0.1.12", r.tag)
        assertEquals("https://x/UPIK-0.1.12.apk", r.apkUrl)
        assertEquals(4321L, r.apkSize)
        assertFalse(r.prerelease)
        assertTrue(r.body.contains("versionCode=12"))
    }

    @Test
    fun handlesMissingBodyAndAssets() {
        val r = parseRelease("""{"tag_name": "v0.1.3", "body": null, "prerelease": true}""")
        assertEquals("", r.body)
        assertNull(r.apkUrl)
        assertTrue(r.prerelease)
    }
}

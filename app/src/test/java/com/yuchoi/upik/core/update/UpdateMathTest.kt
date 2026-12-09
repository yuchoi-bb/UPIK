package com.yuchoi.upik.core.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class UpdateMathTest {

    private val sha = "a".repeat(64)
    private val body = """
        Add Strava stickers

        versionCode=12
        sha256=$sha
        commit=abc1234
        branch=feat/phase1-editor
    """.trimIndent()

    private fun release(
        tag: String = "v0.1.12",
        body: String = this.body,
        apk: String? = "https://example.com/UPIK-0.1.12.apk",
        prerelease: Boolean = false,
    ) = ReleaseInfo(tag, body, "https://example.com/release", apk, 1234L, prerelease)

    @Test
    fun readsVersionCodeFromNotesThenTag() {
        assertEquals(12, UpdateMath.versionCodeOf("v9.9.9", body))
        assertEquals(7, UpdateMath.versionCodeOf("v0.1.7", "no metadata"))
        assertNull(UpdateMath.versionCodeOf("latest", "no metadata"))
    }

    @Test
    fun readsShaAndNotes() {
        assertEquals(sha, UpdateMath.sha256Of(body))
        assertEquals("Add Strava stickers", UpdateMath.notesOf(body))
        assertNull(UpdateMath.sha256Of("sha256=xyz"))
    }

    @Test
    fun offersOnlyNewerStableBuilds() {
        val update = UpdateMath.toUpdate(release(), installedVersionCode = 11)
        assertNotNull(update)
        assertEquals(12, update!!.versionCode)
        assertEquals("0.1.12", update.versionName)
        assertEquals(sha, update.sha256)

        assertNull(UpdateMath.toUpdate(release(), installedVersionCode = 12))
        assertNull(UpdateMath.toUpdate(release(), installedVersionCode = 13))
        assertNull(UpdateMath.toUpdate(release(prerelease = true), installedVersionCode = 1))
        assertNull(UpdateMath.toUpdate(release(apk = null), installedVersionCode = 1))
    }

    @Test
    fun hexEncodesBytes() {
        assertEquals("00ff10", UpdateMath.hex(byteArrayOf(0, -1, 16)))
    }
}

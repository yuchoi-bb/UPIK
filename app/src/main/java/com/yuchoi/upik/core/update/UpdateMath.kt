package com.yuchoi.upik.core.update

/** The parts of a GitHub release the updater needs. */
data class ReleaseInfo(
    val tag: String,
    val body: String,
    val pageUrl: String,
    val apkUrl: String?,
    val apkSize: Long,
    val prerelease: Boolean,
    val draft: Boolean = false,
)

/** A newer build that can be installed over the running one. */
data class AppUpdate(
    val versionCode: Int,
    val versionName: String,
    val apkUrl: String,
    val apkSize: Long,
    val sha256: String?,
    val notes: String,
    val pageUrl: String,
)

/**
 * Release metadata conventions (written by the CI workflow into the release notes):
 * the first line is the commit subject, followed by `versionCode=N`, `sha256=<hex>`, …
 */
object UpdateMath {

    private val VERSION_CODE = Regex("""(?m)^versionCode=(\d+)\s*$""")
    private val SHA256 = Regex("""(?m)^sha256=([0-9a-fA-F]{64})\s*$""")
    private val TRAILING_NUMBER = Regex("""(\d+)\D*$""")
    private val METADATA_LINE = Regex("""^[a-zA-Z0-9]+=\S*$""")

    /** versionCode from the release notes, falling back to the tag's last number (v0.1.12 → 12). */
    fun versionCodeOf(tag: String, body: String): Int? =
        VERSION_CODE.find(body)?.groupValues?.get(1)?.toIntOrNull()
            ?: TRAILING_NUMBER.find(tag)?.groupValues?.get(1)?.toIntOrNull()

    fun sha256Of(body: String): String? = SHA256.find(body)?.groupValues?.get(1)?.lowercase()

    /** Human-readable part of the notes (everything except the key=value metadata lines). */
    fun notesOf(body: String): String =
        body.lineSequence()
            .map { it.trimEnd() }
            .filterNot { METADATA_LINE.matches(it.trim()) }
            .joinToString("\n")
            .trim()

    /** Returns an update when [release] is a published build newer than [installedVersionCode]. */
    fun toUpdate(release: ReleaseInfo, installedVersionCode: Int): AppUpdate? {
        if (release.prerelease || release.draft) return null
        val apkUrl = release.apkUrl ?: return null
        val code = versionCodeOf(release.tag, release.body) ?: return null
        if (code <= installedVersionCode) return null
        return AppUpdate(
            versionCode = code,
            versionName = release.tag.removePrefix("v"),
            apkUrl = apkUrl,
            apkSize = release.apkSize,
            sha256 = sha256Of(release.body),
            notes = notesOf(release.body),
            pageUrl = release.pageUrl,
        )
    }

    /** Lowercase hex encoding of a digest. */
    fun hex(bytes: ByteArray): String {
        val sb = StringBuilder(bytes.size * 2)
        for (b in bytes) {
            val v = b.toInt() and 0xFF
            sb.append("0123456789abcdef"[v ushr 4]).append("0123456789abcdef"[v and 0x0F])
        }
        return sb.toString()
    }
}

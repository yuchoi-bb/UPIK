package com.yuchoi.upik.data.update

import android.content.Context
import com.yuchoi.upik.core.update.AppUpdate
import com.yuchoi.upik.core.update.ReleaseInfo
import com.yuchoi.upik.core.update.UpdateMath
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * Finds and downloads new UPIK builds from the GitHub Releases of [repo] ("owner/name").
 * Uses the public, unauthenticated API (60 requests/hour per IP is plenty for one phone).
 */
class UpdateRepository(context: Context, private val repo: String) {

    private val updatesDir = File(context.cacheDir, UPDATES_DIR)

    /** Latest published (non-prerelease) release, or null when the repo has none. */
    fun fetchLatestRelease(): ReleaseInfo? {
        val conn = open("https://api.github.com/repos/$repo/releases/latest").apply {
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
        }
        try {
            val code = conn.responseCode
            if (code == HttpURLConnection.HTTP_NOT_FOUND) return null
            if (code !in 200..299) throw IOException("업데이트 확인 실패 (HTTP $code)")
            val text = conn.inputStream.bufferedReader().use { it.readText() }
            return parseRelease(text)
        } finally {
            conn.disconnect()
        }
    }

    /**
     * Downloads the APK of [update] into the app cache, verifying size and SHA-256.
     * [onProgress] receives 0..1 (only when the size is known).
     */
    suspend fun download(update: AppUpdate, onProgress: (Float) -> Unit): File {
        updatesDir.mkdirs()
        updatesDir.listFiles()?.forEach { it.delete() }
        val target = File(updatesDir, "UPIK-${update.versionName}.apk")
        val partial = File(updatesDir, "${target.name}.part")

        val conn = open(update.apkUrl).apply { readTimeout = 30_000 }
        try {
            val code = conn.responseCode
            if (code !in 200..299) throw IOException("다운로드 실패 (HTTP $code)")
            val total = conn.contentLengthLong.takeIf { it > 0 } ?: update.apkSize
            val digest = MessageDigest.getInstance("SHA-256")
            var done = 0L
            var lastPercent = -1
            conn.inputStream.use { input ->
                FileOutputStream(partial).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val n = input.read(buffer)
                        if (n < 0) break
                        output.write(buffer, 0, n)
                        digest.update(buffer, 0, n)
                        done += n
                        if (total > 0) {
                            val percent = (done * 100 / total).toInt()
                            if (percent != lastPercent) {
                                lastPercent = percent
                                onProgress((done.toFloat() / total).coerceIn(0f, 1f))
                            }
                        }
                    }
                }
            }
            if (update.apkSize > 0 && partial.length() != update.apkSize) {
                throw IOException("파일 크기가 맞지 않아요 (${partial.length()} / ${update.apkSize})")
            }
            val sha = UpdateMath.hex(digest.digest())
            if (update.sha256 != null && sha != update.sha256) {
                throw IOException("파일 검증에 실패했어요 (SHA-256 불일치)")
            }
            if (!partial.renameTo(target)) throw IOException("파일을 저장하지 못했어요")
            return target
        } catch (t: Throwable) {
            partial.delete()
            throw t
        } finally {
            conn.disconnect()
        }
    }

    /** Removes leftover downloads (e.g. after the update was installed). */
    fun clearDownloads() {
        updatesDir.listFiles()?.forEach { it.delete() }
    }

    private fun open(url: String): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 15_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "UPIK-Android")
        }

    companion object {
        /** Must match res/xml/file_paths.xml. */
        const val UPDATES_DIR = "updates"
    }
}

/** Parses a GitHub "release" JSON object. */
internal fun parseRelease(json: String): ReleaseInfo {
    val o = JSONObject(json)
    var apkUrl: String? = null
    var apkSize = 0L
    val assets = o.optJSONArray("assets")
    if (assets != null) {
        for (i in 0 until assets.length()) {
            val asset = assets.optJSONObject(i) ?: continue
            if (asset.optString("name").endsWith(".apk", ignoreCase = true)) {
                apkUrl = asset.optString("browser_download_url").takeIf { it.isNotBlank() }
                apkSize = asset.optLong("size")
                break
            }
        }
    }
    return ReleaseInfo(
        tag = o.optString("tag_name"),
        body = if (o.isNull("body")) "" else o.optString("body"),
        pageUrl = o.optString("html_url"),
        apkUrl = apkUrl,
        apkSize = apkSize,
        prerelease = o.optBoolean("prerelease"),
        draft = o.optBoolean("draft"),
    )
}

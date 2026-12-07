package com.yuchoi.upik.data.map

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.yuchoi.upik.core.card.TileKey
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Dark map tiles (CARTO "Dark Matter", map data © OpenStreetMap contributors) for the map
 * card, kept in the app cache so the same area isn't downloaded twice. Blocking: call from
 * Dispatchers.IO. A tile that can't be fetched is simply left out (the card stays dark there).
 */
class MapTiles(context: Context) {

    private val dir = File(context.cacheDir, "tiles")

    fun get(key: TileKey): Bitmap? {
        val file = File(dir, "${key.z}/${key.x}/${key.y}.png")
        if (file.exists()) {
            BitmapFactory.decodeFile(file.absolutePath)?.let { return it }
            file.delete()
        }
        val bytes = download(key) ?: return null
        file.parentFile?.mkdirs()
        runCatching { file.writeBytes(bytes) }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
    }

    private fun download(key: TileKey): ByteArray? {
        val sub = SUBDOMAINS[Math.floorMod(key.x + key.y, SUBDOMAINS.size)]
        val url = "https://$sub.basemaps.cartocdn.com/dark_all/${key.z}/${key.x}/${key.y}@2x.png"
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 8_000
            readTimeout = 12_000
            setRequestProperty("User-Agent", "UPIK-Android")
        }
        return try {
            if (conn.responseCode in 200..299) conn.inputStream.use { it.readBytes() } else null
        } catch (e: Exception) {
            null
        } finally {
            conn.disconnect()
        }
    }

    companion object {
        const val ATTRIBUTION = "© OpenStreetMap contributors © CARTO"
        private val SUBDOMAINS = listOf("a", "b", "c", "d")
    }
}

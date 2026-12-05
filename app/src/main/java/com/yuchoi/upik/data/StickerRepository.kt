package com.yuchoi.upik.data

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.util.LruCache
import com.yuchoi.upik.core.image.BitmapIO
import com.yuchoi.upik.core.image.BitmapOps
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

/** A sticker saved in the app's library (imported once, reusable across photos). */
data class StickerAsset(val path: String, val thumbnail: Bitmap)

/**
 * Stores imported sticker images as PNG files in app-private storage.
 * Transparent margins are trimmed on import so the sticker's box hugs its content.
 */
class StickerRepository(context: Context) {

    private val resolver = context.contentResolver
    private val assets = context.assets
    private val dir = File(context.filesDir, "stickers")

    private val fullCache = object : LruCache<String, Bitmap>(64 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount / 1024
    }

    fun list(): List<StickerAsset> {
        dir.mkdirs()
        seedBuiltIns()
        val files = dir.listFiles { f -> f.isFile && f.extension.equals("png", ignoreCase = true) }
            ?: return emptyList()
        return files.sortedByDescending { it.lastModified() }.mapNotNull { file ->
            BitmapIO.decodeFile(file, THUMB_EDGE)?.let { StickerAsset(file.absolutePath, it) }
        }
    }

    /**
     * Copies the bundled stickers (UPIK watermark logos, black and white) into the library
     * once, so they can be placed, used in templates and deleted like imported ones.
     */
    private fun seedBuiltIns() {
        val marker = File(dir, SEED_MARKER)
        if (marker.exists()) return
        val names = runCatching { assets.list(BUILT_IN_DIR) }.getOrNull().orEmpty()
        for (name in names.sortedDescending()) {
            if (!name.endsWith(".png", ignoreCase = true)) continue
            val file = File(dir, name)
            if (file.exists()) continue
            runCatching {
                assets.open("$BUILT_IN_DIR/$name").use { input -> FileOutputStream(file).use { input.copyTo(it) } }
            }.onFailure { file.delete() }
        }
        runCatching { marker.createNewFile() }
    }

    fun import(uri: Uri): StickerAsset {
        dir.mkdirs()
        val decoded = BitmapIO.decodeSticker(resolver, uri, MAX_EDGE)
        val trimmed = BitmapOps.trimTransparent(decoded)
        val file = File(dir, "sticker_${System.currentTimeMillis()}.png")
        FileOutputStream(file).use { out ->
            if (!trimmed.compress(Bitmap.CompressFormat.PNG, 100, out)) {
                throw IOException("스티커를 저장할 수 없어요")
            }
        }
        fullCache.put(file.absolutePath, trimmed)
        return StickerAsset(file.absolutePath, BitmapOps.downscaleToLongEdge(trimmed, THUMB_EDGE))
    }

    /** Full-size sticker bitmap (≤ [MAX_EDGE]) used for placement and export. */
    fun loadFull(path: String): Bitmap {
        fullCache.get(path)?.let { return it }
        val bitmap = BitmapIO.decodeFile(File(path), MAX_EDGE)
            ?: throw IOException("스티커 파일을 읽을 수 없어요")
        fullCache.put(path, bitmap)
        return bitmap
    }

    fun delete(asset: StickerAsset) {
        fullCache.remove(asset.path)
        File(asset.path).delete()
    }

    companion object {
        const val THUMB_EDGE = 192
        const val MAX_EDGE = 1024
        private const val BUILT_IN_DIR = "stickers"
        private const val SEED_MARKER = ".seeded_v1"
    }
}

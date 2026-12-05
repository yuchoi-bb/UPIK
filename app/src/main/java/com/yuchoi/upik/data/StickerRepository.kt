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
    private val dir = File(context.filesDir, "stickers")

    private val fullCache = object : LruCache<String, Bitmap>(64 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount / 1024
    }

    fun list(): List<StickerAsset> {
        dir.mkdirs()
        val files = dir.listFiles { f -> f.isFile && f.extension.equals("png", ignoreCase = true) }
            ?: return emptyList()
        return files.sortedByDescending { it.lastModified() }.mapNotNull { file ->
            BitmapIO.decodeFile(file, THUMB_EDGE)?.let { StickerAsset(file.absolutePath, it) }
        }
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
    }
}

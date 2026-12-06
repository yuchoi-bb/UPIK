package com.yuchoi.upik.data

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.yuchoi.upik.core.color.CubeParser
import com.yuchoi.upik.core.color.FilterItem
import com.yuchoi.upik.core.color.Lut3D
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.ConcurrentHashMap

/** User-imported `.cube` LUT filters ("내 필터"), stored in app-private storage. */
class LutRepository(context: Context) {

    private val resolver = context.contentResolver
    private val dir = File(context.filesDir, "luts")
    private val cache = ConcurrentHashMap<String, Lut3D>()

    fun list(): List<FilterItem> {
        dir.mkdirs()
        val files = dir.listFiles { f -> f.isFile && f.extension.equals("cube", ignoreCase = true) }
            ?: return emptyList()
        return files.sortedBy { it.lastModified() }.map { it.toItem() }
    }

    /** Validates and copies a `.cube` file. Throws with a readable message when invalid. */
    fun import(uri: Uri): FilterItem {
        dir.mkdirs()
        val bytes = resolver.openInputStream(uri)?.use { it.readBounded(MAX_BYTES) }
            ?: throw IOException("파일을 열 수 없어요")
        val text = String(bytes, Charsets.UTF_8)
        val parsed = CubeParser.parse(text)
        val baseName = sanitize(parsed.title ?: displayName(uri)?.substringBeforeLast('.') ?: "내 필터")
        var file = File(dir, "$baseName.cube")
        if (file.exists()) file = File(dir, "${baseName}_${System.currentTimeMillis()}.cube")
        file.writeText(text)
        val item = file.toItem()
        cache[item.id] = parsed.lut
        return item
    }

    /** LUT for a custom filter id, or null if [id] is not a custom filter. */
    fun load(id: String): Lut3D? {
        if (!id.startsWith(ID_PREFIX)) return null
        cache[id]?.let { return it }
        val file = File(dir, id.removePrefix(ID_PREFIX))
        if (!file.isFile) return null
        val lut = CubeParser.parse(file.readText()).lut
        cache[id] = lut
        return lut
    }

    fun delete(id: String) {
        if (!id.startsWith(ID_PREFIX)) return
        cache.remove(id)
        File(dir, id.removePrefix(ID_PREFIX)).delete()
    }

    private fun File.toItem() = FilterItem(ID_PREFIX + name, nameWithoutExtension, isCustom = true)

    private fun displayName(uri: Uri): String? =
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }

    private fun sanitize(name: String): String =
        name.replace(Regex("[^\\p{L}\\p{N}._ -]"), "_").trim().take(60).ifBlank { "내 필터" }

    private fun InputStream.readBounded(max: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(64 * 1024)
        var total = 0
        while (true) {
            val n = read(buffer)
            if (n < 0) break
            total += n
            if (total > max) throw IOException("파일이 너무 커요 (최대 ${max / (1024 * 1024)}MB)")
            out.write(buffer, 0, n)
        }
        return out.toByteArray()
    }

    companion object {
        const val ID_PREFIX = "cube:"
        private const val MAX_BYTES = 32 * 1024 * 1024
    }
}

package com.yuchoi.upik.core.image

import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ColorSpace
import android.graphics.ImageDecoder
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.yuchoi.upik.core.resize.ResizeMath
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Date
import java.util.Locale
import kotlin.math.max

enum class ExportFormat(
    val label: String,
    val extension: String,
    val mimeType: String,
    val supportsQuality: Boolean,
) {
    JPEG("JPG", "jpg", "image/jpeg", true),
    PNG("PNG", "png", "image/png", false),
    WEBP("WebP", "webp", "image/webp", true),
}

data class LoadedImage(
    val bitmap: Bitmap,
    /** Size of the original file (in display orientation), before any downsampling. */
    val originalWidth: Int,
    val originalHeight: Int,
    /** EXIF DateTimeOriginal (camera local time), if present. */
    val captureTime: LocalDateTime? = null,
)

object BitmapIO {

    /**
     * Longest edge used for editing/export. 12MP photos (4000×3000) keep full resolution;
     * 50MP/200MP photos are decoded at ~4080px to stay within memory.
     */
    const val MAX_EDIT_EDGE = 4096

    /** Longest edge of the on-screen preview (filters re-render this on every change). */
    const val PREVIEW_EDGE = 1440

    /** Decodes [uri] for editing: software ARGB_8888, sRGB, EXIF orientation applied. */
    fun decodeForEdit(context: Context, uri: Uri, maxEdge: Int = MAX_EDIT_EDGE): LoadedImage {
        var srcW = 0
        var srcH = 0
        val source = ImageDecoder.createSource(context.contentResolver, uri)
        val decoded = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            srcW = info.size.width
            srcH = info.size.height
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            decoder.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB))
            decoder.setTargetSampleSize(ResizeMath.decodeSampleSize(max(srcW, srcH), maxEdge))
        }
        val bitmap = BitmapOps.downscaleToLongEdge(BitmapOps.ensureArgb8888(decoded), maxEdge)
        // ImageInfo reports the encoded size; align it with the decoded (rotated) orientation.
        val swap = srcW != srcH && (bitmap.width > bitmap.height) != (srcW > srcH)
        return LoadedImage(
            bitmap = bitmap,
            originalWidth = if (swap) srcH else srcW,
            originalHeight = if (swap) srcW else srcH,
            captureTime = readCaptureTime(context, uri),
        )
    }

    private val EXIF_TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy:MM:dd HH:mm:ss")

    /** EXIF capture time (DateTimeOriginal, falling back to DateTime). Null when unavailable. */
    fun readCaptureTime(context: Context, uri: Uri): LocalDateTime? = try {
        context.contentResolver.openInputStream(uri)?.use { input ->
            val exif = ExifInterface(input)
            val raw = exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL)
                ?: exif.getAttribute(ExifInterface.TAG_DATETIME)
            raw?.trim()?.trimEnd('\u0000')?.takeIf { it.length >= 19 }
                ?.let { LocalDateTime.parse(it.substring(0, 19), EXIF_TIME) }
        }
    } catch (e: Exception) {
        null
    }

    /** Decodes an image (PNG/WebP with transparency) to use as a sticker. */
    fun decodeSticker(resolver: ContentResolver, uri: Uri, maxEdge: Int): Bitmap {
        val source = ImageDecoder.createSource(resolver, uri)
        val decoded = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            decoder.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB))
            decoder.setTargetSampleSize(
                ResizeMath.decodeSampleSize(max(info.size.width, info.size.height), maxEdge),
            )
        }
        return BitmapOps.downscaleToLongEdge(BitmapOps.ensureArgb8888(decoded), maxEdge)
    }

    /** Decodes an app-private image file, sampled down to about [maxEdge]. */
    fun decodeFile(file: File, maxEdge: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val options = BitmapFactory.Options().apply {
            inSampleSize = ResizeMath.decodeSampleSize(max(bounds.outWidth, bounds.outHeight), maxEdge)
        }
        val bitmap = BitmapFactory.decodeFile(file.absolutePath, options) ?: return null
        return BitmapOps.downscaleToLongEdge(BitmapOps.ensureArgb8888(bitmap), maxEdge)
    }

    /** Saves [bitmap] to Pictures/UPIK through MediaStore (no storage permission needed). */
    fun saveToGallery(context: Context, bitmap: Bitmap, format: ExportFormat, quality: Int): Uri {
        val resolver = context.contentResolver
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "UPIK_$stamp.${format.extension}")
            put(MediaStore.Images.Media.MIME_TYPE, format.mimeType)
            put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/UPIK")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val collection = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val uri = resolver.insert(collection, values) ?: throw IOException("갤러리 항목을 만들 수 없어요")
        try {
            val stream = resolver.openOutputStream(uri) ?: throw IOException("파일을 열 수 없어요")
            stream.use { out ->
                if (!bitmap.compress(compressFormat(format), quality.coerceIn(0, 100), out)) {
                    throw IOException("이미지 인코딩 실패")
                }
            }
            values.clear()
            values.put(MediaStore.Images.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
        } catch (t: Throwable) {
            resolver.delete(uri, null, null)
            throw t
        }
        return uri
    }

    @Suppress("DEPRECATION")
    private fun compressFormat(format: ExportFormat): Bitmap.CompressFormat = when (format) {
        ExportFormat.JPEG -> Bitmap.CompressFormat.JPEG
        ExportFormat.PNG -> Bitmap.CompressFormat.PNG
        ExportFormat.WEBP ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                Bitmap.CompressFormat.WEBP_LOSSY
            } else {
                Bitmap.CompressFormat.WEBP
            }
    }
}

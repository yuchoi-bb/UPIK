package com.upik

import android.content.ContentValues
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import android.widget.Button
import android.widget.ImageView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.exifinterface.media.ExifInterface
import androidx.lifecycle.lifecycleScope
import com.upik.enhance.CanvasExtender
import com.upik.enhance.EnhancePipeline
import com.upik.strava.ExifDates
import com.upik.strava.StravaDayActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.opencv.android.OpenCVLoader
import java.io.FileNotFoundException
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import kotlin.math.max

class MainActivity : AppCompatActivity() {

    private companion object {
        val TAKEN_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
    }

    private lateinit var pipeline: EnhancePipeline
    private lateinit var imageView: ImageView
    private lateinit var status: TextView
    private lateinit var buttons: List<Button>

    private var source: Bitmap? = null
    private var result: Bitmap? = null
    /** 사진 EXIF의 촬영 시각. Strava 화면이 이 날짜로 열린다. */
    private var photoDateTime: LocalDateTime? = null

    private val picker = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) load(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        check(OpenCVLoader.initLocal()) { "OpenCV 초기화 실패" }
        pipeline = EnhancePipeline(applicationContext)

        imageView = findViewById(R.id.image)
        status = findViewById(R.id.status)
        val pick = findViewById<Button>(R.id.btn_pick)
        val basic = findViewById<Button>(R.id.btn_basic)
        val ai = findViewById<Button>(R.id.btn_ai)
        val save = findViewById<Button>(R.id.btn_save)
        val extend = findViewById<Button>(R.id.btn_extend)
        val ratioSpinner = findViewById<Spinner>(R.id.spinner_ratio)
        val modeSpinner = findViewById<Spinner>(R.id.spinner_mode)
        val strava = findViewById<Button>(R.id.btn_strava)
        buttons = listOf(pick, basic, ai, save, extend, strava)
        strava.setOnClickListener { startActivity(StravaDayActivity.intent(this, photoDateTime)) }

        pick.setOnClickListener {
            picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        }
        basic.setOnClickListener { run(getString(R.string.status_basic)) { pipeline.basic(it) } }
        ai.setOnClickListener {
            run(getString(R.string.status_ai)) { src ->
                pipeline.aiUpscale(src) { done, total ->
                    runOnUiThread { status.text = getString(R.string.status_ai_progress, done, total) }
                }
            }
        }
        extend.setOnClickListener {
            val (rw, rh) = (ratioSpinner.selectedItem as String).split(":").map(String::toInt)
            val mode = CanvasExtender.Mode.entries[modeSpinner.selectedItemPosition]
            run(getString(R.string.status_extend)) { pipeline.extendCanvas(it, rw, rh, mode) }
        }
        save.setOnClickListener { result?.let(::saveToGallery) }
        updateButtons(busy = false)
    }

    override fun onDestroy() {
        pipeline.close()
        super.onDestroy()
    }

    private fun load(uri: Uri) = lifecycleScope.launch {
        val bmp = withContext(Dispatchers.IO) {
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(contentResolver, uri)) { d, _, _ ->
                d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE // 픽셀을 읽으려면 SW 비트맵이 필요
            }
        }
        val taken = withContext(Dispatchers.IO) { readTakenAt(uri) }
        source = bmp
        result = null
        photoDateTime = taken
        show(
            bmp,
            if (taken == null) getString(R.string.status_loaded, bmp.width, bmp.height)
            else getString(R.string.status_loaded_date, bmp.width, bmp.height, taken.format(TAKEN_FORMAT)),
        )
    }

    /** EXIF 촬영 시각 (원본 촬영 시각이 없으면 파일 수정 시각) */
    private fun readTakenAt(uri: Uri): LocalDateTime? = runCatching {
        contentResolver.openInputStream(uri)?.use { input ->
            val exif = ExifInterface(input)
            ExifDates.parse(exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL))
                ?: ExifDates.parse(exif.getAttribute(ExifInterface.TAG_DATETIME))
        }
    }.getOrNull()

    /** 직전 결과가 있으면 그 위에 이어서 적용한다 (예: 비율 확장 → AI 2배). 새 사진을 고르면 초기화된다. */
    private fun run(label: String, op: suspend (Bitmap) -> Bitmap) {
        val src = result ?: source ?: return
        updateButtons(busy = true)
        status.text = label
        lifecycleScope.launch {
            val started = System.currentTimeMillis()
            try {
                val out = op(src)
                result = out
                val sec = (System.currentTimeMillis() - started) / 1000.0
                show(out, getString(R.string.status_done, out.width, out.height, sec))
            } catch (e: FileNotFoundException) {
                status.text = getString(R.string.error_no_model)
            } catch (e: OutOfMemoryError) {
                status.text = getString(R.string.error_oom)
            } catch (e: Exception) {
                status.text = getString(R.string.error_generic, e.message ?: e.javaClass.simpleName)
            } finally {
                updateButtons(busy = false)
            }
        }
    }

    /** 큰 비트맵을 그대로 그리면 Canvas 크기 제한에 걸리므로 미리보기만 줄여서 보여준다. */
    private fun show(bmp: Bitmap, text: String) {
        val maxSide = 2048
        val s = maxSide.toFloat() / max(bmp.width, bmp.height)
        val preview = if (s < 1f) {
            Bitmap.createScaledBitmap(bmp, (bmp.width * s).toInt(), (bmp.height * s).toInt(), true)
        } else bmp
        imageView.setImageBitmap(preview)
        status.text = text
        updateButtons(busy = false)
    }

    private fun updateButtons(busy: Boolean) {
        val (pick, basic, ai, save, extend) = buttons
        val strava = buttons[5]
        strava.isEnabled = source != null
        pick.isEnabled = !busy
        basic.isEnabled = !busy && source != null
        ai.isEnabled = !busy && source != null
        extend.isEnabled = !busy && source != null
        save.isEnabled = !busy && result != null
    }

    private fun saveToGallery(bmp: Bitmap) = lifecycleScope.launch {
        val ok = withContext(Dispatchers.IO) {
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, "UPIK_${System.currentTimeMillis()}.jpg")
                put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/UPIK")
            }
            val uri = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                ?: return@withContext false
            contentResolver.openOutputStream(uri)?.use { bmp.compress(Bitmap.CompressFormat.JPEG, 95, it) } ?: false
        }
        Toast.makeText(
            this@MainActivity,
            if (ok) R.string.saved else R.string.save_failed,
            Toast.LENGTH_SHORT,
        ).show()
    }
}

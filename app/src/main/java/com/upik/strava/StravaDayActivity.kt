package com.upik.strava

import android.app.DatePickerDialog
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.upik.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.io.IOException
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

/**
 * 사진 촬영일의 Strava 기록을 보여주는 화면.
 *
 * 열리자마자 사진 날짜로 조회한다.
 * 1. 캐시에 있으면 즉시 보여준다 (오늘이나 어제 기록이면 뒤에서 한 번 더 확인).
 * 2. 캐시에 없고 30일보다 오래된 날짜면 "오래된 기록이라 불러와야 한다"고 안내한 뒤 불러와서 보여준다.
 * 3. 그 밖의 날짜는 바로 불러와서 보여준다.
 * 사진 시각과 1시간 안쪽으로 겹치는 활동은 맨 위에 "사진 시간대" 표시와 함께 나온다.
 */
class StravaDayActivity : AppCompatActivity() {

    private lateinit var repo: StravaRepository
    private val auth get() = repo.auth

    private lateinit var header: TextView
    private lateinit var status: TextView
    private lateinit var progress: ProgressBar
    private lateinit var list: LinearLayout
    private lateinit var btnConnect: Button
    private lateinit var btnRetry: Button

    /** 사진 EXIF의 촬영 시각 (없을 수 있음) */
    private var photoDateTime: LocalDateTime? = null
    private var date: LocalDate? = null
    private var loadJob: Job? = null

    private val photoTime: LocalDateTime?
        get() = photoDateTime?.takeIf { it.toLocalDate() == date }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_strava_day)
        repo = StravaRepository(applicationContext)

        header = findViewById(R.id.header)
        status = findViewById(R.id.strava_status)
        progress = findViewById(R.id.strava_progress)
        list = findViewById(R.id.workout_list)
        btnConnect = findViewById(R.id.btn_connect)
        btnRetry = findViewById(R.id.btn_retry)
        findViewById<Button>(R.id.btn_date).setOnClickListener { pickDate() }
        btnConnect.setOnClickListener { startActivity(auth.authorizeIntent()) }
        btnRetry.setOnClickListener { refresh() }

        photoDateTime = intent.getStringExtra(EXTRA_PHOTO_DATETIME)?.let(LocalDateTime::parse)
        date = savedInstanceState?.getString(STATE_DATE)?.let(LocalDate::parse) ?: photoDateTime?.toLocalDate()

        if (handleRedirect(intent)) return
        if (date == null) {
            header.text = getString(R.string.strava_title_no_date)
            status.text = getString(R.string.strava_no_exif_date)
            pickDate()
        } else {
            refresh()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleRedirect(intent)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        date?.let { outState.putString(STATE_DATE, it.toString()) }
    }

    /** Strava 승인 화면에서 돌아온 경우 */
    private fun handleRedirect(intent: Intent?): Boolean {
        val uri = intent?.data
        if (!auth.isRedirect(uri)) return false
        setIntent(Intent(this, javaClass)) // 화면 회전 등으로 다시 처리하지 않게
        status.text = getString(R.string.strava_connecting)
        progress.visibility = View.VISIBLE
        lifecycleScope.launch {
            val ok = runCatching { auth.handleRedirect(uri!!) }.getOrDefault(false)
            progress.visibility = View.GONE
            when {
                !ok -> status.text = getString(R.string.strava_connect_failed)
                date == null -> pickDate() // 앱이 백그라운드에서 종료됐다가 돌아온 경우
                else -> refresh()
            }
        }
        return true
    }

    private fun refresh() {
        loadJob?.cancel()
        btnRetry.visibility = View.GONE
        progress.visibility = View.GONE
        val d = date ?: return
        header.text = buildString {
            append(d.format(DATE_FORMAT))
            photoTime?.let { append(getString(R.string.strava_photo_time, it.format(TIME_FORMAT))) }
        }

        if (!auth.isConfigured) {
            btnConnect.visibility = View.GONE
            list.removeAllViews()
            status.text = getString(R.string.strava_not_configured)
            return
        }
        if (!auth.isConnected) {
            btnConnect.visibility = View.VISIBLE
            list.removeAllViews()
            status.text = getString(R.string.strava_need_connect)
            return
        }
        btnConnect.visibility = View.GONE

        val today = LocalDate.now()
        val cached = repo.cached(d, photoTime)
        if (cached != null) render(cached, getString(R.string.strava_from_cache))
        if (cached != null && !DayQuery.needsRefresh(d, today)) return

        val old = DayQuery.isOld(d, today)
        if (cached == null) {
            list.removeAllViews()
            status.text = if (old) {
                getString(R.string.strava_old_loading, DayQuery.daysAgo(d, today))
            } else {
                getString(R.string.strava_loading)
            }
        }
        progress.visibility = View.VISIBLE
        loadJob = lifecycleScope.launch {
            try {
                val day = repo.fetch(d, photoTime)
                render(day, getString(if (old && cached == null) R.string.strava_old_loaded else R.string.strava_loaded))
            } catch (e: CancellationException) {
                throw e
            } catch (e: StravaHttpException) {
                when (e.code) {
                    400, 401 -> { // 토큰이 만료되었거나 앱 연결이 해제됨 → 다시 연결
                        auth.disconnect()
                        refresh()
                    }
                    429 -> showError(getString(R.string.strava_rate_limited), cached == null)
                    else -> showError(getString(R.string.strava_error, e.code.toString()), cached == null)
                }
            } catch (e: IOException) {
                showError(getString(R.string.strava_network_error), cached == null)
            } catch (e: Exception) { // 예상하지 못한 응답 형식 등
                showError(getString(R.string.strava_error, e.javaClass.simpleName), cached == null)
            } finally {
                progress.visibility = View.GONE
            }
        }
    }

    private fun showError(message: String, nothingShown: Boolean) {
        status.text = if (nothingShown) message else getString(R.string.strava_showing_cache, message)
        btnRetry.visibility = View.VISIBLE
    }

    private fun render(day: List<StravaWorkout>, source: String) {
        list.removeAllViews()
        if (day.isEmpty()) {
            status.text = getString(R.string.strava_none, source)
            return
        }
        status.text = getString(R.string.strava_count, day.size, source)
        val inflater = layoutInflater
        day.forEach { w ->
            val v = inflater.inflate(R.layout.item_workout, list, false)
            v.findViewById<TextView>(R.id.badge).visibility =
                if (DayQuery.matchesPhoto(w, photoTime)) View.VISIBLE else View.GONE
            v.findViewById<TextView>(R.id.name).text = w.name
            v.findViewById<TextView>(R.id.meta).text = getString(
                R.string.workout_meta,
                WorkoutFormat.sportLabel(w.sportType),
                w.startLocal.format(TIME_FORMAT),
                w.endLocal.format(TIME_FORMAT),
            )
            v.findViewById<TextView>(R.id.stats).text = statsLine(w)
            v.findViewById<RouteView>(R.id.route).setPolyline(w.summaryPolyline)
            v.setOnClickListener {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.strava.com/activities/${w.id}")))
            }
            list.addView(v)
        }
    }

    private fun statsLine(w: StravaWorkout): String = listOfNotNull(
        w.distanceM.takeIf { it > 0 }?.let(WorkoutFormat::distance),
        WorkoutFormat.duration(w.movingTimeS),
        w.distanceM.takeIf { it > 0 }?.let { WorkoutFormat.speed(w.sportType, w.averageSpeedMps) },
        w.elevationGainM.takeIf { it >= 1 }?.let { "↑${it.roundToInt()} m" },
        w.averageHeartrate?.let { "♥ ${it.roundToInt()}" },
    ).joinToString("  ·  ")

    private fun pickDate() {
        val init = date ?: LocalDate.now()
        DatePickerDialog(this, { _, y, m, d ->
            date = LocalDate.of(y, m + 1, d)
            refresh()
        }, init.year, init.monthValue - 1, init.dayOfMonth).apply {
            datePicker.maxDate = System.currentTimeMillis()
        }.show()
    }

    companion object {
        private const val EXTRA_PHOTO_DATETIME = "photo_datetime"
        private const val STATE_DATE = "date"
        private val DATE_FORMAT = DateTimeFormatter.ofPattern("yyyy년 M월 d일 (E)", Locale.KOREAN)
        private val TIME_FORMAT = DateTimeFormatter.ofPattern("HH:mm")

        fun intent(context: Context, photoDateTime: LocalDateTime?): Intent =
            Intent(context, StravaDayActivity::class.java).apply {
                photoDateTime?.let { putExtra(EXTRA_PHOTO_DATETIME, it.toString()) }
            }
    }
}

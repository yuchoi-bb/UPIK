package com.upik.strava

import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlin.math.abs

/**
 * 사진 촬영일 하루치 Strava 기록을 찾기 위한 규칙 (Android 의존성 없음).
 *
 * 사진의 EXIF 시각과 Strava의 start_date_local은 둘 다 "그곳의 현지 시각"이다.
 * 여행지에서 찍은 사진은 휴대폰 시간대와 다를 수 있으므로, API에는 앞뒤로 14시간씩
 * 넉넉하게 요청한 다음 현지 날짜가 같은 활동만 남긴다.
 */
object DayQuery {
    /** 이보다 오래된 날짜는 "불러와야 한다"고 안내한다. */
    const val OLD_AFTER_DAYS = 30L
    private const val TZ_MARGIN_HOURS = 14L

    data class EpochRange(val after: Long, val before: Long)

    fun apiRange(date: LocalDate, zone: ZoneId): EpochRange {
        val start = date.atStartOfDay(zone).minusHours(TZ_MARGIN_HOURS).toEpochSecond()
        val end = date.plusDays(1).atStartOfDay(zone).plusHours(TZ_MARGIN_HOURS).toEpochSecond()
        return EpochRange(start, end)
    }

    fun daysAgo(date: LocalDate, today: LocalDate): Long = ChronoUnit.DAYS.between(date, today)

    fun isOld(date: LocalDate, today: LocalDate): Boolean = daysAgo(date, today) > OLD_AFTER_DAYS

    /** 오늘이나 어제 기록은 아직 업로드 중일 수 있으므로 캐시가 있어도 다시 확인한다. */
    fun needsRefresh(date: LocalDate, today: LocalDate): Boolean = daysAgo(date, today) <= 1

    /**
     * 그날 활동만 남기고, 사진 시각이 있으면 가까운 순서로 정렬한다 (없으면 시작 시각 순서).
     */
    fun forDay(all: List<StravaWorkout>, date: LocalDate, photoTime: LocalDateTime?): List<StravaWorkout> {
        val day = all.filter { it.startLocal.toLocalDate() == date }
        return if (photoTime == null) day.sortedBy { it.startLocal }
        else day.sortedWith(compareBy({ minutesFrom(it, photoTime) }, { it.startLocal }))
    }

    /** 사진 시각이 활동 중이면 0, 아니면 활동 시작이나 끝에서 몇 분 떨어졌는지. */
    fun minutesFrom(w: StravaWorkout, photoTime: LocalDateTime): Long = when {
        photoTime.isBefore(w.startLocal) -> Duration.between(photoTime, w.startLocal).toMinutes()
        photoTime.isAfter(w.endLocal) -> Duration.between(w.endLocal, photoTime).toMinutes()
        else -> 0
    }.let(::abs)

    /** 사진 시각 기준 앞뒤 1시간 안이면 "이 사진의 기록"으로 표시한다. */
    fun matchesPhoto(w: StravaWorkout, photoTime: LocalDateTime?): Boolean =
        photoTime != null && minutesFrom(w, photoTime) <= 60
}

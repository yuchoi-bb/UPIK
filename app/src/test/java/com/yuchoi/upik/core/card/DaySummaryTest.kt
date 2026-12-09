package com.yuchoi.upik.core.card

import com.yuchoi.upik.core.strava.StravaActivity
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

class DaySummaryTest {

    private fun act(id: Long, sport: String, meters: Double, sec: Int, at: String, name: String = sport) = StravaActivity(
        id = id, name = name, sportType = sport, startLocal = LocalDateTime.parse(at),
        distanceMeters = meters, movingTimeSec = sec, elapsedTimeSec = sec, elevationGainMeters = 0.0,
        averageHeartrate = null, maxHeartrate = null, hasHeartrate = false, summaryPolyline = null,
    )

    private val day = LocalDate.parse("2026-12-09")
    private val list = listOf(
        act(4, "Ride", 30200.0, 3825, "2026-12-09T18:00:00"),
        act(3, "WeightTraining", 0.0, 2700, "2026-12-09T12:10:00"),
        act(2, "Run", 10020.0, 3128, "2026-12-09T06:30:00", "아침 조깅"),
        act(1, "Swim", 1500.0, 1875, "2026-12-08T20:00:00"),
    )

    @Test
    fun todayOnlyOldestFirst() {
        val today = DaySummary.of(list, day)
        assertEquals(listOf(2L, 3L, 4L), today.map { it.id })
    }

    @Test
    fun measureFitsTheSport() {
        val run = DaySummary.row(list[2])
        assertEquals(DayRow("러닝", "아침 조깅", "10.02 km", "52:08", "페이스", "5:12 /km"), run)
        val ride = DaySummary.row(list[0])
        assertEquals("속도", ride.rateLabel)
        assertEquals("28.4 km/h", ride.rate)
        assertEquals("1:03:45", ride.time)
        val weights = DaySummary.row(list[1])
        assertEquals("-", weights.distance)
        assertEquals("-", weights.rate)
        assertEquals("45:00", weights.time)
        val swim = DaySummary.row(list[3])
        assertEquals("1,500 m", swim.distance)
        assertEquals("2:05 /100m", swim.rate)
    }

    @Test
    fun totalsAndSports() {
        val today = DaySummary.of(list, day)
        assertEquals("운동 3개 · 2:40:53 · 40.2 km", DaySummary.totals(today))
        assertEquals("러닝 1회 10.0 km · 웨이트 트레이닝 1회 45:00 · 라이딩 1회 30.2 km", DaySummary.bySport(today))
    }
}

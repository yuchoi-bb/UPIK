package com.upik.strava

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

class DayQueryTest {

    private fun w(id: Long, start: String, elapsedMin: Int = 60) = StravaWorkout(
        id = id, name = "w$id", sportType = "Run", startLocal = LocalDateTime.parse(start),
        distanceM = 10000.0, movingTimeS = elapsedMin * 60, elapsedTimeS = elapsedMin * 60,
        elevationGainM = 0.0, averageSpeedMps = 3.0, averageHeartrate = null, summaryPolyline = null,
    )

    @Test fun apiRangeCoversWholeDayPlusMargins() {
        val zone = ZoneId.of("Asia/Seoul")
        val r = DayQuery.apiRange(LocalDate.of(2024, 5, 1), zone)
        val dayStart = LocalDate.of(2024, 5, 1).atStartOfDay(zone).toEpochSecond()
        assertEquals(dayStart - 14 * 3600, r.after)
        assertEquals(dayStart + (24 + 14) * 3600, r.before)
    }

    @Test fun oldAndRefreshRules() {
        val today = LocalDate.of(2026, 12, 5)
        assertFalse(DayQuery.isOld(today.minusDays(30), today))
        assertTrue(DayQuery.isOld(today.minusDays(31), today))
        assertTrue(DayQuery.needsRefresh(today, today))
        assertTrue(DayQuery.needsRefresh(today.minusDays(1), today))
        assertFalse(DayQuery.needsRefresh(today.minusDays(2), today))
    }

    @Test fun filtersByLocalDateAndSortsByStartWithoutPhotoTime() {
        val all = listOf(w(1, "2024-05-01T18:00:00"), w(2, "2024-04-30T23:30:00"), w(3, "2024-05-01T06:00:00"), w(4, "2024-05-02T00:10:00"))
        val day = DayQuery.forDay(all, LocalDate.of(2024, 5, 1), null)
        assertEquals(listOf(3L, 1L), day.map { it.id })
    }

    @Test fun sortsByClosenessToPhotoTime() {
        val all = listOf(w(1, "2024-05-01T06:00:00"), w(2, "2024-05-01T17:30:00"), w(3, "2024-05-01T12:00:00"))
        val photo = LocalDateTime.parse("2024-05-01T18:10:00") // 2번 활동(17:30–18:30) 도중
        val day = DayQuery.forDay(all, LocalDate.of(2024, 5, 1), photo)
        assertEquals(listOf(2L, 3L, 1L), day.map { it.id })
        assertTrue(DayQuery.matchesPhoto(day[0], photo))
        assertFalse(DayQuery.matchesPhoto(day[1], photo))
    }

    @Test fun minutesFromBeforeDuringAfter() {
        val x = w(1, "2024-05-01T10:00:00", elapsedMin = 30)
        assertEquals(15, DayQuery.minutesFrom(x, LocalDateTime.parse("2024-05-01T09:45:00")))
        assertEquals(0, DayQuery.minutesFrom(x, LocalDateTime.parse("2024-05-01T10:20:00")))
        assertEquals(50, DayQuery.minutesFrom(x, LocalDateTime.parse("2024-05-01T11:20:00")))
        assertFalse(DayQuery.matchesPhoto(x, null))
    }
}

package com.yuchoi.upik.core.strava

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ActivityPagingTest {

    private fun a(id: Long) = StravaActivity(
        id = id, name = "A$id", sportType = "Run", startLocal = null,
        distanceMeters = 5000.0, movingTimeSec = 1500, elapsedTimeSec = 1500,
        elevationGainMeters = 0.0, averageHeartrate = null, maxHeartrate = null,
        hasHeartrate = false, summaryPolyline = null,
    )

    @Test
    fun olderPageIsAppendedWithoutDuplicates() {
        val first = (30L downTo 1L).map { a(it) }
        // A new activity was recorded meanwhile, so page 2 starts with the last one already shown.
        val second = listOf(a(1), a(0))
        val all = ActivityPaging.merge(first, second)
        assertEquals(31, all.size)
        assertEquals(0L, all.last().id)
    }

    @Test
    fun shortPageIsTheLast() {
        assertTrue(ActivityPaging.isLast(listOf(a(1)), 30))
        assertTrue(ActivityPaging.isLast(emptyList(), 30))
        assertFalse(ActivityPaging.isLast((1L..30L).map { a(it) }, 30))
    }
}

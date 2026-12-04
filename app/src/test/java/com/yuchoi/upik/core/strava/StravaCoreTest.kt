package com.yuchoi.upik.core.strava

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

class StravaCoreTest {

    private fun activity(
        id: Long = 1,
        sport: String = "Run",
        start: LocalDateTime? = LocalDateTime.of(2026, 12, 4, 7, 0),
        distance: Double = 10_020.0,
        moving: Int = 3128,
        elapsed: Int = 3300,
    ) = StravaActivity(
        id = id,
        name = "Morning Run",
        sportType = sport,
        startLocal = start,
        distanceMeters = distance,
        movingTimeSec = moving,
        elapsedTimeSec = elapsed,
        elevationGainMeters = 123.4,
        averageHeartrate = 151.6,
        maxHeartrate = 178.0,
        hasHeartrate = true,
        summaryPolyline = null,
    )

    // ---- formatting

    @Test
    fun formatsDistancePaceAndTime() {
        assertEquals("10.02 km", StravaFormat.distance(10_020.0))
        assertEquals("52:08", StravaFormat.duration(3128))
        assertEquals("1:02:03", StravaFormat.duration(3723))
        assertEquals("5:12 /km", StravaFormat.pace(10_020.0, 3128))
        assertEquals("2:05 /100m", StravaFormat.pace(1000.0, 1250, 100))
        assertEquals("28.4 km/h", StravaFormat.speed(28_400.0, 3600))
        assertNull(StravaFormat.pace(0.0, 100))
    }

    @Test
    fun statsUsePaceForRunsAndSpeedForRides() {
        assertEquals(
            listOf("거리" to "10.02 km", "페이스" to "5:12 /km", "시간" to "52:08"),
            StravaFormat.statsItems(activity()),
        )
        val ride = StravaFormat.statsItems(activity(sport = "Ride", distance = 28_400.0, moving = 3600))
        assertEquals("속도" to "28.4 km/h", ride[1])
        // Workouts without distance (e.g. weight training) only show time.
        assertEquals(listOf("시간" to "52:08"), StravaFormat.statsItems(activity(sport = "WeightTraining", distance = 0.0)))
    }

    @Test
    fun captions() {
        assertEquals("고도 +123 m", StravaFormat.elevationCaption(activity()))
        assertEquals("심박 평균 152 · 최고 178", StravaFormat.heartrateCaption(151.6, 178.0))
        assertNull(StravaFormat.heartrateCaption(null, 170.0))
        assertEquals("12/4 07:00 · 10.02 km · 52:08", StravaFormat.listLine(activity()))
    }

    // ---- polyline

    @Test
    fun decodesGoogleReferencePolyline() {
        val points = Polyline.decode("_p~iF~ps|U_ulLnnqC_mqNvxq`@")
        assertEquals(3, points.size)
        assertEquals(38.5, points[0].lat, 1e-6)
        assertEquals(-120.2, points[0].lng, 1e-6)
        assertEquals(40.7, points[1].lat, 1e-6)
        assertEquals(-120.95, points[1].lng, 1e-6)
        assertEquals(43.252, points[2].lat, 1e-6)
        assertEquals(-126.453, points[2].lng, 1e-6)
    }

    @Test
    fun truncatedPolylineDoesNotCrash() {
        assertEquals(1, Polyline.decode("_p~iF~ps|U_ulL").size)
        assertTrue(Polyline.decode("").isEmpty())
    }

    // ---- matching

    @Test
    fun matchesPhotoTakenDuringOrAfterActivity() {
        val morning = activity(id = 1, start = LocalDateTime.of(2026, 12, 4, 7, 0))
        val evening = activity(id = 2, start = LocalDateTime.of(2026, 12, 4, 19, 0))
        val list = listOf(evening, morning)
        assertEquals(1L, ActivityMatcher.bestMatch(list, LocalDateTime.of(2026, 12, 4, 7, 30))?.id)
        assertEquals(1L, ActivityMatcher.bestMatch(list, LocalDateTime.of(2026, 12, 4, 9, 0))?.id)
        assertEquals(2L, ActivityMatcher.bestMatch(list, LocalDateTime.of(2026, 12, 4, 18, 45))?.id)
        assertNull(ActivityMatcher.bestMatch(list, LocalDateTime.of(2026, 12, 4, 14, 0)))
        assertNull(ActivityMatcher.bestMatch(list, null))
    }

    // ---- graphs and route

    @Test
    fun downsampleAveragesBuckets() {
        val xs = DoubleArray(10) { it.toDouble() }
        val ys = DoubleArray(10) { it * 10.0 }
        val d = GraphMath.downsample(xs, ys, 5)
        assertEquals(5, d.xs.size)
        assertEquals(0.5, d.xs[0], 1e-9)
        assertEquals(5.0, d.ys[0], 1e-9)
        assertEquals(85.0, d.ys[4], 1e-9)
    }

    @Test
    fun movingAverageSmoothsSpikes() {
        val smoothed = GraphMath.movingAverage(doubleArrayOf(0.0, 0.0, 9.0, 0.0, 0.0), 3)
        assertEquals(3.0, smoothed[2], 1e-9)
        assertEquals(0.0, smoothed[0], 1e-9)
    }

    @Test
    fun pointsFitTheRectangle() {
        val pts = GraphMath.toPoints(doubleArrayOf(0.0, 5.0, 10.0), doubleArrayOf(100.0, 200.0, 150.0), 10f, 20f, 100f, 50f)
        assertEquals(10f, pts[0], 1e-4f)
        assertEquals(110f, pts[4], 1e-4f)
        for (i in 1 until pts.size step 2) assertTrue(pts[i] in 20f..70f)
        // Highest value is nearest the top.
        assertTrue(pts[3] < pts[1] && pts[3] < pts[5])
        // Flat series must not divide by zero.
        val flat = GraphMath.toPoints(doubleArrayOf(0.0, 1.0), doubleArrayOf(5.0, 5.0), 0f, 0f, 10f, 10f)
        assertEquals(5f, flat[1], 1e-4f)
    }

    @Test
    fun routeProjectionKeepsShapeAndPadding() {
        // A route twice as long north-south as east-west (near the equator).
        val route = listOf(LatLng(0.0, 0.0), LatLng(0.02, 0.0), LatLng(0.02, 0.01))
        val p = GraphMath.projectRoute(route, maxSize = 1000, padding = 20f)
        assertEquals(1000, p.height)
        assertTrue(p.width in 500..520)
        // Start point is at the bottom-left (south-west) inside the padding.
        assertEquals(20f, p.coords[0], 1f)
        assertEquals(980f, p.coords[1], 1f)
    }

    @Test
    fun heartrateSeriesDropsZeros() {
        val streams = ActivityStreams(
            distance = doubleArrayOf(0.0, 10.0, 20.0, 30.0),
            heartrate = intArrayOf(0, 120, 0, 140),
        )
        val s = GraphMath.heartrateSeries(streams)!!
        assertEquals(2, s.xs.size)
        assertEquals(10.0, s.xs[0], 1e-9)
    }

    @Test
    fun routePrefersStreamThenPolyline() {
        val streamRoute = listOf(LatLng(1.0, 1.0), LatLng(1.1, 1.1))
        assertEquals(streamRoute, GraphMath.routePoints(ActivityStreams(latlng = streamRoute), "_p~iF~ps|U_ulLnnqC"))
        assertEquals(2, GraphMath.routePoints(null, "_p~iF~ps|U_ulLnnqC")?.size)
        assertNull(GraphMath.routePoints(ActivityStreams(), null))
    }

    @Test
    fun simplifyKeepsEnds() {
        val pts = List(1000) { LatLng(it.toDouble(), 0.0) }
        val s = GraphMath.simplify(pts, 100)
        assertEquals(100, s.size)
        assertEquals(pts.first(), s.first())
        assertEquals(pts.last(), s.last())
    }
}

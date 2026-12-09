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

    // ---- card look

    @Test
    fun cardStatsFollowTheReferenceLayout() {
        // 8.19 km in 39:27 → 4:49 /km
        val run = StravaFormat.cardStats(activity(distance = 8_190.0, moving = 2367))
        assertEquals(
            listOf(
                StatValue("지속 시간", "39'27"),
                StatValue("거리", "8.19", "km"),
                StatValue("평균 페이스", "04'49", "/km"),
            ),
            run,
        )
        val long = StravaFormat.cardStats(activity(distance = 11_450.0, moving = 4400))
        assertEquals("1:13'20", long[0].value)
        val ride = StravaFormat.cardStats(activity(sport = "Ride", distance = 28_400.0, moving = 3600))
        assertEquals(StatValue("평균 속도", "28.4", "km/h"), ride[2])
        // No distance (gym class): duration with heart rate.
        val gym = StravaFormat.cardStats(activity(sport = "Workout", distance = 0.0, moving = 3085))
        assertEquals(
            listOf(
                StatValue("지속 시간", "51'25"),
                StatValue("평균 심박수", "152", "bpm"),
                StatValue("최고 심박수", "178", "bpm"),
            ),
            gym,
        )
    }

    @Test
    fun cardNumberStyle() {
        assertEquals("04'49", StravaFormat.cardPace(289.4))
        assertEquals("12'05", StravaFormat.cardPace(725.0))
        assertEquals("00'00", StravaFormat.cardDuration(-5))
        assertEquals("10:00'00", StravaFormat.cardDuration(36_000))
    }

    @Test
    fun sportNamesAndDate() {
        assertEquals("러닝", StravaFormat.sportLabel("Run"))
        assertEquals("웨이트 트레이닝", StravaFormat.sportLabel("WeightTraining"))
        assertEquals("Ice Hockey", StravaFormat.sportLabel("IceHockey"))
        assertEquals("2025/02/18 19:39", StravaFormat.dateTime(LocalDateTime.of(2025, 2, 18, 19, 39)))
    }

    @Test
    fun speedSeriesKeepsStopsAndPrefersVelocityStream() {
        val n = 100
        val distance = DoubleArray(n) { it * 3.0 }
        val time = IntArray(n) { it }
        // 3 m/s with a stop (0 m/s) in the middle: the stop stays in as a drop.
        val velocity = DoubleArray(n) { if (it in 40..49) 0.0 else 3.0 }
        val s = GraphMath.speedSeries(ActivityStreams(distance = distance, time = time, velocity = velocity))!!
        assertEquals(3.0, s.ys.first(), 1e-9)
        assertTrue(s.ys.any { it < 0.5 })
        // Without velocity_smooth: derived from distance/time.
        val derived = GraphMath.speedSeries(ActivityStreams(distance = distance, time = time))!!
        assertEquals(3.0, derived.ys[derived.ys.size / 2], 1e-9)
        assertNull(GraphMath.speedSeries(ActivityStreams(time = time)))
    }

    @Test
    fun graphsRunOverTimeLikeStrava() {
        val streams = ActivityStreams(
            time = intArrayOf(0, 10, 20),
            distance = doubleArrayOf(0.0, 50.0, 60.0),
            heartrate = intArrayOf(120, 150, 140),
        )
        val hr = GraphMath.heartrateSeries(streams)!!
        assertEquals(listOf(0.0, 10.0, 20.0), hr.xs.toList())
        // Without a time stream the distance is used.
        assertEquals(50.0, GraphMath.timeAxis(ActivityStreams(distance = doubleArrayOf(0.0, 50.0)), 2)[1], 1e-9)
    }

    @Test
    fun flatRunKeepsAFlatElevationScale() {
        val flat = Series(doubleArrayOf(0.0, 1.0, 2.0), doubleArrayOf(11.0, 12.5, 12.0))
        val r = GraphMath.elevationRange(flat)
        assertEquals(GraphMath.MIN_ELEVATION_SPAN, r.endInclusive - r.start, 1e-9)
        assertEquals(11.75, (r.start + r.endInclusive) / 2, 1e-9)
        val hilly = Series(doubleArrayOf(0.0, 1.0), doubleArrayOf(10.0, 80.0))
        assertEquals(10.0..80.0, GraphMath.elevationRange(hilly))
    }

    @Test
    fun paceScaleLikeStravasChart() {
        // Intervals: half the time at 5.58 m/s (2:59 /km), walking recoveries at 1.2 m/s
        // (13:53 /km), some stops.
        val speeds = DoubleArray(1000) { i ->
            when {
                i % 100 < 50 -> 5.58
                i % 100 < 95 -> 1.2
                else -> 0.0
            }
        }
        val scale = GraphMath.paceScale(speeds, 1000.0, averagePace = 324.0)!!
        assertEquals("2:59", StravaFormat.paceValue(scale.fastest))
        // Walking is slower than twice the 5:24 average, so the floor is 10:48.
        assertEquals("10:48", StravaFormat.paceValue(scale.slowest))
        // Jogging recoveries (1.6 m/s = 10:25 /km) are within it and set the floor themselves.
        val jog = DoubleArray(100) { if (it < 50) 5.58 else 1.6 }
        assertEquals("10:25", StravaFormat.paceValue(GraphMath.paceScale(jog, 1000.0, 324.0)!!.slowest))
        // Stops and slower parts sit on the floor; efforts keep their pace.
        assertEquals(scale.slowest, GraphMath.paceOnScale(0.0, 1000.0, scale), 1e-9)
        assertEquals(scale.slowest, GraphMath.paceOnScale(1.0, 1000.0, scale), 1e-9)
        assertEquals(1000.0 / 4.0, GraphMath.paceOnScale(4.0, 1000.0, scale), 1e-9)
        assertNull(GraphMath.paceScale(DoubleArray(10), 1000.0, null))
    }

    @Test
    fun fixedYRangeMapsToTheFrame() {
        val pts = GraphMath.toPoints(
            doubleArrayOf(0.0, 1.0), doubleArrayOf(60.0, 121.0), 0f, 0f, 100f, 50f,
            yRange = 60.0..121.0,
        )
        assertEquals(50f, pts[1], 1e-4f) // minimum on the bottom edge
        assertEquals(0f, pts[3], 1e-4f) // maximum on the top edge
    }
}

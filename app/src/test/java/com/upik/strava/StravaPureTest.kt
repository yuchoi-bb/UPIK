package com.upik.strava

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDateTime

class StravaPureTest {

    @Test fun exifParsing() {
        assertEquals(LocalDateTime.of(2024, 5, 1, 7, 12, 3), ExifDates.parse("2024:05:01 07:12:03"))
        assertEquals(LocalDateTime.of(2024, 5, 1, 7, 12, 3), ExifDates.parse("2024:05:01 07:12:03\u0000"))
        assertNull(ExifDates.parse("0000:00:00 00:00:00"))
        assertNull(ExifDates.parse(""))
        assertNull(ExifDates.parse(null))
        assertNull(ExifDates.parse("garbage-value-here!!"))
    }

    @Test fun polylineDecodesGoogleReferenceExample() {
        val pts = Polyline.decode("_p~iF~ps|U_ulLnnqC_mqNvxq`@")
        assertEquals(listOf(38.5 to -120.2, 40.7 to -120.95, 43.252 to -126.453), pts)
    }

    @Test fun polylineEmpty() = assertEquals(emptyList<Pair<Double, Double>>(), Polyline.decode(""))

    @Test fun formatting() {
        assertEquals("1:02:05", WorkoutFormat.duration(3725))
        assertEquals("10:05", WorkoutFormat.duration(605))
        assertEquals("10.03 km", WorkoutFormat.distance(10034.0))
        assertEquals("5'00\"/km", WorkoutFormat.speed("Run", 1000.0 / 300))
        assertEquals("2'00\"/100m", WorkoutFormat.speed("Swim", 100.0 / 120))
        assertEquals("36.0 km/h", WorkoutFormat.speed("Ride", 10.0))
        assertNull(WorkoutFormat.speed("Ride", 0.0))
        assertEquals("달리기", WorkoutFormat.sportLabel("Run"))
        assertEquals("Kitesurf", WorkoutFormat.sportLabel("Kitesurf"))
    }
}

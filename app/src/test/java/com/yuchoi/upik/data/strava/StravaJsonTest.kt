package com.yuchoi.upik.data.strava

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

class StravaJsonTest {

    @Test
    fun parsesToken() {
        val t = parseToken("""{"token_type":"Bearer","expires_at":1796400000,"expires_in":21600,"refresh_token":"r1","access_token":"a1","athlete":{"id":1}}""")
        assertEquals("a1", t.accessToken)
        assertEquals("r1", t.refreshToken)
        assertEquals(1796400000L, t.expiresAtEpochSec)
    }

    @Test
    fun parsesActivities() {
        val json = """
            [
              {"id": 16000000001, "name": "Morning Run", "sport_type": "Run", "type": "Run",
               "start_date": "2026-12-03T22:00:00Z", "start_date_local": "2026-12-04T07:00:00Z",
               "distance": 10020.5, "moving_time": 3128, "elapsed_time": 3300,
               "total_elevation_gain": 123.4, "has_heartrate": true,
               "average_heartrate": 151.6, "max_heartrate": 178.0,
               "map": {"id": "a1", "summary_polyline": "_p~iF~ps|U_ulLnnqC"}},
              {"id": 2, "name": "Lift", "type": "WeightTraining", "start_date_local": "",
               "distance": 0, "moving_time": 1800, "elapsed_time": 1800,
               "total_elevation_gain": 0, "has_heartrate": false,
               "map": {"id": "a2", "summary_polyline": null}}
            ]
        """.trimIndent()
        val list = parseActivities(json)
        assertEquals(2, list.size)
        val run = list[0]
        assertEquals(16000000001L, run.id)
        assertEquals("Run", run.sportType)
        assertEquals(LocalDateTime.of(2026, 12, 4, 7, 0), run.startLocal)
        assertEquals(151.6, run.averageHeartrate!!, 1e-9)
        assertTrue(run.hasRoute)

        val lift = list[1]
        assertEquals("WeightTraining", lift.sportType)
        assertNull(lift.startLocal)
        assertNull(lift.averageHeartrate)
        assertFalse(lift.hasRoute)
    }

    @Test
    fun parsesStreamsKeyedByType() {
        val json = """
            {
              "latlng": {"data": [[37.5, 127.0], [37.501, 127.002]], "series_type": "distance"},
              "distance": {"data": [0.0, 210.5]},
              "altitude": {"data": [12.0, 14.5]},
              "heartrate": {"data": [120, 131]},
              "time": {"data": [0, 60]},
              "velocity_smooth": {"data": [0.0, 3.5]}
            }
        """.trimIndent()
        val s = parseStreams(json)
        assertEquals(2, s.latlng!!.size)
        assertEquals(127.002, s.latlng!![1].lng, 1e-9)
        assertEquals(210.5, s.distance!![1], 1e-9)
        assertEquals(131, s.heartrate!![1])
        assertEquals(60, s.time!![1])
        assertEquals(3.5, s.velocity!![1], 1e-9)
    }

    @Test
    fun tokenErrorShowsHintAndExactDetails() {
        val e = stravaError(
            StravaStep.TOKEN,
            400,
            """{"message":"Bad Request","errors":[{"resource":"Application","field":"client_secret","code":"invalid"}]}""",
        )
        assertEquals(400, e.code)
        val msg = e.message!!
        assertTrue(msg, msg.startsWith("Client Secret이 맞지 않아요"))
        assertTrue(msg, msg.contains("[토큰 발급 실패 · HTTP 400 · Bad Request · Application.client_secret invalid]"))
    }

    @Test
    fun expiredLoginOnApiCall() {
        val e = stravaError(
            StravaStep.ACTIVITIES,
            401,
            """{"message":"Authorization Error","errors":[{"resource":"Athlete","field":"access_token","code":"invalid"}]}""",
        )
        assertTrue(e.message!!, e.message!!.startsWith("Strava 로그인이 만료됐어요"))
        assertTrue(e.message!!.contains("Athlete.access_token invalid"))
    }

    @Test
    fun nonJsonErrorKeepsStatusAndBody() {
        val e = stravaError(StravaStep.STREAMS, 503, "<html>Service Unavailable</html>")
        assertEquals("[기록 데이터 실패 · HTTP 503 · <html>Service Unavailable</html>]", e.message)
    }

    @Test
    fun missingStreamsAreNull() {
        val s = parseStreams("""{"time": {"data": [0, 1, 2]}}""")
        assertNull(s.altitude)
        assertNull(s.heartrate)
        assertNull(s.latlng)
    }
}

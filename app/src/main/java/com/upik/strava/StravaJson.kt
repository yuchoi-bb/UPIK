package com.upik.strava

import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDateTime

/** Strava 응답과 캐시는 같은 JSON 형식을 쓴다 (캐시에는 필요한 필드만 남겨 저장). */
internal object StravaJson {

    fun parseList(text: String): List<StravaWorkout> {
        val arr = JSONArray(text)
        return (0 until arr.length()).map { parse(arr.getJSONObject(it)) }
    }

    fun toJson(list: List<StravaWorkout>): String = JSONArray().apply {
        list.forEach { w ->
            put(JSONObject().apply {
                put("id", w.id)
                put("name", w.name)
                put("sport_type", w.sportType)
                put("start_date_local", w.startLocal.toString())
                put("distance", w.distanceM)
                put("moving_time", w.movingTimeS)
                put("elapsed_time", w.elapsedTimeS)
                put("total_elevation_gain", w.elevationGainM)
                put("average_speed", w.averageSpeedMps)
                w.averageHeartrate?.let { put("average_heartrate", it) }
                w.summaryPolyline?.let { put("map", JSONObject().put("summary_polyline", it)) }
            })
        }
    }.toString()

    private fun parse(o: JSONObject) = StravaWorkout(
        id = o.getLong("id"),
        name = o.optString("name"),
        sportType = o.optString("sport_type").ifEmpty { o.optString("type") },
        // Strava는 현지 시각에도 "Z"를 붙여 보낸다 → 앞 19자리만 사용
        startLocal = LocalDateTime.parse(o.getString("start_date_local").take(19)),
        distanceM = o.optDouble("distance", 0.0),
        movingTimeS = o.optInt("moving_time"),
        elapsedTimeS = o.optInt("elapsed_time"),
        elevationGainM = o.optDouble("total_elevation_gain", 0.0),
        averageSpeedMps = o.optDouble("average_speed", 0.0),
        averageHeartrate = if (o.has("average_heartrate")) o.getDouble("average_heartrate") else null,
        summaryPolyline = o.optJSONObject("map")?.optString("summary_polyline")?.ifEmpty { null },
    )
}

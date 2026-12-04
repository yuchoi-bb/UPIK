package com.yuchoi.upik.core.strava

/** Decoder for Google's encoded polyline format (used by Strava's `summary_polyline`). */
object Polyline {

    fun decode(encoded: String): List<LatLng> {
        val points = ArrayList<LatLng>()
        var index = 0
        var lat = 0
        var lng = 0
        val n = encoded.length
        while (index < n) {
            val dLat = next(encoded, index) ?: break
            index = dLat.second
            val dLng = next(encoded, index) ?: break
            index = dLng.second
            lat += dLat.first
            lng += dLng.first
            points.add(LatLng(lat / 1e5, lng / 1e5))
        }
        return points
    }

    /** Reads one signed value starting at [start]; returns (value, next index) or null if truncated. */
    private fun next(s: String, start: Int): Pair<Int, Int>? {
        var index = start
        var result = 0
        var shift = 0
        while (true) {
            if (index >= s.length) return null
            val b = s[index++].code - 63
            result = result or ((b and 0x1f) shl shift)
            shift += 5
            if (b < 0x20) break
        }
        val value = if ((result and 1) != 0) (result shr 1).inv() else (result shr 1)
        return value to index
    }
}

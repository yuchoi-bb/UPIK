package com.upik.strava

/** Strava map.summary_polyline (Google Encoded Polyline) 디코더. 결과는 (위도, 경도) 목록. */
object Polyline {
    fun decode(encoded: String): List<Pair<Double, Double>> {
        val out = ArrayList<Pair<Double, Double>>()
        var i = 0
        var lat = 0
        var lng = 0
        while (i < encoded.length) {
            var shift = 0
            var result = 0
            var b: Int
            do {
                b = encoded[i++].code - 63
                result = result or ((b and 0x1f) shl shift)
                shift += 5
            } while (b >= 0x20 && i < encoded.length)
            lat += if (result and 1 != 0) (result shr 1).inv() else result shr 1

            if (i >= encoded.length) break
            shift = 0
            result = 0
            do {
                b = encoded[i++].code - 63
                result = result or ((b and 0x1f) shl shift)
                shift += 5
            } while (b >= 0x20 && i < encoded.length)
            lng += if (result and 1 != 0) (result shr 1).inv() else result shr 1

            out += lat / 1e5 to lng / 1e5
        }
        return out
    }
}

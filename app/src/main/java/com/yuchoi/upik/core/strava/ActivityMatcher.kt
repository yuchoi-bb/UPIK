package com.yuchoi.upik.core.strava

import java.time.Duration
import java.time.LocalDateTime

/** Suggests the activity a photo belongs to, using the photo's capture time. */
object ActivityMatcher {

    /**
     * Picks the activity whose time window (start − [before] … end + [after]) contains
     * [photoTime], preferring the one closest to the photo. Null when nothing fits.
     */
    fun bestMatch(
        activities: List<StravaActivity>,
        photoTime: LocalDateTime?,
        before: Duration = Duration.ofMinutes(30),
        after: Duration = Duration.ofHours(3),
    ): StravaActivity? {
        if (photoTime == null) return null
        var best: StravaActivity? = null
        var bestGap: Duration? = null
        for (a in activities) {
            val start = a.startLocal ?: continue
            val end = start.plusSeconds(a.elapsedTimeSec.coerceAtLeast(0).toLong())
            if (photoTime.isBefore(start.minus(before)) || photoTime.isAfter(end.plus(after))) continue
            val gap = when {
                photoTime.isBefore(start) -> Duration.between(photoTime, start)
                photoTime.isAfter(end) -> Duration.between(end, photoTime)
                else -> Duration.ZERO
            }
            if (bestGap == null || gap < bestGap) {
                best = a
                bestGap = gap
            }
        }
        return best
    }
}

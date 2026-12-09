package com.yuchoi.upik.core.strava

/** Paging through the athlete's activities (newest first), a page at a time. */
object ActivityPaging {

    /**
     * Appends an older [page] to [loaded], skipping activities already listed (pages shift
     * by one when a new activity is recorded while browsing).
     */
    fun merge(loaded: List<StravaActivity>, page: List<StravaActivity>): List<StravaActivity> {
        val seen = loaded.mapTo(HashSet()) { it.id }
        return loaded + page.filter { seen.add(it.id) }
    }

    /** A page shorter than [pageSize] is the last one: nothing older on Strava. */
    fun isLast(page: List<StravaActivity>, pageSize: Int): Boolean = page.size < pageSize
}

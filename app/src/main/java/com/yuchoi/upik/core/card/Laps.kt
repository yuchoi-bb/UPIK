package com.yuchoi.upik.core.card

import kotlin.math.abs
import kotlin.math.max

/** One lap from `GET /activities/{id}/laps` (a Garmin lap synced to Strava, or an auto-split). */
data class Lap(
    val index: Int,
    val distanceMeters: Double,
    val movingSec: Int,
    val elapsedSec: Int,
    /** m/s */
    val averageSpeed: Double,
    val averageHeartrate: Double? = null,
    val maxHeartrate: Double? = null,
    /** Sample indices into the activity's streams. */
    val startIndex: Int = 0,
    val endIndex: Int = 0,
) {
    /** Seconds per km (or per [unit] metres), null when the lap didn't move. */
    fun pacePer(unit: Double = 1000.0): Double? {
        val sec = if (movingSec > 0) movingSec else elapsedSec
        return if (distanceMeters < 1.0 || sec <= 0) null else sec / (distanceMeters / unit)
    }

    /** Duration shown in tables: moving time, or elapsed when nothing was recorded as moving. */
    val shownSec: Int get() = if (movingSec > 0) movingSec else elapsedSec
}

/** Lap kind shown in the interval table. The user can change it by tapping. */
enum class LapType(val label: String) {
    WARMUP("웜업"),
    FAST("질주"),
    RECOVERY("회복"),
    COOLDOWN("쿨다운"),
    RUN("달리기"),
    ;

    /** Next type when tapped. */
    fun next(): LapType = entries[(ordinal + 1) % entries.size]
}

/**
 * Guesses lap types from pace, since Strava doesn't carry Garmin's step types (pure Kotlin,
 * unit-tested).
 * - Equal-length laps (auto-lap every 1 km, …) are splits: all [LapType.RUN].
 * - Otherwise laps fall into a fast and a slow group (two-means on speed). When the groups
 *   are close (steady run) everything is [LapType.RUN]; else fast = 질주, slow = 회복, and slow
 *   laps before the first / after the last fast lap are 웜업 / 쿨다운.
 */
object LapClassifier {

    /** Fast group must be at least this much quicker than the slow group to be intervals. */
    const val MIN_SPEED_RATIO = 1.15

    /** Auto-split check: laps (except the last) within this share of the first lap's distance. */
    const val SPLIT_TOLERANCE = 0.03

    fun isAutoSplit(laps: List<Lap>): Boolean {
        if (laps.size < 3) return false
        val first = laps.first().distanceMeters
        if (first < 400.0) return false
        return laps.dropLast(1).all { abs(it.distanceMeters - first) <= first * SPLIT_TOLERANCE } &&
            laps.last().distanceMeters <= first * (1 + SPLIT_TOLERANCE)
    }

    fun classify(laps: List<Lap>): List<LapType> {
        if (laps.isEmpty()) return emptyList()
        if (laps.size < 3 || isAutoSplit(laps)) return laps.map { LapType.RUN }
        val speeds = laps.map { it.averageSpeed }
        var slow = speeds.min()
        var fast = speeds.max()
        if (slow <= 0.0 || fast / slow < MIN_SPEED_RATIO) return laps.map { LapType.RUN }
        // Two-means in one dimension: a handful of rounds is plenty.
        repeat(20) {
            val mid = (slow + fast) / 2
            val lo = speeds.filter { it < mid }
            val hi = speeds.filter { it >= mid }
            if (lo.isEmpty() || hi.isEmpty()) return@repeat
            slow = lo.average()
            fast = hi.average()
        }
        if (slow <= 0.0 || fast / slow < MIN_SPEED_RATIO) return laps.map { LapType.RUN }
        val mid = (slow + fast) / 2
        val isFast = speeds.map { it >= mid }
        val firstFast = isFast.indexOf(true)
        val lastFast = isFast.lastIndexOf(true)
        return laps.indices.map { i ->
            when {
                isFast[i] -> LapType.FAST
                i < firstFast -> LapType.WARMUP
                i > lastFast -> LapType.COOLDOWN
                else -> LapType.RECOVERY
            }
        }
    }

    /** Index of the quickest lap among [types] == [LapType.FAST] (or all laps when none are). */
    fun fastestIndex(laps: List<Lap>, types: List<LapType>): Int? {
        val candidates = laps.indices.filter { types.getOrNull(it) == LapType.FAST }.ifEmpty { laps.indices.toList() }
        return candidates.filter { laps[it].distanceMeters >= 100.0 }.maxByOrNull { laps[it].averageSpeed }
    }

    /** Average pace (s per km) over laps of [type], weighted by distance; null when none. */
    fun averagePace(laps: List<Lap>, types: List<LapType>, type: LapType): Double? {
        val chosen = laps.filterIndexed { i, _ -> types.getOrNull(i) == type }
        val dist = chosen.sumOf { it.distanceMeters }
        val sec = chosen.sumOf { it.shownSec }
        return if (dist < 1.0 || sec <= 0) null else sec / (dist / 1000.0)
    }
}

/** Splits table rows over pages: at most [perPage] rows each, the last page not left tiny. */
object TablePages {
    fun split(count: Int, perPage: Int): List<IntRange> {
        if (count <= 0 || perPage <= 0) return emptyList()
        val pages = (count + perPage - 1) / perPage
        val base = count / pages
        val extra = count % pages
        var start = 0
        return List(pages) { p ->
            val size = base + if (p < extra) 1 else 0
            val range = start until start + size
            start += size
            range
        }
    }

    /** Rows that fit in [available] pixels at [rowHeight], at least 1. */
    fun rowsFitting(available: Float, rowHeight: Float): Int = max(1, (available / rowHeight).toInt())
}

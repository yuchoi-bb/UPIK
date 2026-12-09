package com.yuchoi.upik.core.card

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LapsTest {

    private fun lap(i: Int, meters: Double, sec: Int) =
        Lap(index = i, distanceMeters = meters, movingSec = sec, elapsedSec = sec, averageSpeed = meters / sec)

    @Test
    fun intervalsAreClassified() {
        // 2 km warm-up, 5 × (400 m fast / 200 m jog), 1.5 km cool-down.
        val laps = buildList {
            add(lap(0, 2000.0, 680))
            repeat(5) {
                add(lap(size, 400.0, 80))
                add(lap(size, 200.0, 75))
            }
            add(lap(size, 1500.0, 540))
        }
        val types = LapClassifier.classify(laps)
        assertEquals(LapType.WARMUP, types.first())
        assertEquals(LapType.COOLDOWN, types.last())
        assertEquals(5, types.count { it == LapType.FAST })
        // The last jog (index 10) comes after the last fast lap → cool-down too.
        assertEquals(LapType.COOLDOWN, types[10])
        assertEquals(4, types.count { it == LapType.RECOVERY })
        assertEquals(LapType.FAST, types[1])
        assertEquals(LapType.RECOVERY, types[2])
    }

    @Test
    fun autoSplitsAreRuns() {
        val laps = List(6) { lap(it, 1000.0, 300 + it) } + lap(6, 420.0, 130)
        assertTrue(LapClassifier.isAutoSplit(laps))
        assertTrue(LapClassifier.classify(laps).all { it == LapType.RUN })
    }

    @Test
    fun steadyRunIsAllRuns() {
        val laps = listOf(lap(0, 3000.0, 900), lap(1, 2500.0, 760), lap(2, 1800.0, 530))
        assertFalse(LapClassifier.isAutoSplit(laps))
        assertTrue(LapClassifier.classify(laps).all { it == LapType.RUN })
    }

    @Test
    fun fastestAndAverages() {
        val laps = listOf(lap(0, 2000.0, 700), lap(1, 400.0, 82), lap(2, 200.0, 80), lap(3, 400.0, 78), lap(4, 200.0, 85))
        val types = LapClassifier.classify(laps)
        assertEquals(3, LapClassifier.fastestIndex(laps, types))
        // (82 + 78) s over 0.8 km = 200 s/km.
        assertEquals(200.0, LapClassifier.averagePace(laps, types, LapType.FAST)!!, 1e-9)
        assertNull(LapClassifier.averagePace(laps, types, LapType.RUN))
        assertEquals(LapType.WARMUP, LapType.RUN.next())
    }

    @Test
    fun paceOfLap() {
        assertEquals(300.0, lap(0, 1000.0, 300).pacePer()!!, 1e-9)
        assertNull(Lap(0, 0.0, 10, 10, 0.0).pacePer())
    }

    @Test
    fun pagesAreBalanced() {
        assertEquals(listOf(0 until 9, 9 until 17), TablePages.split(17, 16))
        assertEquals(listOf(0 until 5), TablePages.split(5, 16))
        assertTrue(TablePages.split(0, 16).isEmpty())
        assertEquals(16, TablePages.rowsFitting(1000f, 62f))
        assertEquals(1, TablePages.rowsFitting(10f, 62f))
    }
}

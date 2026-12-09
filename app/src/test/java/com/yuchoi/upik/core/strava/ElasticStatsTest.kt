package com.yuchoi.upik.core.strava

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.pow

class ElasticStatsTest {

    @Test
    fun baseWidthKeepsTheNormalLook() {
        assertEquals(1f, ElasticStats.textScale(card = false, width = 0.86f), 1e-6f)
        assertEquals(1f, ElasticStats.textScale(card = true, width = 0.98f), 1e-6f)
        // The card row stays 1400 px wide at its base width, as before.
        assertEquals(1400, ElasticStats.canvasWidth(card = true, width = 0.98f))
    }

    @Test
    fun biggerStickerSpreadsTheItems() {
        // Twice as wide: the sticker doubles, the text grows only 2^0.6 ≈ 1.52×,
        // so the space between the items grows by much more than 2×.
        val scale = ElasticStats.textScale(card = false, width = 1.72f)
        assertEquals(2.0.pow(ElasticStats.GROWTH).toFloat(), scale, 1e-4f)
        assertTrue(scale < 2f)
        val base = ElasticStats.canvasWidth(false, 0.86f).toFloat()
        val wide = ElasticStats.canvasWidth(false, 1.72f).toFloat()
        assertEquals(2f, wide / base, 0.01f)
        val textWidth = 876f // three typical columns at the base size
        val baseGaps = base - textWidth
        val wideGaps = wide - textWidth * scale
        assertTrue(wideGaps / baseGaps > 2f)
    }

    @Test
    fun contentOnlyForStats() {
        val a = StravaActivity(
            id = 1, name = "Run", sportType = "Run", startLocal = null,
            distanceMeters = 8190.0, movingTimeSec = 2367, elapsedTimeSec = 2400,
            elevationGainMeters = 10.0, averageHeartrate = null, maxHeartrate = null,
            hasHeartrate = false, summaryPolyline = null,
        )
        val classic = ElasticStats.contentFor(StravaStickerKind.STATS, a, StickerColor.WHITE)!!
        assertEquals(listOf("거리", "페이스", "시간"), classic.items.map { it.label })
        assertEquals(0.86f, classic.width, 0f)
        val card = ElasticStats.contentFor(StravaStickerKind.STATS_CARD, a, StickerColor.BLACK)!!
        assertTrue(card.card)
        assertEquals(listOf("지속 시간", "거리", "평균 페이스"), card.items.map { it.label })
        assertNull(ElasticStats.contentFor(StravaStickerKind.ROUTE, a, StickerColor.WHITE))
    }
}

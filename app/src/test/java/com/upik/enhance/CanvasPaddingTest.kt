package com.upik.enhance

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CanvasPaddingTest {

    @Test fun landscapeToSquare_padsTopAndBottom() {
        val p = CanvasPadding.compute(4000, 3000, 1, 1)
        assertEquals(CanvasPadding(500, 500, 0, 0), p)
        assertTrue(p.isVertical)
    }

    @Test fun oddRemainderGoesToBottom() {
        assertEquals(CanvasPadding(1, 2, 0, 0), CanvasPadding.compute(103, 100, 1, 1))
    }

    @Test fun portraitToSquare_padsLeftAndRight() {
        assertEquals(CanvasPadding(0, 0, 500, 500), CanvasPadding.compute(3000, 4000, 1, 1))
    }

    @Test fun landscapeTo4x5() {
        // 4000 × 5/4 = 5000 → 세로 2000 추가
        assertEquals(CanvasPadding(1000, 1000, 0, 0), CanvasPadding.compute(4000, 3000, 4, 5))
    }

    @Test fun portraitTo16x9() {
        // 1080×1920 → 가로 1920·16/9 = 3413 → 2333 추가
        val p = CanvasPadding.compute(1080, 1920, 16, 9)
        assertEquals(3413, 1080 + p.left + p.right)
    }

    @Test fun alreadyMatching_isZero() {
        assertTrue(CanvasPadding.compute(1920, 1080, 16, 9).isZero)
        assertTrue(CanvasPadding.compute(500, 500, 1, 1).isZero)
    }
}

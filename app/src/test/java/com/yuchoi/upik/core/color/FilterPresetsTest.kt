package com.yuchoi.upik.core.color

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FilterPresetsTest {

    @Test
    fun originalHasNoLut() {
        assertNull(FilterPresets.lut(FilterPresets.ORIGINAL_ID))
        assertNull(FilterPresets.lut("does-not-exist"))
    }

    @Test
    fun idsAreUnique() {
        val ids = FilterPresets.items.map { it.id }
        assertEquals(ids.size, ids.toSet().size)
    }

    @Test
    fun everyPresetBuildsAValidLut() {
        for (item in FilterPresets.items.filter { it.id != FilterPresets.ORIGINAL_ID }) {
            val lut = FilterPresets.lut(item.id)
            assertNotNull("preset ${item.id}", lut)
            assertTrue("preset ${item.id} out of range", lut!!.data.all { it in 0f..1f })
        }
    }

    @Test
    fun monoIsNeutral() {
        val out = FloatArray(3)
        FilterPresets.lut("mono")!!.sample(0.8f, 0.3f, 0.1f, out)
        assertEquals(out[0], out[1], 1e-3f)
        assertEquals(out[1], out[2], 1e-3f)
    }

    @Test
    fun lutsAreCached() {
        assertTrue(FilterPresets.lut("film") === FilterPresets.lut("film"))
    }
}

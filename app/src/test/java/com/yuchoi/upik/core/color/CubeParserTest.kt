package com.yuchoi.upik.core.color

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CubeParserTest {

    private val identity2 = """
        # Created by a test
        TITLE "Test LUT"
        LUT_3D_SIZE 2

        0.0 0.0 0.0
        1.0 0.0 0.0
        0.0 1.0 0.0
        1.0 1.0 0.0
        0.0 0.0 1.0
        1.0 0.0 1.0
        0.0 1.0 1.0
        1.0 1.0 1.0
    """.trimIndent()

    @Test
    fun parsesTitleSizeAndData() {
        val parsed = CubeParser.parse(identity2)
        assertEquals("Test LUT", parsed.title)
        assertEquals(2, parsed.lut.size)
        val out = FloatArray(3)
        parsed.lut.sample(0.25f, 0.5f, 0.75f, out)
        assertEquals(0.25f, out[0], 1e-5f)
        assertEquals(0.5f, out[1], 1e-5f)
        assertEquals(0.75f, out[2], 1e-5f)
    }

    @Test
    fun titleIsOptionalAndWindowsLineEndingsWork() {
        val text = identity2.lines().filterNot { it.startsWith("TITLE") }.joinToString("\r\n")
        val parsed = CubeParser.parse(text)
        assertNull(parsed.title)
        assertEquals(2, parsed.lut.size)
    }

    @Test
    fun normalisesCustomDomain() {
        val text = """
            LUT_3D_SIZE 2
            DOMAIN_MIN 0 0 0
            DOMAIN_MAX 2 2 2
            0 0 0
            2 0 0
            0 2 0
            2 2 0
            0 0 2
            2 0 2
            0 2 2
            2 2 2
        """.trimIndent()
        val lut = CubeParser.parse(text).lut
        assertEquals(1f, lut.data.maxOrNull()!!, 1e-6f)
    }

    @Test(expected = CubeParseException::class)
    fun rejectsTooFewEntries() {
        CubeParser.parse("LUT_3D_SIZE 2\n0 0 0\n1 1 1\n")
    }

    @Test(expected = CubeParseException::class)
    fun rejectsOneDimensionalLut() {
        CubeParser.parse("LUT_1D_SIZE 4\n0 0 0\n")
    }

    @Test(expected = CubeParseException::class)
    fun rejectsNonCubeText() {
        CubeParser.parse("hello world\nthis is not a lut")
    }

    @Test(expected = CubeParseException::class)
    fun rejectsGarbageNumbers() {
        CubeParser.parse(identity2.replace("1.0 1.0 1.0", "1.0 x 1.0"))
    }
}

package com.yuchoi.upik.core.color

class CubeParseException(message: String) : IllegalArgumentException(message)

data class ParsedCube(val title: String?, val lut: Lut3D)

/**
 * Parser for Adobe/Resolve `.cube` 3D LUT files (the format most "film LUT" packs use).
 * 1D LUTs are rejected. Input domains other than 0..1 are normalised.
 */
object CubeParser {

    private const val MAX_SIZE = 129
    private val WHITESPACE = Regex("\\s+")

    fun parse(text: String): ParsedCube {
        var title: String? = null
        var data: FloatArray? = null
        var lutSize = 0
        var count = 0
        val domainMin = floatArrayOf(0f, 0f, 0f)
        val domainMax = floatArrayOf(1f, 1f, 1f)

        for ((index, raw) in text.lineSequence().withIndex()) {
            val line = raw.trim()
            if (line.isEmpty() || line.startsWith("#")) continue
            val lineNo = index + 1

            if (line[0].isLetter()) {
                val parts = line.split(WHITESPACE)
                when (parts[0].uppercase()) {
                    "TITLE" -> title = line.substring(5).trim().trim('"').ifBlank { null }
                    "LUT_3D_SIZE" -> {
                        if (data != null) throw CubeParseException("LUT_3D_SIZE가 두 번 선언되었습니다")
                        val size = parts.getOrNull(1)?.toIntOrNull()
                            ?: throw CubeParseException("${lineNo}번째 줄: LUT_3D_SIZE 값이 올바르지 않습니다")
                        if (size < 2 || size > MAX_SIZE) {
                            throw CubeParseException("지원하지 않는 LUT 크기입니다: $size")
                        }
                        lutSize = size
                        data = FloatArray(size * size * size * 3)
                    }
                    "LUT_1D_SIZE" -> throw CubeParseException("1D LUT는 지원하지 않습니다 (3D LUT만 가능)")
                    "DOMAIN_MIN" -> readTriple(parts, domainMin, lineNo)
                    "DOMAIN_MAX" -> readTriple(parts, domainMax, lineNo)
                    "LUT_3D_INPUT_RANGE" -> {
                        val lo = parts.getOrNull(1)?.toFloatOrNull()
                        val hi = parts.getOrNull(2)?.toFloatOrNull()
                        if (lo == null || hi == null) {
                            throw CubeParseException("${lineNo}번째 줄: LUT_3D_INPUT_RANGE 형식 오류")
                        }
                        domainMin.fill(lo)
                        domainMax.fill(hi)
                    }
                    else -> Unit // Unknown keywords are ignored, as the spec allows.
                }
                continue
            }

            val d = data ?: throw CubeParseException("LUT_3D_SIZE 선언보다 데이터가 먼저 나옵니다")
            val parts = line.split(WHITESPACE)
            if (parts.size < 3) throw CubeParseException("${lineNo}번째 줄: 값이 3개가 아닙니다")
            if (count + 3 > d.size) throw CubeParseException("데이터가 LUT 크기보다 많습니다")
            for (k in 0..2) {
                d[count++] = parts[k].toFloatOrNull()
                    ?: throw CubeParseException("${lineNo}번째 줄: 숫자가 아닌 값이 있습니다")
            }
        }

        val d = data ?: throw CubeParseException("LUT_3D_SIZE가 없습니다 (.cube 3D LUT 파일이 아닙니다)")
        if (count != d.size) {
            throw CubeParseException("데이터 개수가 맞지 않습니다 (${count / 3} / ${d.size / 3})")
        }
        for (i in d.indices) {
            val ch = i % 3
            val lo = domainMin[ch]
            val hi = domainMax[ch]
            val v = if (hi > lo) (d[i] - lo) / (hi - lo) else d[i]
            d[i] = v.coerceIn(0f, 1f)
        }
        return ParsedCube(title, Lut3D(lutSize, d))
    }

    private fun readTriple(parts: List<String>, target: FloatArray, lineNo: Int) {
        for (k in 0..2) {
            target[k] = parts.getOrNull(k + 1)?.toFloatOrNull()
                ?: throw CubeParseException("${lineNo}번째 줄: ${parts[0]} 형식 오류")
        }
    }
}

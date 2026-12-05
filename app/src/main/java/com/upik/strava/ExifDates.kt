package com.upik.strava

import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException

/** EXIF 날짜 문자열("yyyy:MM:dd HH:mm:ss")을 파싱한다. 값이 비었거나 0으로 채워져 있으면 null. */
object ExifDates {
    private val FORMAT = DateTimeFormatter.ofPattern("yyyy:MM:dd HH:mm:ss")

    fun parse(value: String?): LocalDateTime? {
        val v = value?.trim()?.take(19) ?: return null
        if (v.length < 19 || v.startsWith("0000")) return null
        return try {
            LocalDateTime.parse(v, FORMAT)
        } catch (e: DateTimeParseException) {
            null
        }
    }
}

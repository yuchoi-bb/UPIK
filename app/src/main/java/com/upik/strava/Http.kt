package com.upik.strava

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

class StravaHttpException(val code: Int, body: String) : IOException("HTTP $code: ${body.take(200)}")

/** 의존성을 늘리지 않으려고 HttpURLConnection으로 만든 최소 HTTP 도우미. IO 스레드에서 호출해야 한다. */
internal object Http {
    private const val TIMEOUT_MS = 15_000

    fun get(url: String, bearer: String): String =
        request(URL(url).openConnection() as HttpURLConnection) {
            setRequestProperty("Authorization", "Bearer $bearer")
        }

    fun postForm(url: String, params: Map<String, String>): String {
        val body = params.entries.joinToString("&") { (k, v) ->
            URLEncoder.encode(k, "UTF-8") + "=" + URLEncoder.encode(v, "UTF-8")
        }.toByteArray()
        return request(URL(url).openConnection() as HttpURLConnection) {
            requestMethod = "POST"
            doOutput = true
            setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
            outputStream.use { it.write(body) }
        }
    }

    private inline fun request(conn: HttpURLConnection, setup: HttpURLConnection.() -> Unit): String {
        try {
            conn.connectTimeout = TIMEOUT_MS
            conn.readTimeout = TIMEOUT_MS
            conn.setup()
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() } ?: ""
            if (code !in 200..299) throw StravaHttpException(code, text)
            return text
        } finally {
            conn.disconnect()
        }
    }
}

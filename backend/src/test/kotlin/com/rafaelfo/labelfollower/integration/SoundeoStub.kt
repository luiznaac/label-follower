package com.rafaelfo.labelfollower.integration

import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.RecordedRequest
import java.net.URLDecoder
import java.nio.charset.StandardCharsets

data class StubSoundeoRow(
    val artistLine: String,
    val title: String,
    val urlPath: String,
)

class SoundeoStub {

    private val lock = Any()
    private var rowsByQuery: Map<String, List<StubSoundeoRow>> = emptyMap()
    private var unparseableQueries: Set<String> = emptySet()
    private var rejectLogin: Boolean = false
    private var expectedEmail: String = DEFAULT_EMAIL
    private var expectedPassword: String = DEFAULT_PASSWORD
    private var sessionSequence = 0
    private val validSessions = mutableSetOf<String>()
    private val requestLog = mutableListOf<String>()

    fun reset(
        rowsByQuery: Map<String, List<StubSoundeoRow>> = emptyMap(),
        unparseableQueries: Set<String> = emptySet(),
        rejectLogin: Boolean = false,
    ) {
        synchronized(lock) {
            this.rowsByQuery = rowsByQuery
            this.unparseableQueries = unparseableQueries
            this.rejectLogin = rejectLogin
            sessionSequence = 0
            validSessions.clear()
            requestLog.clear()
        }
    }

    fun searches(): List<String> = synchronized(lock) {
        requestLog.filter { it.startsWith("SEARCH ") }.map { it.removePrefix("SEARCH ") }
    }

    fun handle(request: RecordedRequest): MockResponse = synchronized(lock) {
        val url = checkNotNull(request.requestUrl)
        val method = request.method ?: ""
        val path = url.encodedPath
        requestLog += "$method $path"
        when {
            method == "GET" && path == "/login" -> html(loginForm())
            method == "POST" && path == "/login" -> login(request.body.readUtf8())
            method == "GET" && path == "/search" -> search(request)
            else -> MockResponse().setResponseCode(404)
        }
    }

    private fun login(body: String): MockResponse {
        val email = formValue(body, "email")
        val password = formValue(body, "password")
        if (rejectLogin || email != expectedEmail || password != expectedPassword) {
            return html(loginForm())
        }
        val session = "session-${++sessionSequence}"
        validSessions += session
        return MockResponse()
            .setResponseCode(302)
            .setHeader("Location", "/")
            .setHeader("Set-Cookie", "snd=$session; Path=/; HttpOnly")
    }

    private fun search(request: RecordedRequest): MockResponse {
        val cookie = request.getHeader("Cookie").orEmpty()
        val session = cookie.split(";").map { it.trim() }.firstOrNull { it.startsWith("snd=") }?.removePrefix("snd=")
        if (session == null || session !in validSessions) {
            return MockResponse().setResponseCode(302).setHeader("Location", "/login")
        }
        val query = request.requestUrl?.queryParameter("q").orEmpty()
        requestLog += "SEARCH $query"
        if (query in unparseableQueries) {
            return html("<html><body><p>unexpected layout</p></body></html>")
        }
        val rows = rowsByQuery[query].orEmpty()
        val items = rows.joinToString("\n") { row ->
            """<div class="trackitem"><a href="${row.urlPath}">""" +
                "${escape(row.artistLine)} - ${escape(row.title)}</a></div>"
        }
        return html("""<html><body><div class="tracklist">$items</div></body></html>""")
    }

    private fun loginForm(): String = """
        <!doctype html>
        <html><body>
          <form method="post" action="/login">
            <input type="hidden" name="_token" value="csrf-fixture-token">
            <input type="email" name="email">
            <input type="password" name="password">
            <button type="submit">Log in</button>
          </form>
        </body></html>
    """.trimIndent()

    private fun html(body: String): MockResponse = MockResponse()
        .setResponseCode(200)
        .setHeader("Content-Type", "text/html; charset=utf-8")
        .setBody(body)

    private fun escape(raw: String): String = raw
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")

    companion object {
        const val DEFAULT_EMAIL = "dev-soundeo@example.test"
        const val DEFAULT_PASSWORD = "dev-soundeo-password"
    }
}

private fun formValue(body: String, key: String): String? = body.split("&").firstNotNullOfOrNull { part ->
    val separator = part.indexOf('=')
    if (separator == -1) return@firstNotNullOfOrNull null
    val name = URLDecoder.decode(part.substring(0, separator), StandardCharsets.UTF_8)
    if (name == key) {
        URLDecoder.decode(part.substring(separator + 1), StandardCharsets.UTF_8)
    } else {
        null
    }
}

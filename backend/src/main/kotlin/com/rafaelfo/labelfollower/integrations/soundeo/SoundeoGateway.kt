package com.rafaelfo.labelfollower.integrations.soundeo

import com.rafaelfo.labelfollower.usecases.TrackSearchFailure
import com.rafaelfo.labelfollower.usecases.TrackSearchGateway
import com.rafaelfo.labelfollower.usecases.TrackSearchResult
import com.rafaelfo.labelfollower.usecases.error.SoundeoUnavailableException
import okhttp3.Call
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import okhttp3.Response
import java.io.IOException

class SoundeoGateway(
    private val config: SoundeoConfig,
    private val callFactory: Call.Factory,
    private val pacer: SoundeoPacer,
) : TrackSearchGateway {

    private val lock = Any()
    private var sessionCookie: String? = null
    private val loginUrl: String = config.baseUri.toHttpUrl().newBuilder()
        .addPathSegment(LOGIN_PATH)
        .build()
        .toString()

    override fun search(baseTitle: String, artist: String): TrackSearchResult = synchronized(lock) {
        val query = listOf(baseTitle.trim(), artist.trim())
            .filter(String::isNotEmpty)
            .joinToString(" ")
        val cookie = sessionCookie ?: login()
        val first = requestSearch(query, cookie)
        if (first.isSessionLoss()) {
            retryAfterSessionLoss(query)
        } else {
            parseSearchResponse(first)
        }
    }

    override fun ensureAvailable() {
        synchronized(lock) {
            if (sessionCookie == null) login()
        }
    }

    private fun retryAfterSessionLoss(query: String): TrackSearchResult {
        val freshCookie = login()
        val retried = requestSearch(query, freshCookie)
        return if (retried.isSessionLoss()) {
            TrackSearchResult.Failed(TrackSearchFailure.SESSION_LOST)
        } else {
            parseSearchResponse(retried)
        }
    }

    private fun login(): String {
        val email = config.email?.trim().orEmpty()
        val password = config.password?.trim().orEmpty()
        if (email.isEmpty() || password.isEmpty()) throw SoundeoUnavailableException()
        val form = fetchLoginForm()
        val fields = buildMap {
            putAll(form.hiddenFields)
            put(EMAIL_FIELD, email)
            put(PASSWORD_FIELD, password)
        }
        val cookie = requestLogin(resolveLoginAction(form.action), fields)
        sessionCookie = cookie
        return cookie
    }

    private fun fetchLoginForm(): SoundeoLoginForm {
        val request = Request.Builder()
            .url(loginUrl)
            .header("Accept", HTML_MEDIA_TYPE)
            .get()
            .build()
        val html = executeOrUnavailable(request) { response ->
            if (!isSuccessfulOrRedirect(response.code)) throw SoundeoUnavailableException()
            response.body.string()
        }
        return SoundeoLoginFormParser.parse(html) ?: throw SoundeoUnavailableException()
    }

    private fun requestLogin(actionUrl: String, fields: Map<String, String>): String {
        val formBody = FormBody.Builder().apply {
            for ((name, value) in fields) {
                add(name, value)
            }
        }.build()
        val request = Request.Builder()
            .url(actionUrl)
            .header("Accept", HTML_MEDIA_TYPE)
            .post(formBody)
            .build()
        return executeOrUnavailable(request) { response ->
            if (!isSuccessfulOrRedirect(response.code)) throw SoundeoUnavailableException()
            response.headers("Set-Cookie")
                .firstNotNullOfOrNull(::sndCookieValue)
                ?: throw SoundeoUnavailableException()
        }
    }

    private fun <T> executeOrUnavailable(request: Request, block: (Response) -> T): T = try {
        callFactory.newCall(request).execute().use(block)
    } catch (exception: IOException) {
        throw SoundeoUnavailableException(exception)
    }

    private fun requestSearch(query: String, cookie: String): SearchResponse {
        pacer.pause(config.requestPaceMillis)
        return try {
            callFactory.newCall(
                Request.Builder()
                    .url(searchUrl(query))
                    .header("Accept", HTML_MEDIA_TYPE)
                    .header("Cookie", "$SESSION_COOKIE_NAME=$cookie")
                    .get()
                    .build(),
            ).execute().use { response ->
                SearchResponse(
                    code = response.code,
                    location = response.header("Location"),
                    body = response.body.string(),
                )
            }
        } catch (exception: IOException) {
            SearchResponse(code = null, location = null, body = "", transportError = true)
        }
    }

    private fun parseSearchResponse(response: SearchResponse): TrackSearchResult = when {
        response.transportError || response.code == null ->
            TrackSearchResult.Failed(TrackSearchFailure.TRANSPORT_FAILURE)
        response.code !in SUCCESS_MIN..SUCCESS_MAX ->
            TrackSearchResult.Failed(TrackSearchFailure.UPSTREAM_STATUS)
        else -> SoundeoSearchParser.parse(config.baseUri, response.body)
            ?.let(TrackSearchResult::Found)
            ?: TrackSearchResult.Failed(TrackSearchFailure.UNPARSEABLE_PAGE)
    }

    private fun searchUrl(query: String): String =
        config.baseUri.toHttpUrl().newBuilder()
            .addPathSegment(SEARCH_PATH)
            .addQueryParameter("q", query)
            .build()
            .toString()

    private fun resolveLoginAction(action: String?): String =
        config.baseUri.toHttpUrl()
            .resolve(action?.takeIf(String::isNotBlank) ?: DEFAULT_LOGIN_PATH)
            ?.toString()
            ?: loginUrl

    private fun isSuccessfulOrRedirect(code: Int): Boolean = code in SUCCESS_MIN..REDIRECT_MAX

    private fun sndCookieValue(header: String): String? =
        header.split(";").firstOrNull()
            ?.split("=", limit = MAX_COOKIE_PARTS)
            ?.takeIf { it.size == MAX_COOKIE_PARTS && it[0].trim() == SESSION_COOKIE_NAME }
            ?.get(1)
            ?.trim()
            ?.takeIf(String::isNotBlank)

    companion object {
        private const val EMAIL_FIELD = "email"
        private const val PASSWORD_FIELD = "password"
        private const val SESSION_COOKIE_NAME = "snd"
        private const val SEARCH_PATH = "search"
        private const val LOGIN_PATH = "login"
        private const val DEFAULT_LOGIN_PATH = "/login"
        private const val HTML_MEDIA_TYPE = "text/html"
        private const val MAX_COOKIE_PARTS = 2
        private const val SUCCESS_MIN = 200
        private const val SUCCESS_MAX = 299
        private const val REDIRECT_MAX = 399
    }
}

private data class SearchResponse(
    val code: Int?,
    val location: String?,
    val body: String,
    val transportError: Boolean = false,
) {
    fun isSessionLoss(): Boolean =
        code == HTTP_UNAUTHORIZED ||
            code == HTTP_FORBIDDEN ||
            (code in REDIRECT_RANGE && location?.contains("/login", ignoreCase = true) == true) ||
            body.contains(PASSWORD_INPUT_MARKER, ignoreCase = true)

    private companion object {
        private const val HTTP_UNAUTHORIZED = 401
        private const val HTTP_FORBIDDEN = 403
        private const val REDIRECT_START = 300
        private const val REDIRECT_END = 399
        private val REDIRECT_RANGE = REDIRECT_START..REDIRECT_END
        private const val PASSWORD_INPUT_MARKER = "type=\"password\""
    }
}

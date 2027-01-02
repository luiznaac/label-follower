package com.rafaelfo.labelfollower.integrations.soundeo

import com.rafaelfo.labelfollower.integrations.httputils.instrumentedCallFactory
import com.rafaelfo.labelfollower.integrations.httputils.outboundOkHttpClient
import io.opentelemetry.api.OpenTelemetry
import okhttp3.Call
import okhttp3.OkHttpClient
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.core.env.Environment

@Configuration
class SoundeoConfiguration(
    private val environment: Environment,
) {

    @Bean
    fun soundeoConfig(): SoundeoConfig = SoundeoConfig(
        email = environment.getProperty(ENV_EMAIL),
        password = environment.getProperty(ENV_PASSWORD),
        baseUri = environment.getProperty(ENV_BASE_URI)
            ?.trim()
            ?.trimEnd('/')
            ?.takeIf(String::isNotEmpty)
            ?: SoundeoConfig.DEFAULT_BASE_URI,
    )

    @Bean
    fun soundeoGateway(
        openTelemetry: OpenTelemetry,
        soundeoConfig: SoundeoConfig,
        pacer: SoundeoPacer,
    ): SoundeoGateway = SoundeoGateway(soundeoConfig, soundeoCallFactory(openTelemetry), pacer)

    private fun soundeoCallFactory(openTelemetry: OpenTelemetry): Call.Factory =
        instrumentedCallFactory(
            openTelemetry = openTelemetry,
            client = soundeoOkHttpClient(),
        )
}

internal fun soundeoOkHttpClient(): OkHttpClient = outboundOkHttpClient().newBuilder()
    .followRedirects(false)
    .followSslRedirects(false)
    .retryOnConnectionFailure(true)
    .build()

data class SoundeoConfig(
    val email: String?,
    val password: String?,
    val baseUri: String = DEFAULT_BASE_URI,
    val requestPaceMillis: Long = DEFAULT_REQUEST_PACE_MILLIS,
) {
    companion object {
        const val DEFAULT_BASE_URI = "https://soundeo.com"
        const val DEFAULT_REQUEST_PACE_MILLIS = 1_000L
    }
}

private const val ENV_EMAIL = "SOUNDEO_EMAIL"
private const val ENV_PASSWORD = "SOUNDEO_PASSWORD"
private const val ENV_BASE_URI = "SOUNDEO_BASE_URI"

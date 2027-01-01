package com.rafaelfo.labelfollower.integrations.httputils

import io.opentelemetry.api.OpenTelemetry
import io.opentelemetry.instrumentation.okhttp.v3_0.OkHttpTelemetry
import okhttp3.Call
import okhttp3.OkHttpClient
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import java.util.concurrent.TimeUnit

/**
 * The one shared outbound client: the OkHttp instrumentation owns `http.client.request.duration`
 * and [RequestIdInterceptor] propagates the request id. `docs/observability.md` §5 (HTTP client).
 */
@Configuration
class OkHttpConfig(
    private val openTelemetry: OpenTelemetry,
) {

    @Bean
    fun outboundHttpClient(): Call.Factory = instrumentedCallFactory(openTelemetry, outboundOkHttpClient())
}

internal fun instrumentedCallFactory(openTelemetry: OpenTelemetry, client: OkHttpClient): Call.Factory =
    OkHttpTelemetry.create(openTelemetry).createCallFactory(client)

internal fun outboundOkHttpClient(): OkHttpClient = OkHttpClient.Builder()
    .connectTimeout(CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
    .readTimeout(READ_TIMEOUT_SECONDS, TimeUnit.SECONDS)
    .writeTimeout(WRITE_TIMEOUT_SECONDS, TimeUnit.SECONDS)
    .callTimeout(CALL_TIMEOUT_SECONDS, TimeUnit.SECONDS)
    .retryOnConnectionFailure(false)
    .addInterceptor(RequestIdInterceptor())
    .build()

private const val CONNECT_TIMEOUT_SECONDS = 10L
private const val READ_TIMEOUT_SECONDS = 15L
private const val WRITE_TIMEOUT_SECONDS = 15L
private const val CALL_TIMEOUT_SECONDS = 30L

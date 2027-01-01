package com.rafaelfo.labelfollower.integrations.httputils

import com.rafaelfo.labelfollower.usecases.error.UpstreamErrorException
import com.rafaelfo.labelfollower.usecases.error.UpstreamInvalidPayloadException
import okhttp3.Response
import tools.jackson.core.JacksonException
import tools.jackson.databind.DeserializationFeature
import tools.jackson.databind.json.JsonMapper
import tools.jackson.module.kotlin.KotlinModule

val sharedJsonMapper: JsonMapper = JsonMapper.builder()
    .addModule(KotlinModule.Builder().build())
    .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
    .build()

inline fun <reified T> Response.parsedBody(): T {
    if (!isSuccessful) {
        throw UpstreamErrorException()
    }
    return try {
        sharedJsonMapper.readValue(body.string(), T::class.java)
    } catch (exception: JacksonException) {
        throw UpstreamInvalidPayloadException(exception)
    }
}

fun Any.toJson(): String = sharedJsonMapper.writeValueAsString(this)

package com.rafaelfo.labelfollower.integrations.spotify

import com.rafaelfo.labelfollower.usecases.error.UpstreamInvalidPayloadException

internal fun String?.requiredPayloadField(): String =
    this?.takeIf { it.isNotBlank() } ?: throw UpstreamInvalidPayloadException()

internal fun Int?.requiredPayloadField(): Int =
    this ?: throw UpstreamInvalidPayloadException()

internal fun <T> List<T?>?.nonNullElements(): List<T> = orEmpty().filterNotNull()

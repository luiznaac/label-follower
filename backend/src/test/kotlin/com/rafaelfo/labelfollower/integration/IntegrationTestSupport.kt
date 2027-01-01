package com.rafaelfo.labelfollower.integration

import io.kotest.extensions.spring.testContextManager

suspend inline fun <reified T : Any> getBean(): T =
    testContextManager().testContext.applicationContext.getBean(T::class.java)

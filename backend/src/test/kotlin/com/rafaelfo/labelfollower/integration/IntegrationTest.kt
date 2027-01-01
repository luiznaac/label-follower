package com.rafaelfo.labelfollower.integration

import com.rafaelfo.labelfollower.application.Boot
import io.kotest.core.annotation.Isolate
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.test.annotation.DirtiesContext
import org.springframework.test.context.ActiveProfiles

@SpringBootTest(
    classes = [Boot::class],
    webEnvironment = SpringBootTest.WebEnvironment.DEFINED_PORT,
)
@ActiveProfiles("test")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
@Isolate
annotation class IntegrationTest

package com.rafaelfo.labelfollower.config

import com.rafaelfo.labelfollower.usecases.CatalogWindow
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.core.env.Environment
import java.time.Clock

@Configuration
class Config {

    @Bean
    fun clock(): Clock = Clock.systemUTC()

    @Bean
    fun catalogWindow(environment: Environment): CatalogWindow =
        CatalogWindow.parse(environment.getProperty(CatalogWindow.PROPERTY, CatalogWindow.DEFAULT))
}

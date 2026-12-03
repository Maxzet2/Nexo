package ru.maxzet2

import io.ktor.server.application.Application
import io.ktor.server.cio.CIO
import io.ktor.server.engine.applicationEnvironment
import io.ktor.server.engine.connector
import io.ktor.server.engine.embeddedServer
import ru.maxzet2.plugins.configureDependencyInjection
import ru.maxzet2.plugins.configureErrorHandling
import ru.maxzet2.plugins.configureSerialization
import ru.maxzet2.routing.configureRouting

fun main() {
    embeddedServer(
        CIO,
        environment = applicationEnvironment {},
        configure = {
            connector {
                host = "0.0.0.0"
                port = 8080
            }
            shutdownGracePeriod = 5_000
            shutdownTimeout = 25_000
        },
        module = Application::module,
    ).start(wait = true)
}

fun Application.module() {
    configureDependencyInjection()
    configureErrorHandling()
    configureSerialization()
    configureRouting()
}

package ru.maxzet2.plugins

import com.zaxxer.hikari.HikariConfig
import com.zaxxer.hikari.HikariDataSource
import org.flywaydb.core.Flyway
import org.jetbrains.exposed.v1.jdbc.Database
import javax.sql.DataSource

interface DatabaseHandle :
    DataSource,
    AutoCloseable

object DatabaseFactory {
    fun init(): DatabaseHandle {
        val ds =
            HikariDataSource(
                HikariConfig().apply {
                    jdbcUrl = System.getenv("DATABASE_URL") ?: "jdbc:postgresql://postgres:5432/aiplatform"
                    username = System.getenv("POSTGRES_USER") ?: "maxzet2"
                    password = requireNotNull(System.getenv("POSTGRES_PASSWORD")) { "POSTGRES_PASSWORD must be set" }
                    maximumPoolSize = 10
                    connectionTimeout = 2_000
                    addDataSourceProperty("connectTimeout", 2)
                    addDataSourceProperty("socketTimeout", 5)
                    addDataSourceProperty("options", "-c statement_timeout=3000 -c lock_timeout=2000")
                },
            )
        try {
            Flyway
                .configure()
                .dataSource(ds)
                .load()
                .migrate()
            Database.connect(ds)
            return object : DatabaseHandle, DataSource by ds {
                override fun close() = ds.close()
            }
        } catch (e: Exception) {
            ds.close()
            throw e
        }
    }
}

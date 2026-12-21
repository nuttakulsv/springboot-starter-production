package com.example.app;

import com.zaxxer.hikari.HikariDataSource;
import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import javax.sql.DataSource;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;

/**
 * A real PostgreSQL server started from binaries on the test classpath (zonky embedded-postgres): no
 * Docker, no install. One server per JVM. Tests get a throwaway data directory; TestApplication sets
 * {@code dev.postgres.data-dir} so local data survives restarts.
 */
@TestConfiguration(proxyBeanMethods = false)
public class LocalPostgres {

    private static EmbeddedPostgres server;

    static synchronized EmbeddedPostgres server(String dataDir) {
        if (server == null) {
            try {
                var builder = EmbeddedPostgres.builder();
                if (!dataDir.isBlank()) {
                    builder.setDataDirectory(Path.of(dataDir)).setCleanDataDirectory(false);
                }
                server = builder.start();
            } catch (IOException e) {
                throw new UncheckedIOException("Could not start embedded PostgreSQL", e);
            }
            LoggerFactory.getLogger(LocalPostgres.class)
                    .info(
                            "Using embedded PostgreSQL on port {} ({})",
                            server.getPort(),
                            dataDir.isBlank() ? "throwaway data" : dataDir);
        }
        return server;
    }

    @Bean
    DataSource dataSource(@Value("${dev.postgres.data-dir:}") String dataDir) {
        HikariDataSource dataSource = new HikariDataSource();
        dataSource.setJdbcUrl(server(dataDir).getJdbcUrl("postgres", "postgres"));
        dataSource.setUsername("postgres");
        return dataSource;
    }
}

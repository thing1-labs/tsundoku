package org.booklore.test;

import org.springframework.boot.jdbc.autoconfigure.JdbcConnectionDetails;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.testcontainers.containers.JdbcDatabaseContainer;
import org.testcontainers.mariadb.MariaDBContainer;

import java.util.Locale;
import java.util.Map;

@TestConfiguration(proxyBeanMethods = false)
public class TestcontainersConfiguration {

    private static final String DEFAULT_DATABASE = "mariadb";
    private static final String DEFAULT_MARIADB_VERSION = "11.4";

    /**
     * Tsundoku: with TSUNDOKU_DATABASE_TEST_URL set (CI, which has a MariaDB service but no Docker),
     * use that database instead of starting a container. Credentials: TSUNDOKU_TEST_DB_USER / _PASSWORD.
     */
    private static final String EXTERNAL_URL = System.getenv("TSUNDOKU_DATABASE_TEST_URL");

    private static final JdbcDatabaseContainer<?> DATABASE = EXTERNAL_URL == null || EXTERNAL_URL.isBlank() ? newDatabase() : null;

    private static JdbcDatabaseContainer<?> newDatabase() {
        String database = envOrDefault("TEST_DATABASE", DEFAULT_DATABASE).toLowerCase(Locale.ROOT);
        return switch (database) {
            case "mariadb" -> new MariaDBContainer("mariadb:" + envOrDefault("TEST_DATABASE_VERSION", DEFAULT_MARIADB_VERSION))
                    .withUrlParam("connectionTimeZone", "UTC")
                    .withUrlParam("forceConnectionTimeZoneToSession", "true")
                    .withTmpFs(Map.of("/var/lib/mysql", "rw"))
                    .withCommand(
                            "--innodb-flush-log-at-trx-commit=0",
                            "--innodb-doublewrite=0",
                            "--innodb-buffer-pool-size=256M");
            default -> throw new IllegalStateException("Unsupported TEST_DATABASE: " + database);
        };
    }

    private static String envOrDefault(String name, String fallback) {
        String configured = System.getenv(name);
        return configured == null || configured.isBlank() ? fallback : configured.trim();
    }

    static {
        if (DATABASE != null) {
            DATABASE.start();
        }
    }

    @Bean
    JdbcConnectionDetails jdbcConnectionDetails() {
        return new JdbcConnectionDetails() {
            @Override
            public String getUsername() {
                return DATABASE != null ? DATABASE.getUsername() : envOrDefault("TSUNDOKU_TEST_DB_USER", "root");
            }

            @Override
            public String getPassword() {
                return DATABASE != null ? DATABASE.getPassword() : envOrDefault("TSUNDOKU_TEST_DB_PASSWORD", "");
            }

            @Override
            public String getJdbcUrl() {
                return DATABASE != null ? DATABASE.getJdbcUrl() : EXTERNAL_URL.trim();
            }
        };
    }
}

package org.booklore.tsundoku.config;

import lombok.extern.slf4j.Slf4j;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.output.MigrateResult;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.jpa.autoconfigure.EntityManagerFactoryDependsOnPostProcessor;
import org.springframework.context.annotation.DependsOn;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;

/**
 * Runs Tsundoku's own schema migrations ({@code classpath:db/tsundoku}) after Grimmory's
 * ({@code classpath:db/migration}) and before JPA starts.
 * <p>
 * Keeping them separate, with their own history table, means upstream can keep numbering its
 * migrations (V151, V152, …) without ever colliding with ours. Our migrations are written to be
 * idempotent so they stay safe if upstream later adds the same change.
 */
@Slf4j
@Component("tsundokuSchemaMigrator")
@DependsOn("flywayInitializer")
@ConditionalOnProperty(name = "spring.flyway.enabled", havingValue = "true", matchIfMissing = true)
public class TsundokuSchemaMigrator {

    static final String HISTORY_TABLE = "tsundoku_schema_history";
    static final String LOCATION = "classpath:db/tsundoku";

    public TsundokuSchemaMigrator(DataSource dataSource) {
        Flyway flyway = Flyway.configure()
                .dataSource(dataSource)
                .locations(LOCATION)
                .table(HISTORY_TABLE)
                .baselineOnMigrate(true)
                .baselineVersion("0")
                .load();
        MigrateResult result = flyway.migrate();
        var current = flyway.info().current();
        log.info("Tsundoku schema: {} migration(s) applied, at version {}",
                result.migrationsExecuted, current != null ? current.getVersion() : "none");
    }

    /** Makes the JPA EntityManagerFactory wait for our migrations. */
    @Component
    @ConditionalOnProperty(name = "spring.flyway.enabled", havingValue = "true", matchIfMissing = true)
    static class EntityManagerFactoryWaitsForTsundokuSchema extends EntityManagerFactoryDependsOnPostProcessor {
        EntityManagerFactoryWaitsForTsundokuSchema() {
            super("tsundokuSchemaMigrator");
        }
    }
}

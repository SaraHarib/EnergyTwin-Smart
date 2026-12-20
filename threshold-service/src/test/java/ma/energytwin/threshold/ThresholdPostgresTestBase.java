package ma.energytwin.threshold;

import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * Disposable PostgreSQL used by both Threshold integration test classes.
 * The single JVM-wide instance avoids restarting a container while Spring
 * has a cached application context. No Compose volume or secrets are used.
 */
abstract class ThresholdPostgresTestBase {
    private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17-alpine")
            .withDatabaseName("threshold_it")
            .withUsername("threshold_it")
            .withPassword("threshold_it");

    static {
        POSTGRES.start();
    }

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
    }
}

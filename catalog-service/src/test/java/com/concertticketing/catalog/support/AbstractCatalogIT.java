package com.concertticketing.catalog.support;

import javax.sql.DataSource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.utility.MountableFile;

/**
 * booking-service'in gerçek Flyway şeması (test classpath'ine eklenen V1__init.sql) ve catalog_ro rolüyle
 * PostgreSQL. Uygulama catalog_ro ile bağlanır; veri süper kullanıcıyla yazılır.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
public abstract class AbstractCatalogIT {

    protected static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17-alpine")
            .withCopyFileToContainer(MountableFile.forClasspathResource("init/01-catalog-role.sql"),
                    "/docker-entrypoint-initdb.d/01-catalog-role.sql")
            .withCopyFileToContainer(MountableFile.forClasspathResource("V1__init.sql"),
                    "/docker-entrypoint-initdb.d/02-schema.sql");

    protected static final GenericContainer<?> REDIS = new GenericContainer<>("redis:7.4-alpine")
            .withExposedPorts(6379);

    static {
        POSTGRES.start();
        REDIS.start();
    }

    @DynamicPropertySource
    static void datasource(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", () -> "catalog_ro");
        registry.add("spring.datasource.password", () -> "catalog_ro");
        registry.add("infra.redis-inventory.host", REDIS::getHost);
        registry.add("infra.redis-inventory.port", () -> REDIS.getMappedPort(6379));
    }

    /** Veri yazmak için süper kullanıcı bağlantısı (uygulamanın catalog_ro'su yazamaz). */
    protected static JdbcTemplate adminJdbc() {
        DataSource ds = new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(),
                POSTGRES.getPassword());
        return new JdbcTemplate(ds);
    }

    /** Tek venue + etkinlik + seatCount koltuk (5 kademe). @return eventId */
    protected static long seedEvent(int seatCount) {
        JdbcTemplate jdbc = adminJdbc();
        long venueId = jdbc.queryForObject("insert into venues(name) values ('Stadium') returning id", Long.class);
        jdbc.update("""
                insert into seats(venue_id, section, row_no, seat_no)
                select ?, 'S' || lpad((g / 1000)::text, 2, '0'), (g % 1000) / 50 + 1, g % 50 + 1
                from generate_series(0, ? - 1) g""", venueId, seatCount);
        long eventId = jdbc.queryForObject("""
                insert into events(venue_id, name, artist) values (?, 'Concert', 'The Headliners') returning id""",
                Long.class, venueId);
        jdbc.update("""
                insert into event_seats(event_id, seat_id, price_tier, price_cents, status)
                select ?, id, least(5, ((row_number() over (order by id) - 1) * 5 / ?)::int + 1), 5000, 'AVAILABLE'
                from seats where venue_id = ?""", eventId, seatCount, venueId);
        return eventId;
    }
}

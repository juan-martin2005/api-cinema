package com.jg.sistema;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.test.web.servlet.result.MockMvcResultMatchers;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Runs the same behavioral/concurrency suite against the production migrations and database. */
@Testcontainers(disabledWithoutDocker = true)
class PostgresBookingTests extends BookingPaymentTests {
    @Test
    void baselinedLegacySchemaIsUpgradedWithoutLosingData() {
        String schema="legacy_upgrade_test";
        jdbc.execute("CREATE SCHEMA "+schema);
        for(String table:List.of("roles","users","user_roles","formats","cinemas","cinema_formats","cinema_rooms","seats","movies","show_times","bookings","booking_details","refresh_token","email_verifications")) {
            jdbc.execute("CREATE TABLE "+schema+"."+table+" (LIKE public."+table+" INCLUDING ALL)");
            jdbc.update("INSERT INTO "+schema+"."+table+" SELECT * FROM public."+table);
        }
        jdbc.execute("ALTER TABLE "+schema+".show_times DROP COLUMN format_id");
        jdbc.execute("ALTER TABLE "+schema+".users DROP COLUMN session_version");
        jdbc.execute("ALTER TABLE "+schema+".email_verifications DROP COLUMN attempts, DROP COLUMN sent_at");
        var flyway=Flyway.configure().dataSource(postgres.getJdbcUrl(),postgres.getUsername(),postgres.getPassword())
                .schemas(schema).defaultSchema(schema).baselineVersion("1000").locations("classpath:db/migration").load();
        flyway.baseline();flyway.migrate();flyway.validate();
        Assertions.assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM "+schema+".users",Integer.class));
        Assertions.assertEquals(100L,jdbc.queryForObject("SELECT format_id FROM "+schema+".show_times WHERE id=?",Long.class,show));
        Assertions.assertEquals(0L,jdbc.queryForObject("SELECT session_version FROM "+schema+".users WHERE id=?",Long.class,user));
        Assertions.assertNotNull(jdbc.queryForObject("SELECT to_regclass('"+schema+".payment_attempts')::text",String.class));
        Assertions.assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM "+schema+".seat_occupations",Integer.class));
    }
    @Test
    void demoCatalogMigratesIndependentlyWithFutureShowtimes() {
        Flyway.configure().dataSource(postgres.getJdbcUrl(),postgres.getUsername(),postgres.getPassword())
                .schemas("demo_seed_test").defaultSchema("demo_seed_test")
                .locations("classpath:db/migration","classpath:db/demo").load().migrate();
        Assertions.assertTrue(jdbc.queryForObject("SELECT COUNT(*) FROM demo_seed_test.show_times WHERE start_time>CURRENT_TIMESTAMP",Integer.class)>0);
        Assertions.assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM demo_seed_test.show_times WHERE format_id IS NULL",Integer.class));
        Assertions.assertTrue(jdbc.queryForObject("INSERT INTO demo_seed_test.formats(name,price) VALUES ('New format',20) RETURNING id",Long.class)>5);
    }
    @Test
    void caseInsensitiveDuplicateCinemaAndMovieAreRejected() throws Exception {
        String token = jwt.generateToken("owner@example.test");
        mvc.perform(MockMvcRequestBuilders.post("/api/cinemas")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"cInEmA\",\"address\":\"Other Address\",\"city\":\"Lima\",\"roomQuantity\":1}"))
                .andExpect(MockMvcResultMatchers.status().isConflict());

        MockMultipartFile poster = new MockMultipartFile(
                "file", "poster.png", MediaType.IMAGE_PNG_VALUE, new byte[]{1, 2, 3});
        MockMultipartFile movieRequest = new MockMultipartFile(
                "movieRequest", "", MediaType.APPLICATION_JSON_VALUE,
                "{\"title\":\"fIlM\",\"description\":\"Desc\",\"classification\":\"PG\",\"duration\":120,\"genre\":\"Drama\"}"
                        .getBytes(StandardCharsets.UTF_8));
        mvc.perform(MockMvcRequestBuilders.multipart("/api/movies")
                        .file(poster)
                        .file(movieRequest)
                        .header("Authorization", "Bearer " + token))
                .andExpect(MockMvcResultMatchers.status().isConflict());

        Assertions.assertThrows(DataIntegrityViolationException.class, () ->
                jdbc.update("INSERT INTO cinemas(id,name,address,city) VALUES (?,'cInEmA','Other Address','Lima')", UUID.randomUUID()));
        Assertions.assertThrows(DataIntegrityViolationException.class, () ->
                jdbc.update("INSERT INTO movies(id,title,duration) VALUES (?,'fIlM',100)", UUID.randomUUID()));
        Assertions.assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM cinemas", Integer.class));
        Assertions.assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM movies", Integer.class));
    }
    @Test
    void performanceIndexesFromV1003ExistInPgIndexes() {
        Map<String, String> expectedIndexes = Map.of(
                "idx_bookings_show_time_entity_id", "bookings",
                "idx_booking_details_booking_id", "booking_details",
                "idx_bookings_payment_status", "bookings",
                "idx_bookings_status_expired_at", "bookings",
                "idx_payment_attempts_state_updated_at", "payment_attempts",
                "idx_bookings_creat_at", "bookings"
        );
        expectedIndexes.forEach((indexName, tableName) -> {
            Integer count = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM pg_indexes WHERE schemaname = current_schema() AND tablename = ? AND indexname = ?",
                    Integer.class,
                    tableName,
                    indexName
            );
            Assertions.assertEquals(1, count, "Expected index " + indexName + " on table " + tableName);
        });
    }
    @Container static final PostgreSQLContainer postgres=new PostgreSQLContainer("postgres:17-alpine");
    @Container static final GenericContainer<?> redis=
            new GenericContainer<>(DockerImageName.parse("redis:7-alpine")).withExposedPorts(6379);
    @DynamicPropertySource static void database(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url",postgres::getJdbcUrl);
        properties.add("spring.datasource.username",postgres::getUsername);
        properties.add("spring.datasource.password",postgres::getPassword);
        properties.add("spring.datasource.driver-class-name",()->"org.postgresql.Driver");
        properties.add("spring.jpa.database-platform",()->"org.hibernate.dialect.PostgreSQLDialect");
        properties.add("spring.flyway.enabled",()->true);
        properties.add("spring.sql.init.mode",()->"never");
        properties.add("spring.cache.type",()->"redis");
        properties.add("spring.data.redis.host",redis::getHost);
        properties.add("spring.data.redis.port",()->redis.getMappedPort(6379));
    }
}

package com.jg.sistema;

import com.jg.sistema.auth.infrastructure.security.JwtService;
import com.jg.sistema.booking.application.service.BookingService;
import com.jg.sistema.movie.application.port.out.CloudStorePort;
import com.jg.sistema.movie.application.service.MovieService;
import com.jg.sistema.payments.application.port.PaymentGateway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.test.context.TestSecurityContextHolder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@ActiveProfiles("test")
@AutoConfigureMockMvc
class PaginationAndMediaTests {

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    BookingService bookings;
    @Autowired
    MovieService movies;
    @Autowired
    UserDetailsService details;
    @Autowired
    JwtService jwt;
    @Autowired
    ObjectMapper objectMapper;

    @MockitoBean
    PaymentGateway gateway;
    @MockitoBean
    Clock clock;
    @MockitoBean
    CloudStorePort cloudStorePort;

    UUID user;
    UUID room;
    UUID movie;
    UUID show;
    UUID seat;
    UUID cinema;
    AtomicReference<PaymentGateway.Checkout> session = new AtomicReference<>();

    @BeforeEach
    void setup() {
        when(clock.instant()).thenReturn(Instant.parse("2026-11-01T17:00:00Z"));
        when(clock.getZone()).thenReturn(ZoneId.of("America/Lima"));
        for (String table : List.of(
                "payment_events", "payment_attempts", "seat_occupations", "booking_details", "bookings",
                "show_times", "seats", "cinema_rooms", "cinema_formats", "cinemas", "movies",
                "oauth_codes", "oauth_identities", "refresh_token", "email_verifications",
                "mail_outbox", "auth_limits", "user_roles", "users"
        )) {
            jdbc.update("DELETE FROM " + table);
        }
        jdbc.update("DELETE FROM formats");

        user = UUID.randomUUID();
        room = UUID.randomUUID();
        movie = UUID.randomUUID();
        show = UUID.randomUUID();
        seat = UUID.randomUUID();
        cinema = UUID.randomUUID();

        jdbc.update("INSERT INTO users(id,email,is_active,is_verified) VALUES (?,'owner@example.test',TRUE,TRUE)", user);
        jdbc.update("INSERT INTO user_roles(user_id,role_id) SELECT ?,id FROM roles WHERE name='ADMIN'", user);
        jdbc.update("INSERT INTO formats(id,name,price) VALUES (100,'2D',18)");
        jdbc.update("INSERT INTO cinemas(id,name,address,city) VALUES (?,'Cinema','Address','Lima')", cinema);
        jdbc.update("INSERT INTO cinema_formats(cinema_id,format_id) VALUES (?,100)", cinema);
        jdbc.update("INSERT INTO cinema_rooms(id,name,capacity,cinema_id) VALUES (?,'Room',1,?)", room, cinema);
        jdbc.update("INSERT INTO seats(id,\"row\",number,pos_x,pos_y,room_id) VALUES (?,'A',1,0,0,?)", seat, room);
        jdbc.update("INSERT INTO movies(id,title,duration) VALUES (?,'Film',120)", movie);
        jdbc.update("INSERT INTO show_times(id,movie_id,cinema_room_id,format_id,start_time,end_time) VALUES (?,?,?,100,?,?)",
                show, movie, room, LocalDateTime.now(clock).plusHours(2), LocalDateTime.now(clock).plusHours(4));
        signIn("owner@example.test");
        when(gateway.create(any(), any(), any(), any())).thenAnswer(inv -> {
            var s = new PaymentGateway.Checkout(
                    "cs_test_" + inv.getArgument(0),
                    "https://checkout.stripe.com/test",
                    "pi_test",
                    "open",
                    false,
                    ((BigDecimal) inv.getArgument(2)).movePointRight(2).longValueExact(),
                    "pen",
                    inv.getArgument(3),
                    inv.getArgument(1).toString(),
                    inv.getArgument(0).toString()
            );
            session.set(s);
            return s;
        });
        when(gateway.retrieve(anyString())).thenAnswer(inv -> session.get());
    }

    void signIn(String email) {
        var principal = details.loadUserByUsername(email);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities()));
    }

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
        TestSecurityContextHolder.clearContext();
    }

    @Test
    void showTimesPaginatedExcludesPastByDefaultAndKeepsLegacyEndpoint() throws Exception {
        LocalDateTime now = LocalDateTime.now(clock);
        UUID pastShow = UUID.randomUUID();
        UUID exactEndShow = UUID.randomUUID();
        UUID futureShow2 = UUID.randomUUID();
        UUID futureShow3 = UUID.randomUUID();

        jdbc.update("INSERT INTO show_times(id,movie_id,cinema_room_id,format_id,start_time,end_time) VALUES (?,?,?,100,?,?)",
                pastShow, movie, room, now.minusDays(1), now.minusDays(1).plusHours(2));
        jdbc.update("INSERT INTO show_times(id,movie_id,cinema_room_id,format_id,start_time,end_time) VALUES (?,?,?,100,?,?)",
                exactEndShow, movie, room, now.minusHours(2), now);
        jdbc.update("INSERT INTO show_times(id,movie_id,cinema_room_id,format_id,start_time,end_time) VALUES (?,?,?,100,?,?)",
                futureShow2, movie, room, now.plusHours(5), now.plusHours(7));
        jdbc.update("INSERT INTO show_times(id,movie_id,cinema_room_id,format_id,start_time,end_time) VALUES (?,?,?,100,?,?)",
                futureShow3, movie, room, now.plusHours(8), now.plusHours(10));

        // Page 0 (default includePast=false): excludes pastShow and exactEndShow -> 3 future showtimes total
        mvc.perform(get("/api/show-times/paginated")
                        .param("page", "0")
                        .param("size", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(2)))
                .andExpect(jsonPath("$.content[0].id").value(show.toString()))
                .andExpect(jsonPath("$.content[1].id").value(futureShow2.toString()))
                .andExpect(jsonPath("$.page.size").value(2))
                .andExpect(jsonPath("$.page.number").value(0))
                .andExpect(jsonPath("$.page.totalElements").value(3))
                .andExpect(jsonPath("$.page.totalPages").value(2));

        // Page 1 returns remaining future showtime
        mvc.perform(get("/api/show-times/paginated")
                        .param("page", "1")
                        .param("size", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(1)))
                .andExpect(jsonPath("$.content[0].id").value(futureShow3.toString()))
                .andExpect(jsonPath("$.page.totalElements").value(3));

        // includePast=true includes all 5 showtimes including past and boundary endTime == now
        mvc.perform(get("/api/show-times/paginated")
                        .param("page", "0")
                        .param("size", "10")
                        .param("includePast", "true"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(5)))
                .andExpect(jsonPath("$.content[0].id").value(pastShow.toString()))
                .andExpect(jsonPath("$.content[1].id").value(exactEndShow.toString()))
                .andExpect(jsonPath("$.page.totalElements").value(5));

        // Invalid page / size bounds
        mvc.perform(get("/api/show-times/paginated").param("page", "-1").param("size", "10"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/show-times/paginated").param("page", "0").param("size", "0"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/show-times/paginated").param("page", "0").param("size", "101"))
                .andExpect(status().isBadRequest());

        // Legacy endpoint still returns all 5 showtimes
        mvc.perform(get("/api/show-times"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(5)));

        // OpenAPI docs mark legacy GET /api/show-times as deprecated pointing to /api/show-times/paginated
        clear();
        String apiDocs = mvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();
        JsonNode legacyGet = objectMapper.readTree(apiDocs).path("paths").path("/api/show-times").path("get");
        assertTrue(legacyGet.path("deprecated").asBoolean(false));
        assertTrue(legacyGet.path("description").asString().contains("/api/show-times/paginated"));
    }

    @Test
    void myBookingsPaginatedReturnsOnlyOwnBookingsOrderedDescWithDetails() throws Exception {
        UUID otherUser = UUID.randomUUID();
        jdbc.update("INSERT INTO users(id,email,is_active,is_verified) VALUES (?,'other@example.test',TRUE,TRUE)", otherUser);
        jdbc.update("INSERT INTO user_roles(user_id,role_id) SELECT ?,id FROM roles WHERE name='USER'", otherUser);

        LocalDateTime base = LocalDateTime.now(clock);
        UUID ownerOldest = insertBooking(user, "BKG-OWN1", base.minusHours(3), "A1");
        UUID ownerMiddle = insertBooking(user, "BKG-OWN2", base.minusHours(2), "A2");
        UUID ownerNewest = insertBooking(user, "BKG-OWN3", base.minusHours(1), "A3");
        UUID otherFirst = insertBooking(otherUser, "BKG-OTH1", base.minusMinutes(30), "B1");
        UUID otherSecond = insertBooking(otherUser, "BKG-OTH2", base.minusMinutes(10), "B2");

        String ownerToken = jwt.generateToken("owner@example.test");
        String otherToken = jwt.generateToken("other@example.test");
        clear();

        // Page 0 for owner: 2 newest bookings of owner, total 3
        mvc.perform(get("/api/bookings/my-bookings/paginated")
                        .param("page", "0")
                        .param("size", "2")
                        .header("Authorization", "Bearer " + ownerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(2)))
                .andExpect(jsonPath("$.content[0].id").value(ownerNewest.toString()))
                .andExpect(jsonPath("$.content[0].details[0].seatLabel").value("A3"))
                .andExpect(jsonPath("$.content[1].id").value(ownerMiddle.toString()))
                .andExpect(jsonPath("$.content[1].details[0].seatLabel").value("A2"))
                .andExpect(jsonPath("$.page.size").value(2))
                .andExpect(jsonPath("$.page.number").value(0))
                .andExpect(jsonPath("$.page.totalElements").value(3))
                .andExpect(jsonPath("$.page.totalPages").value(2));

        // Page 1 for owner: oldest booking of owner
        mvc.perform(get("/api/bookings/my-bookings/paginated")
                        .param("page", "1")
                        .param("size", "2")
                        .header("Authorization", "Bearer " + ownerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(1)))
                .andExpect(jsonPath("$.content[0].id").value(ownerOldest.toString()))
                .andExpect(jsonPath("$.content[0].details[0].seatLabel").value("A1"))
                .andExpect(jsonPath("$.page.totalElements").value(3));

        // Other user sees only their 2 bookings, ordered desc
        mvc.perform(get("/api/bookings/my-bookings/paginated")
                        .param("page", "0")
                        .param("size", "10")
                        .header("Authorization", "Bearer " + otherToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(2)))
                .andExpect(jsonPath("$.content[0].id").value(otherSecond.toString()))
                .andExpect(jsonPath("$.content[1].id").value(otherFirst.toString()))
                .andExpect(jsonPath("$.page.totalElements").value(2));

        // Legacy endpoint stays compatible
        mvc.perform(get("/api/bookings/my-bookings")
                        .header("Authorization", "Bearer " + ownerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(3)));

        // Validation bounds and auth
        mvc.perform(get("/api/bookings/my-bookings/paginated")
                        .param("page", "-1")
                        .param("size", "10")
                        .header("Authorization", "Bearer " + ownerToken))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/bookings/my-bookings/paginated")
                        .param("page", "0")
                        .param("size", "101")
                        .header("Authorization", "Bearer " + ownerToken))
                .andExpect(status().isBadRequest());

        clear();
        mvc.perform(get("/api/bookings/my-bookings/paginated"))
                .andExpect(status().isUnauthorized());
    }

    private UUID insertBooking(UUID ownerId, String code, LocalDateTime creatAt, String seatLabel) {
        UUID bookingId = UUID.randomUUID();
        UUID detailId = UUID.randomUUID();
        jdbc.update(
                "INSERT INTO bookings(id,code,booking_status,payment_status,sub_total,tax,total,creat_at,expired_at,show_time_entity_id,user_id) " +
                        "VALUES (?,?,'CONFIRMED','PAID',18.00,3.24,21.24,?,?,?,?)",
                bookingId, code, creatAt, creatAt.plusMinutes(30), show, ownerId
        );
        jdbc.update(
                "INSERT INTO booking_details(id,seat_label,ticket_type,price,booking_id) VALUES (?,?,'2D',18.00,?)",
                detailId, seatLabel, bookingId
        );
        return bookingId;
    }
}

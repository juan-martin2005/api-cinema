package com.jg.sistema;

import com.jg.sistema.auth.infrastructure.config.JwtAuthenticationFilter;
import com.jg.sistema.auth.infrastructure.security.JwtService;
import com.jg.sistema.booking.application.service.BookingService;
import com.jg.sistema.booking.domain.exception.InvalidBookingException;
import com.jg.sistema.booking.domain.model.BookingStatus;
import com.jg.sistema.movie.application.port.out.CloudStorePort;
import com.jg.sistema.movie.infrastructure.controller.dto.MovieRequestDto;
import com.jg.sistema.payments.application.port.PaymentGateway;
import com.jg.sistema.user.application.port.out.UserRepositoryPort;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.test.context.TestSecurityContextHolder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@ActiveProfiles("test")
@AutoConfigureMockMvc
class ContractAndRobustnessTests {

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    BookingService bookings;
    @Autowired
    UserDetailsService details;
    @Autowired
    JwtService jwt;
    @Autowired
    UserRepositoryPort userRepositoryPort;
    @Autowired
    ObjectMapper objectMapper;

    @MockitoBean
    PaymentGateway gateway;
    @MockitoBean
    Clock clock;
    @MockitoBean
    CloudStorePort cloudStorePort;

    UUID user, room, movie, show, seat, cinema;
    AtomicReference<PaymentGateway.Checkout> session = new AtomicReference<>();

    @BeforeEach
    void setup() throws Exception {
        when(clock.instant()).thenReturn(Instant.parse("2026-11-01T17:00:00Z"));
        when(clock.getZone()).thenReturn(ZoneId.of("America/Lima"));
        when(cloudStorePort.upload(any(), any())).thenReturn(Map.of("secure_url", "https://example.test/poster.webp"));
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
        signIn();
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

    void signIn() {
        var principal = details.loadUserByUsername("owner@example.test");
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities()));
    }

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
        TestSecurityContextHolder.clearContext();
    }

    @Test
    void openApiDocsMatchControllerBehavior() throws Exception {
        clear();
        String body = mvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();

        JsonNode paths = objectMapper.readTree(body).path("paths");

        JsonNode refreshOp = paths.path("/api/auth/refreshToken").path("post");
        assertTrue(refreshOp.path("responses").has("401"));
        assertFalse(refreshOp.path("responses").path("400").path("description").asString().toLowerCase().contains("expired"));
        assertTrue(paths.path("/api/auth/login").path("post").path("responses").has("429"));
        assertTrue(paths.path("/api/auth/register").path("post").path("responses").has("429"));

        for (String userGetPath : List.of("/api/user", "/api/user/me", "/api/user/{id}")) {
            String schemaText = paths.path(userGetPath).path("get").path("responses").path("200").toString();
            assertFalse(schemaText.contains("ApiResponseDTO"), userGetPath + " GET must not use ApiResponseDTO");
            assertTrue(schemaText.contains("UserResponseDTO"), userGetPath + " GET should reference UserResponseDTO");
        }

        JsonNode toggleResponses = paths.path("/api/user/{id}/toggle-status").path("patch").path("responses");
        assertTrue(toggleResponses.has("404"));
        assertTrue(toggleResponses.has("403"));
        assertFalse(toggleResponses.has("400"));

        assertFalse(paths.path("/api/movies").path("get").has("security"));
        assertFalse(paths.path("/api/cinema-rooms").path("get").has("security"));

        String createMovieDesc = paths.path("/api/movies").path("post").path("description").asString();
        assertTrue(createMovieDesc.contains("Cloudinary"));
        assertFalse(createMovieDesc.contains("file system"));

        String updateMovieDesc = paths.path("/api/movies/{id}").path("put").path("description").asString();
        assertTrue(updateMovieDesc.contains("optional"));
        assertTrue(updateMovieDesc.contains("Cloudinary"));

        assertTrue(paths.path("/api/cinema-rooms/{id}").path("delete").path("responses").has("409"));

        JsonNode cancelResponses = paths.path("/api/bookings/{id}/cancel").path("put").path("responses");
        assertFalse(cancelResponses.has("400"));
        assertTrue(cancelResponses.has("409"));
        assertTrue(cancelResponses.has("403"));

        JsonNode confirmResponses = paths.path("/api/bookings/{id}/confirm").path("put").path("responses");
        assertTrue(confirmResponses.has("409"));
        assertTrue(confirmResponses.has("403"));
    }

    @Test
    void moviePosterUploadFailureReturns502ErrorResponse() throws Exception {
        when(cloudStorePort.upload(any(), any())).thenThrow(new IOException("Cloudinary timeout"));
        String token = jwt.generateToken("owner@example.test");
        int beforeCount = jdbc.queryForObject("SELECT COUNT(*) FROM movies", Integer.class);

        MockMultipartFile poster = new MockMultipartFile(
                "file", "poster.png", MediaType.IMAGE_PNG_VALUE, new byte[]{1, 2, 3}
        );
        MovieRequestDto movieRequest = new MovieRequestDto(
                "New Movie", "Description", "PG", 120, "Action"
        );
        MockMultipartFile requestPart = new MockMultipartFile(
                "movieRequest", "", MediaType.APPLICATION_JSON_VALUE, objectMapper.writeValueAsBytes(movieRequest)
        );

        mvc.perform(multipart("/api/movies")
                        .file(poster)
                        .file(requestPart)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.status").value(502))
                .andExpect(jsonPath("$.error").value("Image Storage Error"))
                .andExpect(jsonPath("$.message").isString())
                .andExpect(jsonPath("$.message", not(containsString("Cloudinary timeout"))));

        assertEquals(beforeCount, jdbc.queryForObject("SELECT COUNT(*) FROM movies", Integer.class));
    }

    @Test
    void bookingServiceRejectsMoreThanTenSeatsDirectly() {
        List<UUID> elevenSeats = new ArrayList<>();
        elevenSeats.add(seat);
        for (int i = 2; i <= 11; i++) {
            UUID extraSeat = UUID.randomUUID();
            jdbc.update("INSERT INTO seats(id,\"row\",number,pos_x,pos_y,room_id) VALUES (?,'A',?,?,0,?)",
                    extraSeat, i, i - 1, room);
            elevenSeats.add(extraSeat);
        }
        jdbc.update("UPDATE cinema_rooms SET capacity=11 WHERE id=?", room);

        assertThrows(InvalidBookingException.class, () -> bookings.createBooking(show, elevenSeats));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM bookings", Integer.class));

        var created = bookings.createBooking(show, elevenSeats.subList(0, 10));
        assertEquals(BookingStatus.PENDING, created.bookingStatus());
        assertEquals(10, created.details().size());
    }

    @Test
    void jwtAuthenticationFilterParsesTokenOncePerRequest() throws Exception {
        clear();
        String token = jwt.generateToken("owner@example.test");
        JwtService jwtSpy = spy(jwt);
        JwtAuthenticationFilter singleParseFilter = new JwtAuthenticationFilter(jwtSpy, details, userRepositoryPort);

        MockHttpServletRequest validReq = new MockHttpServletRequest();
        validReq.addHeader("Authorization", "Bearer " + token);
        singleParseFilter.doFilter(validReq, new MockHttpServletResponse(), new MockFilterChain());

        assertNotNull(SecurityContextHolder.getContext().getAuthentication());
        assertEquals("owner@example.test", SecurityContextHolder.getContext().getAuthentication().getName());
        verify(jwtSpy, times(1)).parseAndValidate(token);
        verify(jwtSpy, times(1)).extractAllClaims(token);
        verify(jwtSpy, never()).validateToken(anyString());
        verify(jwtSpy, never()).extractSubject(anyString());

        clear();
        reset(jwtSpy);
        MockHttpServletRequest invalidReq = new MockHttpServletRequest();
        invalidReq.addHeader("Authorization", "Bearer not-a-jwt");
        singleParseFilter.doFilter(invalidReq, new MockHttpServletResponse(), new MockFilterChain());

        assertNull(SecurityContextHolder.getContext().getAuthentication());
        verify(jwtSpy, times(1)).parseAndValidate("not-a-jwt");
    }
}

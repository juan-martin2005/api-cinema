package com.jg.sistema;

import com.jg.sistema.auth.infrastructure.security.JwtService;
import com.jg.sistema.cinema.infrastructure.controller.dto.CinemaRequestDto;
import com.jg.sistema.cinema.infrastructure.controller.dto.FormatRequestDto;
import com.jg.sistema.cinema_room.infrastructure.controller.dto.CinemaRoomRequestDto;
import com.jg.sistema.cinema_room.infrastructure.controller.dto.CinemaRoomUpdateDto;
import com.jg.sistema.cinema_room.infrastructure.controller.dto.SeatRequestDto;
import com.jg.sistema.movie.application.port.out.CloudStorePort;
import com.jg.sistema.movie.infrastructure.controller.dto.MovieRequestDto;
import com.jg.sistema.payments.application.port.PaymentGateway;
import com.jg.sistema.shared.infrastructure.controller.advice.ErrorResponse;
import com.jg.sistema.shared.infrastructure.controller.advice.GlobalExceptionHandler;
import jakarta.validation.ConstraintViolationException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.test.context.TestSecurityContextHolder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@ActiveProfiles("test")
@AutoConfigureMockMvc
class ValidationContractTests {

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    JwtService jwt;
    @Autowired
    ObjectMapper objectMapper;
    @Autowired
    GlobalExceptionHandler globalExceptionHandler;

    @MockitoBean
    PaymentGateway gateway;
    @MockitoBean
    Clock clock;
    @MockitoBean
    CloudStorePort cloudStorePort;

    UUID user;
    UUID cinema;
    UUID room;
    UUID seat;
    String adminToken;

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
        cinema = UUID.randomUUID();
        room = UUID.randomUUID();
        seat = UUID.randomUUID();

        jdbc.update("INSERT INTO users(id,email,is_active,is_verified) VALUES (?,'owner@example.test',TRUE,TRUE)", user);
        jdbc.update("INSERT INTO user_roles(user_id,role_id) SELECT ?,id FROM roles WHERE name='ADMIN'", user);
        jdbc.update("INSERT INTO formats(id,name,price) VALUES (100,'2D',18)", new Object[]{});
        jdbc.update("INSERT INTO cinemas(id,name,address,city) VALUES (?,'Cinema','Address','Lima')", cinema);
        jdbc.update("INSERT INTO cinema_formats(cinema_id,format_id) VALUES (?,100)", cinema);
        jdbc.update("INSERT INTO cinema_rooms(id,name,capacity,cinema_id) VALUES (?,'Room',1,?)", room, cinema);
        jdbc.update("INSERT INTO seats(id,\"row\",number,pos_x,pos_y,room_id) VALUES (?,'A',1,0,0,?)", seat, room);

        adminToken = jwt.generateToken("owner@example.test");
    }

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
        TestSecurityContextHolder.clearContext();
    }

    @Test
    void cinemaRequestDtoEnforcesColumnMaxLengths() throws Exception {
        CinemaRequestDto tooLong = new CinemaRequestDto(
                "n".repeat(256),
                "i".repeat(256),
                "a".repeat(256),
                "s".repeat(256),
                "c".repeat(256),
                null,
                null,
                null,
                1,
                "d".repeat(1001)
        );

        mvc.perform(post("/api/cinemas")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(tooLong)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.error").value("Error in fields"))
                .andExpect(jsonPath("$.message.name").exists())
                .andExpect(jsonPath("$.message.img").exists())
                .andExpect(jsonPath("$.message.address").exists())
                .andExpect(jsonPath("$.message.secondAddress").exists())
                .andExpect(jsonPath("$.message.city").exists())
                .andExpect(jsonPath("$.message.description").exists());

        CinemaRequestDto exactMax = new CinemaRequestDto(
                "n".repeat(255),
                "i".repeat(255),
                "a".repeat(255),
                "s".repeat(255),
                "c".repeat(255),
                null,
                null,
                null,
                1,
                "d".repeat(1000)
        );

        mvc.perform(post("/api/cinemas")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(exactMax)))
                .andExpect(status().isCreated());

        CinemaRequestDto optionalOmitted = new CinemaRequestDto(
                "Optional Cinema",
                null,
                "Main St 123",
                null,
                "Lima",
                null,
                null,
                null,
                2,
                null
        );

        mvc.perform(post("/api/cinemas")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(optionalOmitted)))
                .andExpect(status().isCreated());
    }

    @Test
    void cinemaRoomRequestDtoEnforcesColumnMaxLengths() throws Exception {
        List<SeatRequestDto> seats = List.of(new SeatRequestDto("A", 1, 0, 0));

        CinemaRoomRequestDto tooLong = new CinemaRoomRequestDto(cinema, "r".repeat(256), seats);
        mvc.perform(post("/api/cinema-rooms")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(tooLong)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.error").value("Error in fields"))
                .andExpect(jsonPath("$.message.name").exists());

        CinemaRoomRequestDto exactMax = new CinemaRoomRequestDto(cinema, "r".repeat(255), seats);
        mvc.perform(post("/api/cinema-rooms")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(exactMax)))
                .andExpect(status().isCreated());
    }

    @Test
    void cinemaRoomUpdateDtoEnforcesColumnMaxLengths() throws Exception {
        CinemaRoomUpdateDto tooLong = new CinemaRoomUpdateDto("u".repeat(256));
        mvc.perform(put("/api/cinema-rooms/" + room)
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(tooLong)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.error").value("Error in fields"))
                .andExpect(jsonPath("$.message.name").exists());

        CinemaRoomUpdateDto exactMax = new CinemaRoomUpdateDto("u".repeat(255));
        mvc.perform(put("/api/cinema-rooms/" + room)
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(exactMax)))
                .andExpect(status().isOk());
    }

    @Test
    void movieRequestDtoEnforcesColumnMaxLengths() throws Exception {
        MockMultipartFile poster = new MockMultipartFile(
                "file", "poster.png", MediaType.IMAGE_PNG_VALUE, new byte[]{1, 2, 3}
        );

        MovieRequestDto tooLong = new MovieRequestDto(
                "t".repeat(256),
                "d".repeat(255),
                "c".repeat(256),
                120,
                "g".repeat(256)
        );
        MockMultipartFile tooLongPart = new MockMultipartFile(
                "movieRequest", "", MediaType.APPLICATION_JSON_VALUE, objectMapper.writeValueAsBytes(tooLong)
        );

        mvc.perform(multipart("/api/movies")
                        .file(poster)
                        .file(tooLongPart)
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.error").value("Error in fields"))
                .andExpect(jsonPath("$.message.title").exists())
                .andExpect(jsonPath("$.message.classification").exists())
                .andExpect(jsonPath("$.message.genre").exists());

        MovieRequestDto exactMax = new MovieRequestDto(
                "t".repeat(255),
                "d".repeat(255),
                "c".repeat(255),
                120,
                "g".repeat(255)
        );
        MockMultipartFile exactMaxPart = new MockMultipartFile(
                "movieRequest", "", MediaType.APPLICATION_JSON_VALUE, objectMapper.writeValueAsBytes(exactMax)
        );

        mvc.perform(multipart("/api/movies")
                        .file(poster)
                        .file(exactMaxPart)
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isCreated());
    }

    @Test
    void formatRequestDtoEnforcesColumnMaxLengths() throws Exception {
        FormatRequestDto tooLong = new FormatRequestDto("f".repeat(256), new BigDecimal("20.00"));
        mvc.perform(post("/api/formats")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(tooLong)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.error").value("Error in fields"))
                .andExpect(jsonPath("$.message.name").exists());

        FormatRequestDto exactMax = new FormatRequestDto("f".repeat(255), new BigDecimal("20.00"));
        mvc.perform(post("/api/formats")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(exactMax)))
                .andExpect(status().isCreated());
    }

    @Test
    void unsupportedMediaTypeReturns415ErrorResponse() throws Exception {
        mvc.perform(post("/api/formats")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.TEXT_PLAIN)
                        .content("{\"name\":\"IMAX\",\"price\":25.00}"))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.status").value(415))
                .andExpect(jsonPath("$.error").value("Unsupported Media Type"))
                .andExpect(jsonPath("$.message").isString());
    }

    @Test
    void constraintViolationReturns400WithSanitizedErrorResponse() {
        ResponseEntity<?> response = globalExceptionHandler.handleConstraintViolation(
                new ConstraintViolationException("internalMethod.arg0.secretPath: must not be null", Set.of())
        );

        assertEquals(400, response.getStatusCode().value());
        ErrorResponse body = assertInstanceOf(ErrorResponse.class, response.getBody());
        assertEquals(400, body.status());
        assertEquals("Validation Error", body.error());
        String msg = body.message().toString();
        assertFalse(msg.contains("internalMethod"));
        assertFalse(msg.contains("arg0"));
        assertFalse(msg.contains("secretPath"));
    }

    @Test
    void createCinemaRoomRejectsNullSeatElementWithoutCreatingRoom() throws Exception {
        int beforeCount = jdbc.queryForObject("SELECT COUNT(*) FROM cinema_rooms", Integer.class);

        mvc.perform(post("/api/cinema-rooms")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"cinemaId\":\"" + cinema + "\",\"name\":\"Null Seat Room\",\"seats\":[null]}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.error").value("Error in fields"));

        assertEquals(beforeCount, jdbc.queryForObject("SELECT COUNT(*) FROM cinema_rooms", Integer.class));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM cinema_rooms WHERE name = 'Null Seat Room'", Integer.class));
    }
}

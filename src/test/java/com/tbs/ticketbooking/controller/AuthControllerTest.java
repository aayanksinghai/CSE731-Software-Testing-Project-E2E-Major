package com.tbs.ticketbooking.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tbs.ticketbooking.config.JwtTokenProvider;
import com.tbs.ticketbooking.config.SecurityConfig;
import com.tbs.ticketbooking.dto.AuthDto;
import com.tbs.ticketbooking.exception.BookingException;
import com.tbs.ticketbooking.service.AuthService;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * Controller slice tests for AuthController.
 * Tests functional correctness, validation error handling,
 * password strength policy rejection, and duplicate user detection.
 *
 * Testing Techniques: Functional, Negative, Boundary Value Analysis
 */
@WebMvcTest(controllers = AuthController.class)
@Import(SecurityConfig.class)
@ActiveProfiles("test")
@DisplayName("AuthController — Slice Tests")
class AuthControllerTest {

    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;

    @MockBean AuthService authService;
    @MockBean JwtTokenProvider jwtTokenProvider;
    // Needed by SecurityConfig bean wiring in WebMvcTest
    @MockBean com.tbs.ticketbooking.config.CustomUserDetailsService userDetailsService;

    // ── Happy Path ───────────────────────────────────────────────────────────

    @Test
    @DisplayName("POST /api/auth/register — valid request → 201 with token")
    void register_ValidRequest_Returns201() throws Exception {
        AuthDto.RegisterRequest req = new AuthDto.RegisterRequest();
        req.setUsername("testuser");
        req.setEmail("test@example.com");
        req.setPassword("ValidPass1!");

        when(authService.register(any())).thenReturn(new AuthDto.AuthResponse("tok", "testuser", "USER"));

        mockMvc.perform(post("/api/auth/register")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(req)))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.token").value("tok"))
            .andExpect(jsonPath("$.username").value("testuser"));
    }

    @Test
    @DisplayName("POST /api/auth/login — valid credentials → 200 with token")
    void login_ValidCredentials_Returns200() throws Exception {
        AuthDto.LoginRequest req = new AuthDto.LoginRequest();
        req.setUsername("testuser");
        req.setPassword("anypass");

        when(authService.login(any())).thenReturn(new AuthDto.AuthResponse("tok2", "testuser", "USER"));

        mockMvc.perform(post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(req)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.token").value("tok2"));
    }

    // ── Validation / Negative Tests ──────────────────────────────────────────

    @Test
    @DisplayName("POST /api/auth/register — missing username → 400 Validation Error")
    void register_MissingUsername_Returns400() throws Exception {
        AuthDto.RegisterRequest req = new AuthDto.RegisterRequest();
        req.setEmail("test@example.com");
        req.setPassword("ValidPass1!");
        // username is null

        mockMvc.perform(post("/api/auth/register")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(req)))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.title").value("Validation Error"));
    }

    @Test
    @DisplayName("POST /api/auth/register — weak password (no uppercase) → 400")
    void register_WeakPassword_NoUppercase_Returns400() throws Exception {
        AuthDto.RegisterRequest req = new AuthDto.RegisterRequest();
        req.setUsername("weakuser");
        req.setEmail("weak@example.com");
        req.setPassword("password1!");  // no uppercase

        mockMvc.perform(post("/api/auth/register")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(req)))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.title").value("Validation Error"));
    }

    @Test
    @DisplayName("POST /api/auth/register — weak password (no digit) → 400")
    void register_WeakPassword_NoDigit_Returns400() throws Exception {
        AuthDto.RegisterRequest req = new AuthDto.RegisterRequest();
        req.setUsername("weakuser2");
        req.setEmail("weak2@example.com");
        req.setPassword("Password!");  // no digit

        mockMvc.perform(post("/api/auth/register")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(req)))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.title").value("Validation Error"));
    }

    @Test
    @DisplayName("POST /api/auth/register — weak password (no special char) → 400")
    void register_WeakPassword_NoSpecialChar_Returns400() throws Exception {
        AuthDto.RegisterRequest req = new AuthDto.RegisterRequest();
        req.setUsername("weakuser3");
        req.setEmail("weak3@example.com");
        req.setPassword("Password1");  // no special char

        mockMvc.perform(post("/api/auth/register")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(req)))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.title").value("Validation Error"));
    }

    @Test
    @DisplayName("POST /api/auth/register — boundary: 7-char password → 400")
    void register_BoundaryPassword_TooShort_Returns400() throws Exception {
        AuthDto.RegisterRequest req = new AuthDto.RegisterRequest();
        req.setUsername("boundary");
        req.setEmail("boundary@example.com");
        req.setPassword("Val1!aa");  // 7 chars, below min=8

        mockMvc.perform(post("/api/auth/register")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(req)))
            .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("POST /api/auth/register — invalid email format → 400")
    void register_InvalidEmail_Returns400() throws Exception {
        AuthDto.RegisterRequest req = new AuthDto.RegisterRequest();
        req.setUsername("emailtest");
        req.setEmail("not-an-email");
        req.setPassword("ValidPass1!");

        mockMvc.perform(post("/api/auth/register")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(req)))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.title").value("Validation Error"));
    }

    @Test
    @DisplayName("POST /api/auth/register — duplicate username → 409 Conflict")
    void register_DuplicateUsername_Returns409() throws Exception {
        AuthDto.RegisterRequest req = new AuthDto.RegisterRequest();
        req.setUsername("existing");
        req.setEmail("existing@example.com");
        req.setPassword("ValidPass1!");

        when(authService.register(any()))
            .thenThrow(BookingException.conflict("Username 'existing' is already taken"));

        mockMvc.perform(post("/api/auth/register")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(req)))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.title").value("Booking Error"));
    }

    @Test
    @DisplayName("POST /api/auth/login — missing password → 400")
    void login_MissingPassword_Returns400() throws Exception {
        AuthDto.LoginRequest req = new AuthDto.LoginRequest();
        req.setUsername("someone");
        // password is null

        mockMvc.perform(post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(req)))
            .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("POST /api/auth/login — wrong password → 401 Unauthorized")
    void login_WrongCredentials_Returns401() throws Exception {
        AuthDto.LoginRequest req = new AuthDto.LoginRequest();
        req.setUsername("someone");
        req.setPassword("wrongpass");

        when(authService.login(any()))
            .thenThrow(new org.springframework.security.authentication.BadCredentialsException("bad creds"));

        mockMvc.perform(post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(req)))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.title").value("Authentication Failed"));
    }
}

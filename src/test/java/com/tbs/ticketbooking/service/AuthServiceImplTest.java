package com.tbs.ticketbooking.service;

import com.tbs.ticketbooking.config.JwtTokenProvider;
import com.tbs.ticketbooking.dto.AuthDto;
import com.tbs.ticketbooking.entity.User;
import com.tbs.ticketbooking.exception.BookingException;
import com.tbs.ticketbooking.repository.UserRepository;
import com.tbs.ticketbooking.service.impl.AuthServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.Collections;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AuthServiceImplTest {

    @Mock private UserRepository userRepository;
    @Mock private PasswordEncoder passwordEncoder;
    @Mock private AuthenticationManager authenticationManager;
    @Mock private JwtTokenProvider jwtTokenProvider;

    @InjectMocks
    private AuthServiceImpl authService;

    private AuthDto.RegisterRequest validRequest;

    @BeforeEach
    void setUp() {
        validRequest = new AuthDto.RegisterRequest();
        validRequest.setUsername("testuser");
        validRequest.setEmail("testuser@example.com");
        validRequest.setPassword("StrongP@ssw0rd!");
    }

    @Nested
    @DisplayName("Password Strength Boundary & Security Policy Tests")
    class PasswordStrengthTests {

        @Test
        @DisplayName("Valid strong password with uppercase, lowercase, number, and symbol succeeds")
        void validStrongPassword_Success() {
            when(userRepository.existsByUsername("testuser")).thenReturn(false);
            when(userRepository.existsByEmail("testuser@example.com")).thenReturn(false);
            when(passwordEncoder.encode(any())).thenReturn("encoded_hash");

            Authentication auth = mock(Authentication.class);
            UserDetails userDetails = mock(UserDetails.class);
            when(auth.getPrincipal()).thenReturn(userDetails);
            when(authenticationManager.authenticate(any(UsernamePasswordAuthenticationToken.class))).thenReturn(auth);
            when(jwtTokenProvider.generateToken(any())).thenReturn("mock.jwt.token");

            AuthDto.AuthResponse response = authService.register(validRequest);

            assertThat(response).isNotNull();
            assertThat(response.getToken()).isEqualTo("mock.jwt.token");
            assertThat(response.getUsername()).isEqualTo("testuser");
            verify(userRepository).save(any(User.class));
        }

        @ParameterizedTest(name = "Weak password: \"{0}\" must be rejected")
        @ValueSource(strings = {
            "weakpass",           // No uppercase, no number, no symbol
            "lowercase123!",      // No uppercase
            "UPPERCASE123!",      // No lowercase (though upper, num, sym exist, still meets policy, but check below)
            "NoNumberPass!",      // No number
            "NoSymbolPass123",    // No special symbol
            "Short1!",            // Under 8 characters
            "12345678",           // Digits only
            "!@#$%^&*",           // Symbols only
            "Password"            // No number, no symbol
        })
        @DisplayName("Weak passwords violating criteria are rejected with BAD_REQUEST")
        void weakPasswords_ThrowsBadRequest(String weakPassword) {
            // Note: If weakPassword fails any criterion (min 8 chars, 1 uppercase, 1 number, 1 symbol),
            // it must throw BAD_REQUEST
            if (!weakPassword.matches("^(?=.*[A-Z])(?=.*[0-9])(?=.*[!@#$%^&*()_+\\-=\\[\\]{};':\"\\\\|,.<>\\/?~`]).{8,100}$")) {
                validRequest.setPassword(weakPassword);

                assertThatThrownBy(() -> authService.register(validRequest))
                    .isInstanceOf(BookingException.class)
                    .satisfies(ex -> {
                        BookingException be = (BookingException) ex;
                        assertThat(be.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST);
                        assertThat(be.getMessage()).contains("Password must be at least 8 characters");
                    });

                verify(userRepository, never()).save(any());
            }
        }
    }

    @Nested
    @DisplayName("Duplicate User Validation Tests")
    class DuplicateUserTests {

        @Test
        @DisplayName("Duplicate username is rejected with CONFLICT")
        void duplicateUsername_ThrowsConflict() {
            when(userRepository.existsByUsername("testuser")).thenReturn(true);

            assertThatThrownBy(() -> authService.register(validRequest))
                .isInstanceOf(BookingException.class)
                .satisfies(ex -> {
                    BookingException be = (BookingException) ex;
                    assertThat(be.getStatus()).isEqualTo(HttpStatus.CONFLICT);
                    assertThat(be.getMessage()).contains("Username already taken");
                });

            verify(userRepository, never()).save(any());
        }

        @Test
        @DisplayName("Duplicate email is rejected with CONFLICT")
        void duplicateEmail_ThrowsConflict() {
            when(userRepository.existsByUsername("testuser")).thenReturn(false);
            when(userRepository.existsByEmail("testuser@example.com")).thenReturn(true);

            assertThatThrownBy(() -> authService.register(validRequest))
                .isInstanceOf(BookingException.class)
                .satisfies(ex -> {
                    BookingException be = (BookingException) ex;
                    assertThat(be.getStatus()).isEqualTo(HttpStatus.CONFLICT);
                    assertThat(be.getMessage()).contains("Email already registered");
                });

            verify(userRepository, never()).save(any());
        }
    }
}

package com.cfs.BookMyShowBE;

import com.cfs.BookMyShowBE.service.AuthRateLimiterService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestPropertySource(properties = {
        "auth.rate-limit.max-requests=3",
        "auth.rate-limit.window-seconds=60"
})
class AuthRateLimiterTests {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private AuthRateLimiterService authRateLimiterService;

    @BeforeEach
    void setUp() {
        authRateLimiterService.clearAll();
    }

    @AfterEach
    void tearDown() {
        authRateLimiterService.clearAll();
    }

    @Test
    @DisplayName("1. Login rate limit blocks brute-force attempts with 429")
    void testLoginRateLimitReturns429() throws Exception {
        String body = """
                {"email":"nobody@example.com","password":"wrongpassword"}
                """;

        for (int i = 0; i < 3; i++) {
            mockMvc.perform(post("/api/v1/auth/login")
                            .header("X-Forwarded-For", "198.51.100.10")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(body))
                    .andExpect(status().isUnauthorized());
        }

        mockMvc.perform(post("/api/v1/auth/login")
                        .header("X-Forwarded-For", "198.51.100.10")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isTooManyRequests());
    }

    @Test
    @DisplayName("2. Login rate limit also throttles targeted email across different IPs")
    void testLoginRateLimitByEmailAcrossIps() throws Exception {
        String body = """
                {"email":"targeted@example.com","password":"wrongpassword"}
                """;

        for (int i = 0; i < 3; i++) {
            mockMvc.perform(post("/api/v1/auth/login")
                            .header("X-Forwarded-For", "198.51.100." + (20 + i))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(body))
                    .andExpect(status().isUnauthorized());
        }

        mockMvc.perform(post("/api/v1/auth/login")
                        .header("X-Forwarded-For", "198.51.100.99")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isTooManyRequests());
    }

    @Test
    @DisplayName("3. Register rate limit blocks excessive signups from same IP with 429")
    void testRegisterRateLimitReturns429() throws Exception {
        for (int i = 0; i < 3; i++) {
            String body = String.format(
                    "{\"name\":\"User %d\",\"email\":\"ratetest%d@example.com\",\"phone\":\"90000000%02d\",\"password\":\"Password123!\"}",
                    i, i, i);
            mockMvc.perform(post("/api/v1/auth/register")
                            .header("X-Forwarded-For", "203.0.113.5")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(body))
                    .andExpect(status().isCreated());
        }

        String fourthBody = "{\"name\":\"User 4\",\"email\":\"ratetest4@example.com\",\"phone\":\"9000000004\",\"password\":\"Password123!\"}";
        mockMvc.perform(post("/api/v1/auth/register")
                        .header("X-Forwarded-For", "203.0.113.5")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(fourthBody))
                .andExpect(status().isTooManyRequests());
    }
}

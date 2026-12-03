package com.cfs.BookMyShowBE.controller;

import com.cfs.BookMyShowBE.dto.AuthRequest;
import com.cfs.BookMyShowBE.dto.AuthResponse;
import com.cfs.BookMyShowBE.dto.RegisterRequest;
import com.cfs.BookMyShowBE.service.AuthRateLimiterService;
import com.cfs.BookMyShowBE.service.AuthService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {

    private final AuthService authService;
    private final AuthRateLimiterService authRateLimiterService;

    public AuthController(AuthService authService, AuthRateLimiterService authRateLimiterService) {
        this.authService = authService;
        this.authRateLimiterService = authRateLimiterService;
    }

    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    public AuthResponse register(@Valid @RequestBody RegisterRequest request, HttpServletRequest httpRequest) {
        authRateLimiterService.checkRegister(resolveClientIp(httpRequest));
        return authService.register(request);
    }

    @PostMapping("/login")
    public AuthResponse login(@Valid @RequestBody AuthRequest request, HttpServletRequest httpRequest) {
        authRateLimiterService.checkLogin(resolveClientIp(httpRequest), request.email());
        return authService.login(request);
    }

    private String resolveClientIp(HttpServletRequest request) {
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            return forwarded.split(",")[0].trim();
        }
        return request.getRemoteAddr();
    }
}

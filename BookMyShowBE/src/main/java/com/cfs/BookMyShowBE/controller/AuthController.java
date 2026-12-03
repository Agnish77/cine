package com.cfs.BookMyShowBE.controller;

import com.cfs.BookMyShowBE.dto.AuthRequest;
import com.cfs.BookMyShowBE.dto.AuthResponse;
import com.cfs.BookMyShowBE.dto.RegisterRequest;
import com.cfs.BookMyShowBE.service.AuthService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {

    private final AuthService authService;

    public AuthController(AuthService authService) {
        this.authService = authService;
    }

    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    public AuthResponse register(@Valid @RequestBody RegisterRequest request) {
        return authService.register(request);
    }

    @PostMapping("/login")
    public AuthResponse login(@Valid @RequestBody AuthRequest request) {
        return authService.login(request);
    }
}

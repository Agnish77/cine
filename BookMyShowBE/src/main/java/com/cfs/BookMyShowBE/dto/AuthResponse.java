package com.cfs.BookMyShowBE.dto;

public record AuthResponse(
        String token,
        Long profileId,
        String name,
        String email,
        String role
) {
}

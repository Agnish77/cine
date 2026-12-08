package com.cfs.BookMyShowBE.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

import java.util.List;

public record CreateBookingRequest(
        Long profileId,
        @NotEmpty @Size(max = 8) List<@NotBlank String> seatLabels
) {
    public CreateBookingRequest(List<String> seatLabels) {
        this(null, seatLabels);
    }
}

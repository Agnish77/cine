package com.cfs.BookMyShowBE.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

public record CreateMovieRequest(
        @NotBlank(message = "Title is required")
        @Size(max = 200)
        String title,

        @NotBlank(message = "Language is required")
        @Size(max = 50)
        String language,

        @NotBlank(message = "Genre is required")
        @Size(max = 50)
        String genre,

        @NotNull(message = "Duration is required")
        @Positive(message = "Duration must be positive")
        Integer durationMinutes,

        @Size(max = 10)
        String certificate,

        @Size(max = 1000)
        String description,

        @Size(max = 500)
        String posterUrl,

        @Size(max = 500)
        String trailerUrl
) {
}


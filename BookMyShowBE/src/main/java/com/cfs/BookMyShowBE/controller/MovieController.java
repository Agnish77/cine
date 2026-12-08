package com.cfs.BookMyShowBE.controller;

import com.cfs.BookMyShowBE.dto.CreateMovieRequest;
import com.cfs.BookMyShowBE.dto.MovieResponse;
import com.cfs.BookMyShowBE.entity.Movie;
import com.cfs.BookMyShowBE.service.MovieService;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/movies")
public class MovieController {

    private final MovieService movieService;

    @Autowired
    public MovieController(MovieService movieService) {
        this.movieService = movieService;
    }

    @GetMapping
    public ResponseEntity<List<MovieResponse>> getAllMovies(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        Page<Movie> result = movieService.getAllMovies(page, size);
        List<MovieResponse> content = result.getContent().stream()
                .map(MovieResponse::from)
                .toList();
        return ResponseEntity.ok()
                .header("X-Total-Count", String.valueOf(result.getTotalElements()))
                .body(content);
    }

    @GetMapping("/{id}")
    public ResponseEntity<MovieResponse> getMovieById(@PathVariable Long id) {
        return movieService.getMovieById(id)
                .map(MovieResponse::from)
                .map(ResponseEntity::ok)
                .orElse(ResponseEntity.notFound().build());
    }

    @PostMapping
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<MovieResponse> addMovie(@Valid @RequestBody CreateMovieRequest request) {
        Movie movie = new Movie(
                request.title(),
                request.language(),
                request.genre(),
                request.durationMinutes(),
                request.certificate(),
                request.description(),
                request.posterUrl(),
                request.trailerUrl()
        );
        Movie created = movieService.addMovie(movie);
        return new ResponseEntity<>(MovieResponse.from(created), HttpStatus.CREATED);
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<Void> deleteMovie(@PathVariable Long id) {
        movieService.deleteMovie(id);
        return ResponseEntity.noContent().build();
    }
}
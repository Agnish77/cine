package com.cfs.BookMyShowBE.service;

import com.cfs.BookMyShowBE.dto.MovieResponse;
import com.cfs.BookMyShowBE.dto.ShowResponse;
import com.cfs.BookMyShowBE.dto.TheatreResponse;
import com.cfs.BookMyShowBE.entity.Show;
import com.cfs.BookMyShowBE.repository.MovieRepository;
import com.cfs.BookMyShowBE.repository.ShowRepository;
import com.cfs.BookMyShowBE.repository.ShowSeatRepository;
import com.cfs.BookMyShowBE.repository.TheatreRepository;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

@Service
public class CatalogService {

    private final MovieRepository movieRepository;
    private final ShowRepository showRepository;
    private final ShowSeatRepository showSeatRepository;
    private final TheatreRepository theatreRepository;

    public CatalogService(MovieRepository movieRepository, ShowRepository showRepository,
                          ShowSeatRepository showSeatRepository, TheatreRepository theatreRepository) {
        this.movieRepository = movieRepository;
        this.showRepository = showRepository;
        this.showSeatRepository = showSeatRepository;
        this.theatreRepository = theatreRepository;
    }

    public List<MovieResponse> movies() {
        return movieRepository.findByActiveTrueOrderByTitle()
                .stream()
                .map(MovieResponse::from)
                .toList();
    }

    public List<TheatreResponse> theatres(String city) {
        return theatreRepository.findByCityIgnoreCaseOrderByName(normalizeCity(city))
                .stream()
                .map(TheatreResponse::from)
                .toList();
    }

    public List<ShowResponse> shows(String city, LocalDate date) {
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime from = (date != null ? date : LocalDate.now()).atStartOfDay();
        List<Show> shows = showRepository.findActiveShows(normalizeCity(city), from, from.plusDays(1))
                .stream()
                .filter(show -> show.getStartsAt() == null || show.getStartsAt().isAfter(now))
                .toList();
        if (shows.isEmpty()) {
            return List.of();
        }
        List<Long> showIds = shows.stream().map(Show::getId).toList();
        Map<Long, List<String>> seatsByShowId = showSeatRepository.findAvailableSeatsGroupedByShowId(showIds);
        return shows.stream()
                .map(show -> ShowResponse.from(show, seatsByShowId.getOrDefault(show.getId(), List.of())))
                .toList();
    }

    public List<ShowResponse> getShows(String city, LocalDate date) {
        return shows(city, date);
    }

    public ShowResponse getShow(Long id) {
        com.cfs.BookMyShowBE.entity.Show show = showRepository.findShowWithDetails(id)
                .orElseThrow(() -> new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.NOT_FOUND, "Show not found"));
        return ShowResponse.from(show, showSeatRepository.findAvailableSeats(show.getId()));
    }

    private String normalizeCity(String city) {
        if (city == null) {
            return null;
        }
        String trimmed = city.trim();
        return "bengaluru".equalsIgnoreCase(trimmed) ? "Bangalore" : trimmed;
    }

    public List<com.cfs.BookMyShowBE.entity.ShowSeat> getSeatsForShow(Long showId) {
        return showSeatRepository.findByShowIdOrderByIdAsc(showId);
    }
}
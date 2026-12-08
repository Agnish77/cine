package com.cfs.BookMyShowBE.controller;

import com.cfs.BookMyShowBE.dto.SeatResponse;
import com.cfs.BookMyShowBE.dto.ShowResponse;
import com.cfs.BookMyShowBE.service.CatalogService;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;

@RestController
@RequestMapping("/api/v1/shows")
public class ShowController {

    private final CatalogService catalogService;

    public ShowController(CatalogService catalogService) {
        this.catalogService = catalogService;
    }

    @GetMapping
    public List<ShowResponse> shows(
            @RequestParam String city,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return catalogService.shows(city, date != null ? date : LocalDate.now());
    }

    @GetMapping("/{id}")
    public ShowResponse getShow(@PathVariable Long id) {
        return catalogService.getShow(id);
    }

    @GetMapping("/{id}/seats")
    public List<SeatResponse> getShowSeats(@PathVariable Long id) {
        return catalogService.getSeatsForShow(id).stream()
                .map(s -> new SeatResponse(s.getId(), s.getSeatLabel(), s.isReserved()))
                .toList();
    }
}
package com.cfs.BookMyShowBE.service;

import org.springframework.stereotype.Service;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Service
public class SeatRecommendationService {

    private static final Pattern SEAT_PATTERN = Pattern.compile("^([A-Za-z]+)(\\d+)$");

    public record SeatSuggestion(
            List<String> seats,
            boolean adjacent,
            int score,
            String zoneLabel
    ) {}

    private record ParsedSeat(String label, int rowIndex, int colNumber, boolean available) {}

    /**
     * Picks the highest-scoring contiguous block of {@code count} available seats in the same row,
     * preferring middle-back rows and horizontal center columns. Falls back to top individual seats
     * if no contiguous block of {@code count} exists.
     */
    public Optional<SeatSuggestion> recommendSeats(Collection<String> allSeatLabels, Collection<String> availableSeatLabels, int count) {
        if (count <= 0 || availableSeatLabels == null || availableSeatLabels.size() < count) {
            return Optional.empty();
        }

        Set<String> availableSet = new HashSet<>();
        for (String s : availableSeatLabels) {
            if (s != null) {
                availableSet.add(s.trim().toUpperCase(Locale.ROOT));
            }
        }

        Collection<String> universe = (allSeatLabels != null && !allSeatLabels.isEmpty()) ? allSeatLabels : availableSet;
        List<ParsedSeat> parsed = new ArrayList<>();
        int maxRow = 0;
        int minCol = Integer.MAX_VALUE;
        int maxCol = 0;

        for (String raw : universe) {
            if (raw == null) continue;
            String label = raw.trim().toUpperCase(Locale.ROOT);
            Matcher m = SEAT_PATTERN.matcher(label);
            if (!m.matches()) continue;
            int rowIdx = rowToIndex(m.group(1));
            int colNum = Integer.parseInt(m.group(2));
            maxRow = Math.max(maxRow, rowIdx);
            minCol = Math.min(minCol, colNum);
            maxCol = Math.max(maxCol, colNum);
            parsed.add(new ParsedSeat(label, rowIdx, colNum, availableSet.contains(label)));
        }

        if (parsed.isEmpty()) {
            List<String> fallback = availableSet.stream().sorted().limit(count).toList();
            return fallback.size() == count
                    ? Optional.of(new SeatSuggestion(fallback, false, 50, "Standard"))
                    : Optional.empty();
        }

        final int totalRows = maxRow + 1;
        final double centerCol = (minCol + maxCol) / 2.0;
        final double colSpan = Math.max(1.0, (maxCol - minCol) / 2.0);

        Map<Integer, List<ParsedSeat>> byRow = new TreeMap<>();
        for (ParsedSeat ps : parsed) {
            byRow.computeIfAbsent(ps.rowIndex(), k -> new ArrayList<>()).add(ps);
        }

        List<String> bestAdjacent = null;
        double bestAdjacentScore = -1;

        for (List<ParsedSeat> rowSeats : byRow.values()) {
            rowSeats.sort(Comparator.comparingInt(ParsedSeat::colNumber));
            for (int i = 0; i <= rowSeats.size() - count; i++) {
                boolean contiguous = true;
                double sumScore = 0;
                List<String> window = new ArrayList<>(count);
                for (int j = 0; j < count; j++) {
                    ParsedSeat curr = rowSeats.get(i + j);
                    if (!curr.available()) {
                        contiguous = false;
                        break;
                    }
                    if (j > 0 && curr.colNumber() != rowSeats.get(i + j - 1).colNumber() + 1) {
                        contiguous = false;
                        break;
                    }
                    window.add(curr.label());
                    sumScore += scoreSeat(curr.rowIndex(), totalRows, curr.colNumber(), centerCol, colSpan);
                }
                if (contiguous) {
                    double avg = sumScore / count;
                    if (avg > bestAdjacentScore) {
                        bestAdjacentScore = avg;
                        bestAdjacent = window;
                    }
                }
            }
        }

        if (bestAdjacent != null) {
            int rounded = (int) Math.round(bestAdjacentScore);
            return Optional.of(new SeatSuggestion(bestAdjacent, true, rounded, classifyZone(rounded)));
        }

        // Fallback: pick top `count` available seats overall
        List<ParsedSeat> topAvailable = parsed.stream()
                .filter(ParsedSeat::available)
                .sorted((a, b) -> Double.compare(
                        scoreSeat(b.rowIndex(), totalRows, b.colNumber(), centerCol, colSpan),
                        scoreSeat(a.rowIndex(), totalRows, a.colNumber(), centerCol, colSpan)))
                .limit(count)
                .toList();

        if (topAvailable.size() < count) {
            return Optional.empty();
        }
        double avg = topAvailable.stream()
                .mapToDouble(s -> scoreSeat(s.rowIndex(), totalRows, s.colNumber(), centerCol, colSpan))
                .average()
                .orElse(50.0);
        int rounded = (int) Math.round(avg);
        return Optional.of(new SeatSuggestion(
                topAvailable.stream().map(ParsedSeat::label).toList(),
                false,
                rounded,
                classifyZone(rounded)));
    }

    private double scoreSeat(int rowIdx, int totalRows, int colNum, double centerCol, double colSpan) {
        // Ideal row is ~65% back from screen (rowIdx 0 is front-most)
        double rowRatio = totalRows <= 1 ? 0.65 : (double) rowIdx / (totalRows - 1);
        double rowScore = 100.0 - Math.abs(rowRatio - 0.65) * 60.0;
        if (totalRows >= 3 && rowIdx == 0) {
            rowScore -= 25.0; // Front-row neck strain penalty
        }

        double colDist = Math.abs(colNum - centerCol) / colSpan;
        double colScore = 100.0 - colDist * 45.0;

        double combined = 0.55 * rowScore + 0.45 * colScore;
        return Math.max(10.0, Math.min(100.0, combined));
    }

    private String classifyZone(int score) {
        if (score >= 82) return "Sweet Spot";
        if (score >= 65) return "Good View";
        return "Standard / Front";
    }

    private int rowToIndex(String rowLetters) {
        int idx = 0;
        for (char c : rowLetters.toCharArray()) {
            idx = idx * 26 + (c - 'A' + 1);
        }
        return idx - 1;
    }
}

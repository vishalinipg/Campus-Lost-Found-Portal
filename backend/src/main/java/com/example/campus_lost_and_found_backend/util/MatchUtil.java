package com.example.campus_lost_and_found_backend.util;

import com.example.campus_lost_and_found_backend.model.Item;

import java.time.temporal.ChronoUnit;
import java.util.*;

public class MatchUtil {

    private static final Set<String> STOP_WORDS = Set.of(
        "a", "an", "the", "in", "on", "at", "near", "by", "for", "of", "to", "with",
        "and", "or", "is", "was", "my", "lost", "found", "item", "please", "help", "campus"
    );

    public record MatchResult(double score, List<String> reasons, Double distanceMeters) {}

    public static double similarity(String a, String b) {
        if (a == null || b == null || a.isBlank() || b.isBlank()) return 0.0;

        Set<String> tokensA = tokenize(a);
        Set<String> tokensB = tokenize(b);
        if (tokensA.isEmpty() || tokensB.isEmpty()) return 0.0;

        int fuzzyMatches = 0;
        for (String ta : tokensA) {
            for (String tb : tokensB) {
                if (isTokenMatch(ta, tb)) {
                    fuzzyMatches++;
                    break;
                }
            }
        }

        int union = tokensA.size() + tokensB.size() - fuzzyMatches;
        return union <= 0 ? 0.0 : (double) fuzzyMatches / union;
    }

    public static double scoreMatch(Item source, Item candidate) {
        return evaluateMatch(source, candidate).score();
    }

    public static MatchResult evaluateMatch(Item source, Item candidate) {
        if (source == null || candidate == null) {
            return new MatchResult(0.0, List.of(), null);
        }

        List<String> reasons = new ArrayList<>();
        double titleScore = similarity(source.getTitle(), candidate.getTitle());
        double descScore = similarity(source.getDescription(), candidate.getDescription());
        double locScore = similarity(
                (source.getCampusZone() != null ? source.getCampusZone() + " " : "") + (source.getLocation() != null ? source.getLocation() : ""),
                (candidate.getCampusZone() != null ? candidate.getCampusZone() + " " : "") + (candidate.getLocation() != null ? candidate.getLocation() : "")
        );

        if (titleScore >= 0.25) reasons.add("Title Keywords");
        if (descScore >= 0.20) reasons.add("Description Match");

        double categoryBonus = 0.0;
        if (source.getCategory() != null && source.getCategory() == candidate.getCategory()) {
            categoryBonus = 0.14;
            reasons.add("Same Category");
        }

        double zoneBonus = 0.0;
        if (source.getCampusZone() != null && candidate.getCampusZone() != null
                && source.getCampusZone().equalsIgnoreCase(candidate.getCampusZone())) {
            zoneBonus = 0.14;
            reasons.add("Same Zone");
        }

        Double distMeters = null;
        double geoBonus = 0.0;
        if (source.getLatitude() != null && source.getLongitude() != null
                && candidate.getLatitude() != null && candidate.getLongitude() != null) {
            distMeters = haversineMeters(source.getLatitude(), source.getLongitude(),
                    candidate.getLatitude(), candidate.getLongitude());
            if (distMeters <= 120.0) {
                geoBonus = 0.10;
                reasons.add("Nearby Pin (" + Math.round(distMeters) + "m)");
            } else if (distMeters <= 300.0) {
                geoBonus = 0.05;
                reasons.add("Within 300m");
            }
        }

        double dateBonus = 0.0;
        if (source.getIncidentDate() != null && candidate.getIncidentDate() != null) {
            long days = Math.abs(ChronoUnit.DAYS.between(source.getIncidentDate(), candidate.getIncidentDate()));
            if (days <= 3) {
                dateBonus = 0.06;
                reasons.add("Same Timeframe");
            }
        }

        double raw = (titleScore * 0.45) + (descScore * 0.25) + (locScore * 0.12) + categoryBonus + zoneBonus + geoBonus + dateBonus;
        double capped = Math.min(1.0, Math.round(raw * 100.0) / 100.0);
        return new MatchResult(capped, reasons, distMeters != null ? (double) Math.round(distMeters) : null);
    }

    public static double haversineMeters(double lat1, double lon1, double lat2, double lon2) {
        final double R = 6371000.0;
        double dLat = Math.toRadians(lat2 - lat1);
        double dLon = Math.toRadians(lon2 - lon1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                * Math.sin(dLon / 2) * Math.sin(dLon / 2);
        return 2 * R * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
    }

    private static boolean isTokenMatch(String a, String b) {
        if (a.equals(b)) return true;
        if (a.length() >= 4 && b.length() >= 4 && (a.contains(b) || b.contains(a))) return true;
        if (a.length() >= 5 && b.length() >= 5 && Math.abs(a.length() - b.length()) <= 2) {
            return levenshtein(a, b) <= 1;
        }
        return false;
    }

    private static int levenshtein(String s1, String s2) {
        int[] prev = new int[s2.length() + 1];
        for (int j = 0; j <= s2.length(); j++) prev[j] = j;
        for (int i = 1; i <= s1.length(); i++) {
            int[] curr = new int[s2.length() + 1];
            curr[0] = i;
            for (int j = 1; j <= s2.length(); j++) {
                int cost = s1.charAt(i - 1) == s2.charAt(j - 1) ? 0 : 1;
                curr[j] = Math.min(Math.min(curr[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost);
            }
            prev = curr;
        }
        return prev[s2.length()];
    }

    private static Set<String> tokenize(String text) {
        String cleaned = text.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9\\s]", " ");
        String[] parts = cleaned.trim().split("\\s+");
        Set<String> tokens = new LinkedHashSet<>();
        for (String p : parts) {
            if (p.length() >= 2 && !STOP_WORDS.contains(p)) {
                tokens.add(p);
            }
        }
        return tokens;
    }
}

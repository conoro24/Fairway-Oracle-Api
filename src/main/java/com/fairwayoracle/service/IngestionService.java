package com.fairwayoracle.service;

import com.fairwayoracle.client.SlashGolfClient;
import com.fairwayoracle.client.TournamentNameMapper;
import com.fairwayoracle.entity.Tournament;
import com.fairwayoracle.entity.TournamentResult;
import com.fairwayoracle.repository.TournamentRepository;
import com.fairwayoracle.repository.TournamentResultRepository;
import com.fasterxml.jackson.databind.JsonNode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Orchestrates fetching data from SlashGolf and persisting it to the database.
 *
 * SlashGolf API response notes (discovered from live responses):
 *  - Schedule: dates are nested as date.start.$date.$numberLong (epoch ms)
 *  - Leaderboard: array key is "leaderboardRows", player name split across
 *    "firstName"+"lastName", round scores in a "rounds" array.
 *  - Tournament completion is determined by top-level "status" == "Official".
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class IngestionService {

    private final SlashGolfClient client;
    private final TournamentNameMapper nameMapper;
    private final TournamentRepository tournamentRepo;
    private final TournamentResultRepository resultRepo;

    // -----------------------------------------------------------------------
    // Public entry points
    // -----------------------------------------------------------------------

    @Transactional
    public void runWeeklyIngestion() {
        int year = LocalDate.now().getYear();
        log.info("Starting weekly ingestion for season {}", year);
        syncSchedule(year);
        ingestCompletedTournaments(year);
        log.info("Weekly ingestion complete for season {}", year);
    }

    @Transactional
    public void backfillYear(int year) {
        log.info("Starting backfill for season {}", year);
        syncSchedule(year);
        ingestCompletedTournaments(year);
        log.info("Backfill complete for season {}", year);
    }

    // -----------------------------------------------------------------------
    // Schedule sync
    // -----------------------------------------------------------------------

    private void syncSchedule(int year) {
        JsonNode scheduleData;
        try {
            scheduleData = client.getSchedule(year);
        } catch (Exception e) {
            log.error("Failed to fetch schedule for {}: {}", year, e.getMessage());
            return;
        }

        JsonNode events = firstNonNull(scheduleData, "schedule", "tournaments", "data");
        if (events == null || !events.isArray()) {
            log.warn("Unexpected schedule response structure: {}", scheduleData);
            return;
        }

        int upserted = 0;
        for (JsonNode event : events) {
            String slashGolfId = textOrNull(event, "tournId", "tourn_id", "id");
            String rawName = textOrNull(event, "name", "tournName", "tourName");
            if (slashGolfId == null || rawName == null) continue;

            Optional<String> appIdOpt = nameMapper.toAppId(rawName);
            if (appIdOpt.isEmpty()) {
                log.debug("Skipping unmapped tournament: {}", rawName);
                continue;
            }
            String appId = appIdOpt.get();

            boolean exists = tournamentRepo.findBySlashGolfId(slashGolfId).isPresent()
                          || tournamentRepo.findByTournIdAndYear(appId, year).isPresent();
            if (exists) continue;

            Tournament t = new Tournament();
            t.setTournId(appId);
            t.setSlashGolfId(slashGolfId);
            t.setYear(year);
            t.setName(rawName);
            t.setCourseName(textOrNull(event, "courseName", "course_name", "course"));
            t.setLocation(textOrNull(event, "location", "city", "state"));
            // Dates are nested: date.start.$date.$numberLong (epoch ms)
            t.setStartDate(parseMongoDate(event, "date", "start"));
            t.setEndDate(parseMongoDate(event, "date", "end"));
            t.setIngested(false);
            t.setCreatedAt(LocalDateTime.now());
            tournamentRepo.save(t);
            upserted++;
        }
        log.info("Schedule sync: {} new tournaments added for {}", upserted, year);
    }

    // -----------------------------------------------------------------------
    // Leaderboard ingestion
    // -----------------------------------------------------------------------

    /**
     * Tries to ingest all un-ingested tournaments that have a SlashGolf ID.
     * Completion is determined by the leaderboard response "status" == "Official",
     * so no date filtering needed — the API tells us directly.
     */
    private void ingestCompletedTournaments(int year) {
        List<Tournament> pending = tournamentRepo.findByYearAndIngestedFalse(year)
                .stream()
                .filter(t -> t.getSlashGolfId() != null)
                .toList();

        log.info("Trying {} un-ingested tournaments for {}", pending.size(), year);

        for (Tournament tournament : pending) {
            try {
                boolean stored = ingestLeaderboard(tournament);
                if (stored) {
                    tournament.setIngested(true);
                    tournamentRepo.save(tournament);
                    log.info("Ingested: {} {} ({})", tournament.getName(), year, tournament.getSlashGolfId());
                }
            } catch (Exception e) {
                log.warn("Could not ingest {} ({}): {}", tournament.getSlashGolfId(), tournament.getName(), e.getMessage());
            }
        }
    }

    /**
     * Fetches and stores the leaderboard for one tournament.
     * Returns true if data was stored, false if the tournament isn't official yet.
     */
    private boolean ingestLeaderboard(Tournament tournament) {
        JsonNode data = client.getLeaderboard(tournament.getSlashGolfId(), tournament.getYear());

        // Only store data when the tournament is officially complete
        String status = textOrNull(data, "status", "tournamentStatus");
        if (!"Official".equalsIgnoreCase(status)) {
            log.debug("Skipping {} — status: {}", tournament.getName(), status);
            return false;
        }

        // SlashGolf uses "leaderboardRows" as the array key
        JsonNode players = firstNonNull(data, "leaderboardRows", "leaderboard", "players", "data");
        if (players == null || !players.isArray()) {
            log.warn("No leaderboard rows for {}", tournament.getSlashGolfId());
            return false;
        }

        List<TournamentResult> results = new ArrayList<>();
        for (JsonNode p : players) {
            // Player name is split across firstName and lastName fields
            String firstName = textOrNull(p, "firstName");
            String lastName  = textOrNull(p, "lastName");
            String playerName = (firstName != null && lastName != null)
                    ? (firstName + " " + lastName).trim()
                    : textOrNull(p, "playerName", "player_name", "name");
            if (playerName == null || playerName.isBlank()) continue;

            if (resultRepo.existsByTournIdAndYearAndPlayerName(
                    tournament.getTournId(), tournament.getYear(), playerName)) continue;

            // Determine position display — handle "CUT" status
            String playerStatus = textOrNull(p, "status");
            String posDisplay;
            if ("cut".equalsIgnoreCase(playerStatus) || "wd".equalsIgnoreCase(playerStatus)) {
                posDisplay = playerStatus.toUpperCase();
            } else {
                posDisplay = textOrNull(p, "position", "pos");
            }

            TournamentResult r = new TournamentResult();
            r.setTournId(tournament.getTournId());
            r.setYear(tournament.getYear());
            r.setTournamentName(tournament.getName());
            r.setPlayerId(textOrNull(p, "playerId", "player_id", "id"));
            r.setPlayerName(playerName);
            r.setPositionDisplay(posDisplay);
            r.setPosition(parsePosition(posDisplay));

            // Total score is a string like "-16" or "+2"
            r.setTotalScore(parseIntFromText(textOrNull(p, "total", "totalScore")));

            // Round scores live in the "rounds" array
            JsonNode rounds = p.get("rounds");
            if (rounds != null && rounds.isArray()) {
                r.setRound1(extractRoundStrokes(rounds, 1));
                r.setRound2(extractRoundStrokes(rounds, 2));
                r.setRound3(extractRoundStrokes(rounds, 3));
                r.setRound4(extractRoundStrokes(rounds, 4));
            }

            r.setEarnings(doubleOrNull(p, "earnings", "prize", "money"));
            r.setFedexPoints(doubleOrNull(p, "fedexPoints", "fedex_points", "points"));
            results.add(r);
        }

        if (!results.isEmpty()) {
            resultRepo.saveAll(results);
            log.debug("Saved {} results for {}", results.size(), tournament.getTournId());
        }
        return true;
    }

    // -----------------------------------------------------------------------
    // Helpers for SlashGolf's MongoDB Extended JSON format
    // -----------------------------------------------------------------------

    /**
     * Reads a date from the nested structure: event.outerKey.innerKey.$date.$numberLong
     * e.g. event.date.start.$date.$numberLong -> epoch milliseconds -> LocalDate
     */
    private LocalDate parseMongoDate(JsonNode event, String outerKey, String innerKey) {
        try {
            JsonNode outer = event.get(outerKey);
            if (outer == null) return null;
            JsonNode inner = outer.get(innerKey);
            if (inner == null) return null;
            JsonNode dateNode = inner.get("$date");
            if (dateNode == null) return null;

            long millis;
            JsonNode numberLong = dateNode.get("$numberLong");
            if (numberLong != null) {
                millis = Long.parseLong(numberLong.asText());
            } else if (dateNode.isLong() || dateNode.isInt()) {
                millis = dateNode.asLong();
            } else {
                return null;
            }
            return Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate();
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * Extracts the strokes for a given round number from the "rounds" array.
     * Each element has roundId.$numberInt and strokes.$numberInt.
     */
    private Integer extractRoundStrokes(JsonNode rounds, int roundNumber) {
        for (JsonNode round : rounds) {
            JsonNode roundIdNode = round.get("roundId");
            int rid = -1;
            if (roundIdNode != null) {
                JsonNode ni = roundIdNode.get("$numberInt");
                rid = ni != null ? Integer.parseInt(ni.asText()) : roundIdNode.asInt();
            }
            if (rid == roundNumber) {
                JsonNode strokesNode = round.get("strokes");
                if (strokesNode != null) {
                    JsonNode ni = strokesNode.get("$numberInt");
                    return ni != null ? Integer.parseInt(ni.asText()) : strokesNode.asInt();
                }
            }
        }
        return null;
    }

    // -----------------------------------------------------------------------
    // Generic JSON helpers
    // -----------------------------------------------------------------------

    private JsonNode firstNonNull(JsonNode node, String... keys) {
        for (String key : keys) {
            JsonNode child = node.get(key);
            if (child != null && !child.isNull()) return child;
        }
        return null;
    }

    private String textOrNull(JsonNode node, String... keys) {
        JsonNode child = firstNonNull(node, keys);
        return (child != null && child.isTextual()) ? child.asText() : null;
    }

    private Integer intOrNull(JsonNode node, String... keys) {
        JsonNode child = firstNonNull(node, keys);
        if (child == null) return null;
        if (child.isInt() || child.isLong()) return child.asInt();
        if (child.isTextual()) {
            try { return Integer.parseInt(child.asText().replace("+", "").trim()); }
            catch (NumberFormatException ignored) {}
        }
        return null;
    }

    private Double doubleOrNull(JsonNode node, String... keys) {
        JsonNode child = firstNonNull(node, keys);
        if (child == null) return null;
        if (child.isNumber()) return child.asDouble();
        if (child.isTextual()) {
            try { return Double.parseDouble(child.asText().replace(",", "").trim()); }
            catch (NumberFormatException ignored) {}
        }
        return null;
    }

    private Integer parseIntFromText(String raw) {
        if (raw == null || raw.isBlank()) return null;
        try { return Integer.parseInt(raw.replace("+", "").replace("E", "").trim()); }
        catch (NumberFormatException e) { return null; }
    }

    private LocalDate parseDate(String raw) {
        if (raw == null || raw.isBlank()) return null;
        for (String pattern : List.of("yyyy-MM-dd", "MM/dd/yyyy", "MMM dd, yyyy")) {
            try { return LocalDate.parse(raw, DateTimeFormatter.ofPattern(pattern)); }
            catch (DateTimeParseException ignored) {}
        }
        return null;
    }

    private Integer parsePosition(String pos) {
        if (pos == null) return null;
        String clean = pos.replaceAll("[^0-9]", "");
        try { return clean.isEmpty() ? null : Integer.parseInt(clean); }
        catch (NumberFormatException e) { return null; }
    }
}

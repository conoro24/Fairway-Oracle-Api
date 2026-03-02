package com.fairwayoracle.controller;

import com.fairwayoracle.entity.Tournament;
import com.fairwayoracle.entity.TournamentResult;
import com.fairwayoracle.repository.TournamentRepository;
import com.fairwayoracle.repository.TournamentResultRepository;
import com.fairwayoracle.service.IngestionService;
import com.fairwayoracle.service.TsvIngestionService;
import com.fasterxml.jackson.databind.JsonNode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.client.RestTemplate;

import java.io.IOException;
import java.time.LocalDate;
import java.util.*;
import java.util.stream.Collectors;

/**
 * REST API for the React frontend.
 *
 * Endpoints:
 *   GET  /api/tournaments?year=2025               — tournament schedule
 *   GET  /api/tournaments/{tournId}/results       — leaderboard for one tournament
 *   GET  /api/tournaments/{tournId}/history       — all players' results at this tournament (for history calc)
 *   GET  /api/tournaments/{tournId}/field?year=N  — player names in the field (DB for completed, ESPN for current week)
 *   GET  /api/players/form                        — recent results per player (for form calc)
 *   GET  /api/players/{name}/results              — individual player results
 *   POST /api/admin/ingest?year=2025              — trigger SlashGolf backfill
 *   POST /api/admin/ingest-tsv                    — trigger TSV historical load
 */
@Slf4j
@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class ResultsController {

    private final TournamentRepository tournamentRepo;
    private final TournamentResultRepository resultRepo;
    private final IngestionService ingestionService;
    private final TsvIngestionService tsvIngestionService;

    @Value("${admin.key:}")
    private String adminKey;

    @Value("${tsv.file-path:}")
    private String defaultTsvPath;

    // -----------------------------------------------------------------------
    // Tournament schedule
    // -----------------------------------------------------------------------

    @GetMapping("/tournaments")
    public List<Tournament> getTournaments(@RequestParam(defaultValue = "0") int year) {
        int y = year == 0 ? LocalDate.now().getYear() : year;
        return tournamentRepo.findByYearOrderByStartDateAsc(y);
    }

    // -----------------------------------------------------------------------
    // Leaderboard (most recent results for a tournament slug)
    // -----------------------------------------------------------------------

    @GetMapping("/tournaments/{tournId}/results")
    public ResponseEntity<List<TournamentResult>> getResults(@PathVariable String tournId) {
        List<TournamentResult> results = resultRepo.findByTournIdOrderByPositionAsc(tournId);
        return results.isEmpty() ? ResponseEntity.notFound().build() : ResponseEntity.ok(results);
    }

    // -----------------------------------------------------------------------
    // Tournament history — all years, grouped by player name
    // Returns: { "Scottie Scheffler": "2024:1,2023:T5", ... }
    // This matches the format the frontend's ph() function already parses.
    // -----------------------------------------------------------------------

    @GetMapping("/tournaments/{tournId}/history")
    public Map<String, String> getTournamentHistory(@PathVariable String tournId) {
        List<TournamentResult> all = resultRepo.findByTournIdOrderByYearDesc(tournId);

        Map<String, StringJoiner> grouped = new LinkedHashMap<>();
        Map<String, Integer> counts = new HashMap<>();
        for (TournamentResult r : all) {
            int count = counts.getOrDefault(r.getPlayerName(), 0);
            if (count >= 5) continue;
            String pos = r.getPositionDisplay() != null ? r.getPositionDisplay() : "CUT";
            grouped.computeIfAbsent(r.getPlayerName(), k -> new StringJoiner(","))
                   .add(r.getYear() + ":" + pos);
            counts.put(r.getPlayerName(), count + 1);
        }

        Map<String, String> result = new LinkedHashMap<>();
        grouped.forEach((name, joiner) -> result.put(name, joiner.toString()));
        return result;
    }

    // -----------------------------------------------------------------------
    // Tournament field — player names entered in a specific tournament + year
    // Priority: DB results (completed) → ESPN current-week API (Tuesday onwards) → empty list
    // -----------------------------------------------------------------------

    @GetMapping("/tournaments/{tournId}/field")
    public List<String> getTournamentField(
            @PathVariable String tournId,
            @RequestParam(defaultValue = "0") int year) {
        int y = year == 0 ? LocalDate.now().getYear() : year;

        // Completed tournament: use player names already in DB
        List<String> dbNames = resultRepo.findPlayerNamesByTournIdAndYear(tournId, y);
        if (!dbNames.isEmpty()) {
            return dbNames;
        }

        // No DB data — fall back to ESPN current-week field (reliable from Tuesday onwards)
        if (y == LocalDate.now().getYear()) {
            return fetchEspnCurrentField();
        }

        return List.of();
    }

    /**
     * Calls the ESPN public scoreboard API and returns competitor display names
     * for the current week's PGA Tour event. Reliable from Tuesday onwards once
     * ESPN has switched from the prior week's completed event.
     */
    private List<String> fetchEspnCurrentField() {
        try {
            RestTemplate espn = new RestTemplate();
            JsonNode data = espn.getForObject(
                "https://site.api.espn.com/apis/site/v2/sports/golf/pga/scoreboard",
                JsonNode.class);
            if (data == null) return List.of();

            JsonNode events = data.get("events");
            if (events == null || !events.isArray() || events.isEmpty()) return List.of();

            JsonNode competitions = events.get(0).get("competitions");
            if (competitions == null || !competitions.isArray() || competitions.isEmpty()) return List.of();

            JsonNode competitors = competitions.get(0).get("competitors");
            if (competitors == null || !competitors.isArray()) return List.of();

            List<String> names = new ArrayList<>();
            for (JsonNode c : competitors) {
                String name = c.path("athlete").path("displayName").asText(null);
                if (name != null && !name.isBlank()) names.add(name);
            }
            log.debug("ESPN field: {} players for current week", names.size());
            return names;
        } catch (Exception e) {
            log.warn("ESPN field fetch failed: {}", e.getMessage());
            return List.of();
        }
    }

    // -----------------------------------------------------------------------
    // Player form — last 10 results per player across all tournaments
    // Request:  POST /api/players/form  body: ["Scottie Scheffler", "Rory McIlroy", ...]
    // Returns:  { "Scottie Scheffler": [{"p":"1","t":"Farmers Insurance Open"}, ...], ... }
    // Shape matches the existing form array used by calcForm() in the frontend.
    // -----------------------------------------------------------------------

    @PostMapping("/players/form")
    public Map<String, List<Map<String, String>>> getPlayerForm(@RequestBody List<String> playerNames) {
        if (playerNames == null || playerNames.isEmpty()) return Map.of();

        List<TournamentResult> allResults = resultRepo.findRecentByPlayerNames(playerNames);

        // Group by player, keep at most 10 most recent (already sorted desc by year)
        Map<String, List<Map<String, String>>> formMap = new LinkedHashMap<>();
        for (TournamentResult r : allResults) {
            List<Map<String, String>> entries = formMap.computeIfAbsent(r.getPlayerName(), k -> new ArrayList<>());
            if (entries.size() < 10) {
                entries.add(Map.of(
                    "p", r.getPositionDisplay() != null ? r.getPositionDisplay() : "CUT",
                    "t", r.getTournamentName() != null ? r.getTournamentName() : r.getTournId()
                ));
            }
        }
        return formMap;
    }

    // -----------------------------------------------------------------------
    // Individual player results
    // -----------------------------------------------------------------------

    @GetMapping("/players/{name}/results")
    public List<TournamentResult> getPlayerResults(@PathVariable String name) {
        return resultRepo.findByPlayerNameIgnoreCaseOrderByYearDesc(name);
    }

    // -----------------------------------------------------------------------
    // Admin: SlashGolf backfill
    // -----------------------------------------------------------------------

    @PostMapping("/admin/ingest")
    public ResponseEntity<String> triggerIngestion(
            @RequestParam(defaultValue = "0") int year,
            @RequestHeader(value = "X-Admin-Key", required = false) String providedKey) {

        if (!isAuthorised(providedKey)) return ResponseEntity.status(403).body("Forbidden");

        int y = year == 0 ? LocalDate.now().getYear() : year;
        log.info("Manual SlashGolf ingestion triggered for year {}", y);
        new Thread(() -> ingestionService.backfillYear(y)).start();
        return ResponseEntity.accepted().body("Ingestion started for year " + y);
    }

    // -----------------------------------------------------------------------
    // Admin: TSV historical load
    // -----------------------------------------------------------------------

    @PostMapping("/admin/ingest-tsv")
    public ResponseEntity<String> triggerTsvIngestion(
            @RequestParam(required = false) String filePath,
            @RequestParam(defaultValue = "2015") int startYear,
            @RequestParam(defaultValue = "2025") int endYear,
            @RequestHeader(value = "X-Admin-Key", required = false) String providedKey) {

        if (!isAuthorised(providedKey)) return ResponseEntity.status(403).body("Forbidden");

        String path = (filePath != null && !filePath.isBlank()) ? filePath : defaultTsvPath;
        if (path == null || path.isBlank()) {
            return ResponseEntity.badRequest().body("No TSV file path configured. " +
                "Set tsv.file-path in application-local.properties or pass ?filePath=...");
        }

        log.info("TSV ingestion triggered: file={} years={}-{}", path, startYear, endYear);
        final String finalPath = path;
        new Thread(() -> {
            try {
                tsvIngestionService.ingestFromTsv(finalPath, startYear, endYear);
            } catch (IOException e) {
                log.error("TSV ingestion failed: {}", e.getMessage());
            }
        }).start();

        return ResponseEntity.accepted().body(
            "TSV ingestion started: " + path + " (" + startYear + "-" + endYear + ")");
    }

    // -----------------------------------------------------------------------

    private boolean isAuthorised(String providedKey) {
        return !adminKey.isBlank() && adminKey.equals(providedKey);
    }
}

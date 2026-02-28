package com.fairwayoracle.service;

import com.fairwayoracle.client.TournamentNameMapper;
import com.fairwayoracle.entity.Tournament;
import com.fairwayoracle.entity.TournamentResult;
import com.fairwayoracle.repository.TournamentRepository;
import com.fairwayoracle.repository.TournamentResultRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.BufferedReader;
import java.io.FileReader;
import java.io.IOException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.*;

/**
 * Loads historical PGA Tour results from the TSV file into tournament_results.
 *
 * TSV columns (0-indexed):
 *   0  season        e.g. 2025
 *   1  start         e.g. 2025-01-09
 *   2  end           e.g. 2025-01-12
 *   3  tournament    e.g. "Sony Open in Hawaii"
 *   4  location      e.g. "Waialae Country Club - Honolulu, HI"
 *   5  position      e.g. "1", "T5", "CUT", "WD"
 *   6  name          e.g. "Scottie Scheffler"
 *   7  score         (not used)
 *   8  round1        e.g. 66
 *   9  round2
 *   10 round3
 *   11 round4
 *   12 total         (not used)
 *   13 earnings      e.g. 1800000
 *   14 fedex_points  e.g. 500
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TsvIngestionService {

    private static final int BATCH_SIZE = 500;

    private final TournamentNameMapper nameMapper;
    private final TournamentRepository tournamentRepo;
    private final TournamentResultRepository resultRepo;

    /**
     * Reads the TSV file and loads results for seasons from startYear to endYear.
     * Skips rows for tournaments not in the app's tournament list.
     * @return summary string with counts
     */
    @Transactional
    public String ingestFromTsv(String filePath, int startYear, int endYear) throws IOException {
        log.info("TSV ingestion: file={}, years={}-{}", filePath, startYear, endYear);

        int rowsRead = 0, rowsInserted = 0, rowsSkipped = 0;

        // Cache of (appId, year) → Tournament to avoid repeated DB lookups
        Map<String, Tournament> tournamentCache = new HashMap<>();
        List<TournamentResult> batch = new ArrayList<>(BATCH_SIZE);

        try (BufferedReader br = new BufferedReader(new FileReader(filePath))) {
            String headerLine = br.readLine(); // skip header
            if (headerLine == null) throw new IOException("TSV file is empty");

            String line;
            while ((line = br.readLine()) != null) {
                String[] cols = line.split("\t", -1);
                if (cols.length < 7) continue;

                int season = parseIntSafe(cols[0]);
                if (season < startYear || season > endYear) continue;
                rowsRead++;

                String rawName = cols[3].trim();
                Optional<String> appIdOpt = nameMapper.toAppId(rawName);
                if (appIdOpt.isEmpty()) {
                    rowsSkipped++;
                    continue;
                }
                String appId = appIdOpt.get();

                String playerName = cols[6].trim();
                if (playerName.isBlank()) { rowsSkipped++; continue; }

                String cacheKey = appId + "_" + season;
                Tournament tournament = tournamentCache.computeIfAbsent(cacheKey,
                        k -> getOrCreateTournament(appId, season, rawName, cols));

                // Skip if this result already exists
                if (resultRepo.existsByTournIdAndYearAndPlayerName(appId, season, playerName)) {
                    rowsSkipped++;
                    continue;
                }

                String posDisplay = cols[5].trim();
                TournamentResult r = new TournamentResult();
                r.setTournId(appId);
                r.setYear(season);
                r.setTournamentName(rawName);
                r.setPlayerId(null); // TSV has no player ID
                r.setPlayerName(playerName);
                r.setPositionDisplay(posDisplay);
                r.setPosition(parsePosition(posDisplay));
                r.setRound1(parseScore(cols, 8));
                r.setRound2(parseScore(cols, 9));
                r.setRound3(parseScore(cols, 10));
                r.setRound4(parseScore(cols, 11));
                r.setEarnings(parseDouble(cols, 13));
                r.setFedexPoints(parseDouble(cols, 14));

                batch.add(r);
                rowsInserted++;

                if (batch.size() >= BATCH_SIZE) {
                    resultRepo.saveAll(batch);
                    batch.clear();
                    log.debug("Flushed batch, total inserted so far: {}", rowsInserted);
                }
            }
        }

        if (!batch.isEmpty()) {
            resultRepo.saveAll(batch);
        }

        String summary = String.format(
            "TSV ingestion complete: read=%d inserted=%d skipped=%d tournaments=%d",
            rowsRead, rowsInserted, rowsSkipped, tournamentCache.size());
        log.info(summary);
        return summary;
    }

    // -----------------------------------------------------------------------
    // Helpers
    // -----------------------------------------------------------------------

    private Tournament getOrCreateTournament(String appId, int year, String rawName, String[] cols) {
        return tournamentRepo.findByTournIdAndYear(appId, year)
                .orElseGet(() -> {
                    Tournament t = new Tournament();
                    t.setTournId(appId);
                    t.setSlashGolfId(null); // TSV rows have no SlashGolf ID
                    t.setYear(year);
                    t.setName(rawName);
                    t.setLocation(cols.length > 4 ? cols[4].trim() : null);
                    t.setStartDate(parseDate(cols, 1));
                    t.setEndDate(parseDate(cols, 2));
                    t.setIngested(true); // TSV data is already final
                    t.setCreatedAt(LocalDateTime.now());
                    return tournamentRepo.save(t);
                });
    }

    private LocalDate parseDate(String[] cols, int index) {
        if (index >= cols.length || cols[index].isBlank()) return null;
        try { return LocalDate.parse(cols[index].trim()); }
        catch (DateTimeParseException e) { return null; }
    }

    private Integer parseScore(String[] cols, int index) {
        if (index >= cols.length || cols[index].isBlank()) return null;
        try { return Integer.parseInt(cols[index].trim()); }
        catch (NumberFormatException e) { return null; }
    }

    private Double parseDouble(String[] cols, int index) {
        if (index >= cols.length || cols[index].isBlank()) return null;
        try { return Double.parseDouble(cols[index].trim().replace(",", "")); }
        catch (NumberFormatException e) { return null; }
    }

    private int parseIntSafe(String s) {
        try { return Integer.parseInt(s.trim()); }
        catch (NumberFormatException e) { return 0; }
    }

    private Integer parsePosition(String pos) {
        if (pos == null || pos.isBlank()) return null;
        String clean = pos.replaceAll("[^0-9]", "");
        try { return clean.isEmpty() ? null : Integer.parseInt(clean); }
        catch (NumberFormatException e) { return null; }
    }
}

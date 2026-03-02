package com.fairwayoracle.scheduler;

import com.fairwayoracle.service.IngestionService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Fires every Tuesday at 08:00 UTC to ingest the previous week's completed tournament.
 * Running on Tuesday (not Monday) gives ESPN time to update its scoreboard to the new
 * week's tournament, ensuring the ESPN field fallback returns the correct upcoming field.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class WeeklyIngestionScheduler {

    private final IngestionService ingestionService;

    /**
     * Cron: "0 0 8 * * TUE" = every Tuesday at 08:00:00 UTC
     */
    @Scheduled(cron = "0 0 8 * * TUE", zone = "UTC")
    public void runWeeklyIngestion() {
        log.info("Weekly ingestion triggered by scheduler");
        try {
            ingestionService.runWeeklyIngestion();
        } catch (Exception e) {
            log.error("Weekly ingestion failed: {}", e.getMessage(), e);
        }
    }
}

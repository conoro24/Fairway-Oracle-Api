package com.fairwayoracle.scheduler;

import com.fairwayoracle.service.IngestionService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Fires every Monday at 08:00 UTC to ingest the previous week's completed tournament.
 * PGA Tour events typically finish on Sunday, so Monday morning is the right window.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class WeeklyIngestionScheduler {

    private final IngestionService ingestionService;

    /**
     * Cron: "0 0 8 * * MON" = every Monday at 08:00:00 UTC
     */
    @Scheduled(cron = "0 0 8 * * MON", zone = "UTC")
    public void runWeeklyIngestion() {
        log.info("Weekly ingestion triggered by scheduler");
        try {
            ingestionService.runWeeklyIngestion();
        } catch (Exception e) {
            log.error("Weekly ingestion failed: {}", e.getMessage(), e);
        }
    }
}

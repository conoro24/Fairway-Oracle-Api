package com.fairwayoracle.client;

import com.fasterxml.jackson.databind.JsonNode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.*;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.util.UriComponentsBuilder;

/**
 * HTTP client for the SlashGolf API hosted on RapidAPI.
 * The API is registered as "live-golf-data" on RapidAPI.
 * Base URL: https://live-golf-data.p.rapidapi.com
 *
 * Required RapidAPI headers are set on every request:
 *   X-RapidAPI-Key: <your key>
 *   X-RapidAPI-Host: live-golf-data.p.rapidapi.com
 */
@Slf4j
@Component
public class SlashGolfClient {

    private static final String BASE_URL = "https://live-golf-data.p.rapidapi.com";
    private static final String API_HOST = "live-golf-data.p.rapidapi.com";

    private final RestTemplate rest;

    @Value("${slashgolf.api-key}")
    private String apiKey;

    public SlashGolfClient(RestTemplate rest) {
        this.rest = rest;
    }

    // -----------------------------------------------------------------------
    // Public API methods
    // -----------------------------------------------------------------------

    /**
     * GET /schedules?year={year}
     * Returns the full tournament schedule for a given PGA Tour season.
     */
    public JsonNode getSchedule(int year) {
        String url = UriComponentsBuilder.fromHttpUrl(BASE_URL + "/schedule")
                .queryParam("year", year)
                .toUriString();
        return get(url);
    }

    /**
     * GET /leaderboards?tournId={tournId}&year={year}
     * Returns the final leaderboard for a completed tournament.
     */
    public JsonNode getLeaderboard(String tournId, int year) {
        String url = UriComponentsBuilder.fromHttpUrl(BASE_URL + "/leaderboard")
                .queryParam("tournId", tournId)
                .queryParam("year", year)
                .toUriString();
        return get(url);
    }

    /**
     * GET /tournaments?tournId={tournId}&year={year}
     * Returns tournament metadata (name, course, dates, etc.).
     */
    public JsonNode getTournamentDetails(String tournId, int year) {
        String url = UriComponentsBuilder.fromHttpUrl(BASE_URL + "/tournament")
                .queryParam("tournId", tournId)
                .queryParam("year", year)
                .toUriString();
        return get(url);
    }

    // -----------------------------------------------------------------------
    // Internal helpers
    // -----------------------------------------------------------------------

    private JsonNode get(String url) {
        log.debug("SlashGolf GET {}", url);
        HttpHeaders headers = new HttpHeaders();
        headers.set("X-RapidAPI-Key", apiKey);
        headers.set("X-RapidAPI-Host", API_HOST);
        headers.setAccept(java.util.List.of(MediaType.APPLICATION_JSON));

        HttpEntity<Void> entity = new HttpEntity<>(headers);
        ResponseEntity<JsonNode> response = rest.exchange(url, HttpMethod.GET, entity, JsonNode.class);

        if (response.getStatusCode() != HttpStatus.OK || response.getBody() == null) {
            throw new RuntimeException("SlashGolf API error: status=" + response.getStatusCode() + " url=" + url);
        }
        return response.getBody();
    }
}

package com.tbs.ticketbooking.service;

import com.tbs.ticketbooking.entity.Event;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/**
 * External API Mocking Tests for TmdbSyncService using Spring MockRestServiceServer.
 * Verifies JSON deserialization, cast/runtime enrichment, and graceful degradation
 * when the external TMDB API fails.
 */
@DisplayName("TmdbSyncService — External API Stubbing Tests")
class TmdbSyncServiceTest {

    private TmdbSyncService tmdbSyncService;
    private MockRestServiceServer mockServer;

    @BeforeEach
    void setUp() {
        tmdbSyncService = new TmdbSyncService();
        RestTemplate restTemplate = new RestTemplate();
        mockServer = MockRestServiceServer.createServer(restTemplate);
        ReflectionTestUtils.setField(tmdbSyncService, "restTemplate", restTemplate);
        ReflectionTestUtils.setField(tmdbSyncService, "apiKey", "test-api-key");
    }

    @Test
    @DisplayName("fetchNowPlaying — valid TMDB response maps Event + runtime + top 4 cast")
    void fetchNowPlaying_Success_MapsEventAndDetails() {
        String nowPlayingJson = """
            {
              "results": [
                {
                  "id": 101,
                  "title": "Inception",
                  "overview": "Dream heist thriller",
                  "poster_path": "/inception.jpg",
                  "vote_average": 8.8,
                  "release_date": "2010-07-16"
                }
              ]
            }
            """;

        String detailsJson = """
            {
              "runtime": 148,
              "credits": {
                "cast": [
                  {"name": "Leonardo DiCaprio"},
                  {"name": "Joseph Gordon-Levitt"},
                  {"name": "Elliot Page"},
                  {"name": "Tom Hardy"},
                  {"name": "Ken Watanabe"}
                ]
              }
            }
            """;

        mockServer.expect(requestTo("https://api.themoviedb.org/3/movie/now_playing?api_key=test-api-key&region=IN"))
            .andExpect(method(HttpMethod.GET))
            .andRespond(withSuccess(nowPlayingJson, MediaType.APPLICATION_JSON));

        mockServer.expect(requestTo("https://api.themoviedb.org/3/movie/101?api_key=test-api-key&append_to_response=credits"))
            .andExpect(method(HttpMethod.GET))
            .andRespond(withSuccess(detailsJson, MediaType.APPLICATION_JSON));

        List<Event> events = tmdbSyncService.fetchNowPlaying();

        mockServer.verify();
        assertThat(events).hasSize(1);
        Event ev = events.get(0);
        assertThat(ev.getName()).isEqualTo("Inception");
        assertThat(ev.getImageUrl()).isEqualTo("https://image.tmdb.org/t/p/w500/inception.jpg");
        assertThat(ev.getPrice()).isEqualByComparingTo(new BigDecimal("350.00"));
        assertThat(ev.getRuntime()).isEqualTo(148);
        assertThat(ev.getCastMembers()).isEqualTo("Leonardo DiCaprio, Joseph Gordon-Levitt, Elliot Page, Tom Hardy");
    }

    @Test
    @DisplayName("fetchNowPlaying — details API 500 degrades gracefully without failing")
    void fetchNowPlaying_DetailsFailure_StillReturnsBaseEvent() {
        String nowPlayingJson = """
            {
              "results": [
                {"id": 202, "title": "Fallback Movie", "overview": "Desc", "poster_path": null}
              ]
            }
            """;

        mockServer.expect(requestTo("https://api.themoviedb.org/3/movie/now_playing?api_key=test-api-key&region=IN"))
            .andRespond(withSuccess(nowPlayingJson, MediaType.APPLICATION_JSON));

        mockServer.expect(requestTo("https://api.themoviedb.org/3/movie/202?api_key=test-api-key&append_to_response=credits"))
            .andRespond(withServerError());

        List<Event> events = tmdbSyncService.fetchNowPlaying();

        mockServer.verify();
        assertThat(events).hasSize(1);
        assertThat(events.get(0).getName()).isEqualTo("Fallback Movie");
        assertThat(events.get(0).getRuntime()).isNull();
    }

    @Test
    @DisplayName("fetchNowPlaying — TMDB primary API 500 returns empty list safely")
    void fetchNowPlaying_PrimaryFailure_ReturnsEmptyList() {
        mockServer.expect(requestTo("https://api.themoviedb.org/3/movie/now_playing?api_key=test-api-key&region=IN"))
            .andRespond(withServerError());

        List<Event> events = tmdbSyncService.fetchNowPlaying();

        mockServer.verify();
        assertThat(events).isEmpty();
    }
}

package com.tbs.ticketbooking.integration;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.ActiveProfiles;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Lightweight Performance, Load & Stress Benchmark against embedded Spring Boot + H2.
 * Fires 50 concurrent GET /api/events requests across 10 worker threads and measures
 * success rate, throughput (req/s), p50 latency, and p95 latency.
 */
@Tag("load")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@DisplayName("Performance & Load Stress Test — GET /api/events")
class LoadAndStressIntegrationTest {

    @LocalServerPort int port;
    @Autowired TestRestTemplate rest;

    @Test
    @DisplayName("50 concurrent requests across 10 threads: 100% 200 OK & p95 < 2000ms")
    void loadTest_EventListing_50ConcurrentRequests() throws InterruptedException {
        int totalRequests = 50;
        int concurrency = 10;
        String url = "http://localhost:" + port + "/api/events?page=0&size=20";

        // Warm-up request
        rest.getForEntity(url, String.class);

        ExecutorService pool = Executors.newFixedThreadPool(concurrency);
        CountDownLatch startGate = new CountDownLatch(1);
        CountDownLatch doneGate = new CountDownLatch(totalRequests);

        List<Long> latenciesMs = Collections.synchronizedList(new ArrayList<>());
        AtomicInteger successCount = new AtomicInteger(0);
        AtomicInteger failureCount = new AtomicInteger(0);

        long wallStartNs = System.nanoTime();
        for (int i = 0; i < totalRequests; i++) {
            pool.submit(() -> {
                try {
                    startGate.await();
                    long t0 = System.nanoTime();
                    ResponseEntity<String> resp = rest.getForEntity(url, String.class);
                    long elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - t0);
                    latenciesMs.add(elapsedMs);
                    if (resp.getStatusCode().is2xxSuccessful()) {
                        successCount.incrementAndGet();
                    } else {
                        failureCount.incrementAndGet();
                    }
                } catch (Exception e) {
                    failureCount.incrementAndGet();
                } finally {
                    doneGate.countDown();
                }
            });
        }

        startGate.countDown();
        boolean finished = doneGate.await(30, TimeUnit.SECONDS);
        long totalWallMs = Math.max(1, TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - wallStartNs));
        pool.shutdown();

        assertThat(finished).isTrue();
        assertThat(failureCount.get()).isZero();
        assertThat(successCount.get()).isEqualTo(totalRequests);

        List<Long> sorted = new ArrayList<>(latenciesMs);
        Collections.sort(sorted);
        long p50 = sorted.get((int) (sorted.size() * 0.50));
        long p95 = sorted.get((int) (sorted.size() * 0.95));
        double throughputRps = (totalRequests * 1000.0) / totalWallMs;

        System.out.printf("LOAD_BENCHMARK: requests=%d, concurrency=%d, wallMs=%d, rps=%.2f, p50=%dms, p95=%dms%n",
            totalRequests, concurrency, totalWallMs, throughputRps, p50, p95);

        assertThat(p95).isLessThan(2000L);
    }
}

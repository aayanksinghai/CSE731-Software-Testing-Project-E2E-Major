# Software Testing Roadmap & Tooling Guide
**Project:** Ticket Booking System (`com.tbs:ticket-booking-system`)  
**Stack:** Java 21 · Spring Boot 3.2.4 · Spring Security (JWT) · Spring Data JPA · PostgreSQL · Redis / Redisson · Flyway · Static HTML/CSS/JS · TMDB API

---

## 1. Current Baseline in This Repository

Before adding new tooling, here is what is already present in the project:
- **Test dependencies in `pom.xml`:** `spring-boot-starter-test` (JUnit 5, Mockito, AssertJ, Spring Test, JsonPath) and `spring-security-test`.
- **Declared property not yet wired:** `<testcontainers.version>1.19.7</testcontainers.version>` is defined in `pom.xml`, but Testcontainers artifacts are not yet added to `<dependencies>`.
- **Existing test files (`src/test/`):**
  - `JwtTokenProviderTest.java`
  - `service/BookingServiceImplTest.java`
  - `integration/ConcurrentBookingIntegrationTest.java`
  - `src/test/resources/application-test.yml`
- **Build plugin:** `maven-surefire-plugin` is configured; `maven-failsafe-plugin` (for `*IT.java` integration tests) is not yet configured.

---

## 2. Recommended Testing Tools by Layer

| Testing Layer | Purpose in This Project | Recommended Tools |
| :--- | :--- | :--- |
| **Unit Tests** | Fast, isolated testing of business rules, JWT logic, DTO mapping, and exception handling | **JUnit 5 (Jupiter)**, **Mockito**, **AssertJ** *(already included via `spring-boot-starter-test`)* |
| **Web & Security Slice** | Test REST controllers, request validation (`@Valid`), `GlobalExceptionHandler`, and JWT/role enforcement | **Spring MockMvc** (`@WebMvcTest`), **spring-security-test** *(already included)* |
| **Database & Migration** | Verify JPA queries, `FOR UPDATE` pessimistic locks, `@Version` optimistic locks, and Flyway migrations (`V1`–`V5`) | **Testcontainers (PostgreSQL)**, **`@DataJpaTest`**, **Flyway** |
| **Distributed Locking** | Test Redisson distributed locks and TTL-based seat holds against real Redis behavior | **Testcontainers (Redis)** |
| **External API Mocking** | Simulate TMDB API responses, timeouts, rate limits (429), and malformed payloads without hitting the network | **WireMock** (`wiremock-standalone` / Spring Cloud Contract WireMock) |
| **Time & Async Testing** | Test 10-minute seat expiry (`BookingExpiryScheduler`) and async/concurrent threads cleanly without `Thread.sleep()` | **Java `java.time.Clock`** (injected), **Awaitility** |
| **Full-Stack E2E (UI)** | Test real user journeys across `login.html`, `index.html`, `seat-selection.html`, and `booking-confirmation.html` | **Playwright** (Java or Node.js runner) |
| **Load & Concurrency** | Stress-test simultaneous seat reservations (`POST /api/bookings/reserve`) to prove zero double-bookings under load | **k6** (recommended, lightweight JS scripts) or **Gatling / Apache JMeter** |
| **Code Coverage** | Measure line/branch coverage and enforce quality thresholds | **JaCoCo** (`jacoco-maven-plugin`) |
| **CI/CD Automation** | Run unit, integration, and E2E suites automatically on every push/PR | **GitHub Actions** (with Docker support for Testcontainers) |

---

## 3. Phased Implementation Roadmap

### Phase 1: Unit Testing Foundation & Coverage Baseline
**Goal:** Achieve fast, deterministic coverage of core domain and service logic without starting Spring or databases.

- **What to test:**
  - `AuthServiceImpl`: registration duplicate checks, password encoding, login credential failures.
  - `BookingServiceImpl`: seat availability checks, state transitions (`AVAILABLE → PENDING → BOOKED`), cancellation rules, ownership checks, and `BookingException` cases.
  - `EventServiceImpl`: filtering, missing event handling.
  - `JwtTokenProvider`: token generation, expiration, signature tampering, claim extraction.
  - `BookingExpiryScheduler`: mock repository/clock to verify expired `PENDING` bookings revert seats to `AVAILABLE`.
- **Tools:** JUnit 5, Mockito, AssertJ, **JaCoCo**.
- **Deliverable:** Add `jacoco-maven-plugin` to `pom.xml` and run `mvn test jacoco:report` to establish a baseline report in `target/site/jacoco/index.html`.

---

### Phase 2: Controller, Validation & Security Slice Tests
**Goal:** Verify HTTP contracts, status codes, JSON serialization, and JWT authorization rules.

- **What to test:**
  - `AuthController` (`/api/auth/register`, `/api/auth/login`): valid payloads, `@Valid` field errors (400), bad credentials (401).
  - `EventController` (`/api/events`, `/api/events/{id}`, `/api/events/{id}/seats`): public vs. authenticated access, 404 responses.
  - `BookingController` (`/api/bookings/reserve`, `/api/bookings/pay`, `DELETE /api/bookings/{id}`, `GET /api/bookings`): unauthenticated requests rejected (401/403), accessing another user's booking rejected, valid requests return expected DTOs.
  - `GlobalExceptionHandler`: consistent error response structure across custom and validation exceptions.
- **Tools:** `@WebMvcTest`, `MockMvc`, `spring-security-test` (`@WithMockUser` / JWT filter tests).

---

### Phase 3: Real-Infrastructure Integration & Concurrency Tests
**Goal:** Replace H2/MockRedis assumptions with real **PostgreSQL 16** and **Redis 7** behavior, especially for your triple-layer locking strategy.

> [!IMPORTANT]
> H2 in-memory databases and mock Redis configs do not faithfully reproduce PostgreSQL `SELECT ... FOR UPDATE` row locking or Redisson distributed lock contention. Real containers are essential here.

- **What to test:**
  - **Flyway Migrations:** Boot `@SpringBootTest` against a fresh Testcontainers PostgreSQL instance to prove `V1`–`V5` apply cleanly.
  - **Repository & Locking (`@DataJpaTest`):** Verify `SeatRepository` pessimistic lock queries and `@Version` optimistic lock exceptions.
  - **Triple-Layer Concurrency (`ConcurrentBookingIntegrationTest`):** Spawn `N` concurrent threads (via `ExecutorService` + `CountDownLatch`) attempting to reserve the exact same seat simultaneously. Assert **exactly 1 succeeds** and `N - 1` fail cleanly without deadlocks or double bookings.
- **Tools:**
  - `org.testcontainers:junit-jupiter`
  - `org.testcontainers:postgresql`
  - `com.redis:testcontainers-redis` (or `GenericContainer<>("redis:7-alpine")`)
  - `maven-failsafe-plugin` (separates slow `*IT.java` tests from fast `*Test.java` unit tests).

---

### Phase 4: External API (TMDB) & Time-Based Expiry Tests
**Goal:** Eliminate flakiness from external network calls and 10-minute timers.

- **TMDB Sync Testing (`TmdbSyncService`):**
  - Use **WireMock** to stub TMDB endpoints (movie list, details, credits).
  - Test happy-path sync, empty responses, HTTP 429/500 errors, and network timeouts.
- **10-Minute Reservation Expiry Testing:**
  - Refactor time checks to use an injected `java.time.Clock` bean instead of `LocalDateTime.now()` directly.
  - In tests, advance a mutable/fixed `Clock` by 10+ minutes and trigger `BookingExpiryScheduler`, asserting the seat returns to `AVAILABLE`.
  - Use **Awaitility** for any asynchronous/background verification instead of `Thread.sleep()`.

---

### Phase 5: Full-Stack End-to-End (E2E) UI Tests
**Goal:** Verify the static frontend (`src/main/resources/static/`) works seamlessly with the Spring Boot backend.

- **Critical User Journeys to Automate:**
  1. **Register & Login (`login.html`):** Register a new user, log in, verify JWT is stored and redirected to movie list.
  2. **Browse Movies (`index.html`):** Verify movies render with posters/metadata and navigate to seat selection.
  3. **Select & Reserve Seats (`seat-selection.html`):** Select available seats (`A1–E20`), submit reservation, verify UI marks them as pending/unavailable.
  4. **Payment & Confirmation (`booking-confirmation.html`):** Complete payment and verify booking appears in user's booking history; test cancellation flow.
- **Tools:** **Playwright** (runs headless Chromium, intercepts network calls if needed, captures screenshots/videos on failure).

---

### Phase 6: Load Testing & CI/CD Quality Gates
**Goal:** Validate system behavior under realistic traffic spikes and automate all checks.

- **Load & Contention Testing (k6):**
  - Simulate 100+ virtual users browsing `/api/events` and racing to book the same 5–10 seats via `/api/bookings/reserve`.
  - Track p95/p99 latency, HTTP error rates, and verify database integrity (`SELECT COUNT(*) ...` shows zero duplicate active bookings per seat).
- **CI/CD Pipeline (GitHub Actions):**
  1. **On every PR:** Run `mvn test` (unit + MockMvc slice tests) + JaCoCo coverage check.
  2. **On merge / nightly:** Run `mvn verify` (Testcontainers `*IT.java` integration + concurrency tests) and Playwright E2E suite against the running app.

---

## 4. Recommended `pom.xml` Additions Summary

When you are ready to implement Phases 1–4, you will want to add:
1. **Dependencies (`<scope>test</scope>`):**
   - `org.testcontainers:junit-jupiter` (`${testcontainers.version}`)
   - `org.testcontainers:postgresql` (`${testcontainers.version}`)
   - `org.wiremock:wiremock-standalone` (for TMDB API stubbing)
   - `org.awaitility:awaitility` (for async/scheduler assertions)
2. **Build Plugins:**
   - `maven-failsafe-plugin` (runs `*IT.java` during `mvn verify`)
   - `jacoco-maven-plugin` (generates coverage reports and enforces minimum thresholds, e.g., 70–80% on `service/` and `controller/`)

---

## 5. Suggested Target Metrics

| Metric | Target |
| :--- | :--- |
| **Unit + Slice Test Execution Time** | `< 30 seconds` (`mvn test`) |
| **Service & Security Layer Coverage** | `>= 80%` line/branch coverage |
| **Concurrency Double-Booking Rate** | `0%` under 50+ parallel threads |
| **E2E Critical Path Pass Rate** | `100%` (Auth → Browse → Reserve → Pay → Cancel) |

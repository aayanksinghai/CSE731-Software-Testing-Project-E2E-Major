package com.tbs.ticketbooking.e2e;

import com.tbs.ticketbooking.entity.Coupon;
import com.tbs.ticketbooking.entity.Event;
import com.tbs.ticketbooking.entity.Seat;
import com.tbs.ticketbooking.repository.CouponRepository;
import com.tbs.ticketbooking.repository.EventRepository;
import com.tbs.ticketbooking.repository.SeatRepository;
import org.junit.jupiter.api.*;
import org.openqa.selenium.*;
import org.openqa.selenium.chrome.ChromeDriver;
import org.openqa.selenium.chrome.ChromeOptions;
import org.openqa.selenium.support.ui.ExpectedConditions;
import org.openqa.selenium.support.ui.WebDriverWait;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * End-to-End Web Automation Demo & Verification Suite using Selenium WebDriver.
 *
 * Demonstrates Positive, Negative, and Edge-Case scenarios in a visible Chrome
 * browser at a human-readable pace (default 900ms pause between key actions).
 *
 * Run live visible demo:
 *   .\mvnw.cmd test "-Dtest=SeleniumE2ETest" "-DexcludedGroups=none"
 *
 * Run fast headless (CI):
 *   .\mvnw.cmd test "-Dtest=SeleniumE2ETest" "-DexcludedGroups=none" "-Dselenium.headless=true"
 */
@Tag("e2e")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
@DisplayName("Selenium Web Automation — Positive, Negative & Edge-Case Demo")
class SeleniumE2ETest {

    private static final String TEST_USER = "seluser" + (System.currentTimeMillis() % 100000);
    private static final String TEST_EMAIL = TEST_USER + "@e2etest.com";
    private static final String TEST_PASS = "Selenium1!";

    @LocalServerPort
    int port;

    private String baseUrl() {
        return "http://localhost:" + port;
    }

    private static WebDriver driver;
    private static WebDriverWait wait;
    private static boolean seeded = false;
    private static long slowMoMs = 0;
    private static String seatSelectionUrl = null;

    @Autowired EventRepository eventRepository;
    @Autowired SeatRepository seatRepository;
    @Autowired CouponRepository couponRepository;

    @BeforeAll
    static void initBrowser() {
        boolean headless = Boolean.parseBoolean(System.getProperty("selenium.headless", "false"));
        slowMoMs = Long.parseLong(System.getProperty("selenium.slowMoMs", headless ? "0" : "1800"));

        ChromeOptions opts = new ChromeOptions();
        if (headless) {
            opts.addArguments("--headless=new");
            opts.addArguments("--window-size=1440,900");
        } else {
            opts.addArguments("--start-maximized");
        }
        opts.addArguments("--no-sandbox");
        opts.addArguments("--disable-dev-shm-usage");
        opts.addArguments("--disable-gpu");
        driver = new ChromeDriver(opts);
        wait = new WebDriverWait(driver, Duration.ofSeconds(12));
    }

    private static void pauseForVisual() {
        if (slowMoMs > 0) {
            try {
                Thread.sleep(slowMoMs);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
        }
    }

    private static void typeSlowly(WebElement el, String text) {
        if (slowMoMs <= 0) {
            el.sendKeys(text);
            return;
        }
        for (char ch : text.toCharArray()) {
            el.sendKeys(String.valueOf(ch));
            try {
                Thread.sleep(70);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
        }
    }

    @AfterAll
    static void closeBrowser() {
        if (driver != null) {
            driver.quit();
        }
    }

    @BeforeEach
    void seedTestDataOnce() {
        if (seeded) return;
        seeded = true;

        boolean hasE2eEvent = eventRepository.findAll().stream()
            .anyMatch(e -> "Selenium Blockbuster".equals(e.getName()));
        if (!hasE2eEvent) {
            Event ev = new Event();
            ev.setName("Selenium Blockbuster");
            ev.setDescription("Automated E2E Test Screening");
            ev.setVenue("IMAX E2E Arena, Bangalore");
            ev.setEventDate(Instant.now().plus(7, ChronoUnit.DAYS));
            ev.setTotalSeats(50);
            ev.setAvailableSeats(50);
            ev.setPrice(BigDecimal.valueOf(250));
            ev.setStatus(Event.EventStatus.ACTIVE);
            ev = eventRepository.save(ev);

            String[] rows = {"A", "B", "C", "D", "E"};
            for (String row : rows) {
                String section = switch (row) {
                    case "A" -> "VIP";
                    case "B" -> "Premium";
                    default -> "Standard";
                };
                Seat.SeatType seatType = switch (row) {
                    case "A" -> Seat.SeatType.VIP;
                    case "B" -> Seat.SeatType.PREMIUM;
                    default -> Seat.SeatType.STANDARD;
                };
                for (int col = 1; col <= 10; col++) {
                    Seat s = new Seat();
                    s.setEvent(ev);
                    s.setSeatNumber(row + col);
                    s.setSection(section);
                    s.setSeatType(seatType);
                    s.setStatus(Seat.SeatStatus.AVAILABLE);
                    seatRepository.save(s);
                }
            }
        }

        if (couponRepository.findByCodeIgnoreCase("FIRST50").isEmpty()) {
            Coupon c = new Coupon();
            c.setCode("FIRST50");
            c.setDescription("50% off up to ₹150");
            c.setDiscountType(Coupon.DiscountType.PERCENTAGE);
            c.setDiscountValue(BigDecimal.valueOf(50));
            c.setMaxDiscountAmount(BigDecimal.valueOf(150));
            c.setMinOrderAmount(BigDecimal.valueOf(200));
            c.setMaxUsesPerUser(5);
            c.setActive(true);
            c.setValidFrom(Instant.now().minus(1, ChronoUnit.DAYS));
            c.setValidUntil(Instant.now().plus(30, ChronoUnit.DAYS));
            couponRepository.save(c);
        }

        if (couponRepository.findByCodeIgnoreCase("EXPIRED50").isEmpty()) {
            Coupon expired = new Coupon();
            expired.setCode("EXPIRED50");
            expired.setDescription("Expired promo code for negative testing");
            expired.setDiscountType(Coupon.DiscountType.PERCENTAGE);
            expired.setDiscountValue(BigDecimal.valueOf(50));
            expired.setMaxDiscountAmount(BigDecimal.valueOf(150));
            expired.setMinOrderAmount(BigDecimal.valueOf(100));
            expired.setMaxUsesPerUser(5);
            expired.setActive(true);
            expired.setValidFrom(Instant.now().minus(30, ChronoUnit.DAYS));
            expired.setValidUntil(Instant.now().minus(1, ChronoUnit.DAYS));
            couponRepository.save(expired);
        }
    }

    // ── E2E-01 [Negative/Security]: Session Timeout Banner ───────────────────

    @Test
    @Order(1)
    @DisplayName("E2E-01 [Security]: Inactivity timeout banner displayed on ?timeout=inactivity")
    void e2e01_TimeoutBannerDisplayed() {
        driver.get(baseUrl() + "/login.html?timeout=inactivity");
        WebElement banner = wait.until(ExpectedConditions.visibilityOfElementLocated(By.id("timeoutBanner")));
        assertThat(banner.isDisplayed()).isTrue();
        assertThat(banner.getText()).containsIgnoringCase("inactivity");
        pauseForVisual();
    }

    // ── E2E-02 [Negative/BVA]: Weak Password Meter & Rejection ───────────────

    @Test
    @Order(2)
    @DisplayName("E2E-02 [Negative/BVA]: Weak password triggers Weak meter & validation error")
    void e2e02_WeakPasswordMeterAndRejection() {
        driver.get(baseUrl() + "/login.html");
        wait.until(ExpectedConditions.elementToBeClickable(By.id("tabRegister"))).click();

        typeSlowly(wait.until(ExpectedConditions.visibilityOfElementLocated(By.id("regUsername"))), "weakuser");
        typeSlowly(driver.findElement(By.id("regEmail")), "weak@test.com");
        typeSlowly(driver.findElement(By.id("regPassword")), "weakpass");

        WebElement meter = wait.until(ExpectedConditions.visibilityOfElementLocated(By.id("pwdMeterWrap")));
        assertThat(meter.isDisplayed()).isTrue();
        assertThat(driver.findElement(By.id("pwdStrengthText")).getText()).containsIgnoringCase("Weak");
        pauseForVisual();

        driver.findElement(By.id("registerBtn")).click();

        WebElement err = wait.until(ExpectedConditions.visibilityOfElementLocated(By.id("msgError")));
        assertThat(err.isDisplayed()).isTrue();
        assertThat(driver.getCurrentUrl()).contains("login.html");
        pauseForVisual();
    }

    // ── E2E-03 [Positive]: Register Strong Password User ─────────────────────

    @Test
    @Order(3)
    @DisplayName("E2E-03 [Positive]: Register with strong password succeeds")
    void e2e03_RegisterStrongUser() {
        driver.get(baseUrl() + "/login.html");
        wait.until(ExpectedConditions.elementToBeClickable(By.id("tabRegister"))).click();

        typeSlowly(wait.until(ExpectedConditions.visibilityOfElementLocated(By.id("regUsername"))), TEST_USER);
        typeSlowly(driver.findElement(By.id("regEmail")), TEST_EMAIL);
        typeSlowly(driver.findElement(By.id("regPassword")), TEST_PASS);

        wait.until(ExpectedConditions.textToBePresentInElementLocated(By.id("pwdStrengthText"), "Strong"));
        pauseForVisual();

        driver.findElement(By.id("registerBtn")).click();

        WebElement successMsg = wait.until(ExpectedConditions.visibilityOfElementLocated(By.id("msgSuccess")));
        assertThat(successMsg.getText()).containsIgnoringCase("Account created");
        pauseForVisual();
        wait.until(ExpectedConditions.visibilityOfElementLocated(By.id("loginForm")));
    }

    // ── E2E-04 [Negative]: Duplicate Username Registration ───────────────────

    @Test
    @Order(4)
    @DisplayName("E2E-04 [Negative]: Duplicate username registration shows conflict error")
    void e2e04_DuplicateUsernameRejected() {
        driver.get(baseUrl() + "/login.html");
        wait.until(ExpectedConditions.elementToBeClickable(By.id("tabRegister"))).click();

        wait.until(ExpectedConditions.visibilityOfElementLocated(By.id("regUsername"))).sendKeys(TEST_USER);
        driver.findElement(By.id("regEmail")).sendKeys("another_" + TEST_EMAIL);
        driver.findElement(By.id("regPassword")).sendKeys(TEST_PASS);
        pauseForVisual();

        driver.findElement(By.id("registerBtn")).click();

        WebElement err = wait.until(ExpectedConditions.visibilityOfElementLocated(By.id("msgError")));
        assertThat(err.isDisplayed()).isTrue();
        assertThat(err.getText()).containsIgnoringCase("taken");
        pauseForVisual();
    }

    // ── E2E-05 [Negative]: Wrong Password Login ──────────────────────────────

    @Test
    @Order(5)
    @DisplayName("E2E-05 [Negative]: Wrong password login displays authentication error")
    void e2e05_WrongPasswordLoginRejected() {
        driver.get(baseUrl() + "/login.html");
        ((JavascriptExecutor) driver).executeScript("localStorage.clear();");
        driver.get(baseUrl() + "/login.html");

        wait.until(ExpectedConditions.visibilityOfElementLocated(By.id("loginUsername"))).sendKeys(TEST_USER);
        driver.findElement(By.id("loginPassword")).sendKeys("WrongPass9!");
        pauseForVisual();

        driver.findElement(By.id("loginBtn")).click();

        WebElement err = wait.until(ExpectedConditions.visibilityOfElementLocated(By.id("msgError")));
        assertThat(err.isDisplayed()).isTrue();
        assertThat(driver.getCurrentUrl()).contains("login.html");
        pauseForVisual();
    }

    // ── E2E-06 [Positive]: Valid Login Flow ──────────────────────────────────

    @Test
    @Order(6)
    @DisplayName("E2E-06 [Positive]: Sign in with valid credentials redirects to index.html")
    void e2e06_LoginFlow() {
        driver.get(baseUrl() + "/login.html");

        wait.until(ExpectedConditions.visibilityOfElementLocated(By.id("loginUsername"))).sendKeys(TEST_USER);
        driver.findElement(By.id("loginPassword")).sendKeys(TEST_PASS);
        pauseForVisual();

        driver.findElement(By.id("loginBtn")).click();

        wait.until(ExpectedConditions.urlContains("index.html"));
        WebElement navMyBookings = wait.until(ExpectedConditions.visibilityOfElementLocated(By.id("navMyBookings")));
        assertThat(navMyBookings.isDisplayed()).isTrue();
        pauseForVisual();
    }

    // ── E2E-07 [Negative + Positive]: Empty Search & Matching Movie Search ───

    @Test
    @Order(7)
    @DisplayName("E2E-07 [Negative + Positive]: Empty search shows No events found; valid search opens seat selection")
    void e2e07_SearchNegativeAndPositive() {
        driver.get(baseUrl() + "/index.html");

        List<WebElement> cards = wait.until(
            ExpectedConditions.numberOfElementsToBeMoreThan(By.cssSelector(".events-grid .card"), 0)
        );
        assertThat(cards).isNotEmpty();

        // Negative search: non-existent movie
        WebElement search = driver.findElement(By.id("searchInput"));
        search.sendKeys("NonExistentMovieXYZ");
        wait.until(ExpectedConditions.textToBePresentInElementLocated(By.id("eventsGrid"), "No events found"));
        pauseForVisual();

        // Positive search: Selenium Blockbuster
        search.clear();
        search.sendKeys("Selenium Blockbuster");

        WebElement matchingCard = wait.until(
            ExpectedConditions.visibilityOfElementLocated(By.cssSelector(".events-grid .card"))
        );
        assertThat(matchingCard.getText()).contains("Selenium Blockbuster");
        pauseForVisual();

        matchingCard.click();
        wait.until(ExpectedConditions.urlContains("seat-selection.html"));
        seatSelectionUrl = driver.getCurrentUrl();
        pauseForVisual();
    }

    // ── E2E-08 [Negative + Edge + Positive]: Seat Lock, Invalid/Expired/Valid Coupon, Remove ×, Pay

    @Test
    @Order(8)
    @DisplayName("E2E-08 [Negative/Edge/Positive]: Seat lock, invalid & expired coupons rejected, FIRST50 applied & removed via ×, then paid")
    void e2e08_SeatSelectionCouponsAndPayment() {
        if (!driver.getCurrentUrl().contains("seat-selection.html")) {
            driver.get(seatSelectionUrl != null ? seatSelectionUrl : baseUrl() + "/index.html");
        }

        List<WebElement> availableSeats = wait.until(
            ExpectedConditions.numberOfElementsToBeMoreThan(By.cssSelector(".seat.available"), 1)
        );

        // Select 2 seats (2 * ₹250 = ₹500)
        availableSeats.get(0).click();
        pauseForVisual();
        availableSeats.get(1).click();
        pauseForVisual();

        WebElement bookBtn = driver.findElement(By.id("bookBtn"));
        wait.until(ExpectedConditions.elementToBeClickable(bookBtn));
        assertThat(bookBtn.isEnabled()).isTrue();
        bookBtn.click();

        // Confirm & Payment modal opens
        WebElement modal = wait.until(ExpectedConditions.visibilityOfElementLocated(By.cssSelector("#confirmModal.show")));
        assertThat(modal.isDisplayed()).isTrue();
        pauseForVisual();

        String originalTotal = driver.findElement(By.id("mTotal")).getText();
        WebElement couponInput = driver.findElement(By.id("couponInput"));
        WebElement applyBtn = driver.findElement(By.id("btnApplyCoupon"));

        // Negative 1: Unknown promo code
        typeSlowly(couponInput, "INVALID99");
        applyBtn.click();
        WebElement couponMsg = wait.until(ExpectedConditions.visibilityOfElementLocated(By.id("couponMessage")));
        assertThat(couponMsg.getText()).isNotBlank();
        pauseForVisual();

        // Negative 2: Expired promo code (EXPIRED50)
        couponInput.clear();
        typeSlowly(couponInput, "EXPIRED50");
        applyBtn.click();
        wait.until(d -> couponMsg.getText().toLowerCase().contains("expired"));
        assertThat(couponMsg.getText()).containsIgnoringCase("expired");
        pauseForVisual();

        // Positive: Apply valid FIRST50
        couponInput.clear();
        typeSlowly(couponInput, "FIRST50");
        applyBtn.click();

        WebElement discountRow = wait.until(ExpectedConditions.visibilityOfElementLocated(By.id("discountRow")));
        assertThat(discountRow.isDisplayed()).isTrue();
        String discountedTotal = driver.findElement(By.id("mTotal")).getText();
        assertThat(discountedTotal).isNotEqualTo(originalTotal);
        pauseForVisual();

        // Edge Case: Remove coupon via × button and verify total restores
        WebElement clearBtn = wait.until(ExpectedConditions.elementToBeClickable(By.id("btnClearCoupon")));
        clearBtn.click();
        wait.until(ExpectedConditions.invisibilityOfElementLocated(By.id("discountRow")));
        assertThat(driver.findElement(By.id("mTotal")).getText()).isEqualTo(originalTotal);
        pauseForVisual();

        // Re-apply FIRST50 and Pay
        couponInput.sendKeys("FIRST50");
        applyBtn.click();
        wait.until(ExpectedConditions.visibilityOfElementLocated(By.id("discountRow")));
        pauseForVisual();

        driver.findElement(By.id("payBtn")).click();
        wait.until(ExpectedConditions.urlContains("booking-confirmation.html"));
    }

    // ── E2E-09 [Positive]: E-Ticket & QR Code Verification ───────────────────

    @Test
    @Order(9)
    @DisplayName("E2E-09 [Positive]: E-Ticket displays Confirmed badge, Booking ID, non-zero Paid Amount & QR code")
    void e2e09_ETicketVerification() {
        assertThat(driver.getCurrentUrl()).contains("booking-confirmation.html");

        WebElement badge = wait.until(ExpectedConditions.visibilityOfElementLocated(By.id("ticketStatusBadge")));
        wait.until(d -> !badge.getText().isBlank());
        assertThat(badge.getText()).containsIgnoringCase("Confirmed");

        String bookingIdText = driver.findElement(By.id("bookingId")).getText();
        assertThat(bookingIdText).isNotBlank().isNotEqualTo("-");

        String totalPaid = driver.findElement(By.id("totalPaid")).getText();
        assertThat(totalPaid).contains("₹").isNotEqualTo("₹0.00");

        WebElement qrBox = driver.findElement(By.id("qrContainer"));
        assertThat(qrBox.isDisplayed()).isTrue();
        pauseForVisual();
    }

    // ── E2E-10 [Edge Case / BUG-006]: Booked Seats Disabled in Place ─────────

    @Test
    @Order(10)
    @DisplayName("E2E-10 [Edge Case]: Booked seats remain in layout as disabled (.seat.booked)")
    void e2e10_BookedSeatsRemainDisabledInGrid() {
        Assumptions.assumeTrue(seatSelectionUrl != null, "Seat selection URL not captured");
        driver.get(seatSelectionUrl);

        List<WebElement> bookedSeats = wait.until(
            ExpectedConditions.numberOfElementsToBeMoreThan(By.cssSelector(".seat.booked"), 1)
        );
        assertThat(bookedSeats).hasSizeGreaterThanOrEqualTo(2);
        assertThat(bookedSeats.get(0).isEnabled()).isFalse();
        pauseForVisual();
    }

    // ── E2E-11 [Positive]: My Bookings & Ticket Cancellation ─────────────────

    @Test
    @Order(11)
    @DisplayName("E2E-11 [Positive]: My Bookings lists confirmed ticket and supports cancellation with refund")
    void e2e11_MyBookingsAndCancelTicket() {
        driver.get(baseUrl() + "/my-bookings.html");

        wait.until(ExpectedConditions.textToBePresentInElementLocated(By.id("statConfirmed"), "1"));
        assertThat(driver.findElement(By.id("statConfirmed")).getText()).isEqualTo("1");
        pauseForVisual();

        WebElement cancelBtn = wait.until(
            ExpectedConditions.elementToBeClickable(By.cssSelector(".btn-cancel-ticket:not(.disabled)"))
        );
        cancelBtn.click();

        wait.until(ExpectedConditions.visibilityOfElementLocated(By.cssSelector("#cancelModal.active")));
        pauseForVisual();
        wait.until(ExpectedConditions.elementToBeClickable(By.id("btnConfirmCancel"))).click();

        wait.until(ExpectedConditions.textToBePresentInElementLocated(By.id("statCancelled"), "1"));
        assertThat(driver.findElement(By.id("statCancelled")).getText()).isEqualTo("1");
        pauseForVisual();
    }

    // ── E2E-12 [Client-Side Bypass]: Direct Protected URL Without Session ────

    @Test
    @Order(12)
    @DisplayName("E2E-12 [Client-Side Bypass]: Direct access to my-bookings.html without token redirects to login")
    void e2e12_DirectProtectedUrlWithoutSessionRedirects() {
        driver.get(baseUrl() + "/login.html");
        ((JavascriptExecutor) driver).executeScript("localStorage.clear(); sessionStorage.clear();");

        driver.get(baseUrl() + "/my-bookings.html");
        wait.until(ExpectedConditions.urlContains("login.html"));
        assertThat(driver.getCurrentUrl()).contains("login.html");
        pauseForVisual();
    }

    // ── E2E-13 [Session Tampering]: Forged JWT Token in localStorage ─────────

    @Test
    @Order(13)
    @DisplayName("E2E-13 [Session Tampering]: Forged JWT in localStorage triggers 401 -> session wipe & expired redirect")
    void e2e13_ForgedJwtInLocalStorageWipesSession() {
        driver.get(baseUrl() + "/login.html");
        ((JavascriptExecutor) driver).executeScript(
            "localStorage.setItem('token', 'forged.invalid.jwt.token');" +
            "localStorage.setItem('user', JSON.stringify({username: 'attacker'}));" +
            "localStorage.setItem('tbs_last_active', Date.now().toString());"
        );

        driver.get(baseUrl() + "/my-bookings.html");

        wait.until(ExpectedConditions.urlContains("timeout=expired"));
        WebElement banner = wait.until(ExpectedConditions.visibilityOfElementLocated(By.id("timeoutBanner")));
        assertThat(banner.getText()).containsIgnoringCase("Session Expired");

        Object remainingToken = ((JavascriptExecutor) driver).executeScript("return localStorage.getItem('token');");
        assertThat(remainingToken).isNull();
        pauseForVisual();
    }

    // ── E2E-14 [Session Data]: Expired Inactivity Timestamp Auto-Logout ──────

    @Test
    @Order(14)
    @DisplayName("E2E-14 [Session Data]: Stale tbs_last_active triggers inactivity auto-logout & wipes token")
    void e2e14_StaleLastActiveTriggersInactivityLogout() {
        driver.get(baseUrl() + "/index.html");
        ((JavascriptExecutor) driver).executeScript(
            "localStorage.setItem('tbs_last_active', (Date.now() - 20 * 60 * 1000).toString());" +
            "localStorage.setItem('user', JSON.stringify({username: 'idleuser'}));" +
            "localStorage.setItem('token', 'dummy-active-session-token');"
        );

        driver.navigate().refresh();

        wait.until(ExpectedConditions.urlContains("timeout=inactivity"));
        WebElement banner = wait.until(ExpectedConditions.visibilityOfElementLocated(By.id("timeoutBanner")));
        assertThat(banner.getText()).containsIgnoringCase("inactivity");

        Object remainingToken = ((JavascriptExecutor) driver).executeScript("return localStorage.getItem('token');");
        assertThat(remainingToken).isNull();
        pauseForVisual();
    }
}

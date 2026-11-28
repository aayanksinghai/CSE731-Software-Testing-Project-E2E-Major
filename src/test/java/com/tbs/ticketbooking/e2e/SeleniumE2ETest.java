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
 * End-to-End Web Automation Tests using Selenium WebDriver (Headless Chrome).
 *
 * Boots an embedded Spring Boot server on a random port with H2 + MockRedis,
 * seeds an active movie event, seats, and promo coupon, then drives Chrome
 * through the complete user journey.
 *
 * Run via:
 *   .\mvnw.cmd test "-Dtest=SeleniumE2ETest" "-DexcludedGroups=none"
 */
@Tag("e2e")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
@DisplayName("Selenium Web Automation E2E Tests")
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

    @Autowired EventRepository eventRepository;
    @Autowired SeatRepository seatRepository;
    @Autowired CouponRepository couponRepository;

    @BeforeAll
    static void initBrowser() {
        boolean headless = Boolean.parseBoolean(System.getProperty("selenium.headless", "false"));
        slowMoMs = Long.parseLong(System.getProperty("selenium.slowMoMs", headless ? "0" : "450"));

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
            ev.setTotalSeats(10);
            ev.setAvailableSeats(10);
            ev.setPrice(BigDecimal.valueOf(250));
            ev.setStatus(Event.EventStatus.ACTIVE);
            ev = eventRepository.save(ev);

            for (int i = 1; i <= 10; i++) {
                Seat s = new Seat();
                s.setEvent(ev);
                s.setSeatNumber("A" + i);
                s.setSection("Regular");
                s.setSeatType(Seat.SeatType.STANDARD);
                s.setStatus(Seat.SeatStatus.AVAILABLE);
                seatRepository.save(s);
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
    }

    // ── E2E-01: Session Timeout Banner ───────────────────────────────────────

    @Test
    @Order(1)
    @DisplayName("E2E-01: Login page displays inactivity timeout banner when ?timeout=1")
    void e2e01_TimeoutBannerDisplayed() {
        driver.get(baseUrl() + "/login.html?timeout=1");
        WebElement banner = wait.until(ExpectedConditions.visibilityOfElementLocated(By.id("timeoutBanner")));
        assertThat(banner.isDisplayed()).isTrue();
        assertThat(banner.getText()).containsIgnoringCase("inactivity");
    }

    // ── E2E-02: Weak Password & Live Strength Meter ──────────────────────────

    @Test
    @Order(2)
    @DisplayName("E2E-02: Register tab shows Weak meter and rejects weak password")
    void e2e02_WeakPasswordMeterAndRejection() {
        driver.get(baseUrl() + "/login.html");
        wait.until(ExpectedConditions.elementToBeClickable(By.id("tabRegister"))).click();

        WebElement regUser = wait.until(ExpectedConditions.visibilityOfElementLocated(By.id("regUsername")));
        regUser.sendKeys("weakuser");
        driver.findElement(By.id("regEmail")).sendKeys("weak@test.com");

        WebElement regPwd = driver.findElement(By.id("regPassword"));
        regPwd.sendKeys("weakpass");

        WebElement meter = wait.until(ExpectedConditions.visibilityOfElementLocated(By.id("pwdMeterWrap")));
        assertThat(meter.isDisplayed()).isTrue();
        assertThat(driver.findElement(By.id("pwdStrengthText")).getText()).containsIgnoringCase("Weak");

        driver.findElement(By.id("registerBtn")).click();

        // Should stay on login.html and display error or keep form visible
        assertThat(driver.getCurrentUrl()).contains("login.html");
    }

    // ── E2E-03: Register Strong User & Redirect ──────────────────────────────

    @Test
    @Order(3)
    @DisplayName("E2E-03: Register with strong password succeeds and redirects to index.html")
    void e2e03_RegisterStrongUser() {
        driver.get(baseUrl() + "/login.html");
        wait.until(ExpectedConditions.elementToBeClickable(By.id("tabRegister"))).click();

        wait.until(ExpectedConditions.visibilityOfElementLocated(By.id("regUsername"))).sendKeys(TEST_USER);
        driver.findElement(By.id("regEmail")).sendKeys(TEST_EMAIL);

        WebElement regPwd = driver.findElement(By.id("regPassword"));
        regPwd.sendKeys(TEST_PASS);

        wait.until(ExpectedConditions.textToBePresentInElementLocated(By.id("pwdStrengthText"), "Strong"));
        driver.findElement(By.id("registerBtn")).click();

        WebElement successMsg = wait.until(ExpectedConditions.visibilityOfElementLocated(By.id("msgSuccess")));
        assertThat(successMsg.getText()).containsIgnoringCase("Account created");
        // Auto-switches back to login tab after 1.5s
        wait.until(ExpectedConditions.visibilityOfElementLocated(By.id("loginForm")));
    }

    // ── E2E-04: Login Flow ───────────────────────────────────────────────────

    @Test
    @Order(4)
    @DisplayName("E2E-04: Sign in with registered credentials redirects to index.html")
    void e2e04_LoginFlow() {
        driver.get(baseUrl() + "/login.html");
        ((JavascriptExecutor) driver).executeScript("localStorage.clear();");
        driver.get(baseUrl() + "/login.html");

        wait.until(ExpectedConditions.visibilityOfElementLocated(By.id("loginUsername"))).sendKeys(TEST_USER);
        driver.findElement(By.id("loginPassword")).sendKeys(TEST_PASS);
        driver.findElement(By.id("loginBtn")).click();

        wait.until(ExpectedConditions.urlContains("index.html"));
        WebElement navMyBookings = wait.until(ExpectedConditions.visibilityOfElementLocated(By.id("navMyBookings")));
        assertThat(navMyBookings.isDisplayed()).isTrue();
    }

    // ── E2E-05: Browse & Search Movies on Home Page ──────────────────────────

    @Test
    @Order(5)
    @DisplayName("E2E-05: Home page loads movie cards, filters by search, and navigates to seat selection")
    void e2e05_BrowseAndSearchMovies() {
        driver.get(baseUrl() + "/index.html");

        List<WebElement> cards = wait.until(
            ExpectedConditions.numberOfElementsToBeMoreThan(By.cssSelector(".events-grid .card"), 0)
        );
        assertThat(cards).isNotEmpty();

        WebElement search = driver.findElement(By.id("searchInput"));
        search.sendKeys("Selenium Blockbuster");

        WebElement matchingCard = wait.until(
            ExpectedConditions.visibilityOfElementLocated(By.cssSelector(".events-grid .card"))
        );
        assertThat(matchingCard.getText()).contains("Selenium Blockbuster");

        matchingCard.click();
        wait.until(ExpectedConditions.urlContains("seat-selection.html"));
    }

    // ── E2E-06: Seat Selection, Coupon Apply & Remove (×), and Payment ───────

    @Test
    @Order(6)
    @DisplayName("E2E-06: Select 2 seats, lock via Proceed to Pay, apply & remove coupon, then pay")
    void e2e06_SeatSelectionCouponAndPayment() {
        if (!driver.getCurrentUrl().contains("seat-selection.html")) {
            driver.get(baseUrl() + "/index.html");
            wait.until(ExpectedConditions.elementToBeClickable(By.cssSelector(".events-grid .card"))).click();
            wait.until(ExpectedConditions.urlContains("seat-selection.html"));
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

        // Apply promo code FIRST50
        WebElement couponInput = driver.findElement(By.id("couponInput"));
        couponInput.sendKeys("FIRST50");
        driver.findElement(By.id("btnApplyCoupon")).click();

        WebElement discountRow = wait.until(ExpectedConditions.visibilityOfElementLocated(By.id("discountRow")));
        assertThat(discountRow.isDisplayed()).isTrue();
        String discountedTotal = driver.findElement(By.id("mTotal")).getText();
        assertThat(discountedTotal).isNotEqualTo(originalTotal);
        pauseForVisual();

        // Remove coupon using the × button and verify total restores
        WebElement clearBtn = wait.until(ExpectedConditions.elementToBeClickable(By.id("btnClearCoupon")));
        clearBtn.click();
        wait.until(ExpectedConditions.invisibilityOfElementLocated(By.id("discountRow")));
        assertThat(driver.findElement(By.id("mTotal")).getText()).isEqualTo(originalTotal);
        pauseForVisual();

        // Re-apply FIRST50 and Pay
        couponInput.sendKeys("FIRST50");
        driver.findElement(By.id("btnApplyCoupon")).click();
        wait.until(ExpectedConditions.visibilityOfElementLocated(By.id("discountRow")));
        pauseForVisual();

        driver.findElement(By.id("payBtn")).click();

        // Redirects to booking-confirmation.html
        wait.until(ExpectedConditions.urlContains("booking-confirmation.html"));
    }

    // ── E2E-07: E-Ticket Verification ────────────────────────────────────────

    @Test
    @Order(7)
    @DisplayName("E2E-07: E-Ticket displays Confirmed badge, Booking ID, non-zero Paid Amount, and QR code")
    void e2e07_ETicketVerification() {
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
    }

    // ── E2E-08: My Bookings & Ticket Cancellation ────────────────────────────

    @Test
    @Order(8)
    @DisplayName("E2E-08: My Bookings lists confirmed ticket and supports cancellation with refund")
    void e2e08_MyBookingsAndCancelTicket() {
        driver.get(baseUrl() + "/my-bookings.html");

        wait.until(ExpectedConditions.textToBePresentInElementLocated(By.id("statConfirmed"), "1"));
        assertThat(driver.findElement(By.id("statConfirmed")).getText()).isEqualTo("1");

        // Click the active Cancel Ticket button on the booking card
        WebElement cancelBtn = wait.until(
            ExpectedConditions.elementToBeClickable(By.cssSelector(".btn-cancel-ticket:not(.disabled)"))
        );
        cancelBtn.click();

        // Confirm cancellation in modal
        wait.until(ExpectedConditions.visibilityOfElementLocated(By.cssSelector("#cancelModal.active")));
        pauseForVisual();
        wait.until(ExpectedConditions.elementToBeClickable(By.id("btnConfirmCancel"))).click();

        // Wait for stats to update: Confirmed -> 0, Cancelled -> 1
        wait.until(ExpectedConditions.textToBePresentInElementLocated(By.id("statCancelled"), "1"));
        assertThat(driver.findElement(By.id("statCancelled")).getText()).isEqualTo("1");
        pauseForVisual();
    }
}

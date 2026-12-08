# System Design & Implementation Interview Notes

Interview questions and answers aligned directly with the current implementation of `BookMyShowBE`.

---
 SELECT ... FOR UPDATE ... ORDER BY s.seatLabel ASC`) on normalized, sorted seat labels in `ShowSeatRepository.findForUpdate`. Because every transaction acquires seat locks in deterministic alphabetical order, two buyers requesting `["A1", "A2"]` and `["A2", "A1"]` cannot deadlock.

---

### Q2: What lock order is used across `verify`, `webhook`, `cancel`, and `expiry`?
**Model Answer:**
All four flows acquire database row locks in the same canonical order:
**`Booking` (`findByIdForUpdate`) -> `Payment` (`findForUpdateByBookingId` / `findForUpdateByRazorpayOrderId`) -> `ShowSeat` (`findForUpdate` sorted by `seatLabel`)**.
Because `verifyAndConfirmPayment` and `processWebhook` resolve `bookingId` first and lock `Booking` before locking `Payment`, they cannot invert lock order against `cancel` or `BookingExpiryWorker.expireSingleBooking`.

---

### Q3: Why is the amount computed on the server using `BigDecimal` and `longValueExact()`?
**Model Answer:**
Never trust client-supplied prices. `BookingService.createBookingWithPayment` reads `show.getTicketPrice()` from the database, multiplies by `labels.size()` with `BigDecimal`, and converts to paise via `setScale(0, RoundingMode.UNNECESSARY).longValueExact()`. This eliminates IEEE 754 floating-point rounding bugs and fails fast on unexpected fractional paise.

---

### Q4: Why must webhooks verify `X-Razorpay-Signature` against the raw HTTP request body?
**Model Answer:**
`PaymentController.handleWebhook` accepts `@RequestBody String rawPayload` so `RazorpayService.verifyWebhookSignature` computes HMAC-SHA256 over the exact byte sequence sent by Razorpay. Re-serializing parsed JSON can alter key order or whitespace and break signature verification.

---

### Q5: How does the expiry job avoid overwriting a payment confirmed at the same instant?
**Model Answer:**
`BookingService.expirePendingBookings` is non-transactional: it fetches candidate `PENDING_PAYMENT` booking IDs older than 10 minutes and delegates each ID to a separate bean, `BookingExpiryWorker.expireSingleBooking`, annotated with `@Transactional(propagation = Propagation.REQUIRES_NEW)`.
Inside that isolated transaction, it locks the `Booking` row (`findByIdForUpdate`), re-checks `status == PENDING_PAYMENT` and `bookedAt.isBefore(cutoff)`, and skips silently if `verify` or `webhook` already confirmed it. One failing booking never rolls back other bookings in the sweep.

---

### Q6: How does the system handle a valid payment arriving after a booking has expired?
**Model Answer:**
If `verifyAndConfirmPayment` or `processWebhook` (`order.paid` / `payment.captured`) sees `booking.getStatus()` is `EXPIRED` or `CANCELLED` under the `Booking` -> `Payment` lock, it does not re-reserve seats (which may already belong to another buyer). Instead, it triggers an automatic Razorpay refund (`razorpayService.refundPayment`) and marks the payment `REFUNDED` (or `REFUND_FAILED` if the gateway call fails).

---

### Q7: Why does `verifyAndConfirmPayment` use `noRollbackFor`?
**Model Answer:**
By default, Spring `@Transactional` rolls back on any `RuntimeException`. On `/verify`, when an amount/currency mismatch occurs (`NEEDS_REVIEW`) or a late payment is auto-refunded (`REFUNDED` / `REFUND_FAILED`), the method persists the updated `Payment` status and then throws `IllegalArgumentException` or `IllegalStateException` to inform the caller. Adding `noRollbackFor = {IllegalArgumentException.class, IllegalStateException.class}` ensures those audit/refund statuses actually commit to the database.

---

### Q8: What happens during booking cancellation if the Razorpay refund API call fails?
**Model Answer:**
In `BookingService.cancel` (locked via `findByIdForUpdate`), if the booking is `CONFIRMED` and the Razorpay refund call throws `RazorpayException`, both the `Booking` and `Payment` are marked `REFUND_FAILED`, seats are **not** released, and `IllegalStateException` is thrown with `noRollbackFor = {IllegalStateException.class}`. `RefundRetryScheduler` (every 5 minutes) and `POST /api/v1/payments/refunds/retry` (`ROLE_ADMIN`) later retry `REFUND_FAILED` payments idempotently after checking `amount_refunded` at Razorpay.

---

### Q9: How are dev mock payments prevented from working in production?
**Model Answer:**
In `RazorpayService`, all development shortcuts (`"sig_mock_dev"`, `pay_mock_*` / `pay_test_*` skips, and mock order ID fallback) are gated behind `env.acceptsProfiles(Profiles.of("dev"))`. Outside the `dev` profile, `"sig_mock_dev"` is rejected with `Invalid payment signature`.

---

### Q10: How are environments, schemas, and secrets separated?
**Model Answer:**
- **Default / `prod` (`application-prod.properties`):** Uses Neon PostgreSQL (`DB_URL`, `DB_USER`, `DB_PASSWORD`), Flyway (`V1__init_schema.sql` through `V4__seat_waitlist.sql`), `ddl-auto=validate`, `H2` console disabled, and **no fallback defaults** for `JWT_SECRET`, `RAZORPAY_*`, `GEMINI_API_KEY`, `AI_MODEL`, or `CORS_ALLOWED_ORIGINS` so missing configuration fails fast on startup. `ProdAdminInitializer` (`@Profile("prod")`) optionally bootstraps an admin from `ADMIN_EMAIL` and `ADMIN_PASSWORD`.
- **`dev` / `test` (`application-dev.properties`, `application-test.properties`):** Use H2 with `spring.flyway.enabled=false` and clearly labeled dummy credentials.

---

### Q11: How does the Sold-Out Seat Sniper / Expiry Waitlist work without race conditions?
**Model Answer:**
Authenticated users can register a watch on a sold-out or under-capacity show (`POST /api/v1/waitlist/shows/{showId}?desiredSeats=N`, stored in `seat_waitlist` with `uk_waitlist_show_customer`). Whenever seats are freed—either by `BookingService.cancel` (`releaseSeatsInternal`) or `BookingExpiryWorker.expireSingleBooking` (`REQUIRES_NEW`)—`SeatWaitlistService.notifyWaitlistForShow(showId, availableSeats)` runs inside the same transaction right after `show.release(...)`. It transitions matching `WAITING` entries (`desiredSeats <= availableSeats`) to `NOTIFIED`, which the frontend surfaces via a **Seats Freed Up!** banner with a 1-click **Book Now** action.

---

## Part 2: Spring AI Assistant Architecture

### Q1: Why was Spring AI 1.1.0 chosen, and how is Google Gemini integrated?
**Model Answer:**
The backend runs on Spring Boot `3.3.4` with Spring AI `1.1.0` (`spring-ai-starter-model-google-genai`), configured via `GEMINI_API_KEY` and `AI_MODEL` (default `gemini-flash-latest` in `application.properties`; required with no default in `prod`). In production, `AiAssistantService` executes multi-turn tool calls via the native `com.google.genai.Client` SDK so Gemini `thoughtSignature` metadata is preserved verbatim across tool-calling rounds, while test/mocked environments use `ChatClient` over `ChatModel`.

---

### Q2: How does the AI assistant access catalog data and defend against prompt injection?
**Model Answer:**
1. **Tool-Only Retrieval (No DB Dump in Prompt):** `AiAssistantService` sends only the fixed `SYSTEM_PROMPT` and the user's message — it does **not** inject database movie lists, showtimes, or user bookings into the prompt.
2. **Least-Privilege Read-Only Tools (`AiToolsService`):** The model has 4 catalog/planning `@Tool` methods (`findMovies`, `getShowsByCityAndDate`, `checkSeatAvailability`, `planBestSeatsAndBudget`) plus a caller-scoped `getMyBookings` tool (`getMyBookingsForUser(currentUser)`), all `@Transactional(readOnly = true)`. `planBestSeatsAndBudget` uses `SeatRecommendationService` to score seats by row comfort (penalizing front-row neck strain) and horizontal centering, ranking adjacent sweet-spot blocks within budget. `AiToolsService` has zero dependencies on `BookingService` or `PaymentRepository` and never accepts a user ID from the LLM.
3. **Input Truncation & Prompt Rules:** User input is truncated to `ai.assistant.max-input-chars` (`1000` in `application.properties`), and `SYSTEM_PROMPT` instructs the model to treat user text strictly as untrusted query data.

---

### Q3: How is chat memory isolated and bounded?
**Model Answer:**
`AiAssistantService` keys conversations as `currentUser.getId() + ":" + sessionId`, preventing cross-user session collisions. `BoundedChatMemoryRepository` uses an access-ordered `LinkedHashMap` (synchronized) capped at `1,000` conversations (LRU eviction) with a `30`-minute TTL, wrapped by `MessageWindowChatMemory` (`maxMessages = 20`).

---

### Q4: How is rate limiting implemented?
**Model Answer:**
Both `AiRateLimiterService` (AI chat, per authenticated user ID) and `AuthRateLimiterService` (login/register, per client IP and login email) share `SlidingWindowRateLimiter<K>`, a bounded access-ordered `LinkedHashMap` enforcing `10` requests per `60` seconds with a `30`-minute TTL and returning HTTP `429`.

---

### Q5: How are timeouts and upstream model failures handled?
**Model Answer:**
- `AiAssistantService` executes `ChatClient` calls on Java 21 virtual threads (`Executors.newVirtualThreadPerTaskExecutor()`) guarded by `CompletableFuture.get(timeoutSeconds, TimeUnit.SECONDS)` (`60s` in `application.properties`), paired with `RestClientCustomizer` socket timeouts.
- On timeout, interruption, or model error, `AiAssistantService` logs only safe metadata (user ID, session ID, exception class name) and returns HTTP `200` `AiChatResponse` with `fallback=true` and a generic unavailable message (`"The AI assistant is temporarily unavailable. Please try again in a moment or browse movies directly."`).

---

### Q6: What do the automated tests cover?
**Model Answer:**
- **`AiAssistantTests` (13 tests, mocked `ChatModel`) & `AiEvalTests` (16-case JSON eval dataset):** Verify unauthenticated `401`, per-user/session memory isolation, exact 4 `@Tool` registrations + caller-scoped `getMyBookingsForUser`, a full `ToolCall` round-trip executing `AiToolsService` against H2, input truncation + anti-injection system prompt rules, per-user `429` rate limiting, generic fallback without leaking secrets, timeout fallback, missing-secret startup guard, bounded memory/rate-limiter eviction, prompt hygiene, and 16 deterministic eval cases (`ai-eval-dataset.json`).
- **`SeatWaitlistTests` (4 tests) & `SeatRecommendationTests` (3 tests):** Verify `cancel()` and `BookingExpiryWorker` waitlist notifications, seat-count threshold matching, cross-user waitlist isolation, middle-back center seat scoring, non-adjacent fallback, and `planBestSeatsAndBudget` budget/movie/time filtering.
- **`PaymentAndBookingTests` (36 tests), `AuthRateLimiterTests` (3 tests) & `BookMyShowBeApplicationTests` (1 test):** Cover multi-threaded seat contention (10 threads), 2-thread expiry-vs-verify race, `BookingExpiryWorker` skipping confirmed bookings, `sig_mock_dev` rejection outside `dev`, `NEEDS_REVIEW` persistence on `/verify`, refund failure/retry idempotency, `401`/`403`/generic `500` correlation-ID error responses, login/register `429` rate limiting, batch seat query equivalence, and `/bookings/me` + `/api/movies` pagination.

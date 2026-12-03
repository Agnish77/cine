# System Design & Implementation Interview Notes

Interview questions and answers aligned directly with the current implementation of `BookMyShowBE`.

---

## Part 1: Booking, Concurrency & Payment Lifecycle

### Q1: Why do we use pessimistic locking (`PESSIMISTIC_WRITE`) during seat selection? How do we prevent deadlocks?
**Model Answer:**
In ticketing flash sales, multiple buyers compete for the exact same `show_seats` rows. Optimistic locking (`@Version`) only detects conflicts at commit time, causing wasted work and `OptimisticLockException` retries under high contention.
`BookingService.reserveSeatsInternal` acquires `PESSIMISTIC_WRITE` locks (`SELECT ... FOR UPDATE ... ORDER BY s.seatLabel ASC`) on normalized, sorted seat labels in `ShowSeatRepository.findForUpdate`. Because every transaction acquires seat locks in deterministic alphabetical order, two buyers requesting `["A1", "A2"]` and `["A2", "A1"]` cannot deadlock.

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
- **Default / `prod` (`application-prod.properties`):** Uses Neon PostgreSQL (`DB_URL`, `DB_USER`, `DB_PASSWORD`), Flyway (`V1__init_schema.sql` + `V2__seed_demo_data.sql`), `ddl-auto=validate`, `H2` console disabled, and **no fallback defaults** for `JWT_SECRET`, `RAZORPAY_*`, `GEMINI_API_KEY`, `AI_MODEL`, or `CORS_ALLOWED_ORIGINS` so missing configuration fails fast on startup. `ProdAdminInitializer` (`@Profile("prod")`) optionally bootstraps an admin from `ADMIN_EMAIL` and `ADMIN_PASSWORD`.
- **`dev` / `test` (`application-dev.properties`, `application-test.properties`):** Use H2 with `spring.flyway.enabled=false` and clearly labeled dummy credentials.

---

## Part 2: Spring AI Assistant Architecture

### Q1: Why was Spring AI 1.0.3 chosen, and how is Google Gemini integrated?
**Model Answer:**
The backend runs on Spring Boot `3.3.4`, which pairs with Spring AI `1.0.3`. By using `spring-ai-starter-model-openai` pointed at Google Gemini's OpenAI-compatible endpoint (`https://generativelanguage.googleapis.com/v1beta/openai`), we get native Spring AI `ChatClient` tool calling and memory advisors configured via `GEMINI_API_KEY` and `AI_MODEL` (default `gemini-flash-latest` in `application.properties`; required with no default in `prod`).

---

### Q2: How does the AI assistant access catalog data and defend against prompt injection?
**Model Answer:**
1. **Tool-Only Retrieval (No DB Dump in Prompt):** `AiAssistantService` sends only the fixed `SYSTEM_PROMPT` and the user's message — it does **not** inject database movie lists, showtimes, or user bookings into the prompt.
2. **Least-Privilege Read-Only Tools (`AiToolsService`):** The model only has 3 `@Tool` methods (`findMovies`, `getShowsByCityAndDate`, `checkSeatAvailability`), each `@Transactional(readOnly = true)`. `AiToolsService` has zero dependencies on `BookingRepository` or `PaymentRepository`.
3. **Input Truncation & Prompt Rules:** User input is truncated to `ai.assistant.max-input-chars` (`1000` in `application.properties`), and `SYSTEM_PROMPT` instructs the model to treat user text strictly as untrusted query data.

---

### Q3: How is chat memory isolated and bounded?
**Model Answer:**
`AiAssistantService` keys conversations as `currentUser.getId() + ":" + sessionId`, preventing cross-user session collisions. `BoundedChatMemoryRepository` uses an access-ordered `LinkedHashMap` (synchronized) capped at `1,000` conversations (LRU eviction) with a `30`-minute TTL, wrapped by `MessageWindowChatMemory` (`maxMessages = 20`).

---

### Q4: How is rate limiting implemented?
**Model Answer:**
`AiRateLimiterService` enforces a sliding-window limit of `10` requests per `60` seconds per authenticated user ID (returning HTTP `429`), using a bounded access-ordered `LinkedHashMap` (max `1,000` users, `30`-minute TTL).

---

### Q5: How are timeouts and upstream model failures handled?
**Model Answer:**
- `AiAssistantService` executes `ChatClient` calls on Java 21 virtual threads (`Executors.newVirtualThreadPerTaskExecutor()`) guarded by `CompletableFuture.get(timeoutSeconds, TimeUnit.SECONDS)` (`60s` in `application.properties`), paired with `RestClientCustomizer` socket timeouts.
- On timeout, interruption, or model error, `AiAssistantService` logs only safe metadata (user ID, session ID, exception class name) and returns HTTP `200` `AiChatResponse` with `fallback=true` and a generic unavailable message (`"The AI assistant is temporarily unavailable. Please try again in a moment or browse movies directly."`).

---

### Q6: What do the automated tests cover?
**Model Answer:**
- **`AiAssistantTests` (11 tests, mocked `ChatModel`):** Verifies unauthenticated `401`, per-user/session memory isolation, exact 3 read-only `@Tool` registrations (and zero booking/payment dependencies), input truncation + anti-injection system prompt text, per-user `429` rate limiting, generic fallback without leaking exception secrets, timeout fallback, missing-secret startup guard, bounded memory/rate-limiter eviction, and that prompts contain no catalog or booking data. *(Note: `ChatModel` is mocked; there is no live-LLM evaluation dataset.)*
- **`PaymentAndBookingTests` (33 tests) & `BookMyShowBeApplicationTests` (1 test):** Cover multi-threaded seat contention (10 threads), 2-thread expiry-vs-verify race, `BookingExpiryWorker` skipping confirmed bookings, `sig_mock_dev` rejection outside `dev`, `NEEDS_REVIEW` persistence on `/verify`, refund failure/retry idempotency, `401`/`403`/generic `500` correlation-ID error responses, batch seat query equivalence, and `/bookings/me` pagination + max size cap.

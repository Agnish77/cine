# CinePass (BookMyShow Backend — Spring Boot 3.3 + Spring AI + Razorpay)

A modular-monolith movie ticket booking backend built with **Spring Boot 3.3.4 (Java 21)**, **Spring Data JPA**, **Spring Security (JWT)**, **Flyway + PostgreSQL (Neon)** in production (**H2** in dev/test), **Razorpay** payments with pessimistic row locking and automated expiry/refund handling, and a **Spring AI** assistant backed by **Google Gemini**.

---

## Live Demo & Test Credentials

- **Frontend (Vercel):** `<VERCEL_DEPLOY_URL>`
- **Backend (Render):** `<RENDER_DEPLOY_URL>`
- **Health Probe:** `<RENDER_DEPLOY_URL>/actuator/health/liveness`

> **Note:** On free tiers (Render + Neon), the first request after idle may take ~1 minute due to container cold start and Neon's 5-minute scale-to-zero.

### Demo Credentials
- **Production (`prod` profile):** Flyway `V2__seed_demo_data.sql` seeds theatres, movies, relative-date shows, and seats with **no default user accounts**. Register a new customer via the UI or `POST /api/v1/auth/register` (optionally bootstrap an admin via `ADMIN_EMAIL` / `ADMIN_PASSWORD`).
- **Local Development (`dev` profile):** `DevDataInitializer` seeds dev-only accounts (`demo@example.com`, `alex@example.com`).

---

## 1. Architecture Overview

```mermaid
flowchart TD
    Client["React / Vite Frontend"] -->|REST + JWT| Security["Spring Security Filter Chain (401 EntryPoint)"]
    Security --> AuthCtrl["AuthController (/api/v1/auth)"]
    Security --> CatalogCtrl["Movie / Show / Theatre Controllers"]
    Security --> BookingCtrl["BookingController (/api/v1/bookings)"]
    Security --> PaymentCtrl["PaymentController (/api/v1/payments)"]
    Security --> AiCtrl["AiAssistantController (/api/v1/ai)"]
    Security --> Actuator["Actuator (/actuator/health/**)"]

    subgraph "Core Booking & Payment Engine"
        BookingCtrl --> BookingSvc["BookingService"]
        PaymentCtrl --> BookingSvc
        BookingSvc -->|Booking -> Payment -> Sorted ShowSeat| DB[("H2 (dev/test) / Neon PostgreSQL + Flyway (prod)")]
        BookingSvc --> RazorpaySvc["RazorpayService (@Profile dev mock gate)"]
        RazorpaySvc --> RzpGateway["Razorpay Gateway API"]
        RzpGateway -->|Webhook (Raw HMAC SHA256)| PaymentCtrl
    end

    subgraph "Scheduled Background Jobs"
        ExpiryScheduler["BookingExpiryScheduler (60s)"] --> BookingSvc
        BookingSvc -->|Per-booking REQUIRES_NEW| ExpiryWorker["BookingExpiryWorker"]
        ExpiryWorker --> DB
        RefundScheduler["RefundRetryScheduler (5m)"] --> BookingSvc
    end

    subgraph "Spring AI Assistant"
        AiCtrl --> AiLimiter["AiRateLimiterService (Sliding Window, Bounded Map)"]
        AiLimiter --> AiSvc["AiAssistantService (60s Timeout, Virtual Threads)"]
        AiSvc --> ChatClient["Spring AI ChatClient"]
        ChatClient --> Memory["BoundedChatMemoryRepository (LRU + 30m TTL)"]
        ChatClient --> Tools["AiToolsService (3 Read-Only @Tool Methods)"]
        Tools --> DB
        ChatClient --> Gemini["Google Gemini (OpenAI-Compatible Endpoint)"]
    end
```

---

## 2. Design Decisions

- **Pessimistic Locks with Ordered Seat Locking:** `ShowSeatRepository.findForUpdate` uses `PESSIMISTIC_WRITE` (`SELECT ... FOR UPDATE ... ORDER BY s.seatLabel ASC`) on sorted seat labels so concurrent buyers cannot deadlock on overlapping multi-seat requests and fail fast with `SeatUnavailableException`. Across `verify`, `webhook`, `cancel`, and `expiry`, locks are acquired in one canonical order: **`Booking` -> `Payment` -> `ShowSeat`**.
- **Idempotent Payments & Refunds:** `payments.razorpay_order_id` has a unique constraint (`uk_razorpay_order_id`). Both `/api/v1/payments/verify` and `/api/v1/payments/webhook` re-check `PaymentStatus.SUCCESS` + `BookingStatus.CONFIRMED` under lock and return idempotently. `retryFailedRefunds()` fetches the gateway payment first and skips `refund(...)` if `amount_refunded` already covers the expected paise.
- **Per-Booking `REQUIRES_NEW` Expiry Job:** `BookingExpiryScheduler` sweeps every 60s via `BookingService.expirePendingBookings()`, which delegates each candidate ID to `BookingExpiryWorker.expireSingleBooking` (`Propagation.REQUIRES_NEW`). Under a `Booking` row lock (`findByIdForUpdate`), it re-verifies `status == PENDING_PAYMENT` and past expiry before releasing seats, avoiding races with concurrent confirmations and isolating failures per booking.
- **Auto-Refund of Late Payments & `noRollbackFor`:** If a valid `verify` or `order.paid` webhook arrives after a booking is `EXPIRED` or `CANCELLED`, the server does not re-reserve seats; it triggers an automatic Razorpay refund and marks the payment `REFUNDED` (or `REFUND_FAILED`). `verifyAndConfirmPayment` uses `@Transactional(noRollbackFor = {IllegalArgumentException.class, IllegalStateException.class})` so `NEEDS_REVIEW` (amount/currency mismatch) and `REFUNDED`/`REFUND_FAILED` states persist even when an exception is returned to the client.

---

## 3. Core Endpoints & Flows

- **Auth (`/api/v1/auth/register`, `/api/v1/auth/login`):** Self-registration forces `ROLE_CUSTOMER` regardless of any `role` field in the payload; passwords require at least 8 characters and are BCrypt-hashed. Unauthenticated requests to protected endpoints receive HTTP `401` (`ApiError` JSON); authenticated requests lacking `ROLE_ADMIN` receive HTTP `403`.
- **Catalog (`GET /api/movies`, `GET /api/v1/theatres`, `GET /api/v1/shows`):** Show listings fetch available seats via a single batch query (`findAvailableSeatsGroupedByShowId`) to avoid N+1 queries.
- **Bookings (`GET /api/v1/bookings/me`, `GET /api/v1/bookings/{id}`, `POST /api/v1/bookings/{id}/cancel`):**
  - `GET /api/v1/bookings/me` supports `?page=0&size=20` (newest first, `size` capped at `100`), returning a plain JSON array and `X-Total-Count` header.
  - Ownership enforced on all booking endpoints; cancellation locks `Booking`, rejects `EXPIRED`/`REFUND_FAILED` (409), is idempotent on `CANCELLED`, and keeps seats held (`REFUND_FAILED`) if a gateway refund fails.
- **Payments (`/api/v1/payments/create-order`, `/verify`, `/webhook`, `/refunds/retry`):**
  - Amounts are computed server-side using `BigDecimal` -> `longValueExact()` paise.
  - Mock shortcuts (`"sig_mock_dev"`, `pay_mock_*`, mock order fallback) are gated strictly behind `@Profile("dev")`.
- **Errors & Health:**
  - `ApiExceptionHandler` logs unexpected `Exception` stack traces with an 8-char correlation ID and returns HTTP `500` `"Internal server error (ref: <id>)"` without leaking internal messages.
  - Actuator exposes **only** `/actuator/health/**` (including `/actuator/health/liveness` and `/actuator/health/readiness`); liveness does not touch the database.

---

## 4. AI Assistant Design (Spring AI 1.0.3)

- **Foundation:** Uses `spring-ai-starter-model-openai` targeting Google Gemini's OpenAI-compatible endpoint (`https://generativelanguage.googleapis.com/v1beta/openai`), with model configured via `AI_MODEL` (default `gemini-flash-latest` in `application.properties`; required with no default in `prod`).
- **Prompt & Tool-Only Retrieval:** `AiAssistantService` passes a fixed `SYSTEM_PROMPT` (no database catalog or booking dump in the prompt). Movie, showtime, and seat data is retrieved on demand only through 3 read-only `@Tool` methods in `AiToolsService` (`@Transactional(readOnly = true)`):
  1. `findMovies(genre, language, city)`
  2. `getShowsByCityAndDate(city, date)` (uses batch seat lookup)
  3. `checkSeatAvailability(showId)`
  `AiToolsService` has zero dependencies on `BookingRepository` or `PaymentRepository`.
- **Guardrails & Memory:**
  - User input is truncated to `ai.assistant.max-input-chars` (`1000`).
  - `BoundedChatMemoryRepository` isolates memory by `userId + ":" + sessionId`, keeping up to 20 messages per conversation, 1,000 conversations max (LRU), and 30-minute TTL.
  - `AiRateLimiterService` enforces 10 requests per 60 seconds per user ID (max 1,000 tracked users, 30-minute TTL), returning HTTP `429`.
  - Requests run on Java 21 virtual threads with `ai.assistant.timeout-seconds=60` in `application.properties` (and `RestClientCustomizer` HTTP timeouts). Upstream failures/timeouts return a generic fallback (`fallback=true`) without leaking raw exceptions or keys.

---

## 5. Environment Variables

| Variable | Required in `prod` | `dev` / `test` Default | Description |
|---|---|---|---|
| `DB_URL` | **Yes** | H2 (`data/cinepass_dev_db` in `dev`, mem in `test`) | JDBC URL (`jdbc:postgresql://...?sslmode=require` for Neon) |
| `DB_USER` | **Yes** | `sa` | PostgreSQL username |
| `DB_PASSWORD` | **Yes** | *(empty)* | PostgreSQL password |
| `JWT_SECRET` | **Yes** | Dev/test dummy 256-bit Base64 key | Base64-encoded HMAC-SHA256 JWT signing key |
| `RAZORPAY_KEY_ID` | **Yes** | `rzp_test_dev_dummy_key_id` | Razorpay API key ID |
| `RAZORPAY_KEY_SECRET` | **Yes** | Dev/test dummy key secret | Razorpay API key secret |
| `RAZORPAY_WEBHOOK_SECRET` | **Yes** | Dev/test dummy webhook secret | Razorpay webhook HMAC secret |
| `GEMINI_API_KEY` | **Yes** | Dev/test dummy key | Google AI Studio API key |
| `AI_MODEL` | **Yes** | `gemini-flash-latest` | Target Gemini model ID |
| `AI_BASE_URL` | No | `https://generativelanguage.googleapis.com/v1beta/openai` | OpenAI-compatible API base URL |
| `CORS_ALLOWED_ORIGINS` | **Yes** | `http://localhost:5173` | Comma-separated allowed frontend origins |
| `ADMIN_EMAIL` | No | *(skipped if unset)* | Optional `prod` admin bootstrap email (`ProdAdminInitializer`) |
| `ADMIN_PASSWORD` | No | *(skipped if unset)* | Optional `prod` admin bootstrap password |
| `PORT` | No | `8080` | HTTP server port |
| `VITE_API_BASE_URL` *(frontend)* | **Yes** | `http://localhost:8080` | Backend base URL for Vite frontend |
| `VITE_RAZORPAY_KEY_ID` *(frontend)* | **Yes** | `rzp_test_YOUR_KEY_HERE` | Public Razorpay key ID for Checkout modal |

---

## 6. How to Run & Test

### Local Development (`dev` profile, H2)
```powershell
cd BookMyShowBE
.\mvnw.cmd spring-boot:run "-Dspring-boot.run.profiles=dev"
```
H2 Console is enabled only in `dev`: `http://localhost:8080/h2-console`.

### Testing Payments (Razorpay Test Mode)
In the Razorpay popup, choose **Netbanking**, pick any bank, and click **Success**.

### Running Tests
```powershell
cd BookMyShowBE
.\mvnw.cmd test
```
Automated test suite (**45 tests** across `BookMyShowBeApplicationTests`, `AiAssistantTests`, and `PaymentAndBookingTests`):
- **Concurrency & Locking:** 10-thread simultaneous booking contention (`testConcurrentBuyersOnlyOneGetsSeat`), 2-thread `expireSingleBooking` vs `verifyAndConfirmPayment` race (`testConcurrentExpiryVsVerifyExactlyOneWinner`), and confirmed booking skipped by expiry.
- **Payments & Security:** Signature rejection without state mutation, webhook raw HMAC + idempotency, late-payment auto-refund, refund retry idempotency (`amount_refunded`), `sig_mock_dev` rejected outside `dev`, `NEEDS_REVIEW` persistence on `/verify`, `401` on missing token, `403` on non-admin routes, booking ownership/IDOR isolation, and generic `500` correlation-ID error handling.
- **Data & AI:** Batch seat query equivalence, `/bookings/me` pagination + max size cap (`100`), plus 11 `AiAssistantTests` using a mocked `ChatModel` (auth `401`, session memory isolation, 3 read-only `@Tool` registrations, input truncation & system prompt guard, rate limit `429`, error/timeout generic fallback, bounded memory/rate-limiter eviction, and confirming no catalog/booking DB data is embedded in prompts).

---

## 7. Known Limitations

1. **In-Memory Chat Memory & Rate Limiter:** `BoundedChatMemoryRepository` and `AiRateLimiterService` store state in local JVM heap; horizontal scaling across multiple instances would require backing both with Redis.
2. **Clustered Scheduled Jobs:** `BookingExpiryScheduler` and `RefundRetryScheduler` use Spring `@Scheduled` without distributed locking (e.g., ShedLock); scaling beyond 1 instance would run sweeps on every instance.
3. **Manual `NEEDS_REVIEW` Resolution:** Amount/currency mismatches quarantine payments in `NEEDS_REVIEW` and log errors, but require manual inspection/settlement in Razorpay Dashboard.
4. **Razorpay Test Mode Only:** Payment integration is configured for Razorpay Test Mode (`rzp_test_*`).
5. **Free-Tier Cold Starts & Neon Scale-to-Zero:** Render's free tier spins down idle containers (first load can take ~1 minute), and Neon's free tier suspends compute after 5 minutes of inactivity.
6. **AI Test & Docker Verification Scope:** `AiAssistantTests` mocks `ChatModel` (there is no live-LLM evaluation dataset), and `Dockerfile` / `docker-compose.yml` were written without local Docker execution.

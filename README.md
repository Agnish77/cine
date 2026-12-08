# CinePass (BookMyShow Fullstack — Spring Boot 3.3 + Spring AI + Razorpay + React)

[![CI](https://github.com/Agnish77/cine/actions/workflows/ci.yml/badge.svg)](https://github.com/Agnish77/cine/actions/workflows/ci.yml)

- **Ordered pessimistic seat locking** (`SELECT ... FOR UPDATE` on sorted seat labels with canonical `Booking -> Payment -> ShowSeat` lock order)
- **Idempotent Razorpay payments** with per-booking `REQUIRES_NEW` expiry and automatic refund of late payments
- **Tool-calling AI assistant** (Spring AI + Google GenAI) with **Sweet-Spot Seat & Budget Planner** (`planBestSeatsAndBudget`), **Langfuse OpenTelemetry tracing**, and a 16-case **eval suite**
- **Sold-Out Seat Sniper / Expiry Waitlist** (`V4__seat_waitlist.sql`) that alerts watchers when expired holds or cancellations release seats
- **Deployed on Vercel + Render + Neon** with **Flyway** migrations and **GitHub Actions CI**

A modular-monolith movie ticket booking platform built with **Spring Boot 3.3.4 (Java 21)**, **Spring Data JPA**, **Spring Security (JWT)**, **Flyway + PostgreSQL (Neon)** in production (**H2** in dev/test), **Razorpay** payments with pessimistic row locking and automated expiry/refund handling, a **Spring AI (`1.1.0`) + Google GenAI** concierge traced with **Langfuse (OpenTelemetry)**, and a **React + Vite + Tailwind CSS** frontend.

---

## Live Demo

- **Frontend (Vercel):** [https://cine-omega-taupe.vercel.app/](https://cine-omega-taupe.vercel.app/)
- **Backend Health (Render):** [https://cine-wus7.onrender.com/actuator/health/liveness](https://cine-wus7.onrender.com/actuator/health/liveness) *(API Base: `https://cine-wus7.onrender.com`)*
- **Cold-Start Note:** Hosted on Render Free + Neon Free tiers. After idle periods, the first request may take **about a minute** to wake up the backend container and database.

### Demo Account & Razorpay TEST Mode Instructions
- **Demo Account:** Register with any email and a password of at least 8 characters (no email verification).
- **Razorpay TEST Mode (no real money moves):**
  - **Netbanking (recommended in Test Mode):** In the Razorpay popup, choose **Netbanking**, pick any bank, and click **Success**.
  - **Test Card:** Use any test card shown in Razorpay's docs with any future expiry date and any 3-digit CVV.
- **Production Seed (`prod` profile):** Flyway (`V2__seed_demo_data.sql`, `V3__seed_more_cities_and_shows.sql`) + `ProdShowRefresher` keep rolling showtimes available across **7 cities** (`Bangalore`, `Mumbai`, `Delhi`, `Hyderabad`, `Pune`, `Kolkata`, `Chennai`) with **no default user accounts** (optionally bootstrap an admin via `ADMIN_EMAIL` / `ADMIN_PASSWORD`).
- **Local Development (`dev` profile):** `DevDataInitializer` seeds dev-only accounts (`demo@example.com`, `alex@example.com`).

---

## Screenshots

| Catalog & Showtimes | Seat Picker | My Bookings |
|---|---|---|
| ![Catalog](BookMyShowBE/docs/screenshots/catalog-show-times.png) | ![Seat Picker](BookMyShowBE/docs/screenshots/seat-picker.png) | ![My Bookings](BookMyShowBE/docs/screenshots/bookings.png) |

| AI Concierge | Langfuse Trace Tree | CI Pipeline |
|---|---|---|
| ![AI Chat](BookMyShowBE/docs/screenshots/ai-chat.png) | ![Langfuse Trace](BookMyShowBE/docs/screenshots/tracing.png) | ![CI Green](BookMyShowBE/docs/screenshots/ci-check.png) |

---

## 1. Architecture Overview

```mermaid
flowchart TD
    Client["React / Vite Frontend"] -->|REST + JWT| Security["Spring Security Filter Chain"]
    Security --> AuthCtrl["AuthController /api/v1/auth"]
    Security --> CatalogCtrl["Movie / Show / Theatre Controllers"]
    Security --> BookingCtrl["BookingController /api/v1/bookings"]
    Security --> PaymentCtrl["PaymentController /api/v1/payments"]
    Security --> WaitlistCtrl["WaitlistController /api/v1/waitlist"]
    Security --> AiCtrl["AiAssistantController /api/v1/ai"]
    Security --> Actuator["Actuator /actuator/health"]

    subgraph BookingEngine["Core Booking & Payment Engine"]
        AuthCtrl --> AuthLimiter["AuthRateLimiterService"]
        BookingCtrl --> BookingSvc["BookingService"]
        PaymentCtrl --> BookingSvc
        WaitlistCtrl --> WaitlistSvc["SeatWaitlistService"]
        BookingSvc -->|Booking - Payment - Sorted ShowSeat| DB[("H2 Dev / Neon PostgreSQL + Flyway Prod")]
        BookingSvc -->|Cancel Release| WaitlistSvc
        BookingSvc --> RazorpaySvc["RazorpayService"]
        RazorpaySvc --> RzpGateway["Razorpay Gateway API"]
        RzpGateway -->|Webhook Raw HMAC SHA256| PaymentCtrl
    end

    subgraph ScheduledJobs["Scheduled Background Jobs"]
        ExpiryScheduler["BookingExpiryScheduler 60s"] --> BookingSvc
        BookingSvc -->|Per-booking REQUIRES_NEW| ExpiryWorker["BookingExpiryWorker"]
        ExpiryWorker --> DB
        ExpiryWorker -->|Expiry Release| WaitlistSvc
        RefundScheduler["RefundRetryScheduler 5m"] --> BookingSvc
        ShowRefresher["ProdShowRefresher Startup + 2 AM"] --> DB
    end

    subgraph AiEngine["Spring AI Assistant + Langfuse OTel"]
        AiCtrl --> AiLimiter["AiRateLimiterService"]
        AiLimiter --> AiSvc["AiAssistantService 60s Timeout, Virtual Threads"]
        AiSvc --> Memory["BoundedChatMemoryRepository LRU + 30m TTL"]
        AiSvc --> Tools["AiToolsService Read-Only Tools"]
        Tools --> DB
        AiSvc --> Gemini["Google Gemini Native SDK"]
        AiSvc -->|OTLP Traces| Langfuse["Langfuse Cloud Observability"]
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

- **Auth (`/api/v1/auth/register`, `/api/v1/auth/login`):**
  - Self-registration forces `ROLE_CUSTOMER` regardless of any `role` field in the payload; passwords require at least 8 characters and are BCrypt-hashed.
  - `AuthRateLimiterService` (backed by `SlidingWindowRateLimiter`) throttles brute-force login/registration attempts per IP and login email (`10` requests per `60s`, returning HTTP `429`).
  - Unauthenticated requests to protected endpoints receive HTTP `401` (`ApiError` JSON); authenticated requests lacking `ROLE_ADMIN` receive HTTP `403`.
- **Catalog (`GET /api/movies`, `GET /api/v1/theatres`, `GET /api/v1/shows`):**
  - `GET /api/movies` supports `?page=0&size=20` (`size` capped at `100`) and returns `X-Total-Count`.
  - Show listings fetch available seats via a single batch query (`findAvailableSeatsGroupedByShowId`) to avoid N+1 queries, hide past showtimes (`startsAt <= now`), and `CatalogService` normalizes `Bengaluru` -> `Bangalore`.
  - `BookingService` rejects booking or payment resumption for shows that have already started with HTTP `409 Conflict`.
- **Bookings (`GET /api/v1/bookings/me`, `GET /api/v1/bookings/{id}`, `POST /api/v1/bookings/{id}/cancel`):**
  - `GET /api/v1/bookings/me` supports `?page=0&size=20` (newest first, `size` capped at `100`), returning a plain JSON array and `X-Total-Count` header. `BookingResponse` includes `showStartsAt` and `expiresAt`.
  - Ownership enforced on all booking endpoints; cancellation locks `Booking`, rejects `EXPIRED`/`REFUND_FAILED` (`409`), is idempotent on `CANCELLED`, and keeps seats held (`REFUND_FAILED`) if a gateway refund fails.
- **Sold-Out Seat Sniper / Expiry Waitlist (`/api/v1/waitlist/shows/{showId}`, `/me`, `/{waitlistId}/acknowledge`, `DELETE /{waitlistId}`):**
  - Authenticated users can watch sold-out shows for `1–10` seats (`seat_waitlist` table in `V4__seat_waitlist.sql`).
  - Both `BookingExpiryWorker.expireSingleBooking` (10-min hold expiry) and `BookingService.cancel` call `SeatWaitlistService.notifyWaitlistForShow(...)` inside the seat-release transaction, transitioning matching `WAITING` entries (`desiredSeats <= availableSeats`) to `NOTIFIED`.
  - Frontend (`CatalogView` + `App`) provides **Notify Me** on sold-out shows, polls active watches, and surfaces a **Seats Freed Up!** banner with a 1-click **Book Now** action.
- **Frontend UX (`CatalogView`, `SeatPickerModal`):**
  - **Mobile Inline Showtimes:** On `< lg` viewports, selecting a movie expands its date selector and showtimes inline directly beneath that movie card (accordion style) instead of stacking at the bottom.
  - **Sweet-Spot Seat Highlighter & Auto-Picker:** `SeatPickerModal` scores seats by row comfort (middle-back preference, front-row neck-strain warning) and horizontal centering, highlighting **Sweet Spot** seats and offering a 1-click **Auto-Pick Best Seats** (`1–4` seats) action.
- **Payments (`/api/v1/payments/create-order`, `/resume/{bookingId}`, `/verify`, `/webhook`, `/refunds/retry`):**
  - Amounts are computed server-side using `BigDecimal` -> `longValueExact()` paise.
  - `/resume/{bookingId}` lets an authenticated owner retry payment on an active `PENDING_PAYMENT` hold under `Booking -> Payment` lock.
  - Mock shortcuts (`"sig_mock_dev"`, `pay_mock_*`, mock order fallback) are gated strictly behind `@Profile("dev")`.
- **Errors & Health:**
  - `ApiExceptionHandler` logs unexpected `Exception` stack traces with an 8-char correlation ID and returns HTTP `500` `"Internal server error (ref: <id>)"` without leaking internal messages.
  - Actuator exposes **only** `/actuator/health/**` (including `/actuator/health/liveness` and `/actuator/health/readiness`); liveness does not touch the database.

---

## 4. AI Assistant Design (Spring AI 1.1.0 + Google GenAI + Langfuse)

- **Foundation:** Uses `spring-ai-starter-model-google-genai` (`1.1.0`) with model configured via `AI_MODEL` (default `gemini-flash-latest` in `application.properties`; required with no default in `prod`). In production, `AiAssistantService` executes multi-turn tool calls via the native `com.google.genai.Client` SDK so Gemini `thoughtSignature` metadata is preserved verbatim across tool-calling rounds.
- **Prompt & Tool-Only Retrieval:** `AiAssistantService` passes a fixed `SYSTEM_PROMPT` (no database catalog or booking dump in the prompt). Data is retrieved on demand only through read-only methods in `AiToolsService` (`@Transactional(readOnly = true)`):
  1. `findMovies(genre, language, city)`
  2. `getShowsByCityAndDate(city, date)` (uses batch seat lookup and `Bengaluru` -> `Bangalore` normalization)
  3. `checkSeatAvailability(showId)` (includes `recommendedSweetSpotSeats` from `SeatRecommendationService`)
  4. `planBestSeatsAndBudget(city, date, seatCount, maxTotalBudget, movieTitle, afterHour)` (ranks active shows and adjacent sweet-spot seats within budget using `SeatRecommendationService`)
  5. `getMyBookings` (zero LLM-supplied parameters; queries `BookingRepository` strictly using the authenticated JWT `Customer` ID and strips internal database IDs such as `id`, `showId`, and `customerId`)
- **Langfuse OpenTelemetry Tracing & Telemetry:**
  - `LangfuseConfig` initializes an OpenTelemetry `SdkTracerProvider` + `OtlpHttpSpanExporter` targeting `${LANGFUSE_BASE_URL}/api/public/otel/v1/traces` using HTTP Basic auth (`LANGFUSE_PUBLIC_KEY:LANGFUSE_SECRET_KEY`) when keys are configured, and falls back to `OpenTelemetry.noop()` in tests.
  - **What Langfuse records:** Each chat turn emits a root `AGENT` span (`cinepass-ai-chat`), interleaved per-round `GENERATION` spans (`generate-response`), and sibling `TOOL` spans (`findMovies`, `getShowsByCityAndDate`, `checkSeatAvailability`, `planBestSeatsAndBudget`, `getMyBookings`), carrying `langfuse.user.id` (numeric ID only), `langfuse.session.id`, `gen_ai.request.model` / `gen_ai.response.model`, `gen_ai.usage.*` token counts, input character length (`langfuse.metadata.input_chars`), and error status.
  - **Privacy / Content Capture (`LANGFUSE_CAPTURE_CONTENT`):** User message text, assistant replies, and tool arguments/outputs are **not sent to Langfuse by default** (`langfuse.capture-content=false`). Set `LANGFUSE_CAPTURE_CONTENT=true` only when you explicitly want prompt/completion/tool payloads recorded in traces.
  - `AiAssistantService` also logs structured SLF4J telemetry (`latencyMs`, `toolCalls`, `promptTokens`, `completionTokens`, `totalTokens`, `fallback`) on every turn.
- **Guardrails & Memory:**
  - User input is truncated to `ai.assistant.max-input-chars` (`1000`).
  - `BoundedChatMemoryRepository` isolates memory by `userId + ":" + sessionId`, keeping up to 20 messages per conversation, 1,000 conversations max (LRU), and 30-minute TTL.
  - `AiRateLimiterService` enforces 10 requests per 60 seconds per user ID (max 1,000 tracked users, 30-minute TTL), returning HTTP `429`.
  - Requests run on Java 21 virtual threads with `ai.assistant.timeout-seconds=60` in `application.properties`. Upstream failures/timeouts return a generic fallback (`fallback=true`) without leaking raw exceptions or keys.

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
| `LANGFUSE_PUBLIC_KEY` | No | *(disabled if unset)* | Langfuse project public key (`pk-lf-...`) for OTLP tracing |
| `LANGFUSE_SECRET_KEY` | No | *(disabled if unset)* | Langfuse project secret key (`sk-lf-...`) for OTLP tracing |
| `LANGFUSE_BASE_URL` | No | `https://cloud.langfuse.com` | Langfuse host (`https://cloud.langfuse.com` EU or `https://us.cloud.langfuse.com` US) |
| `LANGFUSE_CAPTURE_CONTENT` | No | `false` | When `true`, includes user prompt/reply/tool payloads in Langfuse spans (off by default) |
| `CORS_ALLOWED_ORIGINS` | **Yes** | `http://localhost:5173` | Comma-separated allowed frontend origins |
| `ADMIN_EMAIL` | No | *(skipped if unset)* | Optional `prod` admin bootstrap email (`ProdAdminInitializer`) |
| `ADMIN_PASSWORD` | No | *(skipped if unset)* | Optional `prod` admin bootstrap password |
| `PORT` | No | `8080` | HTTP server port |
| `VITE_API_BASE_URL` *(frontend)* | **Yes** | `http://localhost:8080` | Backend base URL for Vite frontend |
| `VITE_RAZORPAY_KEY_ID` *(frontend)* | **Yes** | `rzp_test_YOUR_KEY_HERE` | Public Razorpay key ID for Checkout modal |
| `VITE_DEMO_EMAIL` *(frontend)* | No | *(hidden if unset)* | Optional demo email for quick-fill button |
| `VITE_DEMO_PASSWORD` *(frontend)* | No | *(hidden if unset)* | Optional demo password for quick-fill button |

---

## 6. How to Run & Test

### Local Development (`dev` profile, H2)
```powershell
cd BookMyShowBE
.\mvnw.cmd spring-boot:run "-Dspring-boot.run.profiles=dev"
```
H2 Console is enabled only in `dev`: `http://localhost:8080/h2-console`.

### Running Tests
```powershell
cd BookMyShowBE
.\mvnw.cmd test
```
Automated test suite (**61 tests** across `BookMyShowBeApplicationTests`, `AiAssistantTests`, `AiEvalTests`, `AuthRateLimiterTests`, `PaymentAndBookingTests`, `SeatWaitlistTests`, and `SeatRecommendationTests`):
- **Concurrency & Locking:** 10-thread simultaneous booking contention (`testConcurrentBuyersOnlyOneGetsSeat`), 2-thread `expireSingleBooking` vs `verifyAndConfirmPayment` race (`testConcurrentExpiryVsVerifyExactlyOneWinner`), and confirmed booking skipped by expiry.
- **Waitlist & Seat Recommendation:** `SeatWaitlistTests` (4 tests: `cancel` & expiry worker notifications, seat-count threshold filtering, auth & cross-user isolation) and `SeatRecommendationTests` (3 tests: middle-back center preference, non-adjacent fallback, and `planBestSeatsAndBudget` budget/movie/time filtering).
- **Payments & Security:** Signature rejection without state mutation, webhook raw HMAC + idempotency, late-payment auto-refund, refund retry idempotency (`amount_refunded`), `sig_mock_dev` rejected outside `dev`, `NEEDS_REVIEW` persistence on `/verify`, `/resume/{bookingId}` ownership & status checks, `401` on missing token, `403` on non-admin routes, booking ownership/IDOR isolation, login/register `429` rate limiting (`AuthRateLimiterTests`), and generic `500` correlation-ID error handling.
- **Data & AI:** Batch seat query equivalence, `/bookings/me` and `/api/movies` pagination + max size cap (`100`), `13` `AiAssistantTests` using a mocked `ChatModel` (including Spring AI `ToolCallingManager` round-trip execution against H2, auth `401`, session memory isolation, 4 read-only `@Tool` registrations + strictly caller-scoped `getMyBookingsForUser`, input truncation & system prompt guard, rate limit `429`, error/timeout generic fallback, bounded memory/rate-limiter eviction, and prompt hygiene), plus `AiEvalTests` running a **16-case JSON eval dataset** (`ai-eval-dataset.json`).

---

## 7. Known Limitations

1. **In-Memory Chat Memory & Rate Limiters:** `BoundedChatMemoryRepository`, `AiRateLimiterService`, and `AuthRateLimiterService` store state in local JVM heap; horizontal scaling across multiple instances would require backing them with Redis.
2. **Clustered Scheduled Jobs:** `BookingExpiryScheduler`, `RefundRetryScheduler`, and `ProdShowRefresher` use Spring `@Scheduled` without distributed locking (e.g., ShedLock); scaling beyond 1 instance would run sweeps on every instance.
3. **Manual `NEEDS_REVIEW` Resolution:** Amount/currency mismatches quarantine payments in `NEEDS_REVIEW` and log errors, but require manual inspection/settlement in Razorpay Dashboard.
4. **Razorpay Test Mode Only:** Payment integration is configured for Razorpay Test Mode (`rzp_test_*`).
5. **Free-Tier Cold Starts & Neon Scale-to-Zero:** Render's free tier spins down idle containers (first load can take ~1 minute), and Neon's free tier suspends compute after 5 minutes of inactivity.
6. **AI Test & Docker Verification Scope:** The production native Google GenAI path (`callNativeGeminiWithTools` using `com.google.genai.Client`) is **not covered by automated tests** (`AiAssistantTests` mocks `ChatModel` and exercises the Spring AI `ChatClient` branch). `AiEvalTests` is a **deterministic** tool and guardrail evaluation suite against `ai-eval-dataset.json`, not a live-LLM judge. `Dockerfile` and `docker-compose.yml` were written without local Docker execution.

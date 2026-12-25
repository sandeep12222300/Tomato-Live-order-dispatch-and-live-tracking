# Tomato Live

Production-oriented food delivery backend built as a **modular monolith** following **Clean Architecture** and **SOLID** principles.

Implemented modules include authentication & RBAC, order management with idempotency & state machine, HMAC-verified payment webhooks, Redis GEO rider location ingestion, concurrent-safe async dispatch (transactional outbox → Redis Streams), real-time SSE tracking with Redis Pub/Sub & ETA estimation, and grounded AI customer support.

## Tech Stack

- **Java 21** (records, immutable domain models)
- **Spring Boot 3.3.0** (Web, Validation, Security, Data JPA, Data Redis, Actuator)
- **Maven** (14-module reactor)
- **PostgreSQL 16** (Flyway V1–V6, pessimistic row locks, partial unique indexes)
- **Redis 7** (GEO + ZSET Lua scripts, Streams consumer groups + DLQ, Pub/Sub)
- **SpringDoc OpenAPI 2.5** (Swagger UI at `/docs`)
- **Observability:** Structured JSON stdout logging, `X-Request-Id` correlation IDs, Actuator health/liveness/readiness & Micrometer dispatch metrics
- **Quality & CI:** Checkstyle, JaCoCo, Testcontainers `1.21.4` (real PostgreSQL 16 + Redis 7), GitHub Actions CI, Node.js HTTP load simulator
- **Containers:** Multi-stage non-root layered JAR Dockerfile + Docker Compose

## Project Structure

```text
TomatoLive/
├── common/          # Framework-free shared domain primitives & exceptions
├── infrastructure/  # Shared JPA, Flyway migrations (V1–V6), and Redis config
├── auth/            # Registration/login, BCrypt, JWT adapter, RBAC SecurityConfig
├── customer/        # Customer domain module
├── restaurant/      # Restaurant domain module
├── rider/           # Rider profile & capacity domain module
├── order/           # Order lifecycle, state machine, pricing, idempotency
├── payment/         # HMAC-SHA256 webhook verifier, PaymentProvider, deduplication
├── dispatch/        # Offers, assignments, RiderSelectionStrategy
├── tracking/        # Redis GEO location ingestion, ETA calculator, SSE events
├── support/         # Grounded AI support ports, tool allowlist registry, DelayCategory
├── admin/           # Platform administration module
├── app/             # Spring Boot assembly, cross-module orchestration, REST APIs, eval hook
├── perf/            # Real-HTTP load simulator (separate from unit tests)
├── checkstyle/      # Shared Checkstyle ruleset
├── docs/            # Architecture ADRs, QA/performance report, deployment verification report
├── .github/workflows/ci.yml
├── Dockerfile
└── docker-compose.yml
```

## Configuration & Environment Variables

No credentials or secrets are hardcoded. Copy `.env.example` to `.env` before running locally or via Docker Compose (never commit `.env`):

```bash
cp .env.example .env
```

| Variable | Required | Default | Purpose |
| --- | --- | --- | --- |
| `POSTGRES_DB` | No | `tomatolive` | Database name |
| `POSTGRES_USER` / `DB_USERNAME` | Yes | — | Database username |
| `POSTGRES_PASSWORD` / `DB_PASSWORD` | Yes | — | Database password |
| `POSTGRES_PORT` | No | `5432` | Exposed PostgreSQL port |
| `REDIS_HOST` / `REDIS_PORT` | No | `localhost` / `6379` | Redis connection |
| `REDIS_PASSWORD` | No | *(empty)* | Optional Redis auth password |
| `JWT_SECRET` | Yes | — | HMAC-SHA256 JWT secret (min 32 chars) |
| `JWT_TTL_SECONDS` | No | `86400` | JWT TTL in seconds |
| `WEBHOOK_SECRET` | Yes | — | HMAC-SHA256 webhook secret (**evaluation deployment:** `whsec_aiopen_r2_test`) |
| `WEBHOOK_TOLERANCE_SECONDS` | No | `300` | Replay timestamp tolerance window |
| `EVAL_ACTORS_ENABLED` | No | `false` | Enables `POST /api/eval/actors` **only** when `true` (keep `false` in prod) |
| `AI_API_ENDPOINT` / `AI_API_KEY` | No | *(empty)* | Optional OpenAI-compatible support LLM endpoint & key |
| `AI_MODEL` / `AI_TIMEOUT_MS` | No | `gpt-4o-mini` / `5000` | Support LLM model & timeout |
| `APP_PORT` / `SERVER_PORT` | No | `8080` | HTTP server port |

## Local Development & Deployment Instructions

### 1. Build, Checkstyle, Unit & Testcontainers Integration Tests

Requires JDK 21, Maven 3.9+, and Docker (for Testcontainers PostgreSQL 16 & Redis 7):

```bash
mvn -B -pl app -am verify
```

### 2. Deploy Locally with Docker Compose

```bash
cp .env.example .env
# Edit .env with strong JWT_SECRET, DB password, and WEBHOOK_SECRET.
# For external technical evaluation, set:
#   WEBHOOK_SECRET=whsec_aiopen_r2_test
#   EVAL_ACTORS_ENABLED=true
docker compose up -d --build --wait
docker compose ps
```

Production characteristics:
- Multi-stage Dockerfile (`maven:3.9.9-eclipse-temurin-21-alpine` → `eclipse-temurin:21-jre-alpine`), Spring Boot 3.3 layered JAR (`-Djarmode=tools`), non-root user `tomatolive`.
- Container JVM sizing: `-XX:+UseContainerSupport -XX:MaxRAMPercentage=75.0`.
- Graceful shutdown: `server.shutdown: graceful`, `timeout-per-shutdown-phase: 30s`, Compose `init: true`, `stop_grace_period: 35s`.
- Health checks: `/actuator/health`, `/actuator/health/liveness`, `/actuator/health/readiness` (verifying PostgreSQL + Redis).
- Correlation IDs: `X-Request-Id` (or `X-Correlation-Id`) accepted/generated, stored in SLF4J MDC, echoed on every response, included in JSON logs and RFC 9457 error bodies.

### 3. Run the Separate Load Simulator

```bash
node perf/load-simulator.mjs --base-url http://localhost:8080 --riders 100 --orders 200 --output perf/baseline-200.json
node perf/load-simulator.mjs --base-url http://localhost:8080 --riders 100 --orders 300 --output perf/stress-300.json
```

### 4. Verify Documentation & Health

- **Swagger UI:** `http://localhost:8080/docs`
- **OpenAPI JSON:** `http://localhost:8080/v3/api-docs`
- **Health:** `http://localhost:8080/actuator/health`
- **Metrics (authenticated):** `http://localhost:8080/actuator/metrics`

## Mandatory API Examples

### Authentication (`POST /api/v1/auth/register` & `/api/v1/auth/login`)

```bash
curl -s -X POST http://localhost:8080/api/v1/auth/register \
  -H "Content-Type: application/json" \
  -d '{"email":"cust@example.com","password":"StrongPass1!","role":"CUSTOMER"}'

curl -s -X POST http://localhost:8080/api/v1/auth/login \
  -H "Content-Type: application/json" \
  -d '{"email":"cust@example.com","password":"StrongPass1!"}'
```

### Onboarding (`POST /api/customers`, `/api/restaurants`, `/api/riders`)

```bash
curl -s -X POST http://localhost:8080/api/customers \
  -H "Authorization: Bearer $CUST_TOKEN" -H "Content-Type: application/json" \
  -d '{"fullName":"Asha Rao","phoneNumber":"9100000001","defaultDeliveryAddress":"12 Indiranagar"}'

curl -s -X POST http://localhost:8080/api/restaurants \
  -H "Authorization: Bearer $REST_TOKEN" -H "Content-Type: application/json" \
  -d '{"name":"Tomato Kitchen","address":"MG Road","phoneNumber":"9200000001","latitude":12.9716,"longitude":77.5946,"open":true}'

curl -s -X POST http://localhost:8080/api/riders \
  -H "Authorization: Bearer $RIDER_TOKEN" -H "Content-Type: application/json" \
  -d '{"fullName":"Vikram","phoneNumber":"9300000001","maxCapacity":2}'
```

### Orders (`POST /api/orders`, `POST /api/orders/{id}/status`, `GET /api/orders/{id}`)

Response always includes `id`, `status`, and server-calculated `total`:

```bash
curl -s -X POST http://localhost:8080/api/orders \
  -H "Authorization: Bearer $CUST_TOKEN" \
  -H "Idempotency-Key: idem-001" \
  -H "Content-Type: application/json" \
  -d '{"restaurantId":"'$REST_ID'","deliveryAddress":"12 MG Road","currency":"INR","items":[{"menuItemId":"m-1","name":"Dosa","quantity":2,"unitPrice":150}]}'

curl -s -X POST http://localhost:8080/api/orders/$ORDER_ID/status \
  -H "Authorization: Bearer $REST_TOKEN" \
  -H "Content-Type: application/json" \
  -d '{"status":"ACCEPTED"}'

curl -s http://localhost:8080/api/orders/$ORDER_ID \
  -H "Authorization: Bearer $CUST_TOKEN"
```

### Payment Webhook (`POST /api/payments/webhook`)

`X-Signature: t=<unix_seconds>,v1=<hex_hmac_sha256(t + "." + raw_body, WEBHOOK_SECRET)>`

```bash
TS=$(date +%s)
BODY='{"id":"evt_101","type":"payment.succeeded","data":{"order_id":"'$ORDER_ID'","amount":345.00}}'
SIG=$(printf '%s.%s' "$TS" "$BODY" | openssl dgst -sha256 -hmac "$WEBHOOK_SECRET" -hex | awk '{print $2}')

curl -s -X POST http://localhost:8080/api/payments/webhook \
  -H "Content-Type: application/json" \
  -H "X-Signature: t=$TS,v1=$SIG" \
  -d "$BODY"
```

### Rider Location (`POST /api/riders/{id}/location`)

```bash
curl -s -X POST http://localhost:8080/api/riders/$RIDER_ID/location \
  -H "Authorization: Bearer $RIDER_TOKEN" \
  -H "Content-Type: application/json" \
  -d '{"latitude":12.9718,"longitude":77.5948}'
```

### Dispatch Offers (`GET /api/riders/{id}/offers`, `POST /api/riders/{id}/offers/{offerId}/accept`)

```bash
curl -s http://localhost:8080/api/riders/$RIDER_ID/offers \
  -H "Authorization: Bearer $RIDER_TOKEN"
# -> {"offers": [{"offer_id": "...", "order_id": "...", "status": "PENDING", ...}]}

curl -s -X POST http://localhost:8080/api/riders/$RIDER_ID/offers/$OFFER_ID/accept \
  -H "Authorization: Bearer $RIDER_TOKEN"
```

### Real-Time SSE Tracking (`GET /api/orders/{id}/track`)

```bash
curl -N http://localhost:8080/api/orders/$ORDER_ID/track \
  -H "Authorization: Bearer $CUST_TOKEN" \
  -H "Accept: text/event-stream"
```

### Grounded AI Support (`POST /api/support/ask`)

```bash
curl -s -X POST http://localhost:8080/api/support/ask \
  -H "Authorization: Bearer $CUST_TOKEN" \
  -H "Content-Type: application/json" \
  -d '{"orderId":"'$ORDER_ID'","question":"Why is my order late?"}'
```

### Evaluation Hook (`POST /api/eval/actors` — flag-gated, disabled in production)

Only registered when `EVAL_ACTORS_ENABLED=true`:

```bash
curl -s -X POST http://localhost:8080/api/eval/actors \
  -H "Content-Type: application/json" \
  -d '{"riders":3,"restaurants":1,"customers":1,"near":{"lat":12.9716,"lng":77.5946},"rider_capacity":2}'
# -> {"riders":[{"id":"...","token":"...","capacity":2}],"restaurants":[{"id":"...","token":"..."}],"customers":[{"id":"...","token":"..."}]}
```

## Entity-Relationship Diagram

Schema managed by Flyway (`V1`–`V6` in `infrastructure/src/main/resources/db/migration/`). Monetary columns use `NUMERIC(12, 2)`, timestamps use UTC `TIMESTAMPTZ`, GPS history is stored exclusively in Redis, and financial/order foreign keys use `ON DELETE RESTRICT`.

```mermaid
erDiagram
    USERS ||--o| CUSTOMERS : "has profile"
    USERS ||--o| RIDERS : "has profile"
    USERS ||--o{ RESTAURANTS : "owns"
    USERS ||--o{ ORDER_EVENTS : "acts on"

    CUSTOMERS ||--o{ ORDERS : "places"
    RESTAURANTS ||--o{ ORDERS : "receives"

    ORDERS ||--|{ ORDER_ITEMS : "contains"
    ORDERS ||--o{ ORDER_EVENTS : "records"
    ORDERS ||--o{ PAYMENTS : "paid by"
    ORDERS ||--o{ DISPATCH_OFFERS : "offered via"
    ORDERS ||--o{ RIDER_ASSIGNMENTS : "assigned via"

    RIDERS ||--o{ DISPATCH_OFFERS : "receives"
    RIDERS ||--o{ RIDER_ASSIGNMENTS : "fulfills"
    DISPATCH_OFFERS ||--o| RIDER_ASSIGNMENTS : "accepted as"
```

## Documentation & Reports

- [Architecture & ADRs](docs/ARCHITECTURE.md)
- [QA & Performance Test Report](docs/QA_PERFORMANCE_REPORT.md)
- [Deployment Verification Report](docs/DEPLOYMENT_VERIFICATION_REPORT.md)

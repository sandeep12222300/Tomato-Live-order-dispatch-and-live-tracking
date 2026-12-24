# Tomato Live

Production-oriented food delivery backend built as a **modular monolith** following **Clean Architecture** and **SOLID** principles.

> **Status:** Foundation only — no business logic is implemented yet.

## Tech Stack

- **Java 21** (records, immutable domain models)
- **Spring Boot 3.3.0** (Web, Validation, Security, Data JPA, Data Redis, Actuator)
- **Maven** (multi-module build)
- **PostgreSQL 16** (with Flyway migrations)
- **Redis 7** (Lettuce client with connection pooling)
- **SpringDoc OpenAPI 2.5** (Swagger UI served at `/docs`)
- **Checkstyle** (enforced during `validate`)
- **JaCoCo** (coverage reports generated during `verify`)
- **Docker & Docker Compose**

## Project Structure

```text
TomatoLive/
├── common/          # Framework-free shared domain primitives & exceptions
├── infrastructure/  # Shared JPA, Flyway, and Redis configuration
├── auth/            # Authentication, JWT adapter, and Spring Security config
├── customer/        # Customer domain module
├── restaurant/      # Restaurant & menu domain module
├── rider/           # Rider profile & availability domain module
├── order/           # Order lifecycle domain module
├── payment/         # Payment processing domain module
├── dispatch/        # Rider assignment & dispatch module
├── tracking/        # Real-time rider location tracking (Redis-backed port)
├── support/         # Customer support ticket module
├── admin/           # Platform administration & reporting module
├── app/             # Spring Boot assembly, global error handler, OpenAPI, config
├── checkstyle/      # Shared Checkstyle ruleset
├── docs/            # Architecture documentation and ADRs
├── Dockerfile       # Multi-stage layered JAR container image
└── docker-compose.yml
```

Each domain module organizes code by Clean Architecture layers (only created when populated — no empty packages or placeholder classes):

- `domain` — pure Java models, value objects, and domain exceptions (zero Spring/infrastructure imports)
- `application` — outbound ports and future use cases
- `infrastructure` — persistence, caching, security, and external adapters
- `presentation` — REST controllers and request/response DTO records

## Configuration & Environment Variables

No credentials or secrets are hardcoded in `application.yml` or `docker-compose.yml`. Copy `.env.example` to `.env` before running locally or via Docker Compose:

```bash
cp .env.example .env
# Edit .env with your local values (never commit .env)
```

| Variable | Required | Default | Purpose |
| --- | --- | --- | --- |
| `DB_URL` | No | `jdbc:postgresql://localhost:5432/tomatolive` | PostgreSQL JDBC URL |
| `DB_USERNAME` / `POSTGRES_USER` | Yes | — | Database username |
| `DB_PASSWORD` / `POSTGRES_PASSWORD` | Yes | — | Database password |
| `POSTGRES_DB` | No | `tomatolive` | Database name (Compose) |
| `POSTGRES_PORT` | No | `5432` | Exposed PostgreSQL port |
| `REDIS_HOST` | No | `localhost` | Redis host |
| `REDIS_PORT` | No | `6379` | Redis port |
| `REDIS_PASSWORD` | No | *(empty)* | Optional Redis password |
| `JWT_SECRET` | Yes | — | HMAC-SHA256 signing key (min 32 chars) |
| `JWT_TTL_SECONDS` | No | `86400` | JWT expiration time in seconds |
| `SERVER_PORT` / `APP_PORT` | No | `8080` | HTTP server port |

## Local Development

### 1. Build, Checkstyle, Tests, and JaCoCo

```bash
mvn clean verify
```

- Checkstyle runs automatically in the `validate` phase across main and test sources.
- JaCoCo reports are written to `<module>/target/site/jacoco/index.html`.

### 2. Run with Docker Compose

```bash
cp .env.example .env
docker compose up --build -d
docker compose ps
```

### 3. Verify Endpoints

- **Health Check (Actuator):** `http://localhost:8080/actuator/health`
- **Liveness / Readiness Probes:** `/actuator/health/liveness`, `/actuator/health/readiness`
- **Info / Metrics:** `/actuator/info`, `/actuator/metrics`
- **OpenAPI / Swagger UI:** `http://localhost:8080/docs`
- **OpenAPI JSON:** `http://localhost:8080/v3/api-docs`

## Entity-Relationship Diagram

Schema managed by Flyway in [V1__init_schema.sql](infrastructure/src/main/resources/db/migration/V1__init_schema.sql) and [V2__domain_schema.sql](infrastructure/src/main/resources/db/migration/V2__domain_schema.sql). All monetary amounts use `NUMERIC(12, 2)` / `BigDecimal`, timestamps use UTC `TIMESTAMPTZ`, GPS history is never stored on `orders`, and financial/order foreign keys use `ON DELETE RESTRICT`.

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

    USERS {
        uuid id PK
        varchar email UK
        varchar password_hash
        varchar role
        boolean active
        timestamptz created_at
        timestamptz updated_at
    }
    CUSTOMERS {
        uuid id PK
        uuid user_id FK "UK"
        varchar full_name
        varchar phone_number UK
        varchar default_delivery_address
        timestamptz created_at
        timestamptz updated_at
    }
    RESTAURANTS {
        uuid id PK
        uuid owner_user_id FK
        varchar name
        varchar address
        varchar phone_number
        boolean is_open
        timestamptz created_at
        timestamptz updated_at
    }
    RIDERS {
        uuid id PK
        uuid user_id FK "UK"
        varchar full_name
        varchar phone_number UK
        varchar status
        int max_capacity "CHECK > 0"
        int active_order_count "CHECK 0..max_capacity"
        timestamptz created_at
        timestamptz updated_at
    }
    ORDERS {
        uuid id PK
        uuid customer_id FK
        uuid restaurant_id FK
        varchar status
        varchar delivery_address
        varchar currency
        numeric subtotal_amount
        numeric delivery_fee
        numeric tax_amount
        numeric total_amount
        timestamptz placed_at
        timestamptz created_at
        timestamptz updated_at
    }
    ORDER_ITEMS {
        uuid id PK
        uuid order_id FK
        varchar menu_item_id
        varchar name
        int quantity "CHECK > 0"
        numeric unit_price
        numeric line_total
        timestamptz created_at
    }
    ORDER_EVENTS {
        uuid id PK
        uuid order_id FK
        varchar from_status
        varchar to_status
        uuid actor_user_id FK
        varchar reason
        jsonb payload
        timestamptz occurred_at
    }
    PAYMENTS {
        uuid id PK
        uuid order_id FK
        numeric amount "CHECK > 0"
        varchar currency
        varchar status
        varchar method
        varchar provider_reference UK
        varchar idempotency_key UK
        timestamptz initiated_at
        timestamptz created_at
        timestamptz updated_at
    }
    PROCESSED_WEBHOOKS {
        uuid id PK
        varchar provider "UK(provider, external_event_id)"
        varchar external_event_id
        varchar event_type
        varchar payload_hash
        timestamptz processed_at
    }
    DISPATCH_OFFERS {
        uuid id PK
        uuid order_id FK "UK(order_id, rider_id)"
        uuid rider_id FK
        varchar status
        timestamptz offered_at
        timestamptz expires_at
        timestamptz responded_at
        timestamptz created_at
        timestamptz updated_at
    }
    RIDER_ASSIGNMENTS {
        uuid id PK
        uuid order_id FK "partial UK active"
        uuid rider_id FK
        uuid offer_id FK
        varchar status
        timestamptz assigned_at
        timestamptz picked_up_at
        timestamptz completed_at
        timestamptz created_at
        timestamptz updated_at
    }
    IDEMPOTENCY_KEYS {
        uuid id PK
        varchar scope "UK(scope, key_value)"
        varchar key_value
        varchar request_hash
        int response_status
        text response_body
        timestamptz created_at
        timestamptz expires_at
    }
    OUTBOX_EVENTS {
        uuid id PK
        varchar aggregate_type
        uuid aggregate_id
        varchar event_type
        jsonb payload
        varchar status
        int retry_count
        timestamptz created_at
        timestamptz published_at
    }
```

### Key Constraints & Indexes

- **One active assignment per order:** partial unique index `uq_rider_assignments_one_active_per_order` on `rider_assignments (order_id) WHERE status IN ('ACTIVE', 'PICKED_UP')`.
- **No duplicate offers per order & rider:** `UNIQUE (order_id, rider_id)` on `dispatch_offers`.
- **Rider capacity:** `CHECK (max_capacity > 0)` and `CHECK (active_order_count >= 0 AND active_order_count <= max_capacity)`.
- **Performance indexes:** `idx_orders_customer_placed_at`, `idx_orders_restaurant_status_placed_at`, `idx_orders_status`, `idx_rider_assignments_active_rider`, `idx_dispatch_offers_pending_expiry`, and `idx_outbox_events_unpublished`.

## Documentation

See [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) for architecture diagrams, dependency rules, and Architecture Decision Records (ADRs).

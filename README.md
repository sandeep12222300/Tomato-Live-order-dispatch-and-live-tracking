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

## Documentation

See [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) for architecture diagrams, dependency rules, and Architecture Decision Records (ADRs).

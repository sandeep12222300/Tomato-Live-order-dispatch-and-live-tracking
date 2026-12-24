# Tomato Live — Architecture & Decisions

This document captures the structural design and Architecture Decision Records (ADRs) for the Tomato Live backend foundation.

## System Overview

```mermaid
flowchart TD
    app["app (Assembly, Config, Global Error Handler, OpenAPI)"]
    infra["infrastructure (JPA, Flyway, Redis)"]
    common["common (Pure Java Domain Primitives & Exceptions)"]

    auth["auth"]
    customer["customer"]
    restaurant["restaurant"]
    rider["rider"]
    order["order"]
    payment["payment"]
    dispatch["dispatch"]
    tracking["tracking"]
    support["support"]
    admin["admin"]

    app --> auth
    app --> customer
    app --> restaurant
    app --> rider
    app --> order
    app --> payment
    app --> dispatch
    app --> tracking
    app --> support
    app --> admin
    app --> infra
    app --> common

    infra --> common
    auth --> common
    customer --> common
    restaurant --> common
    rider --> common
    order --> common
    payment --> common
    dispatch --> common
    tracking --> common
    support --> common
    admin --> common
```

### Layering Within Each Module

```mermaid
flowchart LR
    presentation["presentation (REST Controllers, Record DTOs)"] --> application["application (Use Cases, Outbound Ports)"]
    infrastructure["infrastructure (DB, Redis, Security Adapters)"] --> application
    application --> domain["domain (Pure Java Models, Value Objects, Exceptions)"]
```

- `domain` and `application` packages never import Spring, Jakarta Servlet, JPA, or Redis classes.
- Empty packages and placeholder classes are intentionally omitted until a module needs them.

---

## Architecture Decision Records (ADRs)

### ADR-001: Modular Monolith via Multi-Module Maven

- **Status:** Accepted
- **Context:** A food delivery platform has many cohesive bounded contexts (`auth`, `customer`, `restaurant`, `rider`, `order`, `payment`, `dispatch`, `tracking`, `support`, `admin`), but starting with distributed microservices adds operational overhead, network latency, and premature complexity.
- **Decision:** Structure Tomato Live as a multi-module Maven modular monolith with 12 domain/shared modules plus an `app` assembly module. Modules communicate via explicit contracts rather than shared database tables or ad-hoc imports.
- **Consequences:** Enforces compile-time module boundaries, enables fast local development and single-artifact deployment, and keeps future service extraction straightforward.

### ADR-002: Clean Architecture & Pure Domain Layer

- **Status:** Accepted
- **Context:** Coupling domain logic to Spring annotations, JPA entities, or Redis APIs makes core business rules harder to test and evolve.
- **Decision:** Separate each module into `domain`, `application`, `infrastructure`, and `presentation` packages. `common` has zero framework dependencies (test scope only). Outbound dependencies are defined as interfaces (ports) in `application.port` (e.g., `TokenPort`, `RiderLocationCache`, `*Repository`).
- **Consequences:** Domain and application unit tests run without starting a Spring context. Framework-specific adapters stay isolated in `infrastructure`.

### ADR-003: Constructor Injection Exclusively

- **Status:** Accepted
- **Context:** Field injection (`@Autowired` on fields) hides dependencies, prevents `final` fields, and complicates unit testing.
- **Decision:** Use constructor injection everywhere. No field injection is allowed.
- **Consequences:** Mandatory dependencies are explicit at construction time, classes remain immutable after creation, and dependencies can be passed directly in plain unit tests.

### ADR-004: Java 21 Records for Value Objects and Immutable DTOs

- **Status:** Accepted
- **Context:** Boilerplate getters, `equals`, `hashCode`, and `toString` obscure intent and invite mutability bugs.
- **Decision:** Use Java `record` types for immutable DTOs and value objects (`EntityId`, `OrderItem`, `RiderLocation`, `PlatformStats`, `TokenRequest`, `TokenResponse`), validating invariants in compact constructors. Unused Lombok dependencies were removed from the root POM.
- **Consequences:** Concise, immutable data carriers with value-based equality and zero annotation-processor magic.

### ADR-005: Dependency Isolation Per Module

- **Status:** Accepted
- **Context:** Inheriting `spring-boot-starter-validation` or pulling the full `springdoc-openapi-starter-webmvc-ui` into domain modules blurs module boundaries and increases classpath bloat.
- **Decision:** Inherit only test dependencies in the root POM. Domain modules declare only what they need: `common`, `spring-boot-starter-web` (for presentation controllers), and the lightweight `swagger-annotations-jakarta` artifact for OpenAPI metadata. Only `app` pulls `springdoc-openapi-starter-webmvc-ui` and `spring-boot-starter-actuator`. Only `auth` pulls `spring-boot-starter-security` and `jjwt`; `admin` declares `spring-security-core` solely for `@PreAuthorize`.
- **Consequences:** Cleaner dependency graph and faster, stricter compilation.

### ADR-006: Externalized Configuration & Zero Hardcoded Secrets

- **Status:** Accepted
- **Context:** Hardcoded database passwords or JWT signing keys in `application.yml` or `docker-compose.yml` create security risks and accidental production reuse.
- **Decision:** Require `DB_USERNAME`, `DB_PASSWORD`, and `JWT_SECRET` via environment variables with no hardcoded defaults in `application.yml` or `docker-compose.yml`. Provide `.env.example` with non-sensitive placeholders and keep `.env` in `.gitignore` and `.dockerignore`.
- **Consequences:** Services fail fast when critical credentials are absent; secrets never enter version control or Docker image layers.

### ADR-007: RFC 9457 Problem Details & Global Exception Handling

- **Status:** Accepted
- **Context:** Inconsistent error JSON shapes make API clients brittle, and unhandled Spring Security `AccessDeniedException` can accidentally return HTTP 500 via a catch-all handler.
- **Decision:** Centralize exception translation in `GlobalExceptionHandler` (`@RestControllerAdvice`) returning Spring's RFC 9457 `ProblemDetail`. Explicitly handle domain exceptions (`ResourceNotFoundException` → 404, `DomainRuleViolationException` → 422, domain `AccessDeniedException` → 403), Spring Security `AccessDeniedException` → 403, `IllegalArgumentException` → 400, `MethodArgumentNotValidException` → 400, and unexpected `Exception` → 500 (logged with SLF4J, generic client message). Set `server.error.include-message: never` and `include-binding-errors: never`.
- **Consequences:** Consistent, secure error contract across all modules without leaking stack traces or internals.

### ADR-008: Stateless JWT Security Foundation

- **Status:** Accepted
- **Context:** REST APIs serving mobile, web, and courier clients benefit from stateless authentication.
- **Decision:** Configure Spring Security with `SessionCreationPolicy.STATELESS`, disabled CSRF (non-browser Bearer API), BCrypt `PasswordEncoder`, and a `JwtAuthenticationFilter` backed by `TokenPort` / `JwtTokenAdapter` (JJWT 0.12.5, HMAC-SHA256). Explicitly permit `/api/v1/auth/**`, `/actuator/health`, `/actuator/health/**`, `/actuator/info`, `/docs`, `/docs/**`, `/v3/api-docs/**`, `/swagger-ui.html`, and `/swagger-ui/**`. The `/api/v1/auth/token` endpoint returns `501 Not Implemented` until credential verification is implemented—avoiding an insecure token-minting stub.
- **Consequences:** Secure-by-default endpoint posture with zero premature business logic.

### ADR-009: PostgreSQL + Flyway & Spring-Managed Redis

- **Status:** Accepted
- **Context:** Relational domain state needs schema versioning and predictable ORM behavior; real-time rider tracking needs low-latency caching.
- **Decision:** Use PostgreSQL 16 with HikariCP, `spring.jpa.hibernate.ddl-auto: validate`, `spring.jpa.open-in-view: false`, and Flyway (`V1__init_schema.sql` baseline). Use Redis 7 via Spring Boot's auto-configured `LettuceConnectionFactory` so all `spring.data.redis.*` properties (host, port, password, timeout, pool) stay centralized in `application.yml`. Define only `RedisTemplate<String, Object>` with String keys and JSON values.
- **Consequences:** Deterministic schema migrations, no hidden connection-pool drift, and prevention of Open-Session-In-View connection exhaustion.

### ADR-010: Observability & OpenAPI Documentation

- **Status:** Accepted
- **Context:** Container orchestrators need readiness/liveness probes, and developers need interactive API documentation.
- **Decision:** Expose Spring Boot Actuator `health`, `info`, and `metrics` endpoints with Kubernetes-compatible probes enabled and `show-details: when-authorized`. Serve Swagger UI at `/docs` and OpenAPI JSON at `/v3/api-docs`. Enable graceful shutdown (`server.shutdown: graceful`, 30s timeout).
- **Consequences:** Production-ready health reporting and self-documenting API surface.

### ADR-011: Static Analysis & Coverage Enforcement

- **Status:** Accepted
- **Context:** Code style drift and missing coverage visibility accumulate quickly in multi-module projects.
- **Decision:** Enforce Checkstyle across all modules (including tests) during the Maven `validate` phase using `${maven.multiModuleProjectDirectory}/checkstyle/checkstyle.xml`, with `failsOnError: true`. Generate JaCoCo coverage reports during `verify`.
- **Consequences:** Consistent formatting and automatic coverage measurement on every build.

### ADR-012: Multi-Stage Layered Docker Image

- **Status:** Accepted
- **Context:** Shipping Maven and JDK tooling in runtime images bloats image size and attack surface; missing `.dockerignore` risks copying `.env` or `target/`.
- **Decision:** Use a two-stage `Dockerfile` (`maven:3.9.9-eclipse-temurin-21-alpine` builder → `eclipse-temurin:21-jre-alpine` runtime), extract Spring Boot layered JAR contents for Docker layer caching, run as a non-root `tomatolive` user, add `.dockerignore`, and configure `HEALTHCHECK` against `/actuator/health`. In `docker-compose.yml`, handle both passwordless and password-authenticated Redis cleanly and gate `app` startup on healthy `postgres` and `redis` containers.
- **Consequences:** Smaller, safer, reproducible container builds with fast incremental rebuilds.

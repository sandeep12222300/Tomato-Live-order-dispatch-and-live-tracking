# Tomato Live — Deployment Verification Report

**Date:** 2026-12-25  
**Scope:** Local Docker Compose production-mirror deployment (`tomatolive-app`, `tomatolive-postgres`, `tomatolive-redis`).  
**Note:** No remote cloud URL has been provisioned or claimed deployed; every result below was measured live against `http://localhost:8080`.

## 1. Production Readiness Checklist

| Requirement | Status | Evidence |
| --- | --- | --- |
| Production Dockerfile (multi-stage, non-root, layered JAR) | PASS | [Dockerfile](../Dockerfile) builds cleanly with `-Djarmode=tools extract --layers --launcher`, user `tomatolive`, `-XX:MaxRAMPercentage=75.0` |
| Docker Compose local development stack | PASS | [docker-compose.yml](../docker-compose.yml): PostgreSQL 16 + Redis 7 + App, health-gated startup, `init: true`, `stop_grace_period: 35s` |
| Environment-based configuration & zero hardcoded secrets | PASS | [application.yml](../app/src/main/resources/application.yml) & [.env.example](../.env.example); mandatory vars fail fast if unset |
| PostgreSQL, Redis & app health checks | PASS | `/actuator/health`, `/actuator/health/liveness`, `/actuator/health/readiness` → HTTP `200` |
| Graceful shutdown | PASS | `server.shutdown: graceful`, `timeout-per-shutdown-phase: 30s`, Compose `stop_grace_period: 35s` |
| Structured JSON logging & request correlation IDs | PASS | [RequestCorrelationFilter.java](../app/src/main/java/com/tomatolive/app/config/RequestCorrelationFilter.java) echoes `X-Request-Id`, binds SLF4J MDC `correlationId`, present in stdout JSON logs & error responses |
| Centralized exception handling (RFC 9457) | PASS | [GlobalExceptionHandler.java](../app/src/main/java/com/tomatolive/app/presentation/GlobalExceptionHandler.java) includes `correlationId` |
| OpenAPI documentation at `/docs` | PASS | `/docs` → HTTP `200`, `/v3/api-docs` → HTTP `200` |
| GitHub Actions CI pipeline | PASS (file created; not yet run remotely) | [.github/workflows/ci.yml](../.github/workflows/ci.yml) runs `mvn -B -pl app -am verify` + `docker build` |
| Complete README & mandatory API curl examples | PASS | [README.md](../README.md) |
| Evaluation webhook secret configurable (`whsec_aiopen_r2_test`) | PASS | Verified live via `WEBHOOK_SECRET=whsec_aiopen_r2_test` |
| Eval actors disabled in ordinary production mode | PASS | `EVAL_ACTORS_ENABLED=false` default; `POST /api/eval/actors` bean omitted & `/api/eval/**` set to `denyAll()` → HTTP `401` |

## 2. Automated Verification

- **`mvn -B -pl app -am verify`**: **14/14 modules `BUILD SUCCESS`**, **0 Checkstyle violations**, **`app`: 44 run, 0 failed, 0 errors, 0 skipped** (including real PostgreSQL 16 + Redis 7 Testcontainers, `EvalHooksIntegrationTest`, and `EvalActorsDisabledByDefaultTest`).

## 3. Live Endpoint & Contract Verification (`http://localhost:8080`)

### Production Mode (`EVAL_ACTORS_ENABLED=false`)
- `GET /actuator/health` → `200` (`X-Request-Id` echoed)
- `GET /actuator/health/liveness` → `200`
- `GET /actuator/health/readiness` → `200`
- `GET /v3/api-docs` → `200`
- `GET /docs` → `200`
- `POST /api/eval/actors` → `401` (blocked in production mode)
- Sample JSON stdout log confirmed: `{"ts":"...","level":"INFO","logger":"...","thread":"...","correlationId":"prod-check-001","msg":"..."}`

### Evaluation Mode (`EVAL_ACTORS_ENABLED=true`, `WEBHOOK_SECRET=whsec_aiopen_r2_test`)
1. `POST /api/eval/actors` → `200` (exact shape: `riders[{id,token,capacity}]`, `restaurants[{id,token}]`, `customers[{id,token}]`, `X-Request-Id` echoed)
2. `POST /api/orders` → `201` (`id`, `status="PLACED"`, server-calculated `total=345`)
3. `GET /api/orders/{id}` → `200` owner / `403` intruder (with `correlationId` in ProblemDetail)
4. `POST /api/payments/webhook` → `401` forged / `200` `{"status":"processed"}` / `200` `{"status":"duplicate"}` replay
5. `POST /api/riders/{id}/location` → `200` `{"status":"accepted"}`
6. `POST /api/orders/{id}/status` → `200` `ACCEPTED` → `200` `READY`
7. `GET /api/riders/{id}/offers` → `200` (exact envelope: `{"offers":[{"offer_id":"...","order_id":"...",...}]}`)
8. `POST /api/riders/{id}/offers/{offerId}/accept` → `200` (`orderStatus="ASSIGNED"`)
9. `GET /api/orders/{id}/track` → `200` SSE (`order_status`, `rider_location`, `eta_update`) / `403` intruder
10. `POST /api/support/ask` → `200` grounded (`orderStatus="ASSIGNED"`, 4 read-only tools)
11. `POST /api/orders/{id}/status` → `200` `PICKED_UP` → `200` `DELIVERED`

Temporary evaluation rows were deleted after verification, and `tomatolive-app` was restored to `EVAL_ACTORS_ENABLED=false`.

# Tomato Live — QA & Performance Test Report

**Date:** 2026-12-25  
**Target:** Java 21 / Spring Boot 3.3.0 modular monolith, PostgreSQL 16, Redis 7

## 1. Defects Found & Fixed Before Sign-Off

| # | Defect | Impact | Fix |
|---|--------|--------|-----|
| 1 | Testcontainers `1.19.8` skipped against Docker Engine `29.8` (`MinAPI 1.40`) | Real PostgreSQL/Redis container tests never ran | Upgraded `testcontainers.version` to `1.21.4` in [pom.xml](../pom.xml); **0 skipped tests** |
| 2 | `OrderManagementService` never updated `rider_assignments` or released `riders.active_order_count` on `PICKED_UP` / `DELIVERED` / `CANCELLED` | Riders permanently exhausted capacity after first wave of deliveries | Added [OrderAssignmentSyncPort.java](../order/src/main/java/com/tomatolive/order/application/port/OrderAssignmentSyncPort.java) & [OrderAssignmentSyncJdbcAdapter.java](../app/src/main/java/com/tomatolive/app/dispatch/OrderAssignmentSyncJdbcAdapter.java) (preserving `orders → riders → dispatch_offers` lock order) |
| 3 | `DispatchStreamConsumer` acknowledged `ORDER_READY` even when 0 riders were free | Orders stayed `READY` indefinitely under temporary saturation | Added `redispatchUnassignedReadyOrders()` + `dispatch.retries` metric in [DispatchEngineService.java](../app/src/main/java/com/tomatolive/app/dispatch/DispatchEngineService.java) & [OfferExpirationScheduler.java](../app/src/main/java/com/tomatolive/app/dispatch/OfferExpirationScheduler.java) |
| 4 | Missing HTTP onboarding endpoints (`customers`, `restaurants`, `riders`) | Load testing could not run purely over HTTP APIs | Added authenticated JWT-scoped `POST /api/customers`, `POST /api/restaurants`, `POST /api/riders` in [OnboardingController.java](../app/src/main/java/com/tomatolive/app/onboarding/OnboardingController.java) & RBAC rules in [SecurityConfig.java](../auth/src/main/java/com/tomatolive/auth/infrastructure/security/SecurityConfig.java) |
| 5 | `DispatchConcurrencyIntegrationTest` missing `@MockBean RiderLocationRepository` | Context failed to start once Testcontainers actually ran | Added `@MockBean RiderLocationRepository` in [DispatchConcurrencyIntegrationTest.java](../app/src/test/java/com/tomatolive/app/DispatchConcurrencyIntegrationTest.java) |

## 2. Automated Test Suite Results (`mvn -B -pl app -am verify`)

- **Build & Checkstyle:** **14/14 modules `BUILD SUCCESS`**, **0 Checkstyle violations**
- **App test suite:** **42 run, 0 failed, 0 errors, 0 skipped**
  - **PostgreSQL 16 + Redis 7 Testcontainers:**
    - [SchemaMigrationIntegrationTest.java](../app/src/test/java/com/tomatolive/app/SchemaMigrationIntegrationTest.java): Flyway V1–V6, Hibernate `validate`, partial unique indexes, `ON DELETE RESTRICT`, capacity & outbox constraints.
    - [DispatchConcurrencyIntegrationTest.java](../app/src/test/java/com/tomatolive/app/DispatchConcurrencyIntegrationTest.java): 2-rider race, **50 simultaneous acceptance requests** (`1` winner, `49` `409` conflicts, `1` active assignment), **20 concurrent orders targeting 1 rider (`max_capacity=3`)**, delivery capacity release, expired offer `409` + redispatch, and waiting-order retry sweeper.
    - [FullStackPostgresRedisIntegrationTest.java](../app/src/test/java/com/tomatolive/app/FullStackPostgresRedisIntegrationTest.java): end-to-end HTTP lifecycle over real PostgreSQL 16 & Redis 7 (onboarding RBAC, order idempotency & server pricing, HMAC webhook security & dedup, Redis GEO monotonic ingestion, outbox → Redis Streams dispatch, SSE live tracking, grounded AI support, delivery capacity release).
  - **Module & focused integration suites:** `AuthSecurityIntegrationTest`, `OrderManagementIntegrationTest`, `PaymentWebhookIntegrationTest`, `OrderTrackingSseIntegrationTest`, `SupportAiIntegrationTest`, `DelayClassificationToolTest`, `SupportToolRegistryTest`, `OrderDomainTest`, `DispatchDomainTest`, `NearestRiderSelectionStrategyTest`, `HmacWebhookSignatureVerifierTest`, `EtaCalculatorTest`, `LocationTrackingServiceTest`, `RiderLocationTest`.

## 3. Real-HTTP Load Simulation (`perf/load-simulator.mjs`)

Executed strictly over real HTTP APIs (zero direct DB inserts/updates) against the Docker Compose stack (`tomatolive-app`, `tomatolive-postgres`, `tomatolive-redis`).
GPS pings sent every **5 seconds** for all **100 riders**, with real HMAC-signed payment webhooks, intentional offer expirations, concurrent acceptance bursts (3 simultaneous requests on every 10th offer), and full `PICKED_UP -> DELIVERED` capacity release.

| Metric | Baseline (100 riders / 200 orders) | Stress (100 riders / 300 orders) |
|--------|------------------------------------|----------------------------------|
| Run tag / duration | `2acbf558` / `75.58 s` | `ca74c018` / `121.14 s` |
| Total orders created | **200 / 200** (0 failed) | **300 / 300** (0 failed) |
| Signed payment webhooks processed | **200 / 200** | **300 / 300** |
| Successfully dispatched & delivered | **200 / 200 (100%)** | **300 / 300 (100%)** |
| Failed acceptance attempts (`409` races/expiry) | 6 | 66 |
| Concurrent race requests / extra wins | 81 / **0** (60 `409`) | 120 / **0** (146 `409` incl. races & stale) |
| Duplicate assignments | **0** | **0** |
| Rider capacity violations | **0** | **0** |
| Expired offers (DB authoritative delta) | 22 (222 total offers) | 262 (562 total offers) |
| Retry count (redispatched offers = `offers - accepted`) | 22 | 262 |
| Avg / P95 dispatch latency *(includes 30s expirations)* | `14.05 s` / `43.63 s` | `40.73 s` / `85.33 s` |
| GPS pings sent / failed | 1,500 / **0** | 2,400 / **0** |
| HTTP 5xx or network errors | **0** | **0** |
| API response latency (avg / P50 / P95 / P99) | `34.56` / `18.72` / `105.19` / `323.24 ms` | `21.22` / `15.31` / `42.68` / `111.62 ms` |

## 4. Authoritative PostgreSQL & Redis Invariant Audit (Combined 500 Orders)

| Invariant | Audit Result |
|-----------|--------------|
| Orders delivered / total `ORDER_READY` | **500 / 500** |
| Stuck `READY` orders | **0** |
| Pending / failed `ORDER_READY` outbox events | **0 / 0** |
| Redis Streams DLQ entries (`dispatch:order-ready:dlq`) | **0** |
| Duplicate active assignments | **0** |
| Rider capacity violations (`active_order_count > max_capacity` or `< 0`) | **0** |
| Duplicate processed webhooks | **0** |
| Riders still busy after completion | **0** |

*Note:* Actuator `/actuator/metrics` correctly requires authentication (returns `401` to anonymous callers), so authoritative expired-offer and retry totals above were read via post-run read-only SQL audit against `dispatch_offers` and `outbox_events`.

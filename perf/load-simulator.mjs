#!/usr/bin/env node
import crypto from 'node:crypto';
import fs from 'node:fs/promises';
import path from 'node:path';

/**
 * Tomato Live Real-HTTP Load Simulator (separate from unit tests).
 * Exercises the full backend exclusively through public HTTP APIs:
 *   - Auth registration & profile onboarding (customers, restaurants, riders)
 *   - Periodic rider GPS ingestion every 5 seconds (Redis GEO)
 *   - Parallel order creation with Idempotency-Key + HMAC-signed payment webhooks
 *   - Restaurant ACCEPTED -> READY transitions (async Redis Streams dispatch)
 *   - Offer polling, intentional offer expirations, concurrent acceptance races
 *   - Pickup -> Delivery lifecycle releasing rider capacity
 *   - Metrics & latency report (avg, P50, P95, P99)
 */

const args = parseArgs(process.argv.slice(2));
const CONFIG = {
  baseUrl: args.baseUrl || process.env.BASE_URL || 'http://localhost:8080',
  riders: intArg(args.riders, process.env.SIM_RIDERS, 100),
  orders: intArg(args.orders, process.env.SIM_ORDERS, 200),
  customers: intArg(args.customers, process.env.SIM_CUSTOMERS, 40),
  restaurants: intArg(args.restaurants, process.env.SIM_RESTAURANTS, 10),
  riderCapacity: intArg(args.riderCapacity, process.env.SIM_RIDER_CAPACITY, 3),
  concurrency: intArg(args.concurrency, process.env.SIM_CONCURRENCY, 25),
  pingIntervalMs: intArg(args.pingIntervalMs, process.env.SIM_PING_INTERVAL_MS, 5000),
  expireRate: Number(args.expireRate ?? process.env.SIM_EXPIRE_RATE ?? 0.08),
  deliveryDelayMs: intArg(args.deliveryDelayMs, process.env.SIM_DELIVERY_DELAY_MS, 400),
  pollIntervalMs: intArg(args.pollIntervalMs, process.env.SIM_POLL_INTERVAL_MS, 1000),
  timeoutMs: intArg(args.timeoutMs, process.env.SIM_TIMEOUT_MS, 180000),
  webhookSecret: args.webhookSecret || process.env.WEBHOOK_SECRET || 'whsec_aiopen_r2_test',
  output: args.output || null,
};

const runTag = crypto.randomBytes(4).toString('hex');
const apiLatencies = [];
const dispatchLatencies = [];
const stats = {
  ordersCreated: 0,
  ordersCreateFailed: 0,
  paymentsSucceeded: 0,
  ordersMarkedReady: 0,
  ordersAssigned: 0,
  ordersDelivered: 0,
  failedAssignments: 0,
  concurrentRaceRequests: 0,
  concurrentRaceConflicts: 0,
  concurrentRaceExtraWins: 0,
  duplicateAssignments: 0,
  capacityViolations: 0,
  expiredOffersObserved: 0,
  intentionallySkippedOffers: 0,
  gpsPingsSent: 0,
  gpsPingsFailed: 0,
  httpErrors: 0,
};

const activeOrderCounts = new Map(); // riderId -> live count observed by simulator
const assignedOrders = new Map(); // orderId -> Set<riderId>
const readyTimestamps = new Map(); // orderId -> ms
const skippedOfferIds = new Set();
const processedOfferIds = new Set();
const completedOrderIds = new Set();

function parseArgs(argv) {
  const out = {};
  for (let i = 0; i < argv.length; i += 1) {
    const token = argv[i];
    if (!token.startsWith('--')) continue;
    const eq = token.indexOf('=');
    if (eq > 0) {
      out[token.slice(2, eq)] = token.slice(eq + 1);
    } else if (i + 1 < argv.length && !argv[i + 1].startsWith('--')) {
      out[token.slice(2)] = argv[i + 1];
      i += 1;
    } else {
      out[token.slice(2)] = 'true';
    }
  }
  return out;
}

function intArg(cliVal, envVal, fallback) {
  const v = cliVal ?? envVal;
  return v !== undefined ? Number.parseInt(String(v), 10) : fallback;
}

function percentile(values, p) {
  if (values.length === 0) return 0;
  const sorted = [...values].sort((a, b) => a - b);
  const idx = Math.min(sorted.length - 1, Math.ceil((p / 100) * sorted.length) - 1);
  return Number(sorted[idx].toFixed(2));
}

function average(values) {
  if (values.length === 0) return 0;
  return Number((values.reduce((a, b) => a + b, 0) / values.length).toFixed(2));
}

const runPhoneSeed = String(crypto.randomInt(100000, 999999));

function randomPhone(prefix, idx) {
  return `${prefix}${runPhoneSeed}${String(idx).padStart(4, '0')}`;
}

function signWebhook(rawBody, secret) {
  const ts = Math.floor(Date.now() / 1000);
  const sig = crypto.createHmac('sha256', secret).update(`${ts}.${rawBody}`).digest('hex');
  return `t=${ts},v1=${sig}`;
}

async function httpJson(urlPath, { method = 'GET', body = null, token = null, headers = {}, metric = null } = {}) {
  const url = `${CONFIG.baseUrl}${urlPath}`;
  const rawBody = body === null ? undefined : (typeof body === 'string' ? body : JSON.stringify(body));
  const reqHeaders = {
    ...(rawBody !== undefined ? { 'Content-Type': 'application/json' } : {}),
    ...(token ? { Authorization: `Bearer ${token}` } : {}),
    ...headers,
  };
  const start = performance.now();
  try {
    const res = await fetch(url, { method, body: rawBody, headers: reqHeaders });
    const elapsed = performance.now() - start;
    if (metric !== false) apiLatencies.push(elapsed);
    const text = await res.text();
    let json = null;
    if (text) {
      try {
        json = JSON.parse(text);
      } catch {
        json = null;
      }
    }
    if (res.status >= 500) stats.httpErrors += 1;
    return { status: res.status, json, text, elapsed };
  } catch (err) {
    const elapsed = performance.now() - start;
    if (metric !== false) apiLatencies.push(elapsed);
    stats.httpErrors += 1;
    return { status: 0, json: null, text: err.message, elapsed };
  }
}

async function mapLimit(items, limit, worker) {
  const results = new Array(items.length);
  let cursor = 0;
  const runners = Array.from({ length: Math.min(limit, items.length) }, async () => {
    while (cursor < items.length) {
      const i = cursor;
      cursor += 1;
      results[i] = await worker(items[i], i);
    }
  });
  await Promise.all(runners);
  return results;
}

async function readMetric(name) {
  const res = await httpJson(`/actuator/metrics/${name}`, { metric: false });
  if (res.status !== 200 || !res.json?.measurements?.length) return 0;
  return Number(res.json.measurements[0].value ?? 0);
}

async function registerUser(email, role) {
  const res = await httpJson('/api/v1/auth/register', {
    method: 'POST',
    body: { email, password: 'StrongPass1!', role },
  });
  if (res.status !== 201) {
    throw new Error(`Register failed (${res.status}) for ${role}: ${res.text}`);
  }
  return { userId: res.json.userId, token: res.json.accessToken };
}

async function main() {
  const startedAt = Date.now();
  console.log(`Starting Tomato Live load simulation [tag=${runTag}]`);
  console.log(JSON.stringify({
    baseUrl: CONFIG.baseUrl,
    riders: CONFIG.riders,
    orders: CONFIG.orders,
    riderCapacity: CONFIG.riderCapacity,
    concurrency: CONFIG.concurrency,
    pingIntervalMs: CONFIG.pingIntervalMs,
    expireRate: CONFIG.expireRate,
  }));

  // Snapshot baseline Actuator metrics
  const metricsBefore = {
    offersCreated: await readMetric('dispatch.offers.created'),
    offersAccepted: await readMetric('dispatch.offers.accepted'),
    offersExpired: await readMetric('dispatch.offers.expired'),
    assignmentsCreated: await readMetric('dispatch.assignments.created'),
    retries: await readMetric('dispatch.retries'),
    dlq: await readMetric('dispatch.events.dlq'),
  };

  // 1. Onboard restaurants, riders, and customers via real HTTP APIs
  const restaurants = await mapLimit(
    Array.from({ length: CONFIG.restaurants }, (_, i) => i),
    CONFIG.concurrency,
    async (i) => {
      const auth = await registerUser(`sim-rest-${runTag}-${i}@example.com`, 'RESTAURANT');
      const lat = 12.96 + (i % 5) * 0.006;
      const lon = 77.58 + Math.floor(i / 5) * 0.006;
      const prof = await httpJson('/api/restaurants', {
        method: 'POST',
        token: auth.token,
        body: {
          name: `Sim Kitchen ${i}`,
          address: `${i + 1} MG Road`,
          phoneNumber: randomPhone('81', i),
          latitude: lat,
          longitude: lon,
          open: true,
        },
      });
      if (prof.status !== 201) throw new Error(`Restaurant onboard failed: ${prof.status} ${prof.text}`);
      return { id: prof.json.id, token: auth.token, lat, lon };
    },
  );

  const riders = await mapLimit(
    Array.from({ length: CONFIG.riders }, (_, i) => i),
    CONFIG.concurrency,
    async (i) => {
      const auth = await registerUser(`sim-rider-${runTag}-${i}@example.com`, 'RIDER');
      const prof = await httpJson('/api/riders', {
        method: 'POST',
        token: auth.token,
        body: {
          fullName: `Sim Rider ${i}`,
          phoneNumber: randomPhone('82', i),
          maxCapacity: CONFIG.riderCapacity,
        },
      });
      if (prof.status !== 201) throw new Error(`Rider onboard failed: ${prof.status} ${prof.text}`);
      activeOrderCounts.set(prof.json.id, 0);
      const baseRest = restaurants[i % restaurants.length];
      return {
        id: prof.json.id,
        token: auth.token,
        lat: baseRest.lat + (Math.random() - 0.5) * 0.015,
        lon: baseRest.lon + (Math.random() - 0.5) * 0.015,
      };
    },
  );

  const customers = await mapLimit(
    Array.from({ length: CONFIG.customers }, (_, i) => i),
    CONFIG.concurrency,
    async (i) => {
      const auth = await registerUser(`sim-cust-${runTag}-${i}@example.com`, 'CUSTOMER');
      const prof = await httpJson('/api/customers', {
        method: 'POST',
        token: auth.token,
        body: {
          fullName: `Sim Customer ${i}`,
          phoneNumber: randomPhone('83', i),
          defaultDeliveryAddress: `${i + 1} Indiranagar`,
        },
      });
      if (prof.status !== 201) throw new Error(`Customer onboard failed: ${prof.status} ${prof.text}`);
      return { id: prof.json.id, token: auth.token };
    },
  );

  console.log(`Onboarded ${restaurants.length} restaurants, ${riders.length} riders, ${customers.length} customers`);

  // 2. Start GPS ping loop every 5s for all 100 riders
  let stopBackground = false;
  const sendAllGps = async () => {
    await mapLimit(riders, Math.min(CONFIG.concurrency, 40), async (rider) => {
      rider.lat += (Math.random() - 0.5) * 0.0008;
      rider.lon += (Math.random() - 0.5) * 0.0008;
      const res = await httpJson(`/api/riders/${rider.id}/location`, {
        method: 'POST',
        token: rider.token,
        body: { latitude: rider.lat, longitude: rider.lon, timestamp: new Date().toISOString() },
      });
      if (res.status === 200) stats.gpsPingsSent += 1;
      else stats.gpsPingsFailed += 1;
    });
  };
  await sendAllGps();
  const gpsTimer = setInterval(() => {
    if (!stopBackground) {
      sendAllGps().catch(() => {});
    }
  }, CONFIG.pingIntervalMs);

  // 3. Create orders in parallel, pay via signed webhook, and transition ACCEPTED -> READY
  const createdOrders = new Map();
  await mapLimit(
    Array.from({ length: CONFIG.orders }, (_, i) => i),
    CONFIG.concurrency,
    async (i) => {
      const customer = customers[i % customers.length];
      const restaurant = restaurants[i % restaurants.length];
      const orderRes = await httpJson('/api/orders', {
        method: 'POST',
        token: customer.token,
        headers: { 'Idempotency-Key': `sim-${runTag}-ord-${i}` },
        body: {
          restaurantId: restaurant.id,
          deliveryAddress: `${i + 1} Koramangala`,
          currency: 'INR',
          items: [{ menuItemId: 'm-1', name: 'Masala Dosa', quantity: 1, unitPrice: 100.0 }],
        },
      });
      if (orderRes.status !== 201) {
        stats.ordersCreateFailed += 1;
        return;
      }
      stats.ordersCreated += 1;
      const orderId = orderRes.json.id;
      const total = Number(orderRes.json.total);
      createdOrders.set(orderId, { orderId, customer, restaurant });

      // Signed payment webhook (must not auto-accept)
      const webhookPayload = JSON.stringify({
        id: `evt-sim-${runTag}-${i}`,
        type: 'payment.succeeded',
        data: { order_id: orderId, amount: total },
      });
      const payRes = await httpJson('/api/payments/webhook', {
        method: 'POST',
        body: webhookPayload,
        headers: { 'X-Signature': signWebhook(webhookPayload, CONFIG.webhookSecret) },
      });
      if (payRes.status === 200) stats.paymentsSucceeded += 1;

      // Restaurant ACCEPTED -> READY
      const accRes = await httpJson(`/api/orders/${orderId}/status`, {
        method: 'POST',
        token: restaurant.token,
        body: { status: 'ACCEPTED' },
      });
      if (accRes.status === 200) {
        const readyRes = await httpJson(`/api/orders/${orderId}/status`, {
          method: 'POST',
          token: restaurant.token,
          body: { status: 'READY' },
        });
        if (readyRes.status === 200) {
          readyTimestamps.set(orderId, performance.now());
          stats.ordersMarkedReady += 1;
        }
      }
    },
  );
  console.log(`Created ${stats.ordersCreated} orders, marked ${stats.ordersMarkedReady} READY`);

  // 4. Rider offer polling, intentional expiry, concurrent acceptance races, pickup & delivery
  const deadline = Date.now() + CONFIG.timeoutMs;
  const deliveryTasks = [];

  while (Date.now() < deadline && completedOrderIds.size < stats.ordersMarkedReady) {
    await mapLimit(riders, CONFIG.concurrency, async (rider) => {
      const offersRes = await httpJson(`/api/riders/${rider.id}/offers`, { token: rider.token });
      const offersList = Array.isArray(offersRes.json?.offers)
        ? offersRes.json.offers
        : (Array.isArray(offersRes.json) ? offersRes.json : null);
      if (offersRes.status !== 200 || !offersList) return;

      for (const rawOffer of offersList) {
        const offer = {
          id: rawOffer.offer_id ?? rawOffer.id,
          orderId: rawOffer.order_id ?? rawOffer.orderId,
          status: rawOffer.status,
        };
        if (!createdOrders.has(offer.orderId)) continue;
        if (offer.status === 'EXPIRED' && !processedOfferIds.has(`exp:${offer.id}`)) {
          processedOfferIds.add(`exp:${offer.id}`);
          stats.expiredOffersObserved += 1;
          continue;
        }
        if (offer.status !== 'PENDING' || processedOfferIds.has(offer.id)) continue;

        // Intentionally ignore a configurable fraction of offers to exercise 30s expiration + redispatch
        if (
          CONFIG.expireRate > 0 &&
          !skippedOfferIds.has(offer.id) &&
          stats.intentionallySkippedOffers < Math.ceil(stats.ordersMarkedReady * CONFIG.expireRate) &&
          Math.random() < CONFIG.expireRate
        ) {
          skippedOfferIds.add(offer.id);
          stats.intentionallySkippedOffers += 1;
          continue;
        }
        if (skippedOfferIds.has(offer.id)) continue;

        processedOfferIds.add(offer.id);

        // Fire 3 concurrent acceptance attempts for every 10th offer to verify idempotent conflict handling
        const raceBurst = stats.ordersAssigned % 10 === 0 ? 3 : 1;
        const responses = await Promise.all(
          Array.from({ length: raceBurst }, () =>
            httpJson(`/api/riders/${rider.id}/offers/${offer.id}/accept`, {
              method: 'POST',
              token: rider.token,
            }),
          ),
        );
        if (raceBurst > 1) stats.concurrentRaceRequests += raceBurst;

        const wins = responses.filter((r) => r.status === 200);
        const conflicts = responses.filter((r) => r.status === 409);
        stats.concurrentRaceConflicts += conflicts.length;
        if (wins.length > 1) stats.concurrentRaceExtraWins += wins.length - 1;

        if (wins.length === 0) {
          stats.failedAssignments += 1;
          continue;
        }

        const rSet = assignedOrders.get(offer.orderId) ?? new Set();
        rSet.add(rider.id);
        assignedOrders.set(offer.orderId, rSet);
        if (rSet.size > 1) stats.duplicateAssignments += 1;

        const nextLoad = (activeOrderCounts.get(rider.id) ?? 0) + 1;
        activeOrderCounts.set(rider.id, nextLoad);
        if (nextLoad > CONFIG.riderCapacity) stats.capacityViolations += 1;

        stats.ordersAssigned += 1;
        const readyAt = readyTimestamps.get(offer.orderId);
        if (readyAt !== undefined) {
          dispatchLatencies.push(performance.now() - readyAt);
        }

        // Complete delivery shortly so capacity frees up for queued orders
        const task = (async () => {
          await new Promise((r) => setTimeout(r, CONFIG.deliveryDelayMs));
          const pRes = await httpJson(`/api/orders/${offer.orderId}/status`, {
            method: 'POST',
            token: rider.token,
            body: { status: 'PICKED_UP' },
          });
          if (pRes.status === 200) {
            const dRes = await httpJson(`/api/orders/${offer.orderId}/status`, {
              method: 'POST',
              token: rider.token,
              body: { status: 'DELIVERED' },
            });
            if (dRes.status === 200) {
              completedOrderIds.add(offer.orderId);
              stats.ordersDelivered += 1;
              activeOrderCounts.set(rider.id, Math.max(0, (activeOrderCounts.get(rider.id) ?? 1) - 1));
            }
          }
        })();
        deliveryTasks.push(task);
      }
    });

    if (completedOrderIds.size < stats.ordersMarkedReady) {
      await new Promise((r) => setTimeout(r, CONFIG.pollIntervalMs));
    }
  }

  stopBackground = true;
  clearInterval(gpsTimer);
  await Promise.allSettled(deliveryTasks);

  // Snapshot post-run Actuator metrics
  const metricsAfter = {
    offersCreated: await readMetric('dispatch.offers.created'),
    offersAccepted: await readMetric('dispatch.offers.accepted'),
    offersExpired: await readMetric('dispatch.offers.expired'),
    assignmentsCreated: await readMetric('dispatch.assignments.created'),
    retries: await readMetric('dispatch.retries'),
    dlq: await readMetric('dispatch.events.dlq'),
  };

  const report = {
    runTag,
    durationSeconds: Number(((Date.now() - startedAt) / 1000).toFixed(2)),
    config: {
      baseUrl: CONFIG.baseUrl,
      riders: CONFIG.riders,
      orders: CONFIG.orders,
      riderCapacity: CONFIG.riderCapacity,
      concurrency: CONFIG.concurrency,
      pingIntervalMs: CONFIG.pingIntervalMs,
      expireRate: CONFIG.expireRate,
    },
    results: {
      totalOrdersCreated: stats.ordersCreated,
      ordersCreateFailed: stats.ordersCreateFailed,
      paymentsSucceeded: stats.paymentsSucceeded,
      ordersMarkedReady: stats.ordersMarkedReady,
      successfullyDispatchedOrders: stats.ordersAssigned,
      ordersDelivered: stats.ordersDelivered,
      failedAssignments: stats.failedAssignments,
      duplicateAssignments: stats.duplicateAssignments,
      riderCapacityViolations: stats.capacityViolations,
      concurrentRaceRequests: stats.concurrentRaceRequests,
      concurrentRaceConflicts: stats.concurrentRaceConflicts,
      concurrentRaceExtraWins: stats.concurrentRaceExtraWins,
      averageDispatchLatencyMs: average(dispatchLatencies),
      p95DispatchLatencyMs: percentile(dispatchLatencies, 95),
      expiredOffers: Math.round(metricsAfter.offersExpired - metricsBefore.offersExpired),
      expiredOffersObservedBySim: stats.expiredOffersObserved,
      intentionallySkippedOffers: stats.intentionallySkippedOffers,
      retryCounts: Math.round(metricsAfter.retries - metricsBefore.retries),
      offersCreatedDelta: Math.round(metricsAfter.offersCreated - metricsBefore.offersCreated),
      dlqDelta: Math.round(metricsAfter.dlq - metricsBefore.dlq),
      gpsPingsSent: stats.gpsPingsSent,
      gpsPingsFailed: stats.gpsPingsFailed,
      httpErrors5xxOrNetwork: stats.httpErrors,
      apiLatencyMs: {
        avg: average(apiLatencies),
        p50: percentile(apiLatencies, 50),
        p95: percentile(apiLatencies, 95),
        p99: percentile(apiLatencies, 99),
      },
    },
  };

  console.log('\n=== TOMATO LIVE LOAD SIMULATION REPORT ===');
  console.log(JSON.stringify(report, null, 2));

  if (CONFIG.output) {
    await fs.mkdir(path.dirname(CONFIG.output), { recursive: true });
    await fs.writeFile(CONFIG.output, JSON.stringify(report, null, 2), 'utf8');
  }

  const invariantFailed =
    report.results.duplicateAssignments > 0 ||
    report.results.riderCapacityViolations > 0 ||
    report.results.concurrentRaceExtraWins > 0 ||
    report.results.ordersCreateFailed > 0;
  if (invariantFailed) {
    process.exitCode = 1;
  }
}

main().catch((err) => {
  console.error(err);
  process.exit(1);
});

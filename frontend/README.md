# Tomato Live — Frontend

Clean React + Vite + Tailwind CSS demonstration dashboard connected to the live Spring Boot backend (`http://localhost:8080`).

## Quick Start

```bash
cp .env.example .env
npm install
npm run dev
```

Open `http://localhost:5173`.

## Production Build

```bash
npm run build
npm run preview
```

## Features
- **Auth & Onboarding:** Register/Login with role-specific profiles (`CUSTOMER`, `RESTAURANT`, `RIDER`), plus optional **Evaluation Mode** (`POST /api/eval/actors`) with quick sidebar actor switching when `EVAL_ACTORS_ENABLED=true`.
- **Customer Dashboard:** Browse real open restaurants (`GET /api/restaurants`), place orders with `Idempotency-Key`, view server-calculated totals, cancel allowed orders, and stream live status/location/ETA updates via authenticated `fetch` SSE (`GET /api/orders/{id}/track`).
- **Restaurant Dashboard:** View incoming orders, inspect items, accept orders, mark `READY` (triggering async dispatch), and cancel eligible orders.
- **Rider Dashboard:** Monitor availability and capacity bar, send real GPS pings (`POST /api/riders/{id}/location`), view dispatch offers with live `expires_at` countdown, accept offers, and mark `PICKED_UP` / `DELIVERED`.
- **AI Support:** Grounded chat calling `POST /api/support/ask` displaying live `orderStatus`, `delayCategory`, `toolsUsed`, and validation source badge.

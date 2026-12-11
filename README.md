# 🍱 FoodBridge: surplus food rescue network

Every day, restaurants, hostels and weddings throw away good food while people nearby go hungry. **FoodBridge** connects the two: donors post leftover meals with a freshness window, nearby NGOs claim them in one tap, and the food is picked up before it expires.

**Live demo:** https://foodbridge-uheo.onrender.com (free tier: first load after idle takes ~30-60 s)

**Tech:** HTML5 · CSS3 · JavaScript (vanilla) · Java 21 (Spring Boot 3) · SQL (H2 / PostgreSQL) · Python (analytics + concurrency test)

## Features

- **Live food feed**: available listings with second-by-second countdown timers, auto-refresh every 15 s, search, filter by area and status
- **Post surplus food** in 30 seconds (donor, type, area, food, category, meals, hours safe)
- **Race-safe claiming**: a single conditional SQL `UPDATE ... WHERE status = 'AVAILABLE'` guarantees only one NGO wins each listing (the second one gets `409 Conflict`)
- **Pickup confirmation**: the listing moves CLAIMED → PICKED_UP and counts toward impact
- **Auto-expiry**: listings past their window flip to EXPIRED in SQL
- **Impact dashboard**: meals rescued, meals available, CO₂e avoided, donor leaderboard, meals by category, meals by area (all SQL aggregations: `SUM`, `CASE`, `GROUP BY`, `JOIN`, subqueries)
- Responsive, accessible UI (native `<dialog>`, ARIA live regions, reduced-motion support)

## Architecture

```
Browser (HTML5 + CSS3 + JS fetch API)
        │  JSON over HTTP
        ▼
Spring Boot REST API (Java 21)  ── ApiController
        │  hand-written SQL via Spring JDBC
        ▼
SQL database  ── donors, listings, claims (schema.sql)
```

The frontend is served by the same Spring Boot app (`src/main/resources/static`), so there is one deployable and no CORS.

### Database schema

| Table | Purpose |
|---|---|
| `donors` | restaurants / hostels / events / bakeries / households |
| `listings` | food posts: category, meals, area, status, `expires_at` (FK → donors) |
| `claims` | which NGO claimed a listing and when it was picked up (FK → listings, unique) |

## REST API

| Method | Path | Description |
|---|---|---|
| GET | `/api/health` | health check |
| GET | `/api/listings?status=&area=&q=` | listings (joined with donor and claim) |
| POST | `/api/listings` | post surplus food |
| POST | `/api/listings/{id}/claim` | NGO claims (`{ngoName, phone}`); 409 if already taken |
| POST | `/api/listings/{id}/pickup` | confirm pickup |
| GET | `/api/stats` | totals, leaderboard, by category, by area |

## Run locally

Requires JDK 21 and Maven.

```bash
mvn spring-boot:run
# open http://localhost:8080
mvn test   # API tests: seed data, post → claim → double-claim 409 → pickup, validation
```

By default it uses an in-memory H2 database (PostgreSQL mode) that is seeded with demo data on every start. To use a persistent PostgreSQL database, set `SPRING_DATASOURCE_URL`, `SPRING_DATASOURCE_USERNAME` and `SPRING_DATASOURCE_PASSWORD`.

## Deploy

The repo contains a `Dockerfile` and `render.yaml`, so it deploys to Render (free web service, Docker runtime) straight from GitHub.

## Future scope

Map view with geolocation, SMS/WhatsApp alerts to NGOs in the same area, donor and NGO logins, photo upload, food-safety checklist before posting.

## Python tools (`python/`)

Standard library only, no installs needed.

| Script | What it does |
|---|---|
| `impact_report.py [url]` | Pulls live data from the REST API and writes `impact_report.html`: rescue rate, median time to claim and to pickup, CO₂e, and a **waste-risk score per area** so NGOs know where to send volunteers |
| `race_test.py [url] [n]` | Fires `n` simultaneous claims at one listing with threads and asserts exactly one wins (the rest get 409). Result: 20 claims → 1 won, 19 conflicts |

```bash
python python/impact_report.py https://foodbridge-uheo.onrender.com
python python/race_test.py http://localhost:8080 20
```

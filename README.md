# ShelfLife

**Expiration-date tracking for small grocery and convenience stores that use Square.**

Square doesn't track expiry dates, so stores lose money on products that expire on the shelf. ShelfLife connects to Square, lets staff log each batch's expiry date in seconds, warns the store before things expire, and shows how much money waste is costing.

> Status: **planning / early development.** See [docs/PLAN.md](docs/PLAN.md) for the product plan, architecture and milestones.

## Run everything with Docker (one command)

You need **Docker** with Compose. This starts the database, the API and the web app together:

```sh
cp .env.example .env      # then set DATABASE_PASSWORD to something private
docker compose up --build
```

Open **http://localhost:8080** (set `WEB_PORT` in `.env` to use another port) and sign in with `APP_USERNAME` and `APP_PASSWORD` from `.env`. The web container won't start without them; the password must be at least 12 characters and is stored only as a hash. The web app forwards `/api` calls to the API, and the data is kept in the `db-data` Docker volume between restarts. Stop with `Ctrl+C`, or `docker compose down` (add `-v` to also delete the data).

Back up the database with `scripts/backup-db.sh` and put a backup back with `scripts/restore-db.sh <file>`; see [docs/small-server.md](docs/small-server.md#backups) for a nightly schedule.

The API logs readable text lines. Set `LOG_FORMAT=logstash` to get one JSON object per line instead (Datadog and most log tools read it without setup), tagged with `service` and `env` (`APP_ENV`, default `local`). Running the API on its own, set them in its environment; docker compose doesn't pass them through yet.

The API also serves metrics at `/actuator/prometheus` (Prometheus / OpenMetrics text, read as is by the Datadog agent's OpenMetrics check), including `shelflife_job_last_success_seconds` for each background job (`square.catalog`, `square.sales`, `digest`). The API port isn't published and the web app forwards only `/api`, so only containers next to the API can read it; see [docs/small-server.md](docs/small-server.md#metrics).

The app is only reachable from this computer. To use it from a phone, reach it over a private network such as [Tailscale](https://tailscale.com) (`tailscale serve --bg 8080` on the server), not a public port: the single shared login is basic sign-in until full accounts arrive in M8. Requests are rate-limited per address (about 20 a second, 10 a second for `/api`, with room for bursts); a client past that gets `429 Too Many Requests` for a few seconds.

## Connect your Square store

ShelfLife can copy your store's locations and items from Square, so you don't type them in. This uses your own store's access token (single-store setup; the "Connect Square" button for other stores comes later).

1. Sign in at [developer.squareup.com](https://developer.squareup.com/apps) with your Square login and open your app.
2. On the **Credentials** page, copy the access token. Start with **Sandbox** (Square's test data); switch to **Production** when you're ready to use your real store.
3. Put it in `.env` (never commit this file):
   ```sh
   SQUARE_ACCESS_TOKEN=...your token...
   SQUARE_ENVIRONMENT=sandbox      # or production, matching the token
   ```
4. Restart: `docker compose up --build`. ShelfLife syncs at startup and then every 15 minutes. It reads your locations, items and sales, and changes two things in Square: it adds an "Expiration date" field to items, and takes expired stock out of stock as waste in the morning.
5. Find your store id in the log and paste it into the web app's **Settings**:
   ```sh
   docker compose logs api | grep "Square sync done"
   ```

**Sales take from batches.** Every 5 minutes ShelfLife reads new completed sales from Square and takes the units off that item's batches at that store, soonest expiry first; a batch whose last unit sells closes as sold out. Counting starts the first time it runs, so earlier sales never touch batches. Each Square order counts once. Items with no batch logged are fine (not every item needs batches). When a customer returns an item (an itemized refund or exchange in Square), the units go back on the batches that sale took them from, reopening a sold-out batch; a batch thrown away since takes nothing back, and returns of sales made before counting started change nothing. Items Square sells by weight or another measure (by the pound, say) are recognized from the Square catalog, and their sales and returns move weight on batches kept in weight: selling 1.25 lb of beef takes 1.25 lb off. Pieces and weight are never mixed, so a batch logged in pieces before the item was sold by weight is left for you to close. An expiration date typed on such an item in Square starts a batch in weight, and the morning pull of expired stock takes that weight out of Square's stock as waste, just as it does for pieces.

Items are matched by their Square ids, so later syncs update names, SKUs and barcodes instead of adding duplicates. Nothing is deleted: an item removed or archived in Square stays in ShelfLife for the batches that use it. A Square UPC that isn't a valid barcode is left out.

## Build and run for development

You need **Java 17** or newer and **Docker** (the tests start a throwaway PostgreSQL with Testcontainers). Maven is downloaded automatically by the Maven wrapper.

To run the API on its own you also need a PostgreSQL database. Start only the database from the compose file:

```sh
cp .env.example .env      # set DATABASE_PASSWORD
docker compose up -d db   # PostgreSQL on the compose network
```

or run one directly:

```sh
docker run -d --name shelflife-db -p 5432:5432 \
  -e POSTGRES_DB=shelflife -e POSTGRES_USER=shelflife -e POSTGRES_PASSWORD=change-me postgres:16-alpine
export DATABASE_PASSWORD=change-me   # see .env.example for all settings
```

Flyway creates the tables on startup.

```sh
./mvnw verify            # build and run the tests (Windows: mvnw.cmd verify)
./mvnw spring-boot:run   # start the API on http://localhost:8080
curl localhost:8080/actuator/health   # {"status":"UP"}
```

Set `PORT` to use a different port.

### Web app (early)

The Angular app lives in [`web/`](web). You need **Node.js 22**. With the API running on port 8080:

```sh
cd web
npm install
npm start        # http://localhost:4200, /api calls are proxied to localhost:8080
npm test         # unit tests with Vitest (no browser needed); CI runs `npm run test:ci` once
npm run build    # production build in web/dist/
```

Open **Settings** and paste your store's merchant id once; the browser keeps it and sends it as `X-Merchant-Id` until sign-in arrives (M8). Below it, **Morning email** sets who gets each store's morning expiry email (blank turns it off). The first screen is **Expiring soon**: tap **Update** on a batch to record units sold or thrown away (with the dollar loss), mark it down, or close it when the shelf is empty; **Show history** in the same panel lists everything that happened to that batch, including Square sales and returns, on the store's clock. **Log batch** records a delivery (scan or search the item, then expiry date, quantity and an optional unit cost). Items Square sells by weight are entered and shown in their unit (`1.25` lb), with the cost per lb; everything else stays in whole pieces.

### API (early)

Until app login lands (milestone M8), each request names its store with an `X-Merchant-Id` header. **Don't expose the API publicly before M8.** Errors come back as `application/problem+json`.

| Method | Path | What |
|---|---|---|
| `GET` | `/api/items` | All items by name; `?gtin=<barcode>` finds by barcode. Items sold by weight have a `measureUnit` (`lb`) and `measurePrecision` (decimal places allowed) |
| `GET` | `/api/items/{id}` | One item |
| `POST` | `/api/items` | Create: `{"name": "...", "sku": "...", "gtin": "..."}` |
| `PUT` | `/api/items/{id}` | Replace name, SKU and barcode (blank clears) |
| `GET` | `/api/locations` | All store locations by name |
| `GET` | `/api/locations/{id}` | One location |
| `POST` | `/api/locations` | Create: `{"name": "...", "timezone": "America/New_York", "digestEmail": "owner@example.com"}` (`digestEmail` optional) |
| `PUT` | `/api/locations/{id}` | Replace name, time zone and digest recipient (leaving `digestEmail` out turns the digest off) |
| `GET` | `/api/batches?locationId=<id>` | Open batches at a store, soonest expiry first; repeat `&status=SOLD_OUT` etc. to filter |
| `GET` | `/api/batches/{id}` | One batch, with `daysUntilExpiry` judged by the store's own day |
| `POST` | `/api/batches` | Log: `{"itemId": "...", "locationId": "...", "expiresOn": "2026-12-01", "quantity": 12, "unitCostCents": 289}`. For an item sold by weight, `quantity` is a weight in the item's unit (`3.5` lb, no more decimals than Square allows for it) and `unitCostCents` is the cost of one lb |
| `POST` | `/api/batches/{id}/sales` | Units sold: `{"quantity": 4}` (or a weight like `1.25` for a batch kept in weight); selling the last unit closes it as sold out |
| `POST` | `/api/batches/{id}/mark-down` | Marked down for a quick sale |
| `POST` | `/api/batches/{id}/sold-out` | Shelf found empty: the rest counts as sold |
| `PUT` | `/api/batches/{id}/expires-on` | Fix a mistyped date: `{"expiresOn": "2026-12-01"}` |
| `POST` | `/api/batches/{id}/waste` | Units thrown away: `{"quantity": 2}`; records the loss in cents (null if the batch has no unit cost); wasting the last unit closes it as wasted |
| `GET` | `/api/batches/{id}/waste` | Waste records of one batch |
| `GET` | `/api/batches/{id}/history` | Audit log of one batch, oldest first: every change (`LOGGED`, `SOLD`, `MARKED_DOWN`, `SOLD_OUT`, `WASTED`, `EXPIRY_CORRECTED`, `RETURNED`) with the units moved, the old and new date for a date fix, when, and its `source`: `APP` (done in the app), `SQUARE` (Square sales, returns and batches from Square expiration dates) or `AUTO` (expired stock pulled in the morning) |
| `GET` | `/api/waste?from=<instant>&to=<instant>` | Waste in a time window (`to` exclusive, e.g. `2026-11-01T04:00:00Z`), with `knownLossCents` and `entriesWithUnknownLoss` |
| `GET` | `/api/waste/report?locationId=<id>&months=6` | Waste report for one store: units and dollars lost per calendar month in the store's time zone (`months` 1–24 including this month, default 6, every month listed even with no waste), totals, and the top 5 wasted items by known dollar loss |
| `GET` | `/api/waste/export?locationId=<id>&months=6` | The same store and months as a CSV download (`text/csv`, UTF-8 with a byte order mark), one row per waste record, oldest first: date and time on the store's clock, item, SKU, barcode, expiry date, quantity, unit, unit cost and loss in plain dollars (blank when the batch had no cost). Cells that a spreadsheet would run as a formula are prefixed with `'` |
| `GET` | `/api/expiring?locationId=<id>` | Open batches expired or expiring within `withinDays` (default 7, max 30) of the store's today, bucketed `EXPIRED`/`TODAY`/`NEXT_3_DAYS`/`NEXT_7_DAYS`/`LATER`, with counts and `knownValueAtRiskCents`; `quantityScale` is how many decimal places a batch's quantities can have |
| `GET` | `/api/subscription` | The store's plan (`STORE` $19 or `STORE_PLUS` $29 a location a month), status (`TRIALING`, `ACTIVE`, `PAST_DUE`, `CANCELED`, `COMPLIMENTARY`), trial end and whole days left, whether the store is open and has Square sales sync, its location count and `monthlyPriceCents`. Reported only; nothing is enforced yet |

### Daily digest

Each store with a `digestEmail` (set under **Settings → Morning email** in the web app) gets one plain-text email per day once its own local clock reaches `DIGEST_SEND_HOUR` (default 7 AM): expired batches still on the shelf, then today, the next 3 days and the next 7 days, with the dollar value at risk. Stores with nothing expiring get no email. The job checks a few minutes past every hour and catches up after downtime. With `MAIL_PROVIDER=log` (the default) the email is written to the log instead of sent; a real mail provider is added before launch.

## Planned stack

Java 17 · Spring Boot 3 · PostgreSQL + Flyway · Angular 22 · Docker · GitHub Actions · Square API

## Author

Built by [Abrham Fantaye](https://github.com/fantaye-1).

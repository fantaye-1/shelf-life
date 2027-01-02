# ShelfLife: product and engineering plan

> Working name. Check the name and domain before launch.
> This file is the source of truth for the project. Every change that completes a milestone item also ticks it here.

## 1. Problem

Small grocery and convenience stores lose money when products expire on the shelf. Many of them run on **Square**, and Square's catalog and inventory have **no expiration-date tracking**. Sellers have asked for it for years in the Square Seller Community. Today owners use paper, spreadsheets or memory, so expired goods get found late (lost margin) or sold by mistake (customer and health risk).

## 2. Who it's for

- **Primary:** independent grocery, ethnic market, convenience and specialty food stores with 1–3 locations, using Square POS, and 1–15 staff.
- **First customer:** Zmarket23 (Dayton, OH), which is our own store. We test every feature on real shelves before anyone else sees it.
- **Later:** cafés and bakeries on Square (short-life items), small pharmacies' OTC shelves.

## 3. MVP: what version 1 does

1. **Connect Square.** The owner signs in with Square (OAuth). Items and locations sync automatically.
2. **Log batches.** Staff pick or scan an item and enter the **expiry date**, **quantity** and optionally the **unit cost**. One item can have many batches.
3. **Expiring soon.** A list of batches expiring today, in 3 days and in 7 days, per location, sorted by date.
4. **Daily digest.** One email each morning with what expires soon.
5. **Act on it.** Mark a batch **sold out**, **marked down**, or **wasted** (with quantity). Wasted entries record the dollar loss.
6. **Waste report.** Dollars lost per month and the top wasted items, so the owner can order smarter.

### Not in version 1

- Purchase orders or supplier management
- Our own POS or payments
- Native mobile apps (the web app works on phones)
- Non-Square POS systems

## 4. Pricing hypothesis

| Plan | Price | For |
|---|---|---|
| Trial | Free for 30 days | Everyone |
| Store | **$19/month** per location | Expiry tracking, alerts, waste report |
| Store Plus | **$29/month** per location | + automatic batch decrease from Square sales, markdown suggestions |

To validate before launch, talk to 10 store owners in Dayton and Columbus, starting with Ethiopian, Eritrean and other independent markets. The question to answer: would they pay $19 for this?

## 5. Architecture

Simple and boring on purpose: one backend, one database, one web app.

```mermaid
flowchart LR
  subgraph Store
    Staff[Staff phone / tablet]
    Owner[Owner browser]
  end
  Staff --> Web[Angular web app]
  Owner --> Web
  Web -->|REST / JSON| API[Spring Boot API<br/>Java 17]
  API --> DB[(PostgreSQL<br/>Flyway migrations)]
  API -->|OAuth, Catalog, Orders| Square[Square API]
  Square -->|webhooks: catalog & order updates| API
  API -->|daily digest| Mail[Email provider]
  API -.->|logs & metrics| DD[Datadog]
```

| Layer | Choice | Why |
|---|---|---|
| Backend | Java 17, Spring Boot 3, Maven | Abrham's strongest stack; mature and well supported |
| Database | PostgreSQL + Flyway | Relational data, easy hosting, versioned schema |
| Frontend | Angular | Matches Abrham's stack; works on phone browsers |
| Packaging | Docker + docker-compose | Same setup locally and in production (Linux) |
| CI | GitHub Actions | Build and test on every PR |
| Observability | Structured JSON logs, Micrometer, Datadog later | Find problems before customers do |

## 6. Data model (version 1)

```mermaid
erDiagram
  MERCHANT ||--o{ LOCATION : has
  MERCHANT ||--o{ ITEM : sells
  ITEM ||--o{ BATCH : "stocked as"
  LOCATION ||--o{ BATCH : "stored at"
  BATCH ||--o{ WASTE_ENTRY : "loses"
  MERCHANT {
    uuid id
    string square_merchant_id
    string name
    string encrypted_access_token
    string encrypted_refresh_token
    timestamp token_expires_at
  }
  LOCATION {
    uuid id
    uuid merchant_id
    string square_location_id
    string name
    string timezone
  }
  ITEM {
    uuid id
    uuid merchant_id
    string square_variation_id
    string name
    string sku
    string gtin
  }
  BATCH {
    uuid id
    uuid merchant_id
    uuid item_id
    uuid location_id
    date expires_on
    int quantity_received
    int quantity_remaining
    int unit_cost_cents
    string status "active|sold_out|marked_down|wasted"
  }
  WASTE_ENTRY {
    uuid id
    uuid merchant_id
    uuid batch_id
    int quantity
    bigint loss_cents
    timestamp recorded_at
  }
```

Rules:
- **Money is stored as integer cents**, never floating point.
- **Dates are stored in the location's time zone**, so "expires today" matches the store's own day.
- **Every query is scoped by `merchant_id`**, so one store can never see another's data. Batches and waste entries carry `merchant_id` too, and composite foreign keys stop a batch from pointing at another store's item or location.
- A waste entry with no unit cost has an **unknown** loss (`NULL`), not a zero loss.

## 7. Square integration

1. **OAuth.** The owner clicks "Connect Square". We ask only for the permissions we need: `MERCHANT_PROFILE_READ`, `ITEMS_READ`, `INVENTORY_READ`, `ORDERS_READ`. Tokens are encrypted at rest and refreshed before they expire.
2. **Catalog sync.** A full import on connect. After that, `catalog.version.updated` webhooks keep items current.
3. **Sales (Store Plus).** `order.updated` webhooks, or a periodic Orders search. Sold quantities reduce batches **oldest-expiry-first** (FIFO).
4. **Sandbox first.** All development uses Square's sandbox. Production keys come only at launch.
5. **Webhook security.** Every webhook's Square signature is verified, and each event is processed only once (idempotent). Events are only nudges to run a sync now; the data always comes from Square's API.

## 8. Security basics

- Tenant isolation: every repository method takes `merchantId`, and tests prove that one merchant can't read another's batches.
- Square tokens are encrypted with AES-GCM. The key comes from an environment variable and is never committed.
- No secrets in git. `.env.example` lists every variable.
- HTTPS only in production, secure session cookies, CSRF protection on forms.
- Least privilege for Square permissions, and an audit log for waste and batch edits.
- Dependency updates through Dependabot, and the CI build fails on known critical vulnerabilities.

## 9. Milestones

- [x] **M0: Skeleton.** Spring Boot app, `/actuator/health`, README, Maven wrapper, GitHub Actions CI running tests.
- [x] **M1: Data model.** Flyway migrations for merchant, location, item, batch and waste_entry; JPA entities and repositories; tests on Testcontainers Postgres.
  - [x] Slice 1: merchant, location and item tables (V1), entities, merchant-scoped repositories, barcode (GTIN) check-digit validation, store-time-zone "today", Testcontainers tests.
  - [x] Slice 2: batch and waste_entry tables (V2), entities and merchant-scoped repositories, integer-cents money, status rules (active → marked down → sold out / wasted), tenant-safe composite foreign keys, optimistic locking on batches.
- [x] **M2: REST API.** CRUD for items, batches and waste, with validation, tenant scoping and error handling; integration tests.
  - [x] Slice 1: items API (`/api/items`: create, list, find by barcode, get, replace), bean validation, problem+json errors, caller's merchant from a temporary `X-Merchant-Id` header (replaced by login in M8), tenant-isolation tests.
  - [x] Slice 2: locations API (`/api/locations`: create, list, get, replace), IANA time-zone validation, Square link kept on edits, tenant-isolation tests.
  - [x] Slice 3: batches API (`/api/batches`: log a batch, list per location by status, record sales, mark down, sold out, fix the expiry date), expiry judged by the store's own day via one app `Clock`, tenant-isolation tests.
  - [x] Slice 4: waste API (`POST /api/batches/{id}/waste` records thrown-away units with the dollar loss and closes an emptied batch as wasted; `GET /api/batches/{id}/waste`; `GET /api/waste?from&to` lists a time window with the known dollar total and a count of entries with unknown cost), tenant-isolation tests.
- [x] **M3: Expiring soon and digest.** Time-zone-aware queries (today, 3 days, 7 days); daily digest job; pluggable email sender (logs in dev).
  - [x] Slice 1: expiring-soon list (`GET /api/expiring?locationId&withinDays`, default 7, max 30): open batches bucketed as expired / today / next 3 days / next 7 days by the store's own day, item names, per-window counts, dollar value at risk (with a count of batches with unknown cost), tenant-isolation tests.
  - [x] Slice 2: daily digest job and pluggable email sender (logs in dev). Each store sets a `digestEmail` (V3); an hourly job sends one plain-text digest per store-local day once the store's clock reaches the send hour (default 7 AM), skips stores with nothing expiring, claims the day with one atomic update (no double sends across instances) and releases it if sending fails so the next run retries. `EmailSender` interface with a logging sender for dev; the real provider is picked at M10.
- [x] **M4: Web app.** Angular screens for batch entry (phone-friendly), the expiring list, actions, and the waste report.
  - [x] Slice 1: Angular app in `web/` (standalone components, phone-first layout, light/dark), the **expiring-soon screen** (store picker, 3/7/14/30-day look-ahead, batches grouped expired / today / next 3 / next 7 days, dollars at risk with a count of batches without a cost), a temporary Settings screen for the store id that is sent as `X-Merchant-Id` to our own API only (replaced by login in M8), `ng serve` proxy to the API, unit tests in headless Chrome and a CI job that tests and builds the app.
  - [x] Slice 2: **batch entry screen** (`/batches/new`, "Log batch" in the menu): store picker, item search by name or SKU, barcode scan or typing with a GTIN check-digit test and lookup (one match is picked at once), add a missing item by name or barcode, expiry date with a warning when it has already passed at the store, whole-number quantity, optional unit cost typed in dollars and sent as integer cents, all form problems listed at once, form clears for the next box but keeps the store. Unit tests for the parsing and validation rules and for the screen.
  - [x] Slice 3: **actions on the expiring list**. Each batch has an Update panel (one open at a time): a "how many" box preset to what's left, **Sold** and **Thrown away** (whole number from 1 to what's left, checked before calling the API), **Marked down** (hidden once it is) and **Shelf empty: sold out**. After each action the list reloads from the server and a one-line confirmation shows the dollar loss of waste, or says the loss is unknown when the batch has no cost. Server errors stay in the panel. Unit tests for the quantity rules, messages and screen.
  - [x] Slice 4a: **waste report API** (`GET /api/waste/report?locationId&months`, default 6, max 24): units and known dollar loss per calendar month by the store's own time zone (every month listed, empty ones as zero), totals with a count of entries with unknown cost (never counted as $0), and the top 5 wasted items by known dollar loss then units. Only that store's batches count; tenant-isolation tests.
  - [x] Slice 4b: **waste report screen** (`/waste`, "Waste" in the menu): store picker, last 3/6/12/24 months, total dollars thrown away with units and a count of entries without a cost, one row per month (newest first) with a bar scaled to the worst month, and the top wasted items. A month or item whose waste all had no cost shows a dash, never $0.00. Month names come from the API's store-time-zone `yyyy-MM`, never re-parsed through the browser's clock. Unit tests for the helpers and the screen.
  - [x] Slice 5: **morning email address in Settings**, so the pilot needs no hand-made API calls. Once a store id is saved, Settings lists each store with its morning email address; saving sends it to `PUT /api/locations/{id}` with the name and time zone read again just before, so a Square rename since the list loaded isn't undone. Blank turns the email off. The address gets the same light check as the API before anything is sent; server errors show on that store only, and answers that arrive after the store id changed are dropped. Unit tests for the check, the wording and the screen.
  - [x] Slice 6: **fix a mistyped expiry date from the expiring list**, so a typo at batch entry no longer needs an API call. The Update panel has an **Expiry date** box preset to the batch's date and **Fix date**, which sends `PUT /api/batches/{id}/expires-on` (the change already goes in the batch's history). A blank, impossible or unchanged date is caught before calling the API; after the fix the list reloads so the batch lands in its new group, and when the new date is past the look-ahead the confirmation says the batch leaves the list for now. Server errors stay in the panel. Unit tests for the date check, the day count and the wording, and for the screen.
- [x] **M5: Local run.** Dockerfiles and docker-compose (api + db + web); one command to start everything.
  - [x] API image (Maven wrapper build, JRE runtime, non-root user), web image (Angular build served by nginx, which forwards `/api` to the API so the browser uses one address and Angular routes fall back to `index.html`), `docker-compose.yml` with PostgreSQL 16 (health check, `db-data` volume), the web port bound to this computer only until sign-in (M8), and a CI job that builds and starts the stack and checks the web app and its `/api` proxy answer.
- [ ] **M6: Square connect.** OAuth flow, encrypted tokens, catalog import, catalog webhooks, all against the **sandbox**, with a mocked client in tests.
  - [x] Slice 1 (single store, for Zmarket23): the store's own access token from the environment (`SQUARE_ACCESS_TOKEN`, sandbox or production, never stored or logged), a read-only Square client (merchant, locations, every catalog page), and a sync at startup and every 30 minutes that adds or updates the merchant, active locations and item variations by their Square ids, never deletes, skips archived new items and drops invalid UPCs. Client tests against a mock server; sync tests against a fake Square and real Postgres.
  - [ ] Slice 2: OAuth "Connect Square" for other stores, tokens encrypted per merchant, catalog webhooks.
    - [x] 2a: **catalog webhook receiver** (`POST /webhooks/square`, off until `SQUARE_WEBHOOK_SIGNATURE_KEY` and `SQUARE_WEBHOOK_URL` are set). Square's HMAC-SHA256 signature is checked before anything in the body is read. A `catalog.version.updated` event for a known store makes the catalog sync run a few seconds later instead of waiting up to 15 minutes, and a burst of edits gives one sync. Nothing is copied from the event itself, so repeated or out-of-order events are harmless and no list of seen events is needed; the 15-minute sync stays as the safety net. Not reachable through the web app's nginx yet. Unit tests for the signature, the endpoint and the queueing.
    - [ ] 2b: OAuth "Connect Square" with tokens encrypted per merchant.
      - [x] 2b-1: **token encryption**. `SquareTokenCipher` seals a store's Square tokens with AES-256-GCM before they are stored: a fresh random nonce each time, the store's id bound in (a token copied onto another store's row does not open), and anything changed or cut short refused. The key is 32 random bytes from `SQUARE_TOKEN_KEY` (checked at startup, never logged); a key change keeps the old one in `SQUARE_PREVIOUS_TOKEN_KEYS`, and each sealed token names its key by a short id so old tokens still open and can be sealed again. Nothing is stored yet. Unit tests, including a token sealed by another AES-GCM library.
      - [ ] 2b-2: the OAuth flow: "Connect Square" (signed `state`), the callback that trades the code for tokens and stores them sealed per store, token refresh before they expire, and disconnect.
    - [ ] 2c: once the app is online, open `/webhooks/square` in nginx (no app password, rate limited), pass its two settings through docker compose, and subscribe in Square.
- [ ] **M7: Sales to batches.** Order webhooks, FIFO batch decrease, idempotent processing.
  - [x] Slice 1 (polling, single store): every 5 minutes, completed Square orders at the store's locations since the last run (with a 15-minute overlap) take whole units off that item's open batches at that store, soonest expiry first (ties: oldest logged); a batch selling its last unit closes as sold out. Counting starts at the first run (V4 `merchant.sales_synced_until`), and each order is recorded in `square_order_applied` so it never counts twice. Unknown items, custom amounts and fractional quantities are skipped and counted; units beyond the batches are counted as untracked. Client test for the paged order search; sync tests for FIFO, store scoping, the start rule, idempotency and skips.
  - [x] Slice 2a: returns put units back. Each sale line remembers which batches it took units from (V5 `square_sale_allocation`); a Square return of that line (read from the return order's `returns`) puts the units back on those batches, soonest expiry first, never more than the sale took from each. A sold-out batch reopens as active; a batch wasted since takes nothing back; returns of sales never applied (before counting started, untracked items) are counted, not applied. Client test for parsing returns; sync tests for put-back, caps, same-run sale and return, and skips.
  - [x] Slice 2b: **items sold by weight are recognized and kept out of piece counting** (V9 `item.measure_unit`, `measure_precision`). The catalog sync reads Square's measurement units (a weight like lb or kg, a volume, or a custom unit such as a bunch; Square's generic "per unit" counts as by the piece) and keeps each item's unit up to date; `GET /api/items` shows it as `measureUnit`. Until batches can be kept in weight, such items' Square sales never take pieces off batches, even whole numbers ("2" lb is not two pieces), and are counted apart in the sync log; a Square expiration date doesn't turn their stock into a batch of pieces; and the morning pull of expired stock doesn't take "pieces" out of their Square stock. Client test for reading the units; sync tests for each rule.
  - [x] Slice 2c: batches kept in weight for items sold by weight (quantities in the unit's smallest step, such as 0.01 lb; the web app shows and takes weights), so their sales, Square expiration dates and waste count again.
    - [x] 2c-1: **the API keeps batches of weighed items in weight** (V10 `batch.quantity_scale`, `waste_entry.quantity_scale`). A batch logged for an item sold by weight is kept in its unit's smallest step (0.01 lb is scale 2), copied from the item and never changed; pieces stay scale 0. Quantities in and out of the API are decimals in the item's unit (`3.5` lb), with no more decimals than Square allows (more is a 400; pieces must be whole). The unit cost is per whole unit (per lb), and dollar losses and value at risk are rounded half up to the cent. The expiring list, the morning email and the waste report's top items show the item's unit; the waste report's unit counts are pieces only (pounds are never added to pieces). Square's stock is never touched for a batch kept in weight. Unit tests for the conversions and rounding; API tests for logging, selling, wasting and history in weight.
    - [x] 2c-2: **the web app shows and takes weights**. For an item sold by weight, batch entry asks for the quantity and cost per unit ("Quantity (lb)", "Cost per lb"), and the expiring list, its Update panel, the confirmations, the history and the waste report's top items show the unit. Decimals are accepted only up to what Square allows for the item, checked before calling the API; pieces stay whole numbers. The API now also gives `measurePrecision` on items and `quantityScale` on the expiring list. The waste report no longer says "Nothing was thrown away" or "0 units" when only weighed items were wasted, and says that its unit total leaves them out. Unit tests for the parsing, wording and each screen; API test for the new fields.
    - [x] 2c-3: **Square sales and returns of weighed items move weight on these batches**. 1.25 lb sold takes 1.25 lb off the batches expiring soonest, and returned weight goes back on the batch it came from, never more than the sale took. A sale only touches batches kept in the same steps as the item is sold in, so pieces and pounds are never mixed. The sync log counts weighed sales and returns apart from pieces. Sync tests for the order, weight beyond the batches, returns, and pieces and weight kept apart.
    - [x] 2c-4: **a Square expiration date on a weighed item starts a batch in weight, and the morning pull takes expired weight out of Square's stock** as waste, never more than Square has. Only batches kept in the same steps as the item is sold in are compared with or taken from Square's stock, so an old batch of pieces never moves pounds. Unit tests for the rounding and the removal; sync tests for dates, new deliveries and the pull followed by a new date. They go together: if pulled weight stayed in Square's stock, the next expiration date would count it as fresh.
  - [ ] Slice 2d: order webhooks.
    - [x] 2d-1: **completed orders start the sales sync within seconds**. The webhook receiver from M6 slice 2a also takes `order.created` and `order.updated`; when the order's state is `COMPLETED` (a sale, or the order Square makes for a return) and the store is known, the sales sync runs about 10 seconds later instead of waiting up to 5 minutes (Square's order search can lag a few seconds; the 5-minute sync with its 15-minute look-back stays as the safety net). Open and cancelled orders start nothing, and a burst of orders gives one sync, queued apart from the catalog sync. Nothing is read from the event itself, and each order still counts once (`square_order_applied`). Unit tests for the endpoint and the queueing.
    - [ ] 2d-2: subscribe to `order.created` and `order.updated` in Square together with M6 slice 2c, once the app is online.
- [ ] **M8: Hardening.** App login, roles (owner/staff), rate limits, audit log, tenant-isolation tests.
  - [x] Slice 0 (before hosting Zmarket23): one shared sign-in for the whole web app and its `/api` (nginx basic auth from `APP_USERNAME` / `APP_PASSWORD`, at least 12 characters, hashed at container start; the web container refuses to start without it). The CI stack check proves requests without it, or with a wrong password, get 401. To be used only over HTTPS or a private network such as Tailscale.
  - [x] Slice 1: **batch audit log** (V7 `batch_event`, add-only): every batch change made in the app (logged, sold, marked down, sold out with the units that were left, wasted, expiry fixed with the old and new date) is written in the same transaction as the change, so a failed change leaves nothing; repeats that change nothing (marking down twice, saving the same date) add nothing. `GET /api/batches/{id}/history` lists it oldest first. Tenant-safe composite foreign key and isolation tests.
  - [x] Slice 2a: **changes ShelfLife makes on its own go in the same log** (V8): Square sales (`SOLD`) and returns (new `RETURNED`) for each batch they touched, timed when the Square order closed and written once even when an order is read again; batches started from a Square expiration date (`LOGGED`); and expired stock pulled in the morning (`WASTED`). Each entry has a `source`: `APP` (someone in the app), `SQUARE` (the Square sync) or `AUTO` (ShelfLife's own schedule). Older entries stay `APP`.
  - [ ] Slice 2b: who did it, once there is a login.
  - [x] Slice 2d: **rate limits** at the web app's front door (nginx). Each client address gets 20 requests a second (bursts up to 100) for everything and 10 a second (bursts up to 40) for `/api`; more than that is answered 429, as problem+json with `Retry-After` on `/api` so the app shows a plain message. The limit is checked before the password, so password guessing is slowed too. Behind a proxy that hides addresses (`tailscale serve`) all devices share one budget, which is why the limits are generous. The CI stack check proves bursts get 429 and the app answers again after a pause.
  - [x] Slice 2c: **batch history in the web app**. Each batch's Update panel on the expiring list has **Show history**, which lists that batch's log newest first in plain words (logged, sold, sold or returned in Square, marked down, sold out with the units left, thrown away, pulled as expired by the morning job, expiry date changed) with times on the store's own clock, not the phone's. The history clears when the panel closes, and an answer that arrives after it closed is dropped. Unit tests for the wording, the store-clock times and the screen.
  - [x] Slice 3: **dependency checks**. Dependabot opens weekly grouped PRs for Maven, npm, GitHub Actions and the Docker base images (minor and patch only; majors are planned PRs, and Java stays on 17). The web CI job fails on a critical advisory in what ships to the browser (`npm audit --omit=dev --audit-level=critical`).
  - [ ] Slice 3b: once Abrham turns on the dependency graph, CI submits the full Maven tree (Spring Boot's managed libraries included) and runs GitHub's dependency review, failing a PR that adds a dependency with a known critical vulnerability.
  - [x] Slice 4a: **web app on Angular 20** (`ng update` 19 → 20.3, TypeScript 5.9, zone.js stays 0.15). Clears the high-severity Angular advisories (XSS through sanitization bypasses, hydration DOM clobbering): `npm audit --omit=dev` now finds nothing. No app code changes were needed; all unit tests and the production build pass.
  - [x] Slice 4b: **web app on Angular 21** (`ng update` 20 → 21.2, TypeScript stays 5.9, zone.js stays 0.15). Angular 20's long-term support ends in late 2026; 21 is supported into 2027. The update's migrations found nothing to change in the app; all unit tests and the production build pass, and `npm audit --omit=dev` finds nothing.
  - [x] Slice 4c: **web app on Angular 22** (`ng update` 21 → 22.3, TypeScript 5.9 → 6.0 as Angular 22 requires, zone.js stays 0.15). Angular 22 makes OnPush the default change detection and `fetch` the default HTTP backend; the update's migrations pinned our components to `ChangeDetectionStrategy.Eager` and the HTTP client to `withXhr()`, so the app behaves exactly as before (moving to OnPush and fetch can be its own slice). It also adds `istanbul-lib-instrument` for Karma coverage and keeps two template null-check warnings off. All unit tests and the production build pass, and `npm audit --omit=dev` finds nothing.
  - [x] Slice 4d: **web app tests on Vitest, builds on `@angular/build`**. The deprecated Webpack-era `@angular-devkit/build-angular` package and Karma, Jasmine and headless Chrome are gone: `ng build` and `ng serve` use `@angular/build`'s esbuild/Vite builders, and `ng test` uses its `unit-test` builder with Vitest 4 in jsdom. The specs needed only small assertion changes (`toBeTrue()` → `toBe(true)`, `withContext(x)` → `expect(value, x)`); all 82 tests and the production build pass, the dev install drops from about 800 to about 300 packages, and `npm audit --omit=dev` finds nothing.
  - [x] Slice 4e: **web app on Angular 22's defaults: OnPush and `fetch`**. The `ChangeDetectionStrategy.Eager` pins that the Angular 22 update added are gone, so every screen is checked only when its signals change or the user acts on it (all screen state was already in signals), and `HttpClient` uses the browser's `fetch` instead of XHR, which Angular is phasing out (we never needed upload progress). New unit tests for the Settings screen; all 85 tests and the production build pass, and a check of the built app in headless Chromium against a fake API showed the screens updating and the store id sent on `fetch` calls.
- [ ] **M9: Billing (code only).** Plans, trial, subscription status; the provider account is set up by Abrham.
  - [x] Slice 1: **plans, trial and status, reported only** (V11 `merchant.plan`, `subscription_status`, `trial_ends_at`). Plans are Store ($19) and Store Plus ($29) a location a month, in integer cents. A new store starts a 30-day trial of every feature; stores that existed before (Zmarket23) are `COMPLIMENTARY`, never billed. One pure rule decides what a store may use: a trial is open until its end, active and past-due stores stay open (past due while the provider retries), cancelled stores are closed, and Square sales sync comes with Store Plus, trials and complimentary stores. `GET /api/subscription` shows the plan, status, trial days left (a started day counts), the location count and the monthly price. Unit tests for every rule; API tests for each state and tenant scoping.
  - [ ] Slice 2: enforce it: a closed store's API calls answer 402 with a plain message, and the sales sync skips stores without it (the web app shows the trial and a closed store's message).
  - [ ] Slice 3: the billing provider (after Abrham picks Stripe or Square subscriptions): checkout and its webhooks move stores between statuses.
- [ ] **M10: Launch.** Production deploy, monitoring, backups, Square App Marketplace listing, onboarding guide.
  - [x] Slice 1: **database backups**. `scripts/backup-db.sh` writes a `pg_dump` of the compose database to `backups/` (readable by its owner only, never in git or a Docker image), reads it back to the end and checks it is a ShelfLife database before keeping it, and keeps the newest 14 (`KEEP_BACKUPS`). `scripts/restore-db.sh <file>` asks first, stops the API, loads the backup into a new database in one transaction, and only then swaps it in, keeping the old data as `shelflife_before_restore_<time>`; a damaged backup changes nothing. `docs/small-server.md` has the nightly cron line and copying backups off the server. The CI stack check backs up, deletes a row, refuses a damaged backup, restores, and sees the row and the API back.
  - [x] Slice 2a: **Datadog-ready JSON logs**. `LOG_FORMAT=logstash` makes the API print one JSON object per line (`@timestamp`, `level`, `logger_name`, `message`, a `stack_trace` kept inside its line), with `service` (`shelf-life-api`) and `env` (`APP_ENV`, default `local`) on every line, which Datadog and most log tools read without setup; `ecs` and `gelf` also work. Blank (the default) keeps the readable text lines. Uses Spring Boot's own structured logging, so no new library. Tests start an empty app and check both formats.
  - [ ] Slice 2b: docker compose passes `LOG_FORMAT` and `APP_ENV` to the API and caps Docker's log files so a small server's disk can't fill up (deployment config, so it waits for Abrham's review).
  - [x] Slice 2c: **Datadog-ready metrics**. The API serves `/actuator/prometheus` (Micrometer's Prometheus registry, version managed by Spring Boot), which the Datadog agent's OpenMetrics check and Prometheus read as is, with `service` and `env` tags matching the log lines. Besides the JVM, database pool and HTTP metrics, each background job (Square catalog sync, Square sales sync, morning digest) is timed as `shelflife.job` with its outcome, and `shelflife.job.last.success` says when it last finished without an error, so "no successful sales sync for an hour" can be an alert; the digest's sent and failed emails are counted. Tags never name a store. Only containers on the compose network reach the API port (nginx forwards `/api` only). Unit tests for the job metrics and both schedulers; an API test scrapes the endpoint.
- [ ] **Pilot.** Two weeks of real use at Zmarket23, fixing what the shelf teaches us.
  - [x] Slice 1: **a warning before logging the same delivery twice**. When two people log the same box, every later sale, waste entry and morning email is off. Before saving, batch entry looks at the store's open batches (`GET /api/batches?locationId`); if the same item with the same expiry date was already logged there today by the store's own clock, it says when and how much ("logged at 9:14 AM, 12 logged, 10 left") and saves only after **Log anyway**. Changing the item, date or store drops the warning and checks again. The check never blocks: if it fails, the batch is logged as before. Unit tests for the same-day rule (store day, not UTC), the wording and the screen.
  - [x] Slice 2: **find an item on the expiring list**. With the product in hand, staff type part of its name or SKU in **Find an item** and the list narrows as they type, still grouped by urgency, with "2 of 14 batches match" above it. Every word typed must appear, in any order, ignoring case and accents ("cafe" finds "Café"). The search stays after an action reloads the list, so several batches of one item can be handled in a row; a batch whose panel is open closes when it drops out of the list, and **Clear** shows everything again. The store totals above stay for the whole store. Web app only. Unit tests for the matching and wording, and for the screen.

## 10. Needs Abrham

These need a real person: accounts, money or legal decisions.

| When | What | Why |
|---|---|---|
| Now (M8 slice 3b) | Turn on **Dependency graph**, **Dependabot alerts** and **Dependabot security updates** in the repo's Settings → Code security | Security alerts for our libraries; the CI dependency review needs the graph |
| Before M6 | Free **Square Developer account**, plus an app with sandbox credentials | Square OAuth and API testing |
| Before M6 slice 2b-2 goes live | Make a **token key** (`openssl rand -base64 32`), set it as `SQUARE_TOKEN_KEY` on the server and keep a copy in a password manager | Without it, stored Square tokens can't be opened and every store must connect again |
| Before M10 | **Hosting** (for example Render, Fly.io or a small VPS; about $5–20/month) | Run the app |
| Before M10 | **Domain name** | Professional URL and email |
| Before M9 | **Billing provider** account (Stripe or Square subscriptions) | Charge customers |
| Before launch | **Privacy policy and terms of service** | Required by Square's marketplace and by law |
| Before launch | Decide **which business entity** owns it (an existing LLC or a new one), plus a business bank account | Liability and taxes |
| During M4 and the pilot | 15 minutes of feedback from Zmarket23 staff | Make it fit real shelves |
| Before pricing | Short talks with ~10 store owners | Validate the $19/month price |

## 11. How the work runs

- Work happens in small PRs, and each PR completes all or part of one milestone item and ticks it above.
- Every PR builds and passes tests in CI before it's merged.
- PRs that touch secrets, billing or production deployment always wait for Abrham's review.

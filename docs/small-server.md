# Running ShelfLife on a small server

ShelfLife fits on a 1 GB server (for example Google Cloud's free e2-micro) when it uses the
published images and the memory caps in `docker-compose.small.yml`.

1. Install Docker and Tailscale, and add a 2 GB swap file.
2. Get the code and settings:
   ```sh
   git clone https://github.com/fantaye-1/shelf-life.git && cd shelf-life
   cp .env.example .env   # then set DATABASE_PASSWORD, APP_PASSWORD and, if wanted, SQUARE_ACCESS_TOKEN
   ```
3. Start it:
   ```sh
   docker compose -f docker-compose.yml -f docker-compose.small.yml pull
   docker compose -f docker-compose.yml -f docker-compose.small.yml up -d --no-build
   ```
4. Reach it privately from your phone: `sudo tailscale serve --bg 8080`, then open the
   `https://<server>.<tailnet>.ts.net` address Tailscale prints.

To update, run the same two commands again after new changes reach `main`.

## Morning email

To get the morning expiry email, add to `.env` (Gmail shown):
```
MAIL_PROVIDER=smtp
SMTP_USERNAME=you@gmail.com
SMTP_PASSWORD=<a Gmail app password>
```
Restart with the same `up -d --no-build` command, then open **Settings** in the web app and type the
address under **Morning email** for each store (blank turns it off).

## Expiration dates from Square

At startup ShelfLife adds an "Expiration date" field to the items in the Square Dashboard. Type the
date of the stock on the shelf there (like `12/31/2026`). On the next catalog sync (every 15 minutes)
the units (or weight, for items sold by the pound) in stock that aren't in a batch yet become a batch with that date. Change the date when a
new delivery comes in.

## Backups

Back up the database every night, and copy the backups off the server: a backup on the same disk is
lost with the disk.

```sh
scripts/backup-db.sh   # writes backups/shelflife-<UTC time>.dump and keeps the newest 14
```

Run it daily at 3 AM with `crontab -e` (use the server's real shelf-life path):
```
0 3 * * * cd /home/you/shelf-life && scripts/backup-db.sh >> backups/backup.log 2>&1
```
Each backup is checked by reading it back before it is kept, and only this user can read it (it holds
sales and cost data). Set `KEEP_BACKUPS` for more or fewer, or `BACKUP_DIR` for another folder, such
as a mounted cloud drive. To copy them to your own computer now and then:
`scp you@<server>:shelf-life/backups/*.dump .`

To put a backup back (for example after a mistake, or on a new server after starting the stack once):
```sh
scripts/restore-db.sh backups/shelflife-20261222-080000Z.dump
```
It asks first, stops the API, loads the backup into a new database, and only swaps it in when the
whole backup loaded; then it starts the API again. The data from before is kept as
`shelflife_before_restore_<time>`, and the script prints how to drop it once everything looks right.

## Metrics

The API serves its metrics at `http://api:8080/actuator/prometheus` inside the compose network (not
through the web app, and not on a public port). To look at them by hand:
```sh
docker compose exec web wget -qO- http://api:8080/actuator/prometheus | grep shelflife_
```
(On the small server, add the same `-f docker-compose.yml -f docker-compose.small.yml` as above.)

The ones worth an alert, once a monitor such as the Datadog agent (its OpenMetrics check) reads them:

| Metric | Alert when |
|---|---|
| `shelflife_job_last_success_seconds{job="square.sales"}` | more than 1 hour ago (sales stopped coming off batches) |
| `shelflife_job_last_success_seconds{job="square.catalog"}` | more than 2 hours ago |
| `shelflife_job_last_success_seconds{job="digest"}` | more than 2 hours ago |
| `shelflife_digest_emails_total{outcome="failed"}` | it goes up (a store's morning email didn't send) |

A value of 0 means the job hasn't succeeded since the API started. The Square jobs only run when
`SQUARE_ACCESS_TOKEN` is set.

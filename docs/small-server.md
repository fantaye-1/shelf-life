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
Then set the store's digest address once (`PUT /api/locations/{id}` with `digestEmail`) and restart
with the same `up -d --no-build` command.

## Expiration dates from Square

At startup ShelfLife adds an "Expiration date" field to the items in the Square Dashboard. Type the
date of the stock on the shelf there (like `12/31/2026`). On the next catalog sync (every 15 minutes)
the units (or weight, for items sold by the pound) in stock that aren't in a batch yet become a batch with that date. Change the date when a
new delivery comes in.

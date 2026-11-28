#!/bin/sh
# Runs when the web container starts (nginx's /docker-entrypoint.d): turns APP_USERNAME and
# APP_PASSWORD into the password file nginx checks. The password is stored hashed (SHA-512 crypt),
# never in plain text, and the container refuses to start without one.
set -eu

if [ -z "${APP_USERNAME:-}" ] || [ -z "${APP_PASSWORD:-}" ]; then
    echo "shelflife: set APP_USERNAME and APP_PASSWORD in .env; refusing to start without a password" >&2
    exit 1
fi
if [ "${#APP_PASSWORD}" -lt 12 ]; then
    echo "shelflife: APP_PASSWORD must be at least 12 characters" >&2
    exit 1
fi

hash=$(printf '%s' "$APP_PASSWORD" | openssl passwd -6 -stdin)
umask 077
printf '%s:%s\n' "$APP_USERNAME" "$hash" > /etc/nginx/.htpasswd
chown nginx /etc/nginx/.htpasswd 2>/dev/null || true
echo "shelflife: password sign-in is on for user $APP_USERNAME"

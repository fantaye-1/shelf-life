# ShelfLife web image: build the Angular app, then serve it with nginx.
# nginx also forwards /api to the API container, so the browser talks to one address.

FROM node:22-alpine AS build
WORKDIR /web
ENV NG_CLI_ANALYTICS=false
COPY package.json package-lock.json ./
RUN npm ci --no-audit --no-fund
COPY . .
RUN npm run build

FROM nginx:1.27-alpine
# openssl hashes the sign-in password at startup (see 10-shelflife-password.sh).
RUN apk add --no-cache openssl
COPY nginx.conf /etc/nginx/conf.d/default.conf
COPY --chmod=755 10-shelflife-password.sh /docker-entrypoint.d/10-shelflife-password.sh
COPY --from=build /web/dist/shelf-life-web/browser /usr/share/nginx/html
EXPOSE 80

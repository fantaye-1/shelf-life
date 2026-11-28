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
COPY nginx.conf /etc/nginx/conf.d/default.conf
COPY --from=build /web/dist/shelf-life-web/browser /usr/share/nginx/html
EXPOSE 80

FROM node:24.24.0-bookworm-slim AS build
WORKDIR /build
COPY frontend/package.json frontend/package-lock.json ./
RUN npm ci
COPY frontend/index.html frontend/tsconfig.json frontend/vite.config.mjs ./
COPY packages/configuration-schemas/examples/reading-tracker.json /packages/configuration-schemas/examples/
COPY frontend/src src
RUN npm run build

FROM nginx:1.30.9-alpine
RUN apk add --no-cache --upgrade 'busybox>=1.37.0-r35' 'busybox-binsh>=1.37.0-r35' 'ssl_client>=1.37.0-r35'
COPY infrastructure/proxy/gateway.conf /etc/nginx/nginx.conf
COPY --from=build /build/dist /srv/lifeos
USER 10001:10001
ENTRYPOINT ["nginx", "-g", "daemon off;"]

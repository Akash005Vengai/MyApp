FROM node:24.24.0-bookworm-slim AS build
WORKDIR /build
COPY frontend/package.json frontend/package-lock.json ./
RUN npm ci
COPY frontend/index.html frontend/tsconfig.json frontend/vite.config.mjs ./
COPY frontend/src src
RUN npm run build

FROM nginx:1.30.9-alpine
COPY infrastructure/proxy/gateway.conf /etc/nginx/nginx.conf
COPY --from=build /build/dist /srv/lifeos
USER 10001:10001
ENTRYPOINT ["nginx", "-g", "daemon off;"]

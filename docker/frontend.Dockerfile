# syntax=docker/dockerfile:1

FROM oven/bun:1.4.5 AS build
WORKDIR /app
COPY frontend/package.json frontend/bun.lock ./
RUN bun install --frozen-lockfile
COPY frontend/index.html frontend/tsconfig.json frontend/vite.config.ts ./
COPY frontend/src ./src
RUN bun run build

FROM oven/bun:1.4.5
WORKDIR /app
COPY --from=build /app/dist ./dist
COPY frontend/server.ts ./
USER bun
EXPOSE 3000
CMD ["bun", "server.ts"]

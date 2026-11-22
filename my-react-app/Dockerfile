# --- Build stage: compile the production bundle ---
FROM node:22-alpine AS build

WORKDIR /app

# the lockfile too, and npm ci: the image's node_modules is exactly what the lockfile says. In
# development the compose front_end volume is first filled from it, and its `npm install` then has
# nothing to reconcile (an install without the lockfile made npm fail on optional packages)
COPY package.json package-lock.json ./
RUN npm ci

COPY . .

RUN npm run build

# --- Runtime stage: serve the static dist/ output, not the Vite dev server ---
# The dev server rejects requests whose Host header isn't localhost, which is
# what a reverse proxy sends. `serve` has no such check.
FROM node:22-alpine

WORKDIR /app
RUN npm install -g serve

COPY --from=build /app/dist ./dist

EXPOSE 5173

# -s = SPA fallback (unmatched routes serve index.html, required for
# react-router-dom client-side routing). $PORT if the host sets one, else 5173.
CMD ["sh", "-c", "serve -s dist -l ${PORT:-5173}"]

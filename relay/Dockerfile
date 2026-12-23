# The build context is the REPO ROOT (see relay/cloudbuild.yaml): the
# relay compiles shared server cores from functions/src (usage ledger,
# entitlement, BYOK vault/KMS, callable rate limiter), so the image
# build needs relay/ and functions/src side by side. Paths below are
# root-relative.
FROM node:22-slim AS build
WORKDIR /app
COPY relay/package.json relay/package-lock.json ./relay/
RUN cd relay && npm ci
COPY functions/src ./functions/src
COPY relay/tsconfig.json ./relay/tsconfig.json
COPY relay/src ./relay/src
RUN cd relay && npm run build

FROM node:22-slim
WORKDIR /app
ENV NODE_ENV=production
COPY relay/package.json relay/package-lock.json ./relay/
RUN cd relay && npm ci --omit=dev
COPY --from=build --chown=node:node /app/relay/lib ./relay/lib
WORKDIR /app/relay
# Non-root runtime: files above are world-readable (npm ci output) or
# node-owned (compiled lib), so the `node` user can read/execute them.
USER node
CMD ["node", "lib/relay/src/index.js"]

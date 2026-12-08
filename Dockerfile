FROM node:22-alpine AS builder
WORKDIR /app

COPY package.json package-lock.json ./
RUN npm ci --ignore-scripts

COPY index.html tsconfig.json tsconfig.node.json tsconfig.server.json vite.config.ts server.ts ./
COPY public ./public
COPY src ./src
COPY scripts ./scripts

RUN npm run build && npm run build:server

FROM node:22-alpine AS runner
WORKDIR /app

ENV NODE_ENV=production
ENV HOST=0.0.0.0
ENV PORT=3000
ENV FM_PUBLIC_WEB=1

COPY --from=builder /app/package.json ./
COPY --from=builder /app/dist ./dist
COPY --from=builder /app/dist-server ./dist-server
COPY --from=builder /app/node_modules ./node_modules

EXPOSE 3000

CMD ["node", "dist-server/server.cjs", "--web"]

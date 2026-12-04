FROM node:22-alpine
WORKDIR /app
COPY package.json ./
RUN npm install --omit=dev --ignore-scripts --no-audit --no-fund && npm cache clean --force
COPY --chown=node:node index.html server.mjs account-vault.mjs offline-issuer.mjs activation-adapter.mjs catalog-adapter.mjs media-adapter.mjs auxiliary-adapter.mjs sw.js manifest.webmanifest ./
COPY --chown=node:node src ./src
COPY --chown=node:node assets ./assets
USER node
ENV HOST=0.0.0.0 PORT=8080
EXPOSE 8080
CMD ["node","server.mjs"]

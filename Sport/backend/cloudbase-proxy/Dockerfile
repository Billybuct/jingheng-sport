FROM node:24-bookworm-slim
WORKDIR /app
COPY package.json server.mjs upstream-ca.crt ./
ENV HOST=0.0.0.0 PORT=3000 \
    UPSTREAM_ORIGIN=https://175-27-157-245.nip.io \
    UPSTREAM_CA_FILE=/app/upstream-ca.crt
EXPOSE 3000
USER node
CMD ["node", "server.mjs"]

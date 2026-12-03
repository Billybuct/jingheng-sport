FROM node:24-bookworm-slim
WORKDIR /app
COPY server.mjs provision.mjs provision-batch.mjs smoke-login.mjs package.json ./
COPY ["Agent Prompt.md", "./Agent Prompt.md"]
COPY lib ./lib
RUN mkdir /data && chown node:node /data
USER node
ENV HOST=0.0.0.0 PORT=18765 SQLITE_PATH=/data/mobile.sqlite
EXPOSE 18765
HEALTHCHECK --interval=30s --timeout=3s --start-period=10s --retries=3 \
  CMD ["node", "-e", "fetch('http://127.0.0.1:18765/v1/health/ready').then(r=>{if(!r.ok)process.exit(1)}).catch(()=>process.exit(1))"]
CMD ["node", "server.mjs"]

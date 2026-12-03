import http from 'node:http';
import https from 'node:https';
import {readFileSync} from 'node:fs';
import {pathToFileURL} from 'node:url';

const HOP_BY_HOP_HEADERS = new Set([
  'connection', 'keep-alive', 'proxy-authenticate', 'proxy-authorization',
  'te', 'trailer', 'transfer-encoding', 'upgrade',
]);
const MAX_BODY_BYTES = 2 * 1024 * 1024;

function positiveInteger(value, fallback) {
  const parsed = Number(value ?? fallback);
  if (!Number.isInteger(parsed) || parsed < 1 || parsed > 65535) throw new Error('invalid port');
  return parsed;
}

function upstreamUrl(value) {
  const parsed = new URL(value);
  if (!['http:', 'https:'].includes(parsed.protocol) || parsed.username || parsed.password || parsed.search || parsed.hash || parsed.pathname !== '/') {
    throw new Error('UPSTREAM_ORIGIN must be a plain HTTP or HTTPS origin');
  }
  const privateIpv4 = /^(?:127\.0\.0\.1|10(?:\.\d{1,3}){3}|192\.168(?:\.\d{1,3}){2}|172\.(?:1[6-9]|2\d|3[01])(?:\.\d{1,3}){2})$/u;
  const productionHost = '175-27-157-245.nip.io';
  if (parsed.protocol === 'http:' && !privateIpv4.test(parsed.hostname)) {
    throw new Error('plain HTTP upstreams must use an RFC1918 address');
  }
  if (parsed.protocol === 'https:' && parsed.hostname !== productionHost) {
    throw new Error(`HTTPS upstream must use ${productionHost}`);
  }
  return parsed;
}

function cleanHeaders(headers) {
  const result = {};
  for (const [name, value] of Object.entries(headers)) {
    if (value !== undefined && !HOP_BY_HOP_HEADERS.has(name.toLowerCase())) result[name] = value;
  }
  return result;
}

function json(response, status, body) {
  const payload = Buffer.from(JSON.stringify(body));
  response.writeHead(status, {
    'cache-control': 'no-store',
    'content-length': payload.length,
    'content-type': 'application/json; charset=utf-8',
    'x-content-type-options': 'nosniff',
  });
  response.end(payload);
}

export function createProxy(options = {}) {
  const upstream = upstreamUrl(options.upstreamOrigin ?? process.env.UPSTREAM_ORIGIN ?? 'https://175-27-157-245.nip.io');
  const upstreamCa = upstream.protocol === 'https:'
    ? (options.upstreamCa ?? readFileSync(options.upstreamCaFile ?? process.env.UPSTREAM_CA_FILE ?? '/app/upstream-ca.crt'))
    : undefined;
  if (upstream.protocol === 'https:' && upstreamCa.length === 0) throw new Error('upstream CA is empty');
  const requestTimeoutMs = Number(options.requestTimeoutMs ?? process.env.UPSTREAM_TIMEOUT_MS ?? 90_000);
  if (!Number.isInteger(requestTimeoutMs) || requestTimeoutMs < 1_000 || requestTimeoutMs > 120_000) {
    throw new Error('invalid upstream timeout');
  }

  return http.createServer((request, response) => {
    let target;
    try {
      target = new URL(request.url ?? '/', 'http://edge.invalid');
    } catch {
      json(response, 400, {error: 'invalid_request'});
      return;
    }
    if (target.pathname === '/') {
      json(response, 200, {status: 'ok', service: 'sport-edge-proxy'});
      return;
    }
    if (target.origin !== 'http://edge.invalid' || !(target.pathname === '/v1' || target.pathname.startsWith('/v1/'))) {
      json(response, 404, {error: 'not_found'});
      return;
    }

    const headers = cleanHeaders(request.headers);
    delete headers['x-forwarded-for'];
    delete headers['x-real-ip'];
    headers.host = upstream.host;
    headers['x-forwarded-proto'] = 'https';

    let completed = false;
    const requester = upstream.protocol === 'https:' ? https : http;
    const outgoing = requester.request({
      protocol: upstream.protocol,
      hostname: upstream.hostname,
      port: upstream.port,
      method: request.method,
      path: `${target.pathname}${target.search}`,
      headers,
      timeout: requestTimeoutMs,
      ...(upstream.protocol === 'https:' ? {
        ca: upstreamCa,
        rejectUnauthorized: true,
        servername: upstream.hostname,
      } : {}),
    }, upstreamResponse => {
      completed = true;
      response.writeHead(upstreamResponse.statusCode ?? 502, cleanHeaders(upstreamResponse.headers));
      upstreamResponse.pipe(response);
    });

    outgoing.on('timeout', () => outgoing.destroy(new Error('upstream timeout')));
    outgoing.on('error', () => {
      if (!completed && !response.headersSent) json(response, 502, {error: 'upstream_unavailable'});
      else response.destroy();
    });
    request.on('aborted', () => outgoing.destroy());

    let received = 0;
    request.on('data', chunk => {
      received += chunk.length;
      if (received > MAX_BODY_BYTES) {
        outgoing.destroy();
        if (!response.headersSent) json(response, 413, {error: 'request_too_large'});
        return;
      }
      outgoing.write(chunk);
    });
    request.on('end', () => outgoing.end());
    request.on('error', () => outgoing.destroy());
  });
}

if (process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href) {
  const host = process.env.HOST || '0.0.0.0';
  const port = positiveInteger(process.env.PORT, 3000);
  const server = createProxy();
  server.listen(port, host, () => console.log(JSON.stringify({level: 'info', event: 'proxy.ready', host, port})));
}

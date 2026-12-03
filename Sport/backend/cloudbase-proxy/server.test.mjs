import assert from 'node:assert/strict';
import http from 'node:http';
import test from 'node:test';
import {createProxy} from './server.mjs';

async function listen(server, host = '127.0.0.1') {
  await new Promise((resolve, reject) => server.listen(0, host, error => error ? reject(error) : resolve()));
  return server.address().port;
}

async function close(server) {
  await new Promise(resolve => server.close(resolve));
}

test('root readiness is local and only v1 requests reach the private upstream', async () => {
  const seen = [];
  const upstream = http.createServer((request, response) => {
    let body = '';
    request.setEncoding('utf8');
    request.on('data', chunk => { body += chunk; });
    request.on('end', () => {
      seen.push({url: request.url, authorization: request.headers.authorization, forwarded: request.headers['x-forwarded-proto'], body});
      response.writeHead(201, {'content-type': 'application/json', connection: 'close'});
      response.end(JSON.stringify({accepted: true}));
    });
  });
  const upstreamPort = await listen(upstream, '127.0.0.1');
  const proxy = createProxy({upstreamOrigin: `http://127.0.0.1:${upstreamPort}`});
  const proxyPort = await listen(proxy);
  try {
    const ready = await fetch(`http://127.0.0.1:${proxyPort}/`);
    assert.equal(ready.status, 200);
    assert.deepEqual(await ready.json(), {status: 'ok', service: 'sport-edge-proxy'});

    const missing = await fetch(`http://127.0.0.1:${proxyPort}/admin`);
    assert.equal(missing.status, 404);
    assert.equal(seen.length, 0);

    const forwarded = await fetch(`http://127.0.0.1:${proxyPort}/v1/login?source=apk`, {
      method: 'POST',
      headers: {authorization: 'Bearer test-token', 'content-type': 'application/json'},
      body: JSON.stringify({username: 'pilot'}),
    });
    assert.equal(forwarded.status, 201);
    assert.deepEqual(await forwarded.json(), {accepted: true});
    assert.deepEqual(seen, [{
      url: '/v1/login?source=apk',
      authorization: 'Bearer test-token',
      forwarded: 'https',
      body: JSON.stringify({username: 'pilot'}),
    }]);
  } finally {
    await close(proxy);
    await close(upstream);
  }
});

test('unavailable upstream returns a bounded error without leaking internals', async () => {
  const proxy = createProxy({upstreamOrigin: 'http://127.0.0.1:1', requestTimeoutMs: 1_000});
  const port = await listen(proxy);
  try {
    const response = await fetch(`http://127.0.0.1:${port}/v1/health`);
    assert.equal(response.status, 502);
    assert.deepEqual(await response.json(), {error: 'upstream_unavailable'});
  } finally {
    await close(proxy);
  }
});

test('upstream allowlist rejects public plain HTTP and unapproved HTTPS hosts', () => {
  assert.throws(
    () => createProxy({upstreamOrigin: 'http://example.com'}),
    /plain HTTP upstreams must use an RFC1918 address/u,
  );
  assert.throws(
    () => createProxy({upstreamOrigin: 'https://example.com', upstreamCa: Buffer.from('test')}),
    /HTTPS upstream must use 175-27-157-245\.nip\.io/u,
  );
});

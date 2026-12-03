import {readFile} from 'node:fs/promises';

function required(name) {
  const value = String(process.env[name] || '').trim();
  if (!value) throw new Error(`Set ${name} explicitly`);
  return value;
}

function endpoint(raw) {
  const parsed = new URL(raw);
  if (parsed.username || parsed.password || parsed.search || parsed.hash) throw new Error('SPORT_API_URL must not contain credentials, query, or fragment');
  const local = ['localhost', '127.0.0.1', '::1'].includes(parsed.hostname);
  if (parsed.protocol !== 'https:' && !(parsed.protocol === 'http:' && local)) throw new Error('SPORT_API_URL must use HTTPS (loopback HTTP is allowed for local smoke tests)');
  parsed.pathname = parsed.pathname.replace(/\/+$/u, '');
  return parsed.toString().replace(/\/$/u, '');
}

async function jsonRequest(base, path, {method = 'GET', token, body} = {}) {
  const response = await fetch(`${base}${path}`, {
    method,
    redirect: 'manual',
    signal: AbortSignal.timeout(20_000),
    headers: {
      Accept: 'application/json',
      ...(token ? {Authorization: `Bearer ${token}`} : {}),
      ...(body ? {'Content-Type': 'application/json'} : {}),
    },
    ...(body ? {body: JSON.stringify(body)} : {}),
  });
  const type = response.headers.get('content-type') || '';
  if (!type.toLowerCase().startsWith('application/json')) throw new Error(`${path} returned non-JSON HTTP ${response.status}`);
  const value = await response.json();
  if (!response.ok) throw new Error(`${path} failed: HTTP ${response.status} ${value.error || 'unknown_error'}`);
  return value;
}

const base = endpoint(required('SPORT_API_URL'));
let username = String(process.env.DUO_SMOKE_USERNAME || '').trim();
let password = String(process.env.DUO_SMOKE_PASSWORD || '');
const batchFile = String(process.env.DUO_BATCH_FILE || '').trim();
if (batchFile) {
  const parsed = JSON.parse(await readFile(batchFile, 'utf8'));
  const account = parsed?.accounts?.[0];
  if (!account) throw new Error('DUO_BATCH_FILE contains no accounts');
  username = account.username;
  password = account.password;
}
if (!username || !password) throw new Error('Set DUO_BATCH_FILE or DUO_SMOKE_USERNAME and DUO_SMOKE_PASSWORD');

const ready = await jsonRequest(base, '/v1/health/ready');
if (ready.status !== 'ok' || ready.service !== 'sport-api' || ready.database !== 'ready') throw new Error('Readiness response is not Sport API');
const login = await jsonRequest(base, '/v1/login', {method: 'POST', body: {username, password}});
const token = login.token;
if (!token || !['athlete', 'patient'].includes(login.user?.role)) throw new Error('Login returned an unsupported Sport user');
const me = await jsonRequest(base, '/v1/me', {token});
if (me.user?.id !== login.user.id) throw new Error('/v1/me user mismatch');
await Promise.all([
  jsonRequest(base, '/v1/sport/profile', {token}),
  jsonRequest(base, '/v1/sport/state', {token}),
]);
await jsonRequest(base, '/v1/logout', {method: 'POST', token, body: {}});
console.log(JSON.stringify({ok: true, endpoint: base, user: me.user, checks: ['ready', 'login', 'me', 'profile', 'state', 'logout']}));

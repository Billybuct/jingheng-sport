import {isIP} from 'node:net';

function configError(name, reason) {
  throw new Error(`invalid_configuration:${name}:${reason}`);
}

function text(env, name, fallback, {min = 1, max = 1024, allowEmpty = false} = {}) {
  const raw = env[name] ?? fallback;
  if (raw === undefined || raw === null) configError(name, 'required');
  const value = String(raw).trim();
  if (!allowEmpty && value.length === 0) configError(name, 'required');
  if (value.length < min || value.length > max || /[\0\r\n]/u.test(value)) configError(name, 'invalid');
  return value;
}

function integer(env, name, fallback, min, max) {
  const raw = env[name] ?? fallback;
  if (raw === undefined || raw === null || !/^\d+$/u.test(String(raw).trim())) configError(name, 'integer_required');
  const value = Number(raw);
  if (!Number.isSafeInteger(value) || value < min || value > max) configError(name, `range_${min}_${max}`);
  return value;
}

function boolean(env, name, fallback = false) {
  const raw = env[name];
  if (raw === undefined) return fallback;
  if (/^(1|true|yes)$/iu.test(String(raw).trim())) return true;
  if (/^(0|false|no)$/iu.test(String(raw).trim())) return false;
  configError(name, 'boolean_required');
}

function optionalResourceId(env, name) {
  const raw = env[name];
  if (raw === undefined || raw === null || String(raw).trim() === '') return null;
  const value = String(raw).trim();
  if (!/^[\p{L}\p{N}][\p{L}\p{N}._:@-]{0,99}$/u.test(value)) configError(name, 'invalid_resource_id');
  return value;
}

function host(env) {
  const value = text(env, 'HOST', '127.0.0.1', {max: 253});
  if (value === 'localhost' || isIP(value) || /^(?!-)[a-z0-9-]+(?:\.(?!-)[a-z0-9-]+)*$/iu.test(value)) return value;
  configError('HOST', 'invalid_host');
}

function localDeepSeekHost(hostname) {
  const host = hostname.toLowerCase().replace(/^\[|\]$/gu, '');
  if (host === 'localhost' || host === 'host.docker.internal' || host.endsWith('.localhost') || host.endsWith('.local')) return true;
  const version = isIP(host);
  if (version === 6) return host === '::1' || host.startsWith('fc') || host.startsWith('fd') || /^fe[89ab]/u.test(host);
  if (version !== 4) return false;
  const parts = host.split('.').map(Number);
  return parts[0] === 10 || parts[0] === 127
    || (parts[0] === 192 && parts[1] === 168)
    || (parts[0] === 172 && parts[1] >= 16 && parts[1] <= 31);
}

function url(env, allowRemote) {
  const raw = text(env, 'DEEPSEEK_BASE_URL', 'http://127.0.0.1:11434/v1', {max: 2048});
  let parsed;
  try { parsed = new URL(raw); } catch { configError('DEEPSEEK_BASE_URL', 'invalid_url'); }
  if (!['http:', 'https:'].includes(parsed.protocol) || parsed.username || parsed.password || parsed.search || parsed.hash) {
    configError('DEEPSEEK_BASE_URL', 'http_url_without_credentials_query_or_fragment_required');
  }
  if (!allowRemote && !localDeepSeekHost(parsed.hostname)) {
    configError('DEEPSEEK_BASE_URL', 'local_or_private_host_required_unless_DEEPSEEK_ALLOW_REMOTE=true');
  }
  parsed.pathname = parsed.pathname.replace(/\/+$/u, '') || '/';
  return parsed.toString().replace(/\/$/u, '');
}

/**
 * Read and validate all service configuration. Secrets remain in the returned
 * in-memory object and are intentionally omitted by publicConfig().
 */
export function loadConfig(env = process.env, {requireDatabase = true} = {}) {
  const sqlitePath = env.SQLITE_PATH == null || String(env.SQLITE_PATH).trim() === ''
    ? (requireDatabase ? configError('SQLITE_PATH', 'required') : ':memory:')
    : text(env, 'SQLITE_PATH', undefined, {max: 4096});
  const deepseekApiKey = text(env, 'DEEPSEEK_API_KEY', '', {min: 0, max: 4096, allowEmpty: true}) || null;
  const deepseekAllowRemote = boolean(env, 'DEEPSEEK_ALLOW_REMOTE', false);
  const deepseekApiMode = text(env, 'DEEPSEEK_API_MODE', 'ollama', {max: 16});
  if (!['ollama', 'openai'].includes(deepseekApiMode)) configError('DEEPSEEK_API_MODE', 'ollama_or_openai_required');
  const result = {
    host: host(env),
    port: integer(env, 'PORT', 18765, 1, 65535),
    sqlitePath,
    tokenTtlMs: integer(env, 'TOKEN_TTL_MS', 8 * 60 * 60 * 1000, 60_000, 30 * 24 * 60 * 60 * 1000),
    bodyLimitBytes: integer(env, 'BODY_LIMIT_BYTES', 512 * 1024, 1024, 1024 * 1024),
    loginRateLimit: integer(env, 'LOGIN_RATE_LIMIT', 8, 1, 100),
    loginWindowMs: integer(env, 'LOGIN_WINDOW_MS', 15 * 60 * 1000, 10_000, 24 * 60 * 60 * 1000),
    localDemoUserId: optionalResourceId(env, 'SPORT_LOCAL_DEMO_USER_ID'),
    deepseek: Object.freeze({
      baseUrl: url(env, deepseekAllowRemote),
      apiMode: deepseekApiMode,
      disableThinking: boolean(env, 'DEEPSEEK_DISABLE_THINKING', false),
      model: text(env, 'DEEPSEEK_MODEL', 'deepseek-r1:7b', {max: 128}),
      apiKey: deepseekApiKey,
      timeoutMs: integer(env, 'DEEPSEEK_TIMEOUT_MS', 30_000, 1000, 120_000),
      maxConcurrency: integer(env, 'DEEPSEEK_MAX_CONCURRENCY', 4, 1, 32),
      maxQueue: integer(env, 'DEEPSEEK_MAX_QUEUE', 32, 0, 10_000),
      queueTimeoutMs: integer(env, 'DEEPSEEK_QUEUE_TIMEOUT_MS', 10_000, 100, 120_000),
      maxRequestBytes: integer(env, 'DEEPSEEK_MAX_REQUEST_BYTES', 128 * 1024, 1024, 8 * 1024 * 1024),
      maxResponseBytes: integer(env, 'DEEPSEEK_MAX_RESPONSE_BYTES', 256 * 1024, 1024, 8 * 1024 * 1024),
      allowRemote: deepseekAllowRemote,
    }),
    agent: Object.freeze({
      historyLimit: integer(env, 'AGENT_HISTORY_LIMIT', 12, 0, 50),
      maxInputChars: integer(env, 'AGENT_MAX_INPUT_CHARS', 4000, 1, 20_000),
      maxOutputTokens: integer(env, 'AGENT_MAX_OUTPUT_TOKENS', 1000, 64, 8192),
    }),
  };
  return Object.freeze(result);
}

/** Safe for health responses and structured logs. Never includes API keys. */
export function publicConfig(config) {
  return {
    host: config.host,
    port: config.port,
    tokenTtlMs: config.tokenTtlMs,
    bodyLimitBytes: config.bodyLimitBytes,
    loginRateLimit: config.loginRateLimit,
    loginWindowMs: config.loginWindowMs,
    localDemoEnabled: config.localDemoUserId !== null,
    deepseek: {
      apiMode: config.deepseek.apiMode,
      disableThinking: config.deepseek.disableThinking,
      model: config.deepseek.model,
      timeoutMs: config.deepseek.timeoutMs,
      maxConcurrency: config.deepseek.maxConcurrency,
      maxQueue: config.deepseek.maxQueue,
      queueTimeoutMs: config.deepseek.queueTimeoutMs,
      maxRequestBytes: config.deepseek.maxRequestBytes,
      maxResponseBytes: config.deepseek.maxResponseBytes,
      configured: true,
    },
    agent: {...config.agent},
  };
}


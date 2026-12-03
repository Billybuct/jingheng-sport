const IDENTIFIER = /^[\p{L}\p{N}][\p{L}\p{N}._:@-]{0,127}$/u;

export class HttpError extends Error {
  constructor(status, code, details = undefined) {
    super(code);
    this.name = 'HttpError';
    this.status = status;
    this.code = code;
    this.details = details;
  }
}

export function fail(status, code, details) {
  throw new HttpError(status, code, details);
}

export function requireRole(user, roles) {
  if (!user || !roles.includes(user.role)) fail(403, 'forbidden_role');
  return user;
}

export function plainObject(value, name = 'body') {
  if (value === null || typeof value !== 'object' || Array.isArray(value) || Object.getPrototypeOf(value) !== Object.prototype) {
    fail(400, 'invalid_object', {field: name});
  }
  return value;
}

export function exactKeys(value, {required = [], optional = []} = {}, name = 'body') {
  plainObject(value, name);
  const allowed = new Set([...required, ...optional]);
  const unknown = Object.keys(value).filter(key => !allowed.has(key));
  const missing = required.filter(key => !(key in value));
  if (unknown.length || missing.length) fail(400, 'invalid_fields', {field: name, unknown, missing});
  return value;
}

export function string(value, {name = 'value', min = 0, max = 1024, trim = false, pattern, nullable = false} = {}) {
  if (value === null && nullable) return null;
  if (typeof value !== 'string') fail(400, 'invalid_string', {field: name});
  const result = trim ? value.trim() : value;
  if (result.length < min || result.length > max || /\0/u.test(result) || (pattern && !pattern.test(result))) {
    fail(400, 'invalid_string', {field: name});
  }
  return result;
}

export function enumValue(value, values, name = 'value') {
  if (!values.includes(value)) fail(400, 'invalid_enum', {field: name, allowed: values});
  return value;
}

export function integer(value, {name = 'value', min = Number.MIN_SAFE_INTEGER, max = Number.MAX_SAFE_INTEGER} = {}) {
  if (!Number.isSafeInteger(value) || value < min || value > max) fail(400, 'invalid_integer', {field: name, min, max});
  return value;
}

export function finiteNumber(value, {name = 'value', min = -Number.MAX_VALUE, max = Number.MAX_VALUE, nullable = false} = {}) {
  if (value === null && nullable) return null;
  if (typeof value !== 'number' || !Number.isFinite(value) || value < min || value > max) {
    fail(400, 'invalid_number', {field: name, min, max});
  }
  return value;
}

export function booleanValue(value, name = 'value') {
  if (typeof value !== 'boolean') fail(400, 'invalid_boolean', {field: name});
  return value;
}

export function isoDate(value, name = 'date') {
  string(value, {name, min: 10, max: 10, pattern: /^\d{4}-\d{2}-\d{2}$/u});
  const time = Date.parse(`${value}T00:00:00.000Z`);
  if (!Number.isFinite(time) || new Date(time).toISOString().slice(0, 10) !== value) fail(400, 'invalid_date', {field: name});
  return value;
}

export function resourceId(value, name = 'id') {
  return string(value, {name, min: 1, max: 128, pattern: IDENTIFIER});
}

export function pathId(segment, name = 'id') {
  let decoded;
  try { decoded = decodeURIComponent(segment); } catch { fail(400, 'invalid_path_parameter', {field: name}); }
  return resourceId(decoded, name);
}

export function encodeCursor(value) {
  return Buffer.from(JSON.stringify(value), 'utf8').toString('base64url');
}

export function decodeCursor(value, name = 'cursor') {
  if (value === null || value === undefined || value === '') return null;
  string(value, {name, min: 2, max: 1024, pattern: /^[A-Za-z0-9_-]+$/u});
  try {
    const decoded = Buffer.from(value, 'base64url').toString('utf8');
    const parsed = JSON.parse(decoded);
    validateJsonValue(parsed, {name, maxBytes: 2048, maxDepth: 4, maxNodes: 20});
    return parsed;
  } catch (error) {
    if (error instanceof HttpError) throw error;
    fail(400, 'invalid_cursor', {field: name});
  }
}

export function pagination(searchParams, {defaultLimit = 50, maxLimit = 100} = {}) {
  const raw = searchParams.get('limit');
  const limit = raw === null ? defaultLimit : Number(raw);
  if (!Number.isSafeInteger(limit) || limit < 1 || limit > maxLimit) fail(400, 'invalid_page_limit', {max: maxLimit});
  return {limit, cursor: decodeCursor(searchParams.get('cursor'))};
}

export function validateJsonValue(value, {name = 'value', maxBytes = 256 * 1024, maxDepth = 12, maxNodes = 5000} = {}) {
  let encoded;
  try { encoded = JSON.stringify(value); } catch { fail(400, 'invalid_json_value', {field: name}); }
  if (encoded === undefined || Buffer.byteLength(encoded, 'utf8') > maxBytes) fail(400, 'json_value_too_large', {field: name, maxBytes});
  let nodes = 0;
  const visit = (item, depth) => {
    nodes += 1;
    if (nodes > maxNodes || depth > maxDepth) fail(400, 'json_value_too_complex', {field: name});
    if (item === null || typeof item === 'string' || typeof item === 'boolean') return;
    if (typeof item === 'number') {
      if (!Number.isFinite(item)) fail(400, 'invalid_json_value', {field: name});
      return;
    }
    if (Array.isArray(item)) { item.forEach(child => visit(child, depth + 1)); return; }
    if (typeof item !== 'object' || Object.getPrototypeOf(item) !== Object.prototype) fail(400, 'invalid_json_value', {field: name});
    for (const [key, child] of Object.entries(item)) {
      if (['__proto__', 'prototype', 'constructor'].includes(key)) fail(400, 'invalid_json_key', {field: name});
      visit(child, depth + 1);
    }
  };
  visit(value, 0);
  return value;
}

export function optional(value, validator) {
  return value === undefined ? undefined : validator(value);
}


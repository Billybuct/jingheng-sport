import {createServer} from 'node:http';
import {createHash, randomUUID} from 'node:crypto';
import {isDeepStrictEqual} from 'node:util';
import {audit, migrationVersion, transaction} from './database.mjs';
import {
  authenticate, canUseSport, issueToken, publicUser, scopePatient, sha256, verifyPassword,
} from './auth.mjs';
import {
  booleanValue, encodeCursor, enumValue, exactKeys, fail, finiteNumber, HttpError, integer,
  isoDate, pagination, pathId, requireRole, resourceId, string,
} from './validation.mjs';
import {
  parseSportProfile, sportProfileDto, sportStateDto, summarizeSportContext,
  validateSportStateSnapshot,
} from './sport-domain.mjs';
import {buildSportMessages, createDeepSeekClient, DeepSeekError} from './deepseek.mjs';

const SERVICE_VERSION = '1.0.0';
const DEFAULT_CONFIG = Object.freeze({
  tokenTtlMs: 8 * 60 * 60 * 1000,
  bodyLimitBytes: 512 * 1024,
  loginRateLimit: 8,
  loginWindowMs: 15 * 60 * 1000,
  localDemoUserId: null,
  deepseek: Object.freeze({
    baseUrl: 'http://127.0.0.1:11434/v1', model: 'deepseek-r1:7b', apiKey: null,
    timeoutMs: 30_000, maxConcurrency: 4,
  }),
  agent: Object.freeze({historyLimit: 12, maxInputChars: 4000, maxOutputTokens: 1000}),
});

const isoNow = () => new Date().toISOString();
const response = (body, status = 200) => ({status, body});
const digestJson = value => createHash('sha256').update(JSON.stringify(value)).digest('hex');

function safeRequestId(value) {
  return typeof value === 'string' && /^[A-Za-z0-9._-]{8,128}$/u.test(value) ? value : randomUUID();
}

function normalizedConfig(config = {}) {
  return {
    ...DEFAULT_CONFIG,
    ...config,
    deepseek: {...DEFAULT_CONFIG.deepseek, ...(config.deepseek || {})},
    agent: {...DEFAULT_CONFIG.agent, ...(config.agent || {})},
  };
}

async function readJson(req, limit) {
  if (!['POST', 'PUT', 'PATCH'].includes(req.method)) return {};
  const type = String(req.headers['content-type'] || '').toLowerCase();
  if (!type.startsWith('application/json')) fail(415, 'json_required');
  const declared = Number(req.headers['content-length']);
  if (Number.isFinite(declared) && declared > limit) fail(413, 'body_too_large');
  const chunks = [];
  let length = 0;
  for await (const chunk of req) {
    length += chunk.length;
    if (length > limit) fail(413, 'body_too_large');
    chunks.push(chunk);
  }
  let body;
  try { body = JSON.parse(Buffer.concat(chunks).toString('utf8') || '{}'); }
  catch { fail(400, 'invalid_json'); }
  if (!body || typeof body !== 'object' || Array.isArray(body) || Object.getPrototypeOf(body) !== Object.prototype) {
    fail(400, 'invalid_json');
  }
  return body;
}

function cursorClause(cursor) {
  if (cursor === null) return null;
  if (!Array.isArray(cursor) || cursor.length !== 2 || typeof cursor[0] !== 'string' || typeof cursor[1] !== 'string') {
    fail(400, 'invalid_cursor');
  }
  return cursor;
}

function pageRows(rows, limit, map) {
  const hasMore = rows.length > limit;
  const selected = hasMore ? rows.slice(0, limit) : rows;
  const last = selected.at(-1);
  return {
    items: selected.map(map),
    page: {
      limit,
      has_more: hasMore,
      next_cursor: hasMore && last ? encodeCursor([last._cursor_time, last._cursor_id]) : null,
    },
  };
}

function userAccountDto(row) {
  return {
    id: row.id, name: row.name, role: row.role, identifier: row.identifier,
    status: row.status, version: Number(row.version || 1),
  };
}

function patientSummaryDto(row) {
  return {id: row.id, name: row.name, affected_side: row.affected_side ?? null};
}

function profileDto(row) {
  if (!row) return null;
  return {
    id: row.id, name: row.name, affected_side: row.affected_side ?? null,
    diagnosis: row.diagnosis ?? '', sex: row.sex ?? '', birth_date: row.birth_date ?? '',
    phone: row.phone ?? '', medical_record_no: row.medical_record_no ?? '',
    rehab_start_date: row.rehab_start_date ?? '', stage: row.stage ?? '',
    emergency_contact: row.emergency_contact ?? '', emergency_phone: row.emergency_phone ?? '',
    notes: row.notes ?? '', updated_at: row.updated_at ?? null, version: Number(row.version || 0),
  };
}

function prescriptionDto(row) {
  if (!row) return null;
  let timeline;
  try { timeline = JSON.parse(row.timeline_json); }
  catch { fail(500, 'corrupt_prescription'); }
  if (!Array.isArray(timeline)) fail(500, 'corrupt_prescription');
  return {
    patient_id: row.patient_id, doctor_id: row.doctor_id,
    duration_minutes: row.duration_minutes, frequency_per_week: row.frequency_per_week,
    total_sessions: row.total_sessions, timeline, source: row.source, status: row.status,
    updated_at: row.updated_at, version: Number(row.version || 1),
  };
}

function sessionDto(row) {
  return {
    id: row.id, patient_id: row.patient_id, session_id: row.session_id ?? null,
    source: row.source, plan_id: row.plan_id ?? null, mode: row.mode,
    duration_seconds: row.duration_seconds, reliability: row.reliability,
    symmetry: row.symmetry ?? null, ratio: row.ratio ?? null,
    co_contraction: row.co_contraction ?? null, pain_before: row.pain_before ?? null,
    pain_after: row.pain_after ?? null, valid: Number(row.valid) === 1 ? 1 : 0,
    needs_review: Number(row.needs_review) === 1 ? 1 : 0,
    invalid_reasons: row.invalid_reasons ?? null,
    quality_summary: row.quality_summary ?? null, algorithm_version: row.algorithm_version ?? null,
    created_at: row.created_at, version: Number(row.version || 1),
  };
}

function adviceDto(row) {
  return {
    id: row.id, patient_id: row.patient_id, session_id: row.session_id ?? null,
    content: row.content, status: row.status, created_at: row.created_at,
    updated_at: row.updated_at ?? row.created_at, version: Number(row.version || 1),
  };
}

function reviewDto(row) {
  if (!row) return null;
  return {
    session_id: row.session_id, content: row.content, status: row.status,
    updated_at: row.updated_at, version: Number(row.version || 1),
  };
}

function artifactDto(row) {
  if (!row) return null;
  return {
    session_id: row.session_id, patient_id: row.patient_id, frame_count: row.frame_count,
    valid_frame_count: row.valid_frame_count, dropped_frame_count: row.dropped_frame_count,
    version: Number(row.version || 1),
  };
}

function conversationDto(row) {
  return {
    id: row.id, title: row.title, status: row.status, version: Number(row.version),
    created_at: row.created_at, updated_at: row.updated_at,
  };
}

function messageDto(row) {
  return {
    id: row.id, conversation_id: row.conversation_id, role: row.role,
    content: row.content, model: row.model ?? null, created_at: row.created_at,
  };
}

function auditWrite(db, user, requestId, action, target, metadata = null) {
  return audit(db, {
    actorId: user.id, actorRole: user.role, action, target, requestId, metadata,
  });
}

function idempotencyKey(req, body, fallback) {
  const raw = req.headers['idempotency-key'] ?? body.client_request_id ?? fallback;
  return string(raw, {
    name: 'idempotency_key', min: 8, max: 128, trim: true,
    pattern: /^[A-Za-z0-9._:-]+$/u,
  });
}

function parseVersion(value, {required = false, field = 'expected_version'} = {}) {
  if (value === undefined || value === null) {
    if (required) fail(428, 'version_precondition_required', {field});
    return null;
  }
  return integer(value, {name: field, min: 0, max: Number.MAX_SAFE_INTEGER});
}

function assertSportSnapshotOwnership(state, userId) {
  if (state.profile && state.profile.id !== userId) fail(403, 'forbidden_sport_owner');
  for (const report of state.reports || []) if (report.owner !== userId) fail(403, 'forbidden_sport_owner');
  for (const assignment of state.assignments || []) {
    if (assignment.owner !== undefined && assignment.owner !== userId) fail(403, 'forbidden_sport_owner');
  }
  if (state.membership?.profile !== undefined && state.membership.profile !== userId) {
    fail(403, 'forbidden_sport_owner');
  }
}

async function login(ctx) {
  const {db, req, body, config, requestId} = ctx;
  exactKeys(body, {required: ['username', 'password']});
  const username = string(body.username, {
    name: 'username', min: 1, max: 64, trim: true,
    pattern: /^[\p{L}\p{N}][\p{L}\p{N}._@-]{0,63}$/u,
  });
  const password = string(body.password, {name: 'password', min: 0, max: 128});
  const time = Date.now();
  const remoteAddress = req.socket.remoteAddress || 'unknown';
  const rateKey = sha256(`${remoteAddress}|${username.toLocaleLowerCase('en-US')}`);
  const ipRateKey = sha256(`${remoteAddress}|*`);
  transaction(db, () => {
    db.prepare('DELETE FROM mobile_login_limits WHERE reset_at<=?').run(time);
    const current = db.prepare('SELECT attempts,reset_at FROM mobile_login_limits WHERE key=?').get(rateKey);
    const ipCurrent = db.prepare('SELECT attempts,reset_at FROM mobile_login_limits WHERE key=?').get(ipRateKey);
    if ((current && current.reset_at > time && current.attempts >= config.loginRateLimit)
      || (ipCurrent && ipCurrent.reset_at > time && ipCurrent.attempts >= config.loginRateLimit * 5)) {
      fail(429, 'login_rate_limited');
    }
    const increment = db.prepare(`INSERT INTO mobile_login_limits(key,attempts,reset_at) VALUES(?,1,?)
      ON CONFLICT(key) DO UPDATE SET
      attempts=CASE WHEN mobile_login_limits.reset_at<=? THEN 1 ELSE mobile_login_limits.attempts+1 END,
      reset_at=CASE WHEN mobile_login_limits.reset_at<=? THEN excluded.reset_at ELSE mobile_login_limits.reset_at END`);
    increment.run(rateKey, time + config.loginWindowMs, time, time);
    increment.run(ipRateKey, time + config.loginWindowMs, time, time);
  });
  const row = db.prepare(`SELECT c.salt,c.digest,u.id,u.name,u.role,p.status
    FROM mobile_credentials c
    JOIN users u ON u.id=c.user_id
    JOIN account_profiles p ON p.user_id=u.id
    WHERE c.username=?`).get(username);
  const passwordOk = await verifyPassword(password, row);
  if (!passwordOk || row.status !== 'active') fail(401, 'invalid_credentials');
  const issued = issueToken();
  const expiresAt = time + config.tokenTtlMs;
  transaction(db, () => {
    db.prepare('DELETE FROM mobile_tokens WHERE expires_at<=?').run(time);
    db.prepare('INSERT INTO mobile_tokens(digest,user_id,expires_at) VALUES(?,?,?)')
      .run(issued.digest, row.id, expiresAt);
    db.prepare('DELETE FROM mobile_login_limits WHERE key=?').run(rateKey);
    // The shared IP bucket measures failed attempts only. Keeping successful
    // logins in it would eventually lock out every user behind the same NAT.
    db.prepare('DELETE FROM mobile_login_limits WHERE key=? AND attempts<=1').run(ipRateKey);
    db.prepare('UPDATE mobile_login_limits SET attempts=attempts-1 WHERE key=?').run(ipRateKey);
    db.prepare(`UPDATE account_profiles SET last_login_at=?,updated_at=?,version=version+1
      WHERE user_id=?`).run(isoNow(), isoNow(), row.id);
    auditWrite(db, row, requestId, 'auth.login', row.id);
  });
  return response({token: issued.token, expiresAt, user: publicUser(row)});
}

function isLoopbackAddress(value) {
  const address = String(value || '').toLowerCase().split('%', 1)[0];
  return address === '127.0.0.1' || address === '::1' || address.startsWith('::ffff:127.');
}

function localDemoLogin(ctx) {
  const {db, req, body, config, requestId} = ctx;
  exactKeys(body);
  if (!config.localDemoUserId) fail(404, 'not_found');
  if (!isLoopbackAddress(req.socket.remoteAddress)) fail(403, 'local_demo_loopback_required');
  const row = db.prepare(`SELECT u.id,u.name,u.role,p.status
    FROM users u JOIN account_profiles p ON p.user_id=u.id WHERE u.id=?`).get(config.localDemoUserId);
  if (!row || row.status !== 'active' || !canUseSport(row)) fail(503, 'local_demo_unavailable');
  const issued = issueToken();
  const time = Date.now();
  const expiresAt = time + config.tokenTtlMs;
  transaction(db, () => {
    db.prepare('DELETE FROM mobile_tokens WHERE expires_at<=?').run(time);
    db.prepare('INSERT INTO mobile_tokens(digest,user_id,expires_at) VALUES(?,?,?)')
      .run(issued.digest, row.id, expiresAt);
    db.prepare(`UPDATE account_profiles SET last_login_at=?,updated_at=?,version=version+1
      WHERE user_id=?`).run(isoNow(), isoNow(), row.id);
    auditWrite(db, row, requestId, 'auth.local_demo', row.id);
  });
  return response({token: issued.token, expiresAt, user: publicUser(row)});
}

function health(ctx, ready = false) {
  if (!ready) return response({status: 'ok', service: 'sport-api', version: SERVICE_VERSION});
  let databaseStatus = 'ready';
  try { ctx.db.prepare('SELECT 1 AS ok').get(); }
  catch { databaseStatus = 'unavailable'; }
  if (databaseStatus !== 'ready') return response({status: 'unavailable', database: databaseStatus}, 503);
  return response({
    status: 'ok', service: 'sport-api', version: SERVICE_VERSION,
    database: databaseStatus, migration_version: migrationVersion(ctx.db),
    agent: {configured: true, reachable: 'unchecked', model: ctx.config.deepseek.model},
    realTrainingControl: false,
  });
}

function getSportProfile(ctx) {
  if (!canUseSport(ctx.user)) fail(403, 'forbidden_role');
  const row = ctx.db.prepare(`SELECT name,level,goal,scene,minutes,age,height,weight,sex,
    equipment_json,version,updated_at FROM sport_profiles WHERE user_id=?`).get(ctx.user.id);
  return response({profile: sportProfileDto(row)});
}

function sportProfileMatches(row, profile) {
  if (!row) return false;
  const current = sportProfileDto(row);
  return isDeepStrictEqual({
    name: current.name, level: current.level, goal: current.goal, scene: current.scene,
    minutes: current.minutes, age: current.age, height: current.height,
    weight: current.weight, sex: current.sex,
    available_equipment: current.available_equipment,
  }, profile);
}

function putSportProfile(ctx) {
  if (!canUseSport(ctx.user)) fail(403, 'forbidden_role');
  const expectedVersion = parseVersion(ctx.body.expected_version, {required: true});
  const profile = parseSportProfile(ctx.body);
  const timestamp = isoNow();
  let row;
  let replayed = false;
  transaction(ctx.db, () => {
    const old = ctx.db.prepare(`SELECT name,level,goal,scene,minutes,age,height,weight,sex,
      equipment_json,version,updated_at FROM sport_profiles WHERE user_id=?`).get(ctx.user.id);
    if (sportProfileMatches(old, profile)) {
      row = old;
      replayed = true;
      return;
    }
    if ((old?.version || 0) !== expectedVersion) fail(409, 'sport_profile_changed');
    if (!old) {
      ctx.db.prepare(`INSERT INTO sport_profiles(
        user_id,name,level,goal,scene,minutes,age,height,weight,sex,equipment_json,version,updated_at
      ) VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?)`).run(
        ctx.user.id, profile.name, profile.level, profile.goal, profile.scene, profile.minutes,
        profile.age, profile.height, profile.weight, profile.sex,
        profile.available_equipment === null ? null : JSON.stringify(profile.available_equipment), 1, timestamp,
      );
    } else {
      const changed = ctx.db.prepare(`UPDATE sport_profiles SET
        name=?,level=?,goal=?,scene=?,minutes=?,age=?,height=?,weight=?,sex=?,equipment_json=?,
        version=version+1,updated_at=? WHERE user_id=? AND version=?`).run(
        profile.name, profile.level, profile.goal, profile.scene, profile.minutes,
        profile.age, profile.height, profile.weight, profile.sex,
        profile.available_equipment === null ? null : JSON.stringify(profile.available_equipment),
        timestamp, ctx.user.id, expectedVersion,
      );
      if (!changed.changes) fail(409, 'sport_profile_changed');
    }
    auditWrite(ctx.db, ctx.user, ctx.requestId, 'sport.profile.update', ctx.user.id,
      {previous_version: expectedVersion});
    row = ctx.db.prepare(`SELECT name,level,goal,scene,minutes,age,height,weight,sex,
      equipment_json,version,updated_at FROM sport_profiles WHERE user_id=?`).get(ctx.user.id);
  });
  return response({profile: sportProfileDto(row), replayed});
}

function getSportState(ctx) {
  if (!canUseSport(ctx.user)) fail(403, 'forbidden_role');
  const row = ctx.db.prepare('SELECT state_json,version,updated_at FROM sport_states WHERE user_id=?')
    .get(ctx.user.id);
  return response({snapshot: sportStateDto(row)});
}

function putSportState(ctx) {
  if (!canUseSport(ctx.user)) fail(403, 'forbidden_role');
  exactKeys(ctx.body, {required: ['expected_version', 'state']});
  const expectedVersion = parseVersion(ctx.body.expected_version, {required: true});
  let state = validateSportStateSnapshot(ctx.body.state);
  assertSportSnapshotOwnership(state, ctx.user.id);
  const timestamp = isoNow();
  let row;
  let replayed = false;
  transaction(ctx.db, () => {
    const old = ctx.db.prepare('SELECT state_json,version,updated_at FROM sport_states WHERE user_id=?')
      .get(ctx.user.id);
    const previousState = old ? sportStateDto(old).state : null;
    if (previousState && state.reports) {
      // Omission and null are not clear commands. Never merge by index or across owners.
      const previousEmg = new Map((previousState.reports || [])
        .filter(report => report.owner === ctx.user.id && report.emg !== undefined && report.emg !== null)
        .map(report => [report.id, report.emg]));
      state = validateSportStateSnapshot({...state, reports: state.reports.map(report =>
        (report.emg === undefined || report.emg === null) && previousEmg.has(report.id)
          ? {...report, emg: previousEmg.get(report.id)} : report)});
    }
    if (old && isDeepStrictEqual(previousState, state)) {
      row = old;
      replayed = true;
      return;
    }
    if ((old?.version || 0) !== expectedVersion) fail(409, 'sport_state_changed');
    if (!old) {
      ctx.db.prepare(`INSERT INTO sport_states(user_id,schema_version,state_json,version,updated_at)
        VALUES(?,?,?,?,?)`).run(ctx.user.id, state.schema, JSON.stringify(state), 1, timestamp);
    } else {
      const changed = ctx.db.prepare(`UPDATE sport_states SET schema_version=?,state_json=?,
        version=version+1,updated_at=? WHERE user_id=? AND version=?`)
        .run(state.schema, JSON.stringify(state), timestamp, ctx.user.id, expectedVersion);
      if (!changed.changes) fail(409, 'sport_state_changed');
    }
    auditWrite(ctx.db, ctx.user, ctx.requestId, 'sport.state.sync', ctx.user.id,
      {schema: state.schema, previous_version: expectedVersion});
    row = ctx.db.prepare('SELECT state_json,version,updated_at FROM sport_states WHERE user_id=?')
      .get(ctx.user.id);
  });
  return response({snapshot: sportStateDto(row), replayed});
}

function listConversations(ctx) {
  if (!canUseSport(ctx.user)) fail(403, 'forbidden_role');
  const {limit, cursor} = pagination(ctx.url.searchParams, {defaultLimit: 20, maxLimit: 50});
  const point = cursorClause(cursor);
  const rows = point
    ? ctx.db.prepare(`SELECT id,title,status,version,created_at,updated_at,
        updated_at AS _cursor_time,id AS _cursor_id FROM agent_conversations
        WHERE owner_id=? AND (updated_at<? OR (updated_at=? AND id<?))
        ORDER BY updated_at DESC,id DESC LIMIT ?`).all(ctx.user.id, point[0], point[0], point[1], limit + 1)
    : ctx.db.prepare(`SELECT id,title,status,version,created_at,updated_at,
        updated_at AS _cursor_time,id AS _cursor_id FROM agent_conversations
        WHERE owner_id=? ORDER BY updated_at DESC,id DESC LIMIT ?`).all(ctx.user.id, limit + 1);
  const page = pageRows(rows, limit, conversationDto);
  return response({conversations: page.items, page: page.page});
}

function getConversation(ctx, id) {
  if (!canUseSport(ctx.user)) fail(403, 'forbidden_role');
  const conversation = ctx.db.prepare(`SELECT id,title,status,version,created_at,updated_at
    FROM agent_conversations WHERE id=?`).get(id);
  if (!conversation) fail(404, 'conversation_not_found');
  if (conversation.owner_id !== undefined && conversation.owner_id !== ctx.user.id) fail(403, 'forbidden_conversation');
  const owner = ctx.db.prepare('SELECT owner_id FROM agent_conversations WHERE id=?').get(id);
  if (owner.owner_id !== ctx.user.id) fail(403, 'forbidden_conversation');
  const {limit, cursor} = pagination(ctx.url.searchParams, {defaultLimit: 50, maxLimit: 100});
  const point = cursorClause(cursor);
  const rows = point
    ? ctx.db.prepare(`SELECT id,conversation_id,role,content,model,created_at,
        created_at AS _cursor_time,id AS _cursor_id FROM agent_messages
        WHERE conversation_id=? AND owner_id=? AND (created_at>? OR (created_at=? AND id>?))
        ORDER BY created_at,id LIMIT ?`).all(id, ctx.user.id, point[0], point[0], point[1], limit + 1)
    : ctx.db.prepare(`SELECT id,conversation_id,role,content,model,created_at,
        created_at AS _cursor_time,id AS _cursor_id FROM agent_messages
        WHERE conversation_id=? AND owner_id=? ORDER BY created_at,id LIMIT ?`)
      .all(id, ctx.user.id, limit + 1);
  const hasMore = rows.length > limit;
  const chosen = hasMore ? rows.slice(0, limit) : rows;
  const last = chosen.at(-1);
  return response({
    conversation: conversationDto(conversation), messages: chosen.map(messageDto),
    page: {limit, has_more: hasMore, next_cursor: hasMore && last ? encodeCursor([last.created_at, last.id]) : null},
  });
}

function existingAgentReply(db, ownerId, clientMessageId) {
  return db.prepare(`SELECT a.id,a.conversation_id,a.role,a.content,a.model,a.created_at,
    (SELECT request.content FROM agent_messages request
      WHERE request.owner_id=a.owner_id AND request.client_message_id=? LIMIT 1) AS request_content,
    c.title,c.status,c.version,c.created_at AS conversation_created_at,c.updated_at
    FROM agent_messages a JOIN agent_conversations c ON c.id=a.conversation_id
    WHERE a.owner_id=? AND a.client_message_id=?`)
    .get(clientMessageId, ownerId, `${clientMessageId}:assistant`);
}

function agentReplay(row) {
  if (!row) return null;
  return response({
    conversation: conversationDto({
      id: row.conversation_id, title: row.title, status: row.status, version: row.version,
      created_at: row.conversation_created_at, updated_at: row.updated_at,
    }),
    message: messageDto(row), replayed: true,
  });
}

async function agentChat(ctx) {
  if (!canUseSport(ctx.user)) fail(403, 'forbidden_role');
  exactKeys(ctx.body, {required: ['client_message_id', 'message'], optional: ['conversation_id']});
  const clientMessageId = string(ctx.body.client_message_id, {
    name: 'client_message_id', min: 8, max: 80, trim: true,
    pattern: /^[A-Za-z0-9._:-]+$/u,
  });
  if (clientMessageId.endsWith(':assistant')) fail(400, 'invalid_client_message_id');
  const userMessage = string(ctx.body.message, {
    name: 'message', min: 1, max: ctx.config.agent.maxInputChars, trim: true,
  });
  const requestedConversationId = ctx.body.conversation_id === undefined
    ? null : resourceId(ctx.body.conversation_id, 'conversation_id');
  const replay = existingAgentReply(ctx.db, ctx.user.id, clientMessageId);
  if (replay) {
    if (replay.request_content !== userMessage
      || (requestedConversationId !== null && replay.conversation_id !== requestedConversationId)) {
      fail(409, 'idempotency_key_reused');
    }
    return agentReplay(replay);
  }
  let conversation = null;
  if (requestedConversationId !== null) {
    conversation = ctx.db.prepare(`SELECT id,owner_id,title,status,version,created_at,updated_at
      FROM agent_conversations WHERE id=?`).get(requestedConversationId);
    if (!conversation) fail(404, 'conversation_not_found');
    if (conversation.owner_id !== ctx.user.id) fail(403, 'forbidden_conversation');
    if (conversation.status !== 'active') fail(409, 'conversation_not_active');
  }
  const history = conversation ? ctx.db.prepare(`SELECT role,content FROM (
      SELECT id,role,content,created_at FROM agent_messages
      WHERE conversation_id=? AND owner_id=? ORDER BY created_at DESC,id DESC LIMIT ?
    ) ORDER BY created_at,id`).all(conversation.id, ctx.user.id, ctx.config.agent.historyLimit) : [];
  const profile = ctx.db.prepare(`SELECT name,level,goal,scene,minutes,age,height,weight,sex,
    equipment_json,version,updated_at FROM sport_profiles WHERE user_id=?`).get(ctx.user.id);
  const state = ctx.db.prepare('SELECT state_json,version,updated_at FROM sport_states WHERE user_id=?')
    .get(ctx.user.id);
  const context = summarizeSportContext(profile, state);
  let messages;
  try {
    messages = buildSportMessages({userMessage, history, context}, ctx.config.agent);
  } catch { fail(400, 'invalid_agent_input'); }
  const completion = await ctx.ai.complete({
    messages, maxTokens: ctx.config.agent.maxOutputTokens, requestId: ctx.requestId,
  });
  if (typeof completion.content !== 'string' || !completion.content.trim()
    || completion.content.length > 20_000) fail(502, 'ai_invalid_response');
  let result;
  transaction(ctx.db, () => {
    const raced = existingAgentReply(ctx.db, ctx.user.id, clientMessageId);
    if (raced) {
      if (raced.request_content !== userMessage
        || (requestedConversationId !== null && raced.conversation_id !== requestedConversationId)) {
        fail(409, 'idempotency_key_reused');
      }
      result = agentReplay(raced); return;
    }
    const timestamp = isoNow();
    if (!conversation) {
      conversation = {
        id: randomUUID(), owner_id: ctx.user.id, title: userMessage.slice(0, 60),
        status: 'active', version: 1, created_at: timestamp, updated_at: timestamp,
      };
      ctx.db.prepare(`INSERT INTO agent_conversations(
        id,owner_id,subject_user_id,title,status,version,created_at,updated_at
      ) VALUES(?,?,NULL,?,'active',1,?,?)`).run(
        conversation.id, ctx.user.id, conversation.title, timestamp, timestamp,
      );
    }
    const assistantTimestamp = new Date(Date.parse(timestamp) + 1).toISOString();
    const userRow = {
      id: randomUUID(), conversation_id: conversation.id, owner_id: ctx.user.id,
      role: 'user', content: userMessage, model: null, client_message_id: clientMessageId,
      created_at: timestamp,
    };
    const assistantRow = {
      id: randomUUID(), conversation_id: conversation.id, owner_id: ctx.user.id,
      role: 'assistant', content: completion.content, model: completion.model,
      client_message_id: `${clientMessageId}:assistant`, created_at: assistantTimestamp,
    };
    const insert = ctx.db.prepare(`INSERT INTO agent_messages(
      id,conversation_id,owner_id,role,content,model,client_message_id,created_at
    ) VALUES(?,?,?,?,?,?,?,?)`);
    insert.run(...Object.values(userRow));
    insert.run(...Object.values(assistantRow));
    ctx.db.prepare(`UPDATE agent_conversations SET version=version+1,updated_at=? WHERE id=?`)
      .run(assistantTimestamp, conversation.id);
    const current = ctx.db.prepare(`SELECT id,title,status,version,created_at,updated_at
      FROM agent_conversations WHERE id=?`).get(conversation.id);
    auditWrite(ctx.db, ctx.user, ctx.requestId, 'agent.message.create', conversation.id,
      {client_message_hash: sha256(clientMessageId)});
    result = response({
      conversation: conversationDto(current), message: messageDto(assistantRow),
      replayed: false, usage: completion.usage, finish_reason: completion.finishReason,
    }, 201);
  });
  return result;
}

function listPatients(ctx) {
  requireRole(ctx.user, ['patient', 'doctor']);
  const rawLimit = ctx.url.searchParams.get('limit');
  const limit = rawLimit === null ? 200 : Number(rawLimit);
  if (!Number.isInteger(limit) || limit < 1 || limit > 200) fail(400, 'invalid_page_limit', {max: 200});
  const cursor = ctx.url.searchParams.get('cursor');
  if (cursor !== null) resourceId(cursor, 'cursor');
  const rows = ctx.user.role === 'patient'
    ? ctx.db.prepare(`SELECT id,name,affected_side FROM users
        WHERE id=? AND role='patient' AND (? IS NULL OR id>?) ORDER BY id LIMIT ?`)
      .all(ctx.user.id, cursor, cursor, limit + 1)
    : ctx.db.prepare(`SELECT u.id,u.name,u.affected_side FROM users u
        JOIN mobile_assignments a ON a.patient_id=u.id
        JOIN account_profiles ap ON ap.user_id=u.id
        WHERE a.doctor_id=? AND u.role='patient' AND ap.status='active'
          AND (? IS NULL OR u.id>?) ORDER BY u.id LIMIT ?`)
      .all(ctx.user.id, cursor, cursor, limit + 1);
  const hasMore = rows.length > limit;
  const selected = hasMore ? rows.slice(0, limit) : rows;
  return response({
    patients: selected.map(patientSummaryDto),
    page: {limit, has_more: hasMore, next_cursor: hasMore ? selected.at(-1).id : null},
  });
}

function patientProfileRow(db, patientId) {
  return db.prepare(`SELECT u.id,u.name,u.affected_side,u.diagnosis,
    p.sex,p.birth_date,p.phone,p.medical_record_no,p.rehab_start_date,p.stage,
    p.emergency_contact,p.emergency_phone,p.notes,p.updated_at,p.version
    FROM users u LEFT JOIN patient_profiles p ON p.user_id=u.id
    WHERE u.id=? AND u.role='patient'`).get(patientId);
}

function getPatientProfile(ctx, patientId) {
  const row = patientProfileRow(ctx.db, patientId);
  if (!row) fail(404, 'patient_not_found');
  return response({profile: profileDto(row)});
}

function parsePatientProfile(body) {
  exactKeys(body, {
    required: ['name', 'affected_side', 'birth_date', 'medical_record_no', 'rehab_start_date'],
    optional: [
      'id', 'sex', 'phone', 'stage', 'diagnosis', 'emergency_contact', 'emergency_phone',
      'notes', 'expected_version',
    ],
  });
  const expectedVersion = parseVersion(body.expected_version, {required: true});
  const result = {
    name: string(body.name, {name: 'name', min: 1, max: 100, trim: true}),
    affectedSide: enumValue(body.affected_side, ['left', 'right', 'bilateral', 'none'], 'affected_side'),
    birthDate: isoDate(body.birth_date, 'birth_date'),
    medicalRecordNo: string(body.medical_record_no, {name: 'medical_record_no', min: 1, max: 100, trim: true}),
    rehabStartDate: isoDate(body.rehab_start_date, 'rehab_start_date'),
    sex: enumValue(body.sex ?? '', ['', 'male', 'female', 'other', 'unknown'], 'sex'),
    phone: string(body.phone ?? '', {name: 'phone', max: 40, trim: true, pattern: /^[+\d ()-]*$/u}),
    stage: string(body.stage ?? '', {name: 'stage', max: 100, trim: true}),
    diagnosis: string(body.diagnosis ?? '', {name: 'diagnosis', max: 1000, trim: true}),
    emergencyContact: string(body.emergency_contact ?? '', {name: 'emergency_contact', max: 100, trim: true}),
    emergencyPhone: string(body.emergency_phone ?? '', {name: 'emergency_phone', max: 40, trim: true, pattern: /^[+\d ()-]*$/u}),
    notes: string(body.notes ?? '', {name: 'notes', max: 10_000, trim: true}),
    expectedVersion,
    id: body.id === undefined ? null : resourceId(body.id, 'id'),
  };
  return result;
}

function patientProfileMatches(row, value) {
  return row && row.name === value.name && row.affected_side === value.affectedSide
    && (row.diagnosis ?? '') === value.diagnosis && (row.sex ?? '') === value.sex
    && row.birth_date === value.birthDate && (row.phone ?? '') === value.phone
    && row.medical_record_no === value.medicalRecordNo
    && row.rehab_start_date === value.rehabStartDate && (row.stage ?? '') === value.stage
    && (row.emergency_contact ?? '') === value.emergencyContact
    && (row.emergency_phone ?? '') === value.emergencyPhone && (row.notes ?? '') === value.notes;
}

function putPatientProfile(ctx, patientId) {
  requireRole(ctx.user, ['doctor']);
  const value = parsePatientProfile(ctx.body);
  if (value.id !== null && value.id !== patientId) fail(409, 'profile_id_mismatch');
  const timestamp = isoNow();
  let row;
  let replayed = false;
  transaction(ctx.db, () => {
    const old = ctx.db.prepare('SELECT version FROM patient_profiles WHERE user_id=?').get(patientId);
    const current = old ? patientProfileRow(ctx.db, patientId) : null;
    if (old && patientProfileMatches(current, value)) { row = current; replayed = true; return; }
    if ((old?.version || 0) !== value.expectedVersion) fail(409, 'profile_changed');
    ctx.db.prepare('UPDATE users SET name=?,affected_side=?,diagnosis=? WHERE id=?')
      .run(value.name, value.affectedSide, value.diagnosis, patientId);
    if (!old) {
      ctx.db.prepare(`INSERT INTO patient_profiles(
        user_id,sex,birth_date,phone,medical_record_no,rehab_start_date,stage,
        emergency_contact,emergency_phone,notes,updated_at,version
      ) VALUES(?,?,?,?,?,?,?,?,?,?,?,1)`).run(
        patientId, value.sex, value.birthDate, value.phone, value.medicalRecordNo,
        value.rehabStartDate, value.stage, value.emergencyContact, value.emergencyPhone,
        value.notes, timestamp,
      );
    } else {
      const where = value.expectedVersion === null ? 'user_id=?' : 'user_id=? AND version=?';
      const parameters = [
        value.sex, value.birthDate, value.phone, value.medicalRecordNo, value.rehabStartDate,
        value.stage, value.emergencyContact, value.emergencyPhone, value.notes, timestamp, patientId,
        ...(value.expectedVersion === null ? [] : [value.expectedVersion]),
      ];
      const changed = ctx.db.prepare(`UPDATE patient_profiles SET sex=?,birth_date=?,phone=?,
        medical_record_no=?,rehab_start_date=?,stage=?,emergency_contact=?,emergency_phone=?,
        notes=?,updated_at=?,version=version+1 WHERE ${where}`).run(...parameters);
      if (!changed.changes) fail(409, 'profile_changed');
    }
    auditWrite(ctx.db, ctx.user, ctx.requestId, 'rehab.profile.update', patientId,
      {previous_version: old?.version || 0});
    row = patientProfileRow(ctx.db, patientId);
  });
  return response({ok: true, profile: profileDto(row), replayed});
}

function getPrescription(ctx, patientId) {
  const row = ctx.db.prepare(`SELECT patient_id,doctor_id,duration_minutes,frequency_per_week,
    total_sessions,timeline_json,source,status,updated_at,version
    FROM prescriptions WHERE patient_id=?`).get(patientId);
  return response({prescription: prescriptionDto(row)});
}

function parsePrescription(body) {
  exactKeys(body, {
    required: ['duration_minutes', 'frequency_per_week', 'total_sessions', 'timeline'],
    optional: ['expected_updated_at', 'expected_version'],
  });
  const durationMinutes = integer(body.duration_minutes, {name: 'duration_minutes', min: 1, max: 120});
  const frequencyPerWeek = integer(body.frequency_per_week, {name: 'frequency_per_week', min: 1, max: 7});
  const totalSessions = integer(body.total_sessions, {name: 'total_sessions', min: 1, max: 365});
  if (!Array.isArray(body.timeline) || body.timeline.length < 1 || body.timeline.length > 20) {
    fail(400, 'invalid_prescription');
  }
  const timeline = body.timeline.map((stage, index) => {
    exactKeys(stage, {required: ['title', 'minutes', 'target', 'instruction']}, `timeline[${index}]`);
    return {
      title: string(stage.title, {name: `timeline[${index}].title`, min: 1, max: 200, trim: true}),
      minutes: integer(stage.minutes, {name: `timeline[${index}].minutes`, min: 1, max: 60}),
      target: string(stage.target, {name: `timeline[${index}].target`, min: 1, max: 200, trim: true}),
      instruction: string(stage.instruction, {name: `timeline[${index}].instruction`, min: 1, max: 3000, trim: true}),
    };
  });
  if (timeline.reduce((sum, stage) => sum + stage.minutes, 0) !== durationMinutes) {
    fail(400, 'invalid_prescription');
  }
  const expectedUpdatedAt = body.expected_updated_at === undefined || body.expected_updated_at === ''
    ? null
    : string(body.expected_updated_at, {name: 'expected_updated_at', min: 20, max: 40});
  return {
    durationMinutes, frequencyPerWeek, totalSessions, timeline, expectedUpdatedAt,
    expectedVersion: parseVersion(body.expected_version),
  };
}

function putPrescription(ctx, patientId) {
  requireRole(ctx.user, ['doctor']);
  const value = parsePrescription(ctx.body);
  let result;
  transaction(ctx.db, () => {
    const old = ctx.db.prepare(`SELECT patient_id,doctor_id,duration_minutes,frequency_per_week,
      total_sessions,timeline_json,source,status,updated_at,version
      FROM prescriptions WHERE patient_id=?`).get(patientId);
    if ((old?.updated_at || null) !== value.expectedUpdatedAt) fail(409, 'prescription_changed');
    if (value.expectedVersion !== null && (old?.version || 0) !== value.expectedVersion) {
      fail(409, 'prescription_changed');
    }
    let timestamp = isoNow();
    if (timestamp === old?.updated_at) timestamp = new Date(Date.now() + 1).toISOString();
    if (!old) {
      ctx.db.prepare(`INSERT INTO prescriptions(
        patient_id,doctor_id,duration_minutes,frequency_per_week,total_sessions,timeline_json,
        source,status,updated_at,version
      ) VALUES(?,?,?,?,?,?,'doctor_custom','active',?,1)`).run(
        patientId, ctx.user.id, value.durationMinutes, value.frequencyPerWeek,
        value.totalSessions, JSON.stringify(value.timeline), timestamp,
      );
    } else {
      const changed = ctx.db.prepare(`UPDATE prescriptions SET doctor_id=?,duration_minutes=?,
        frequency_per_week=?,total_sessions=?,timeline_json=?,source='doctor_custom',status='active',
        updated_at=?,version=version+1 WHERE patient_id=? AND version=?`).run(
        ctx.user.id, value.durationMinutes, value.frequencyPerWeek, value.totalSessions,
        JSON.stringify(value.timeline), timestamp, patientId, old.version,
      );
      if (!changed.changes) fail(409, 'prescription_changed');
    }
    auditWrite(ctx.db, ctx.user, ctx.requestId, 'rehab.prescription.publish', patientId,
      {previous_version: old?.version || 0});
    result = ctx.db.prepare(`SELECT patient_id,doctor_id,duration_minutes,frequency_per_week,
      total_sessions,timeline_json,source,status,updated_at,version
      FROM prescriptions WHERE patient_id=?`).get(patientId);
  });
  return response({ok: true, prescription: prescriptionDto(result)});
}

function listSessions(ctx, patientId) {
  const {limit, cursor} = pagination(ctx.url.searchParams, {defaultLimit: 200, maxLimit: 200});
  const point = cursorClause(cursor);
  const projection = `id,patient_id,session_id,source,plan_id,mode,duration_seconds,reliability,
    symmetry,ratio,co_contraction,pain_before,pain_after,valid,needs_review,invalid_reasons,
    quality_summary,algorithm_version,created_at,version,created_at AS _cursor_time,id AS _cursor_id`;
  const rows = point
    ? ctx.db.prepare(`SELECT ${projection} FROM sessions WHERE patient_id=?
        AND (created_at<? OR (created_at=? AND id<?)) ORDER BY created_at DESC,id DESC LIMIT ?`)
      .all(patientId, point[0], point[0], point[1], limit + 1)
    : ctx.db.prepare(`SELECT ${projection} FROM sessions WHERE patient_id=?
        ORDER BY created_at DESC,id DESC LIMIT ?`).all(patientId, limit + 1);
  const page = pageRows(rows, limit, sessionDto);
  return response({sessions: page.items, page: page.page});
}

function listAdvice(ctx, patientId) {
  const {limit, cursor} = pagination(ctx.url.searchParams, {defaultLimit: 100, maxLimit: 100});
  const point = cursorClause(cursor);
  const visibility = ctx.user.role === 'patient' ? "AND status='approved'" : '';
  const projection = `id,patient_id,session_id,content,status,created_at,updated_at,version,
    created_at AS _cursor_time,id AS _cursor_id`;
  const rows = point
    ? ctx.db.prepare(`SELECT ${projection} FROM advice WHERE patient_id=? ${visibility}
        AND (created_at<? OR (created_at=? AND id<?)) ORDER BY created_at DESC,id DESC LIMIT ?`)
      .all(patientId, point[0], point[0], point[1], limit + 1)
    : ctx.db.prepare(`SELECT ${projection} FROM advice WHERE patient_id=? ${visibility}
        ORDER BY created_at DESC,id DESC LIMIT ?`).all(patientId, limit + 1);
  const page = pageRows(rows, limit, adviceDto);
  return response({advice: page.items, page: page.page});
}

function parseAdvice(body) {
  exactKeys(body, {
    required: ['content', 'status'], optional: ['session_id', 'client_request_id'],
  });
  return {
    content: string(body.content, {name: 'content', min: 1, max: 10_000, trim: true}),
    status: enumValue(body.status, ['draft', 'approved'], 'status'),
    sessionId: body.session_id === undefined || body.session_id === null
      ? null : resourceId(body.session_id, 'session_id'),
  };
}

function validateAdviceSession(db, patientId, sessionId) {
  if (sessionId === null) return;
  const owned = db.prepare(`SELECT 1 FROM sessions
    WHERE patient_id=? AND (id=? OR session_id=?) LIMIT 1`).get(patientId, sessionId, sessionId);
  if (!owned) fail(404, 'session_not_found');
}

function createAdvice(ctx, patientId) {
  requireRole(ctx.user, ['doctor']);
  const value = parseAdvice(ctx.body);
  validateAdviceSession(ctx.db, patientId, value.sessionId);
  const key = idempotencyKey(ctx.req, ctx.body,
    `legacy-${digestJson([patientId, value.status, value.sessionId, value.content]).slice(0, 64)}`);
  const requestHash = digestJson({patientId, ...value});
  let row;
  let replayed = false;
  transaction(ctx.db, () => {
    row = ctx.db.prepare(`SELECT id,patient_id,session_id,content,status,created_at,updated_at,version,request_hash
      FROM advice WHERE doctor_id=? AND patient_id=? AND request_key=?`).get(ctx.user.id, patientId, key);
    if (row) {
      if (row.request_hash !== requestHash) fail(409, 'idempotency_key_reused');
      replayed = true; return;
    }
    const timestamp = isoNow();
    const id = randomUUID();
    ctx.db.prepare(`INSERT INTO advice(
      id,patient_id,doctor_id,session_id,content,status,created_at,updated_at,version,request_key,request_hash
    ) VALUES(?,?,?,?,?,?,?,?,1,?,?)`).run(
      id, patientId, ctx.user.id, value.sessionId, value.content, value.status,
      timestamp, timestamp, key, requestHash,
    );
    auditWrite(ctx.db, ctx.user, ctx.requestId,
      value.status === 'approved' ? 'rehab.advice.approve' : 'rehab.advice.draft', patientId,
      {advice_id: id});
    row = ctx.db.prepare(`SELECT id,patient_id,session_id,content,status,created_at,updated_at,version
      FROM advice WHERE id=?`).get(id);
  });
  // Keep the existing Android contract (200 for a successful save); replay state is explicit.
  return response({ok: true, advice: adviceDto(row), replayed});
}

function adviceDraftContext(db, patientId) {
  const profile = db.prepare(`SELECT u.name,u.affected_side,u.diagnosis,p.stage,p.notes
    FROM users u LEFT JOIN patient_profiles p ON p.user_id=u.id WHERE u.id=?`).get(patientId);
  const prescription = db.prepare(`SELECT duration_minutes,frequency_per_week,total_sessions,
    timeline_json,status,updated_at FROM prescriptions WHERE patient_id=?`).get(patientId);
  const recent = db.prepare(`SELECT mode,duration_seconds,reliability,valid,needs_review,created_at
    FROM sessions WHERE patient_id=? ORDER BY created_at DESC,id DESC LIMIT 5`).all(patientId);
  let timeline = null;
  if (prescription) {
    try { timeline = JSON.parse(prescription.timeline_json); }
    catch { fail(500, 'corrupt_prescription'); }
  }
  return {
    patient: profile ? {
      affected_side: profile.affected_side ?? null,
      diagnosis: String(profile.diagnosis ?? '').slice(0, 500) || null,
      stage: String(profile.stage ?? '').slice(0, 100) || null,
      notes: String(profile.notes ?? '').slice(0, 1000) || null,
    } : null,
    prescription: prescription ? {
      duration_minutes: prescription.duration_minutes,
      frequency_per_week: prescription.frequency_per_week,
      total_sessions: prescription.total_sessions,
      timeline: Array.isArray(timeline) ? timeline.slice(0, 10).map(stage => ({
        title: String(stage?.title ?? '').slice(0, 100),
        minutes: Number(stage?.minutes) || 0,
        target: String(stage?.target ?? '').slice(0, 100),
        instruction: String(stage?.instruction ?? '').slice(0, 300),
      })) : null,
      status: prescription.status,
    } : null,
    recent_sessions: recent.map(row => ({
      mode: row.mode, duration_seconds: row.duration_seconds, reliability: row.reliability,
      valid: Boolean(row.valid), needs_review: Boolean(row.needs_review), created_at: row.created_at,
    })),
  };
}

async function createAdviceDraft(ctx, patientId) {
  requireRole(ctx.user, ['doctor']);
  exactKeys(ctx.body, {optional: ['session_id', 'client_request_id', 'instructions']});
  const sessionId = ctx.body.session_id === undefined || ctx.body.session_id === null
    ? null : resourceId(ctx.body.session_id, 'session_id');
  validateAdviceSession(ctx.db, patientId, sessionId);
  const instructions = ctx.body.instructions === undefined
    ? '请基于资料生成一份供负责医生审核的简洁康复建议草稿。'
    : string(ctx.body.instructions, {name: 'instructions', min: 1, max: 2000, trim: true});
  const context = adviceDraftContext(ctx.db, patientId);
  const fallback = `draft-${digestJson([patientId, sessionId, instructions, context]).slice(0, 64)}`;
  const key = idempotencyKey(ctx.req, ctx.body, fallback);
  const requestHash = digestJson({patientId, sessionId, instructions});
  let row = ctx.db.prepare(`SELECT id,patient_id,session_id,content,status,created_at,updated_at,version,request_hash
    FROM advice WHERE doctor_id=? AND patient_id=? AND request_key=?`).get(ctx.user.id, patientId, key);
  if (row) {
    if (row.request_hash !== requestHash) fail(409, 'idempotency_key_reused');
    return response({ok: true, advice: adviceDto(row), replayed: true});
  }
  const messages = buildSportMessages({userMessage: instructions, context}, ctx.config.agent);
  const completion = await ctx.ai.complete({
    messages, maxTokens: ctx.config.agent.maxOutputTokens, requestId: ctx.requestId,
  });
  if (typeof completion.content !== 'string' || !completion.content.trim()
    || completion.content.length > 10_000) fail(502, 'ai_invalid_response');
  let replayed = false;
  transaction(ctx.db, () => {
    row = ctx.db.prepare(`SELECT id,patient_id,session_id,content,status,created_at,updated_at,version,request_hash
      FROM advice WHERE doctor_id=? AND patient_id=? AND request_key=?`).get(ctx.user.id, patientId, key);
    if (row) {
      if (row.request_hash !== requestHash) fail(409, 'idempotency_key_reused');
      replayed = true; return;
    }
    const timestamp = isoNow();
    const id = randomUUID();
    ctx.db.prepare(`INSERT INTO advice(
      id,patient_id,doctor_id,session_id,content,status,created_at,updated_at,version,request_key,request_hash
    ) VALUES(?,?,?,?,?,'draft',?,?,1,?,?)`).run(
      id, patientId, ctx.user.id, sessionId, completion.content, timestamp, timestamp, key, requestHash,
    );
    auditWrite(ctx.db, ctx.user, ctx.requestId, 'rehab.advice.agent_draft', patientId,
      {advice_id: id, model: completion.model});
    row = ctx.db.prepare(`SELECT id,patient_id,session_id,content,status,created_at,updated_at,version
      FROM advice WHERE id=?`).get(id);
  });
  return response({
    ok: true, advice: adviceDto(row), replayed,
    agent: {model: completion.model, usage: completion.usage},
  });
}

function getReport(ctx, sessionId) {
  const row = ctx.db.prepare(`SELECT id,patient_id,session_id,source,plan_id,mode,duration_seconds,
    reliability,symmetry,ratio,co_contraction,pain_before,pain_after,valid,needs_review,
    invalid_reasons,quality_summary,algorithm_version,created_at,version
    FROM sessions WHERE id=?`).get(sessionId);
  if (!row) fail(404, 'report_not_found');
  scopePatient(ctx.db, ctx.user, row.patient_id);
  const artifact = ctx.db.prepare(`SELECT session_id,patient_id,frame_count,valid_frame_count,
    dropped_frame_count,version FROM session_data WHERE session_id=? AND patient_id=?`)
    .get(row.session_id || row.id, row.patient_id);
  const review = ctx.db.prepare(`SELECT session_id,content,status,updated_at,version
    FROM mobile_session_reviews WHERE session_id=?`).get(row.id);
  return response({session: sessionDto(row), artifact: artifactDto(artifact), review: reviewDto(review)});
}

function putReview(ctx, sessionId) {
  requireRole(ctx.user, ['doctor']);
  exactKeys(ctx.body, {
    required: ['content', 'status'], optional: ['expected_version'],
  });
  const content = string(ctx.body.content, {name: 'content', min: 1, max: 10_000, trim: true});
  const status = enumValue(ctx.body.status, ['reviewed', 'follow_up'], 'status');
  const expectedVersion = parseVersion(ctx.body.expected_version, {required: true});
  const session = ctx.db.prepare('SELECT patient_id FROM sessions WHERE id=?').get(sessionId);
  if (!session) fail(404, 'report_not_found');
  scopePatient(ctx.db, ctx.user, session.patient_id);
  let row;
  let replayed = false;
  transaction(ctx.db, () => {
    const old = ctx.db.prepare(`SELECT session_id,content,status,updated_at,version
      FROM mobile_session_reviews WHERE session_id=?`).get(sessionId);
    if (old && old.content === content && old.status === status) { row = old; replayed = true; return; }
    if ((old?.version || 0) !== expectedVersion) fail(409, 'review_changed');
    const timestamp = isoNow();
    if (!old) {
      ctx.db.prepare(`INSERT INTO mobile_session_reviews(
        session_id,doctor_id,content,status,updated_at,version
      ) VALUES(?,?,?,?,?,1)`).run(sessionId, ctx.user.id, content, status, timestamp);
    } else {
      const changed = ctx.db.prepare(`UPDATE mobile_session_reviews SET doctor_id=?,content=?,status=?,
        updated_at=?,version=version+1 WHERE session_id=? AND version=?`)
        .run(ctx.user.id, content, status, timestamp, sessionId, old.version);
      if (!changed.changes) fail(409, 'review_changed');
    }
    auditWrite(ctx.db, ctx.user, ctx.requestId, 'rehab.session.review', sessionId,
      {previous_version: old?.version || 0});
    row = ctx.db.prepare(`SELECT session_id,content,status,updated_at,version
      FROM mobile_session_reviews WHERE session_id=?`).get(sessionId);
  });
  return response({ok: true, review: reviewDto(row), replayed});
}

function listAdmin(ctx, kind) {
  requireRole(ctx.user, ['admin']);
  const {limit, cursor} = pagination(ctx.url.searchParams, {defaultLimit: 200, maxLimit: 200});
  const point = cursorClause(cursor);
  let rows;
  let mapper;
  if (kind === 'accounts') {
    rows = point
      ? ctx.db.prepare(`SELECT u.id,u.name,u.role,u.identifier,p.status,p.version,
          u.id AS _cursor_time,u.id AS _cursor_id FROM users u
          JOIN account_profiles p ON p.user_id=u.id WHERE u.id>?
          ORDER BY u.id LIMIT ?`).all(point[1], limit + 1)
      : ctx.db.prepare(`SELECT u.id,u.name,u.role,u.identifier,p.status,p.version,
          u.id AS _cursor_time,u.id AS _cursor_id FROM users u
          JOIN account_profiles p ON p.user_id=u.id ORDER BY u.id LIMIT ?`).all(limit + 1);
    mapper = userAccountDto;
  } else if (kind === 'devices') {
    rows = point
      ? ctx.db.prepare(`SELECT id,name,location,status,firmware_version,last_seen_at,version,
          id AS _cursor_time,id AS _cursor_id FROM devices WHERE id>?
          ORDER BY id LIMIT ?`).all(point[1], limit + 1)
      : ctx.db.prepare(`SELECT id,name,location,status,firmware_version,last_seen_at,version,
          id AS _cursor_time,id AS _cursor_id FROM devices ORDER BY id LIMIT ?`).all(limit + 1);
    mapper = row => ({
      id: row.id, name: row.name, location: row.location ?? null, status: row.status,
      firmware_version: row.firmware_version ?? null, last_seen_at: row.last_seen_at ?? null,
      version: Number(row.version || 1),
    });
  } else if (kind === 'tasks') {
    rows = point
      ? ctx.db.prepare(`SELECT id,type,title,target_id,detail,priority,status,assignee,
          created_at,updated_at,version,updated_at AS _cursor_time,id AS _cursor_id
          FROM admin_tasks WHERE updated_at<? OR (updated_at=? AND id<?)
          ORDER BY updated_at DESC,id DESC LIMIT ?`).all(point[0], point[0], point[1], limit + 1)
      : ctx.db.prepare(`SELECT id,type,title,target_id,detail,priority,status,assignee,
          created_at,updated_at,version,updated_at AS _cursor_time,id AS _cursor_id
          FROM admin_tasks ORDER BY updated_at DESC,id DESC LIMIT ?`).all(limit + 1);
    mapper = row => ({
      id: row.id, type: row.type, title: row.title, target_id: row.target_id,
      detail: row.detail, priority: row.priority, status: row.status,
      assignee: row.assignee ?? null, created_at: row.created_at, updated_at: row.updated_at,
      version: Number(row.version || 1),
    });
  } else if (kind === 'audit') {
    rows = point
      ? ctx.db.prepare(`SELECT id,actor_id,actor_role,action,target,created_at,request_id,
          created_at AS _cursor_time,id AS _cursor_id FROM audit_logs
          WHERE created_at<? OR (created_at=? AND id<?)
          ORDER BY created_at DESC,id DESC LIMIT ?`).all(point[0], point[0], point[1], limit + 1)
      : ctx.db.prepare(`SELECT id,actor_id,actor_role,action,target,created_at,request_id,
          created_at AS _cursor_time,id AS _cursor_id FROM audit_logs
          ORDER BY created_at DESC,id DESC LIMIT ?`).all(limit + 1);
    mapper = row => ({
      id: row.id, actor_id: row.actor_id, actor_role: row.actor_role,
      action: row.action, target: row.target, created_at: row.created_at,
      request_id: row.request_id ?? null,
    });
  } else fail(404, 'not_found');
  const page = pageRows(rows, limit, mapper);
  return response({items: page.items, page: page.page});
}

function patchAdminAccount(ctx) {
  requireRole(ctx.user, ['admin']);
  exactKeys(ctx.body, {required: ['id', 'status'], optional: ['expected_version']});
  const id = resourceId(ctx.body.id, 'id');
  const status = enumValue(ctx.body.status, ['active', 'suspended'], 'status');
  const expectedVersion = parseVersion(ctx.body.expected_version, {required: true});
  if (id === ctx.user.id) fail(400, 'invalid_account_change');
  let version;
  let replayed = false;
  transaction(ctx.db, () => {
    const old = ctx.db.prepare('SELECT status,version FROM account_profiles WHERE user_id=?').get(id);
    if (!old) fail(404, 'account_not_found');
    if (old.status === status) { version = old.version; replayed = true; return; }
    if (old.version !== expectedVersion) fail(409, 'account_changed');
    const changed = ctx.db.prepare(`UPDATE account_profiles SET status=?,updated_at=?,version=version+1
      WHERE user_id=? AND version=?`).run(status, isoNow(), id, old.version);
    if (!changed.changes) fail(409, 'account_changed');
    ctx.db.prepare('DELETE FROM mobile_tokens WHERE user_id=?').run(id);
    auditWrite(ctx.db, ctx.user, ctx.requestId, 'admin.account.status', id,
      {from: old.status, to: status});
    version = old.version + 1;
  });
  return response({ok: true, id, status, version, replayed});
}

function patchAdminTask(ctx) {
  requireRole(ctx.user, ['admin']);
  exactKeys(ctx.body, {required: ['id', 'status'], optional: ['expected_version']});
  const id = resourceId(ctx.body.id, 'id');
  const status = enumValue(ctx.body.status, ['pending', 'done'], 'status');
  const expectedVersion = parseVersion(ctx.body.expected_version, {required: true});
  let version;
  let replayed = false;
  transaction(ctx.db, () => {
    const old = ctx.db.prepare('SELECT status,version FROM admin_tasks WHERE id=?').get(id);
    if (!old) fail(404, 'task_not_found');
    if (old.status === status) { version = old.version; replayed = true; return; }
    if (old.version !== expectedVersion) fail(409, 'task_changed');
    const changed = ctx.db.prepare(`UPDATE admin_tasks SET status=?,updated_at=?,version=version+1
      WHERE id=? AND version=?`).run(status, isoNow(), id, old.version);
    if (!changed.changes) fail(409, 'task_changed');
    auditWrite(ctx.db, ctx.user, ctx.requestId, 'admin.task.status', id,
      {from: old.status, to: status});
    version = old.version + 1;
  });
  return response({ok: true, id, status, version, replayed});
}

async function dispatch(ctx) {
  const {method} = ctx.req;
  const path = ctx.url.pathname;
  if (method === 'GET' && path === '/v1/health/live') return health(ctx, false);
  if (method === 'GET' && path === '/v1/health') return health(ctx, true);
  if (method === 'GET' && path === '/v1/health/ready') return health(ctx, true);
  if (method === 'POST' && path === '/v1/login') return login(ctx);
  if (method === 'POST' && path === '/v1/local-demo/session') return localDemoLogin(ctx);

  const authenticated = authenticate(ctx.db, ctx.req);
  ctx.user = authenticated.user;
  ctx.tokenDigest = authenticated.tokenDigest;

  if (method === 'GET' && path === '/v1/me') return response({user: publicUser(ctx.user)});
  if (method === 'POST' && path === '/v1/logout') {
    transaction(ctx.db, () => {
      ctx.db.prepare('DELETE FROM mobile_tokens WHERE digest=?').run(ctx.tokenDigest);
      auditWrite(ctx.db, ctx.user, ctx.requestId, 'auth.logout', ctx.user.id);
    });
    return response({ok: true});
  }

  if (path === '/v1/sport/profile' && method === 'GET') return getSportProfile(ctx);
  if (path === '/v1/sport/profile' && method === 'PUT') return putSportProfile(ctx);
  if (path === '/v1/sport/state' && method === 'GET') return getSportState(ctx);
  if (path === '/v1/sport/state' && method === 'PUT') return putSportState(ctx);

  if (path === '/v1/agent/conversations' && method === 'GET') return listConversations(ctx);
  if (path === '/v1/agent/chat' && method === 'POST') return agentChat(ctx);
  const conversation = path.match(/^\/v1\/agent\/conversations\/([^/]+)$/u);
  if (conversation && method === 'GET') return getConversation(ctx, pathId(conversation[1], 'conversation_id'));

  if (path === '/v1/patients' && method === 'GET') return listPatients(ctx);
  const patient = path.match(/^\/v1\/patients\/([^/]+)(?:\/(profile|prescription|sessions|advice|advice-draft))?$/u);
  if (patient) {
    const patientId = pathId(patient[1], 'patient_id');
    scopePatient(ctx.db, ctx.user, patientId);
    const kind = patient[2] || null;
    // The bare patient path is a read-only compatibility alias. Keeping the
    // write route explicit prevents the runtime surface from drifting beyond
    // the OpenAPI contract.
    if ((kind === null || kind === 'profile') && method === 'GET') return getPatientProfile(ctx, patientId);
    if (kind === 'profile' && method === 'PUT') return putPatientProfile(ctx, patientId);
    if (kind === 'prescription' && method === 'GET') return getPrescription(ctx, patientId);
    if (kind === 'prescription' && method === 'PUT') return putPrescription(ctx, patientId);
    if (kind === 'sessions' && method === 'GET') return listSessions(ctx, patientId);
    if (kind === 'advice' && method === 'GET') return listAdvice(ctx, patientId);
    if (kind === 'advice' && method === 'POST') return createAdvice(ctx, patientId);
    if (kind === 'advice-draft' && method === 'POST') return createAdviceDraft(ctx, patientId);
  }

  const review = path.match(/^\/v1\/sessions\/([^/]+)\/review$/u);
  if (review && method === 'PUT') return putReview(ctx, pathId(review[1], 'session_id'));
  const report = path.match(/^\/v1\/sessions\/([^/]+)$/u);
  if (report && method === 'GET') return getReport(ctx, pathId(report[1], 'session_id'));

  const admin = path.match(/^\/v1\/admin\/(accounts|devices|tasks|audit)$/u);
  if (admin && method === 'GET') return listAdmin(ctx, admin[1]);
  if (path === '/v1/admin/accounts' && method === 'PATCH') return patchAdminAccount(ctx);
  if (path === '/v1/admin/tasks' && method === 'PATCH') return patchAdminTask(ctx);
  fail(404, 'not_found');
}

export function createService(db, options = {}) {
  const config = normalizedConfig(options.config);
  const logger = options.logger || (entry => console.log(JSON.stringify(entry)));
  const ai = options.deepseekClient || createDeepSeekClient(config.deepseek, {fetchImpl: options.fetchImpl});
  return createServer(async (req, res) => {
    const started = Date.now();
    const requestId = safeRequestId(req.headers['x-request-id']);
    let ctx;
    let status = 500;
    let errorCode = null;
    res.setHeader('Content-Type', 'application/json; charset=utf-8');
    res.setHeader('Cache-Control', 'no-store');
    res.setHeader('X-Content-Type-Options', 'nosniff');
    res.setHeader('X-Frame-Options', 'DENY');
    res.setHeader('Referrer-Policy', 'no-referrer');
    res.setHeader('X-Request-ID', requestId);
    const send = result => {
      status = result.status;
      res.statusCode = result.status;
      const body = result.body && typeof result.body === 'object' && !Array.isArray(result.body)
        ? {...result.body, request_id: requestId}
        : result.body;
      res.end(JSON.stringify(body));
    };
    try {
      if (req.headers.origin) fail(403, 'browser_origin_not_allowed');
      let url;
      try { url = new URL(req.url, 'http://localhost'); }
      catch { fail(400, 'invalid_url'); }
      const body = await readJson(req, config.bodyLimitBytes);
      ctx = {db, req, res, url, body, config, requestId, ai, user: null, tokenDigest: null};
      send(await dispatch(ctx));
    } catch (error) {
      const known = error instanceof HttpError || error instanceof DeepSeekError
        || (error && Number.isInteger(error.status) && typeof (error.code || error.message) === 'string');
      status = known ? error.status : 500;
      errorCode = known ? (error.code || error.message) : 'internal_error';
      if (!res.headersSent) send(response({
        error: errorCode,
        ...(known && error.details !== undefined ? {details: error.details} : {}),
      }, status));
      else res.destroy();
      if (!known) {
        try {
          logger({
            timestamp: isoNow(), level: 'error', event: 'request.exception', requestId,
            errorName: error?.name || 'Error', errorMessage: error?.message || 'unknown_error',
          });
        } catch (logFailure) {
          process.stderr.write(`${JSON.stringify({level: 'error', event: 'logger.failure', requestId, error: logFailure?.message || 'unknown'})}\n`);
        }
      }
    } finally {
      try {
        logger({
          timestamp: isoNow(), level: status >= 500 ? 'error' : status >= 400 ? 'warn' : 'info',
          event: 'http.request', requestId, method: req.method,
          path: ctx?.url?.pathname || null, status, durationMs: Date.now() - started,
          actorId: ctx?.user?.id || null, errorCode,
        });
      } catch (logFailure) {
        process.stderr.write(`${JSON.stringify({level: 'error', event: 'logger.failure', requestId, error: logFailure?.message || 'unknown'})}\n`);
      }
    }
  });
}

export const service = createService;






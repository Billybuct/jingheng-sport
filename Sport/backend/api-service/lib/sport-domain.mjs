import {isValidSportEmg} from './sport-emg.mjs';

const LEVELS = new Set(['入门', '新手', '规律训练', '进阶']);
const SCENES = new Set(['居家', '健身房']);
const MINUTES = new Set([15, 30, 45, 60]);
const SEXES = new Set(['male', 'female']);
const MODES = new Set(['ORDINARY', 'DEMO', 'LIVE']);
const REPORT_SOURCES = new Set(['ordinary', 'demo', 'mixed']);
const EMG_SUPPORT = new Set(['unavailable', 'preview', 'ready']);
const ROOT_KEYS = new Set([
  'schema', 'profile', 'draft', 'coachDraft', 'reports', 'membership', 'assignments',
  'equipment', 'meals', 'notes', 'mode', 'templates', 'draftOrigin', 'coachNote',
  'fuel', 'posts', 'gymName', 'audit', 'voice', 'sharedReports', 'savedMoves',
  'joinedSpaces', 'readMessages', 'circleDraft',
]);
const FORBIDDEN_KEYS = new Set(['__proto__', 'prototype', 'constructor']);
const PROFILE_INPUT_KEYS = new Set([
  'name', 'level', 'goal', 'scene', 'minutes', 'age', 'height', 'weight', 'sex',
  'available_equipment', 'expected_version',
]);
const SNAPSHOT_PROFILE_KEYS = new Set([
  'id', 'name', 'level', 'goal', 'scene', 'minutes', 'age', 'height', 'weight', 'sex',
  'availableEquipment',
]);

const MAX_DEPTH = 12;
const MAX_NODES = 20_000;
const MAX_STRING_LENGTH = 10_000;
const MAX_OBJECT_KEYS = 500;
const MAX_ARRAY_LENGTH = 2_000;

const ROOT_ARRAY_LIMITS = Object.freeze({
  draft: 100,
  coachDraft: 100,
  reports: 500,
  assignments: 500,
  equipment: 100,
  meals: 1_000,
  notes: 500,
  templates: 200,
  posts: 500,
  audit: 200,
  sharedReports: 2_000,
  savedMoves: 2_000,
  joinedSpaces: 100,
  readMessages: 2_000,
});

export class SportDomainError extends Error {
  constructor(code, status = 400) {
    super(code);
    this.name = 'SportDomainError';
    this.code = code;
    this.status = status;
  }
}

function invalid(code = 'invalid_sport_data') {
  throw new SportDomainError(code, 400);
}

function corrupt(code) {
  throw new SportDomainError(code, 500);
}

function isPlainObject(value) {
  if (value === null || typeof value !== 'object' || Array.isArray(value)) return false;
  const prototype = Object.getPrototypeOf(value);
  return prototype === Object.prototype || prototype === null;
}

function requirePlainObject(value, code = 'invalid_sport_data') {
  if (!isPlainObject(value)) invalid(code);
  return value;
}

function rejectUnknownKeys(value, allowed, code) {
  for (const key of Object.keys(value)) {
    if (FORBIDDEN_KEYS.has(key) || !allowed.has(key)) invalid(code);
  }
}

function requiredString(value, min, max, code) {
  if (typeof value !== 'string') invalid(code);
  const normalized = value.trim();
  if (normalized.length < min || normalized.length > max) invalid(code);
  return normalized;
}

function optionalNumber(value, min, max, integer, code) {
  if (value === undefined || value === null) return null;
  if (typeof value !== 'number' || !Number.isFinite(value) || (integer && !Number.isInteger(value)) || value < min || value > max) invalid(code);
  return value;
}

function optionalEnum(value, allowed, code) {
  if (value === undefined || value === null) return null;
  if (typeof value !== 'string' || !allowed.has(value)) invalid(code);
  return value;
}

function parseEquipment(value, code = 'invalid_sport_profile') {
  if (value === undefined || value === null) return null;
  if (!Array.isArray(value) || value.length > 50) invalid(code);
  const normalized = value.map(item => requiredString(item, 1, 60, code));
  if (new Set(normalized).size !== normalized.length) invalid(code);
  return normalized;
}

export function parseSportProfile(body) {
  requirePlainObject(body, 'invalid_sport_profile');
  rejectUnknownKeys(body, PROFILE_INPUT_KEYS, 'invalid_sport_profile');
  const name = requiredString(body.name, 1, 30, 'invalid_sport_profile');
  if (typeof body.level !== 'string' || !LEVELS.has(body.level)) invalid('invalid_sport_profile');
  const goal = requiredString(body.goal, 1, 100, 'invalid_sport_profile');
  if (typeof body.scene !== 'string' || !SCENES.has(body.scene)) invalid('invalid_sport_profile');
  if (!Number.isInteger(body.minutes) || !MINUTES.has(body.minutes)) invalid('invalid_sport_profile');
  if (body.expected_version !== undefined && (!Number.isInteger(body.expected_version) || body.expected_version < 0)) invalid('invalid_sport_profile');
  return {
    name,
    level: body.level,
    goal,
    scene: body.scene,
    minutes: body.minutes,
    age: optionalNumber(body.age, 1, 120, true, 'invalid_sport_profile'),
    height: optionalNumber(body.height, 50, 250, false, 'invalid_sport_profile'),
    weight: optionalNumber(body.weight, 10, 350, false, 'invalid_sport_profile'),
    sex: optionalEnum(body.sex, SEXES, 'invalid_sport_profile'),
    available_equipment: parseEquipment(body.available_equipment),
  };
}

function arrayLimit(path) {
  if (path.length === 1 && ROOT_ARRAY_LIMITS[path[0]] !== undefined) return ROOT_ARRAY_LIMITS[path[0]];
  const key = path.at(-1);
  if (key === 'plan') return 100;
  if (key === 'logs' || key === 'skipped' || key === 'comments') return 1_000;
  if (key === 'entries') return 2_000;
  if (key === 'custom' || key === 'favorites') return 500;
  if (key === 'scenes') return 20;
  return MAX_ARRAY_LENGTH;
}

function cloneJson(value, path, depth, counter) {
  counter.nodes += 1;
  if (counter.nodes > MAX_NODES || depth > MAX_DEPTH) invalid('sport_state_too_complex');
  if (value === null || typeof value === 'boolean') return value;
  if (typeof value === 'string') {
    if (value.length > MAX_STRING_LENGTH) invalid('sport_state_too_complex');
    return value;
  }
  if (typeof value === 'number') {
    if (!Number.isFinite(value)) invalid('invalid_sport_state');
    return value;
  }
  if (Array.isArray(value)) {
    if (value.length > arrayLimit(path)) invalid('sport_state_too_complex');
    return value.map((item, index) => cloneJson(item, [...path, String(index)], depth + 1, counter));
  }
  if (!isPlainObject(value)) invalid('invalid_sport_state');
  const keys = Object.keys(value);
  if (keys.length > MAX_OBJECT_KEYS) invalid('sport_state_too_complex');
  const clone = Object.create(null);
  for (const key of keys) {
    if (FORBIDDEN_KEYS.has(key) || key.length > 100) invalid('invalid_sport_state');
    clone[key] = cloneJson(value[key], [...path, key], depth + 1, counter);
  }
  return clone;
}

function requireInteger(value, min, max, code = 'invalid_sport_state') {
  if (!Number.isInteger(value) || value < min || value > max) invalid(code);
}

function requireFinite(value, min, max, code = 'invalid_sport_state') {
  if (typeof value !== 'number' || !Number.isFinite(value) || value < min || value > max) invalid(code);
}

function requireBoolean(value, code = 'invalid_sport_state') {
  if (typeof value !== 'boolean') invalid(code);
}

function validateStringArray(value, maxItems, maxLength, code = 'invalid_sport_state') {
  if (!Array.isArray(value) || value.length > maxItems) invalid(code);
  for (const item of value) requiredString(item, 1, maxLength, code);
}

function validateSnapshotProfile(profile) {
  if (profile === null || profile === undefined) return;
  requirePlainObject(profile, 'invalid_sport_state');
  rejectUnknownKeys(profile, SNAPSHOT_PROFILE_KEYS, 'invalid_sport_state');
  requiredString(profile.id, 1, 100, 'invalid_sport_state');
  requiredString(profile.name, 1, 30, 'invalid_sport_state');
  if (!LEVELS.has(profile.level)) invalid('invalid_sport_state');
  requiredString(profile.goal, 1, 100, 'invalid_sport_state');
  if (!SCENES.has(profile.scene)) invalid('invalid_sport_state');
  if (!MINUTES.has(profile.minutes)) invalid('invalid_sport_state');
  optionalNumber(profile.age, 1, 120, true, 'invalid_sport_state');
  optionalNumber(profile.height, 50, 250, false, 'invalid_sport_state');
  optionalNumber(profile.weight, 10, 350, false, 'invalid_sport_state');
  optionalEnum(profile.sex, SEXES, 'invalid_sport_state');
  parseEquipment(profile.availableEquipment, 'invalid_sport_state');
}

function validateMovement(movement) {
  requirePlainObject(movement, 'invalid_sport_state');
  for (const key of ['id', 'name', 'area', 'group', 'target', 'watch', 'equipment', 'difficulty', 'cue', 'version']) {
    requiredString(movement[key], 1, key === 'cue' ? 3_000 : 300, 'invalid_sport_state');
  }
  validateStringArray(movement.scenes, 20, 60);
  requireInteger(movement.sets, 1, 10);
  requireInteger(movement.reps, 1, 100);
  requireInteger(movement.rest, 0, 600);
  requireBoolean(movement.reviewed);
  if (typeof movement.emgSupport !== 'string' || !EMG_SUPPORT.has(movement.emgSupport)) invalid('invalid_sport_state');
}

function validateDose(dose) {
  requirePlainObject(dose, 'invalid_sport_state');
  validateMovement(dose.movement);
  requireInteger(dose.sets, 1, 10);
  requireInteger(dose.reps, 1, 100);
  requireInteger(dose.rest, 0, 600);
}

function validatePlan(plan, {allowEmpty = true} = {}) {
  if (!Array.isArray(plan) || plan.length > 100 || (!allowEmpty && plan.length === 0)) invalid('invalid_sport_state');
  const movementIds = new Set();
  for (const dose of plan) {
    validateDose(dose);
    if (movementIds.has(dose.movement.id)) invalid('invalid_sport_state');
    movementIds.add(dose.movement.id);
  }
}

function validateLog(log) {
  requirePlainObject(log, 'invalid_sport_state');
  requiredString(log.movement, 1, 100, 'invalid_sport_state');
  requiredString(log.name, 1, 300, 'invalid_sport_state');
  requireInteger(log.set, 1, 10);
  requireInteger(log.reps, 1, 100);
  requireFinite(log.kg, 0, 1_000);
  requireBoolean(log.assistance);
  if (!MODES.has(log.mode)) invalid('invalid_sport_state');
}

function validateSkipped(skipped) {
  requirePlainObject(skipped, 'invalid_sport_state');
  requiredString(skipped.movement, 1, 100, 'invalid_sport_state');
  requireInteger(skipped.set, 1, 10);
  requiredString(skipped.reason, 1, 500, 'invalid_sport_state');
}

function validateReport(report) {
  requirePlainObject(report, 'invalid_sport_state');
  requiredString(report.id, 1, 100, 'invalid_sport_state');
  requiredString(report.owner, 1, 100, 'invalid_sport_state');
  validatePlan(report.plan, {allowEmpty: false});
  if (report.origin !== undefined) requirePlainObject(report.origin, 'invalid_sport_state');
  if (!Number.isSafeInteger(report.at) || report.at < 0) invalid('invalid_sport_state');
  requireInteger(report.seconds, 0, 7 * 24 * 60 * 60);
  if (typeof report.feeling !== 'string' || report.feeling.length > 1_000) invalid('invalid_sport_state');
  if (!REPORT_SOURCES.has(report.source)) invalid('invalid_sport_state');
  if (report.review !== null && report.review !== undefined && (typeof report.review !== 'string' || report.review.length > 10_000)) invalid('invalid_sport_state');
  if (!Array.isArray(report.logs) || report.logs.length > 1_000) invalid('invalid_sport_state');
  report.logs.forEach(validateLog);
  if (!Array.isArray(report.skipped) || report.skipped.length > 1_000) invalid('invalid_sport_state');
  report.skipped.forEach(validateSkipped);
  if (report.movementModes !== undefined) {
    requirePlainObject(report.movementModes, 'invalid_sport_state');
    for (const mode of Object.values(report.movementModes)) if (!MODES.has(mode)) invalid('invalid_sport_state');
  }
  if (report.emg !== undefined && report.emg !== null && !isValidSportEmg(report.emg, report.plan)) {
    invalid('invalid_sport_state');
  }
}

export function validateSportStateSnapshot(state) {
  requirePlainObject(state, 'invalid_sport_state');
  rejectUnknownKeys(state, ROOT_KEYS, 'invalid_sport_state');
  if (!Number.isInteger(state.schema) || state.schema < 2 || state.schema > 4) invalid('invalid_sport_state');
  const cloned = cloneJson(state, [], 0, {nodes: 0});
  validateSnapshotProfile(cloned.profile);
  if (cloned.mode !== undefined && !MODES.has(cloned.mode)) invalid('invalid_sport_state');
  if (cloned.draft !== undefined) validatePlan(cloned.draft);
  if (cloned.coachDraft !== undefined) validatePlan(cloned.coachDraft);
  if (cloned.reports !== undefined) {
    if (!Array.isArray(cloned.reports) || cloned.reports.length > ROOT_ARRAY_LIMITS.reports) invalid('invalid_sport_state');
    const reportIds = new Set();
    for (const report of cloned.reports) {
      validateReport(report);
      if (reportIds.has(report.id)) invalid('invalid_sport_state');
      reportIds.add(report.id);
    }
  }
  if (cloned.assignments !== undefined) {
    if (!Array.isArray(cloned.assignments)) invalid('invalid_sport_state');
    for (const assignment of cloned.assignments) {
      requirePlainObject(assignment, 'invalid_sport_state');
      if (assignment.plan !== undefined) validatePlan(assignment.plan, {allowEmpty: false});
    }
  }
  if (cloned.templates !== undefined) {
    if (!Array.isArray(cloned.templates)) invalid('invalid_sport_state');
    for (const template of cloned.templates) {
      requirePlainObject(template, 'invalid_sport_state');
      if (template.plan !== undefined) validatePlan(template.plan, {allowEmpty: false});
    }
  }
  return JSON.parse(JSON.stringify(cloned));
}

function parseEquipmentJson(row) {
  const source = row?.available_equipment_json ?? row?.equipment_json ?? 'null';
  try {
    const value = typeof source === 'string' ? JSON.parse(source) : source;
    return parseEquipment(value, 'corrupt_sport_profile');
  } catch (error) {
    if (error instanceof SportDomainError && error.code === 'corrupt_sport_profile') corrupt('corrupt_sport_profile');
    corrupt('corrupt_sport_profile');
  }
}

function storedMetadata(row, code) {
  const version = Number(row.version);
  if (!Number.isSafeInteger(version) || version < 0) corrupt(code);
  const updatedAt = row.updated_at ?? null;
  if (updatedAt !== null && (typeof updatedAt !== 'string' || updatedAt.length > 64)) corrupt(code);
  return {version, updated_at: updatedAt};
}

export function sportProfileDto(row) {
  if (!row || typeof row !== 'object') return null;
  try {
    const profile = parseSportProfile({
      name: row.name,
      level: row.level,
      goal: row.goal,
      scene: row.scene,
      minutes: row.minutes,
      age: row.age ?? null,
      height: row.height ?? null,
      weight: row.weight ?? null,
      sex: row.sex ?? null,
      available_equipment: parseEquipmentJson(row),
    });
    return {
      ...profile,
      ...storedMetadata(row, 'corrupt_sport_profile'),
    };
  } catch (error) {
    if (error instanceof SportDomainError && error.status === 500) throw error;
    corrupt('corrupt_sport_profile');
  }
}

export function sportStateDto(row) {
  if (!row || typeof row !== 'object') return null;
  try {
    const parsed = typeof row.state_json === 'string' ? JSON.parse(row.state_json) : row.state_json;
    return {
      state: validateSportStateSnapshot(parsed),
      ...storedMetadata(row, 'corrupt_sport_state'),
    };
  } catch {
    corrupt('corrupt_sport_state');
  }
}

export function summarizeSportContext(profileRow, stateRow) {
  const summary = Object.create(null);
  if (profileRow) {
    const profile = sportProfileDto(profileRow);
    summary.profile = {
      level: profile.level,
      goal: profile.goal,
      scene: profile.scene,
      minutes: profile.minutes,
    };
  }
  if (stateRow) {
    const state = sportStateDto(stateRow).state;
    summary.training = {
      draft_movement_count: Array.isArray(state.draft) ? state.draft.length : 0,
      report_count: Array.isArray(state.reports) ? state.reports.length : 0,
      mode: MODES.has(state.mode) ? state.mode : 'ORDINARY',
    };
  }
  return JSON.parse(JSON.stringify(summary));
}


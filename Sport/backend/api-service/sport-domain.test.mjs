import test from 'node:test';
import assert from 'node:assert/strict';
import {
  SportDomainError,
  parseSportProfile,
  validateSportStateSnapshot,
  sportProfileDto,
  sportStateDto,
  summarizeSportContext,
} from './lib/sport-domain.mjs';

const validProfile = {
  name: '  训练者 A  ',
  level: '新手',
  goal: ' 增强力量 ',
  scene: '健身房',
  minutes: 30,
  age: 28,
  height: 170.5,
  weight: 65,
  sex: 'male',
  available_equipment: ['哑铃', '弹力带'],
};

const movement = {
  id: 'move-1', name: '推举', area: '肩部', group: '推', target: '三角肌', watch: '斜方肌',
  equipment: '哑铃', scenes: ['居家', '健身房'], difficulty: '基础控制', cue: '保持稳定',
  sets: 3, reps: 10, rest: 60, version: 'v1', reviewed: false, emgSupport: 'preview',
};

const dose = {movement, sets: 3, reps: 10, rest: 60};
const report = {
  id: 'report-1', owner: 'owner-1', plan: [dose], origin: {kind: 'self'}, at: 1_800_000_000_000,
  seconds: 600, feeling: '状态良好', source: 'ordinary', review: null,
  movementModes: {'move-1': 'ORDINARY'},
  logs: [{movement: 'move-1', name: '推举', set: 1, reps: 10, kg: 8, assistance: false, mode: 'ORDINARY'}],
  skipped: [],
};

const validState = {
  schema: 4,
  profile: {id: 'owner-1', name: '训练者', level: '新手', goal: '力量', scene: '健身房', minutes: 30, age: null, height: null, weight: null, sex: null, availableEquipment: null},
  draft: [dose], coachDraft: [], reports: [report], mode: 'ORDINARY', assignments: [], templates: [],
};

function assertCode(fn, code) {
  assert.throws(fn, error => error instanceof SportDomainError && error.code === code);
}

test('profile parser normalizes fields, keeps nullability, and strips concurrency metadata', () => {
  const parsed = parseSportProfile({...validProfile, expected_version: 3});
  assert.equal(parsed.name, '训练者 A');
  assert.equal(parsed.goal, '增强力量');
  assert.equal(parsed.expected_version, undefined);
  assert.deepEqual(parsed.available_equipment, ['哑铃', '弹力带']);
  const nullable = parseSportProfile({...validProfile, age: null, height: null, weight: null, sex: null, available_equipment: null});
  assert.equal(nullable.age, null);
  assert.equal(nullable.available_equipment, null);
});

test('profile parser rejects unknown fields, duplicates, and numeric boundaries', () => {
  assertCode(() => parseSportProfile({...validProfile, role: 'admin'}), 'invalid_sport_profile');
  assertCode(() => parseSportProfile({...validProfile, age: 121}), 'invalid_sport_profile');
  assertCode(() => parseSportProfile({...validProfile, available_equipment: ['哑铃', '哑铃']}), 'invalid_sport_profile');
  assertCode(() => parseSportProfile({...validProfile, expected_version: -1}), 'invalid_sport_profile');
});

test('snapshot validator returns a detached JSON clone and validates core contracts', () => {
  const copy = validateSportStateSnapshot(validState);
  assert.deepEqual(copy, validState);
  assert.notEqual(copy, validState);
  copy.draft[0].sets = 2;
  assert.equal(validState.draft[0].sets, 3);
  assertCode(() => validateSportStateSnapshot({...validState, mode: 'REAL'}), 'invalid_sport_state');
  assertCode(() => validateSportStateSnapshot({...validState, extra: true}), 'invalid_sport_state');
  assertCode(() => validateSportStateSnapshot({...validState, draft: [{...dose, sets: 0}]}), 'invalid_sport_state');
  assertCode(() => validateSportStateSnapshot({...validState, reports: [{...report, source: 'clinical'}]}), 'invalid_sport_state');
});

test('snapshot validator enforces array, depth, and prototype-pollution limits', () => {
  assertCode(() => validateSportStateSnapshot({...validState, meals: Array(2_001).fill(null)}), 'sport_state_too_complex');
  let nested = Object.create(null);
  let cursor = nested;
  for (let index = 0; index < 14; index += 1) {
    cursor.next = Object.create(null);
    cursor = cursor.next;
  }
  assertCode(() => validateSportStateSnapshot({...validState, fuel: nested}), 'sport_state_too_complex');
  const polluted = JSON.parse('{"schema":4,"__proto__":{"admin":true}}');
  assertCode(() => validateSportStateSnapshot(polluted), 'invalid_sport_state');
});

test('profile DTO explicitly projects public fields and detects corrupt storage', () => {
  const dto = sportProfileDto({
    user_id: 'secret-user-id', name: '训练者', level: '进阶', goal: '体能', scene: '居家', minutes: 45,
    age: null, height: null, weight: null, sex: null, equipment_json: '["瑜伽垫"]', version: 7,
    updated_at: '2026-11-17T00:00:00.000Z', internal_note: 'do not leak',
  });
  assert.deepEqual(Object.keys(dto).sort(), ['age', 'available_equipment', 'goal', 'height', 'level', 'minutes', 'name', 'scene', 'sex', 'updated_at', 'version', 'weight'].sort());
  assert.equal(JSON.stringify(dto).includes('secret-user-id'), false);
  assertCode(() => sportProfileDto({name: 'x', level: '新手', goal: 'x', scene: '居家', minutes: 30, equipment_json: '{bad'}), 'corrupt_sport_profile');
  assertCode(() => sportProfileDto({name: 'x', level: '新手', goal: 'x', scene: '居家', minutes: 30, equipment_json: '[]', version: 'not-a-version'}), 'corrupt_sport_profile');
});

test('state DTO detects corrupt storage and context summary excludes identity and nutrition', () => {
  const stateRow = {state_json: JSON.stringify({...validState, fuel: {settings: {weight: 99}}}), version: 2, updated_at: '2026-11-17T00:00:00.000Z'};
  const dto = sportStateDto(stateRow);
  assert.equal(dto.version, 2);
  assert.equal(dto.state.reports.length, 1);
  assertCode(() => sportStateDto({state_json: '{broken', version: 1}), 'corrupt_sport_state');

  const profileRow = {user_id: 'private-id', name: '真实姓名', level: '新手', goal: '力量', scene: '健身房', minutes: 30, age: 28, height: 170, weight: 65, sex: 'male', equipment_json: '[]', version: 1, updated_at: 'now'};
  const context = summarizeSportContext(profileRow, stateRow);
  assert.deepEqual(context, {
    profile: {level: '新手', goal: '力量', scene: '健身房', minutes: 30},
    training: {draft_movement_count: 1, report_count: 1, mode: 'ORDINARY'},
  });
  const serialized = JSON.stringify(context);
  for (const secret of ['private-id', '真实姓名', 'weight', 'fuel', '99']) assert.equal(serialized.includes(secret), false);
});


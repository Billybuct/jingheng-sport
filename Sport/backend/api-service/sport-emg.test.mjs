import test from 'node:test';
import assert from 'node:assert/strict';
import {SportDomainError, validateSportStateSnapshot, sportStateDto, summarizeSportContext} from './lib/sport-domain.mjs';
import {isValidSportEmg} from './lib/sport-emg.mjs';

const metricNames = ['ratio', 'difference', 'trend', 'rms', 'asymmetry', 'coactivation', 'iemg'];
function emptyEmg() {
  return {
    version: 1, source: 'unknown', transport: 'none', firmware: null, configuredChannels: null,
    observedFrames: 0, validFrames: 0, durationMs: 0, gaps: 0, interruptions: 0,
    truncated: false, lastFrame: null,
    metrics: Object.fromEntries(metricNames.map(name => [name, {value: null, reason: 'no_samples'}])),
  };
}
function capturedEmg() {
  return {
    ...emptyEmg(), source: 'adc', transport: 'ble', configuredChannels: 2,
    observedFrames: 10, validFrames: 8, durationMs: 900, gaps: 1, interruptions: 1,
    lastFrame: {
      timestamp: 1_000, status: 'OK', quality: 'GOOD', target: 12, watch: 8, ratio: 1.5,
      event: '', movement: 'move-1', set: 1, bootId: '0123456789abcdef', epoch: 1,
      source: 'adc', calibrated: true, simulated: false,
    },
  };
}
function report() {
  const movement = {
    id: 'move-1', name: '推举', area: '肩部', group: '推', target: '三角肌', watch: '斜方肌',
    equipment: '哑铃', scenes: ['居家'], difficulty: '基础', cue: '保持稳定',
    sets: 3, reps: 10, rest: 60, version: 'v1', reviewed: false, emgSupport: 'preview',
  };
  return {
    id: 'report-1', owner: 'ATH-A', plan: [{movement, sets: 3, reps: 10, rest: 60}],
    at: 1, seconds: 60, feeling: '', source: 'ordinary', logs: [], skipped: [],
  };
}
function snapshot(emg) {
  return {schema: 4, reports: [{...report(), emg}]};
}
function rejectEmg(emg, label) {
  assert.throws(() => validateSportStateSnapshot(snapshot(emg)),
    error => error instanceof SportDomainError && error.code === 'invalid_sport_state', label);
}

test('report IDs are unique regardless of optional EMG while distinct legacy reports remain valid', () => {
  const variants = [report(), {...report(), emg: null}, {...report(), emg: capturedEmg()}];
  for (const first of variants) {
    for (const second of variants) {
      const duplicate = structuredClone(second);
      duplicate.feeling = 'different report object with the same ID';
      if (duplicate.emg) duplicate.emg.firmware = 'different';
      assert.throws(() => validateSportStateSnapshot({schema: 4, reports: [first, duplicate]}),
        error => error instanceof SportDomainError && error.code === 'invalid_sport_state',
        `duplicate ID with EMG ${JSON.stringify([first.emg, duplicate.emg])}`);
    }
  }
  for (const schema of [2, 3, 4]) {
    const reports = variants.map((item, index) => ({...item, id: `report-${index}`}));
    assert.deepEqual(validateSportStateSnapshot({schema, reports}), {schema, reports});
  }
});

test('EMG envelope is optional or null but nonnull values require the exact bounded acquisition shape', () => {
  assert.deepEqual(validateSportStateSnapshot({schema: 4, reports: [report()]}).reports[0], report());
  assert.equal(validateSportStateSnapshot(snapshot(null)).reports[0].emg, null);
  const valid = emptyEmg();
  assert.deepEqual(validateSportStateSnapshot(snapshot(valid)).reports[0].emg, valid);
  for (const value of [false, [], 'adc', 1, {}]) rejectEmg(value, `not an envelope: ${JSON.stringify(value)}`);
  for (const key of Object.keys(valid)) {
    const missing = structuredClone(valid); delete missing[key]; rejectEmg(missing, `missing ${key}`);
  }
  for (const patch of [
    {extra: true}, {version: 2}, {version: '1'}, {source: 'real'}, {transport: 'usb'},
    {firmware: 1}, {firmware: 'x'.repeat(65)}, {configuredChannels: 0}, {configuredChannels: 3},
    {observedFrames: -1}, {observedFrames: 1.5}, {observedFrames: 1_000_001},
    {validFrames: 1}, {durationMs: 1}, {gaps: 1}, {interruptions: 1}, {truncated: 1},
    {source: 'unknown', observedFrames: 1, validFrames: 1},
    {source: 'adc', observedFrames: 2, validFrames: 3},
    {source: 'adc', observedFrames: 2, durationMs: 2_001},
    {observedFrames: 2, gaps: 3}, {observedFrames: 2, interruptions: 3},
    {validFrames: -1}, {durationMs: -1}, {gaps: -1}, {interruptions: -1},
    {validFrames: 0.5}, {durationMs: 0.5}, {gaps: 0.5}, {interruptions: 0.5},
  ]) rejectEmg({...valid, ...patch}, JSON.stringify(patch));
  for (const source of ['unknown', 'adc', 'demo', 'mixed']) {
    for (const transport of ['none', 'ble', 'wifi_snapshot', 'spp', 'mixed']) {
      assert.doesNotThrow(() => validateSportStateSnapshot(snapshot({...valid, source, transport})));
    }
  }
  assert.doesNotThrow(() => validateSportStateSnapshot(snapshot({
    ...valid, source: 'mixed', transport: 'wifi_snapshot', configuredChannels: 1,
    firmware: 'f'.repeat(64), observedFrames: 1_000_000, validFrames: 1_000_000,
    durationMs: 1_000_000_000, gaps: 1_000_000, interruptions: 1_000_000, truncated: true,
  })));
});

test('nonnull firmware requires printable ASCII up to 64 characters while null and empty remain legal', () => {
  const valid = emptyEmg();
  for (const firmware of [...Array.from({length: 32}, (_, code) => String.fromCharCode(code)),
    '\x7f', '\x80', '固件', 'firmware\n', 'x'.repeat(65)]) {
    const emg = {...valid, firmware};
    assert.equal(isValidSportEmg(emg, report().plan), false, JSON.stringify(firmware));
    rejectEmg(emg, `firmware: ${JSON.stringify(firmware)}`);
  }
  for (const firmware of [null, '', ' ', '~', ' ~'.repeat(32)]) {
    const emg = {...valid, firmware};
    assert.deepEqual(validateSportStateSnapshot(snapshot(emg)).reports[0].emg, emg);
  }
});

test('lastFrame is a strict bounded snapshot tied to the report movement and dose set', () => {
  const valid = capturedEmg();
  assert.deepEqual(validateSportStateSnapshot(snapshot(valid)).reports[0].emg, valid);
  rejectEmg({...valid, lastFrame: {}}, 'missing lastFrame fields');
  for (const key of Object.keys(valid.lastFrame)) {
    const frame = {...valid.lastFrame}; delete frame[key];
    rejectEmg({...valid, lastFrame: frame}, `missing frame ${key}`);
  }
  for (const lastFrame of [false, [], '', 1]) rejectEmg({...valid, lastFrame}, 'non-object frame');
  for (const patch of [
    {extra: true}, {timestamp: -1}, {timestamp: 4_294_967_296}, {timestamp: 1.5}, {timestamp: null},
    {status: 'x'.repeat(33)}, {status: '好'}, {status: null},
    {quality: 'x'.repeat(33)}, {quality: '好'}, {quality: 1},
    {event: 'x'.repeat(121)}, {event: '好'}, {event: false},
    {target: -1}, {target: 4_294_967_296}, {target: '12'}, {watch: -1}, {watch: 4_294_967_296},
    {ratio: -1}, {ratio: 1e12 + 1}, {ratio: '1.5'},
    {movement: 'not-in-plan'}, {movement: null}, {set: 0}, {set: 4}, {set: 1.5},
    {bootId: 'abc'}, {bootId: '0123456789abcdeg'}, {bootId: 1},
    {epoch: -1}, {epoch: 4_294_967_296}, {epoch: 0.5},
    {source: 'mixed'}, {calibrated: 1}, {simulated: 0},
  ]) rejectEmg({...valid, lastFrame: {...valid.lastFrame, ...patch}}, JSON.stringify(patch));
  rejectEmg({...emptyEmg(), lastFrame: valid.lastFrame}, 'zero frames cannot have lastFrame');
  for (const source of ['unknown', 'adc', 'demo']) {
    assert.doesNotThrow(() => validateSportStateSnapshot(snapshot({
      ...valid, lastFrame: {...valid.lastFrame, source, target: null, watch: null, ratio: null,
        bootId: null, epoch: null, calibrated: false, simulated: true},
    })));
  }
  assert.doesNotThrow(() => validateSportStateSnapshot(snapshot({
    ...valid, validFrames: 0, lastFrame: null,
  })));
  assert.doesNotThrow(() => validateSportStateSnapshot(snapshot({
    ...valid, lastFrame: {...valid.lastFrame, timestamp: 4_294_967_295, epoch: 4_294_967_295,
      bootId: 'ABCDEF0123456789', target: 4_294_967_295, watch: 4_294_967_295,
      ratio: 1e12, status: 'x'.repeat(32), quality: 'x'.repeat(32), event: 'x'.repeat(120), set: 3},
  })));
  const narrowerDose = snapshot(valid);
  narrowerDose.reports[0].plan[0].sets = 1;
  narrowerDose.reports[0].emg.lastFrame.set = 2;
  assert.throws(() => validateSportStateSnapshot(narrowerDose), error => error.code === 'invalid_sport_state');
});

test('frame text accepts only printable ASCII including empty strings within unchanged length limits', () => {
  const valid = capturedEmg();
  const rejected = [...Array.from({length: 32}, (_, code) => String.fromCharCode(code)), '\x7f', '\x80', '好', 'OK\n'];
  for (const [key, max] of [['status', 32], ['quality', 32], ['event', 120]]) {
    for (const value of rejected) {
      const emg = {...valid, lastFrame: {...valid.lastFrame, [key]: value}};
      assert.equal(isValidSportEmg(emg, report().plan), false, `${key}: ${JSON.stringify(value)}`);
      rejectEmg(emg, `${key}: ${JSON.stringify(value)}`);
    }
    for (const value of ['', ' ', '~', ' ~'.repeat(max / 2)]) {
      const emg = {...valid, lastFrame: {...valid.lastFrame, [key]: value}};
      assert.deepEqual(validateSportStateSnapshot(snapshot(emg)).reports[0].emg, emg);
    }
    rejectEmg({...valid, lastFrame: {...valid.lastFrame, [key]: 'x'.repeat(max + 1)}}, `${key} length`);
  }
});

test('metrics require exactly seven nullable bounded values with explicit unavailable reasons', () => {
  const valid = capturedEmg();
  for (const metrics of [null, [], {}, {...valid.metrics, extra: {value: null, reason: 'no_samples'}}]) {
    rejectEmg({...valid, metrics}, 'strict metric names');
  }
  const bounds = {ratio: [0, 100], difference: [-100, 100], trend: [-100, 1e12],
    rms: [-100, 1e12], asymmetry: [0, 100], coactivation: [0, 100], iemg: [0, 1e12]};
  for (const [name, [min, max]] of Object.entries(bounds)) {
    const missing = {...valid.metrics}; delete missing[name];
    rejectEmg({...valid, metrics: missing}, `missing metric ${name}`);
    for (const metric of [null, [], {}, {value: null}, {reason: 'no_samples'},
      {value: null, reason: null}, {value: null, reason: ''}, {value: null, reason: 'guess'},
      {value: null, reason: 'no_samples', extra: true}, {value: 1, reason: 'no_samples'},
      {value: '1', reason: null}, {value: min - 1, reason: null}, {value: max + 1, reason: null}]) {
      rejectEmg({...valid, metrics: {...valid.metrics, [name]: metric}}, `invalid ${name}: ${JSON.stringify(metric)}`);
    }
    for (const value of [min, max]) {
      const emg = {...valid, metrics: {...valid.metrics, [name]: {value, reason: null}}};
      assert.deepEqual(validateSportStateSnapshot(snapshot(emg)).reports[0].emg, emg);
    }
    for (const value of [NaN, Infinity, -Infinity]) {
      const emg = {...valid, metrics: {...valid.metrics, [name]: {value, reason: null}}};
      assert.equal(isValidSportEmg(emg, report().plan), false, `finite ${name}`);
      rejectEmg(emg, `nonfinite ${name}`);
    }
    for (const reason of ['no_samples', 'simulated', 'invalid_signal', 'channel_roles_unknown',
      'rms_unavailable', 'raw_emg_required', 'comparison_unavailable', 'capture_limit', 'mixed_context', 'unit_unknown']) {
      assert.doesNotThrow(() => validateSportStateSnapshot(snapshot({
        ...valid, metrics: {...valid.metrics, [name]: {value: null, reason}},
      })));
    }
  }
});

test('numeric metrics need ADC acquisition with valid two-channel calibrated nonsimulated context', () => {
  const valid = capturedEmg();
  const blocked = [
    {...valid, source: 'demo'}, {...valid, source: 'mixed'}, {...valid, source: 'unknown', validFrames: 0},
    {...valid, transport: 'none'}, {...valid, validFrames: 0},
    {...valid, configuredChannels: null}, {...valid, configuredChannels: 1},
    {...valid, lastFrame: null}, {...valid, lastFrame: {...valid.lastFrame, calibrated: false}},
    {...valid, lastFrame: {...valid.lastFrame, simulated: true}},
    {...valid, lastFrame: {...valid.lastFrame, source: 'unknown'}},
    {...valid, lastFrame: {...valid.lastFrame, source: 'demo'}},
  ];
  for (const emg of blocked) {
    assert.doesNotThrow(() => validateSportStateSnapshot(snapshot(emg)), 'unavailable analysis remains legitimate');
    for (const name of metricNames) {
      rejectEmg({...emg, metrics: {...emg.metrics, [name]: {value: 0, reason: null}}},
        `${name} requires usable context: ${JSON.stringify(emg)}`);
    }
  }
  const numeric = {...valid, metrics: Object.fromEntries(metricNames.map(name => [name, {value: 0, reason: null}]))};
  assert.deepEqual(validateSportStateSnapshot(snapshot(numeric)).reports[0].emg, numeric);
});

test('DTO preserves detached EMG without inventing analysis and Agent context excludes it', () => {
  const emg = capturedEmg();
  const state = snapshot(emg);
  const row = {state_json: JSON.stringify(state), version: 1, updated_at: '2026-11-19T00:00:00.000Z'};
  const dto = sportStateDto(row);
  assert.deepEqual(dto.state.reports[0].emg, emg);
  assert.ok(metricNames.every(name => dto.state.reports[0].emg.metrics[name].value === null));
  dto.state.reports[0].emg.lastFrame.target = 99;
  assert.equal(emg.lastFrame.target, 12);
  assert.deepEqual(summarizeSportContext(null, row), {
    training: {draft_movement_count: 0, report_count: 1, mode: 'ORDINARY'},
  });
});

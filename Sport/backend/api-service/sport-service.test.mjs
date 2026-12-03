import test from 'node:test';
import assert from 'node:assert/strict';
import {database, provision, service} from './server.mjs';

const password = 'TEST-ONLY-sport-backend-2026';

async function withApi(run) {
  const db = database(':memory:');
  for (const [id, role] of [
    ['ATH-A', 'athlete'], ['ATH-B', 'athlete'], ['PAT-A', 'patient'], ['PAT-B', 'patient'],
    ['DOC-A', 'doctor'], ['ADM-A', 'admin'],
  ]) await provision(db, {id, role, username: id, password, name: id});
  db.prepare('INSERT INTO mobile_assignments(doctor_id,patient_id) VALUES(?,?)').run('DOC-A', 'PAT-A');
  db.prepare('INSERT INTO mobile_assignments(doctor_id,patient_id) VALUES(?,?)').run('DOC-A', 'PAT-B');
  db.prepare(`INSERT INTO sessions(
    id,patient_id,session_id,source,mode,duration_seconds,reliability,valid,needs_review,created_at
  ) VALUES(?,?,?,?,?,?,?,?,?,?)`).run(
    'REPORT-A', 'PAT-A', 'SESSION-A', 'bridge', 'bilateral_biceps', 60, 95, 1, 0,
    '2026-11-17T00:00:00.000Z',
  );
  db.prepare(`INSERT INTO sessions(
    id,patient_id,session_id,source,mode,duration_seconds,reliability,valid,needs_review,created_at
  ) VALUES(?,?,?,?,?,?,?,?,?,?)`).run(
    'REPORT-B', 'PAT-B', 'SESSION-B', 'bridge', 'bilateral_biceps', 60, 80, 0, 1,
    '2026-11-17T00:00:00.000Z',
  );
  const aiCalls = [];
  const deepseekClient = {
    async complete(input) {
      aiCalls.push(input);
      return {
        content: '先从可控负荷开始；如出现疼痛或明显不适，请立即停止并寻求现场专业评估。',
        model: 'deepseek-local-test', finishReason: 'stop',
        usage: {promptTokens: 10, completionTokens: 12, totalTokens: 22},
      };
    },
  };
  const logs = [];
  const server = service(db, {deepseekClient, logger: entry => logs.push(entry)});
  await new Promise(resolve => server.listen(0, '127.0.0.1', resolve));
  const base = `http://127.0.0.1:${server.address().port}`;
  const request = async (path, {token, method = 'GET', body, headers = {}} = {}) => {
    const response = await fetch(base + path, {
      method,
      headers: {
        ...(token ? {Authorization: `Bearer ${token}`} : {}),
        ...(method !== 'GET' ? {'Content-Type': 'application/json'} : {}),
        ...headers,
      },
      ...(method !== 'GET' ? {body: JSON.stringify(body ?? {})} : {}),
    });
    return {
      status: response.status,
      requestId: response.headers.get('x-request-id'),
      body: await response.json(),
    };
  };
  const login = async username => {
    const result = await request('/v1/login', {method: 'POST', body: {username, password}});
    assert.equal(result.status, 200);
    return result.body.token;
  };
  try { await run({db, request, login, aiCalls, logs}); }
  finally {
    await new Promise(resolve => server.close(resolve));
    db.close();
  }
}

function profile(expectedVersion) {
  return {
    name: '训练者 A', level: '新手', goal: '建立规律训练习惯', scene: '居家', minutes: 30,
    age: 28, height: 170, weight: 62, sex: 'female',
    available_equipment: ['哑铃'], expected_version: expectedVersion,
  };
}

function state(owner) {
  return {
    schema: 4,
    profile: {
      id: owner, name: '训练者 A', level: '新手', goal: '建立规律训练习惯',
      scene: '居家', minutes: 30, age: 28, height: 170, weight: 62,
      sex: 'female', availableEquipment: ['哑铃'],
    },
    draft: [], coachDraft: [], reports: [], assignments: [], mode: 'ORDINARY',
  };
}

test('Sport backend security, concurrency and Agent integration', async t => withApi(async api => {
  const athleteA = await api.login('ATH-A');
  const athleteB = await api.login('ATH-B');
  const doctor = await api.login('DOC-A');
  const patient = await api.login('PAT-A');
  const admin = await api.login('ADM-A');

  await t.test('readiness is real, versioned and does not leak configuration secrets', async () => {
    const result = await api.request('/v1/health/ready', {
      headers: {'X-Request-ID': 'health-check-0001'},
    });
    assert.equal(result.status, 200);
    assert.equal(result.body.version, '1.0.0');
    assert.equal(result.body.database, 'ready');
    assert.equal(result.body.migration_version, 6);
    assert.equal(result.requestId, 'health-check-0001');
    assert.equal(JSON.stringify(result.body).includes('11434'), false);
    assert.equal(JSON.stringify(result.body).toLowerCase().includes('apikey'), false);
  });

  await t.test('Sport profile requires optimistic version and rejects stale writes', async () => {
    assert.equal((await api.request('/v1/sport/profile', {
      token: athleteA, method: 'PUT', body: {...profile(0), expected_version: undefined},
    })).status, 428);
    const created = await api.request('/v1/sport/profile', {
      token: athleteA, method: 'PUT', body: profile(0),
    });
    assert.equal(created.status, 200);
    assert.equal(created.body.profile.version, 1);
    assert.equal(created.body.replayed, false);
    assert.deepEqual(created.body.profile.available_equipment, ['哑铃']);
    const replay = await api.request('/v1/sport/profile', {
      token: athleteA, method: 'PUT', body: profile(0),
    });
    assert.equal(replay.status, 200);
    assert.equal(replay.body.replayed, true);
    assert.equal(replay.body.profile.version, 1);
    assert.equal((await api.request('/v1/sport/profile', {
      token: athleteA, method: 'PUT', body: {...profile(0), goal: 'stale'},
    })).status, 409);
    const updated = await api.request('/v1/sport/profile', {
      token: athleteA, method: 'PUT', body: {...profile(1), goal: '持续训练'},
    });
    assert.equal(updated.body.profile.version, 2);
    assert.equal((await api.request('/v1/sport/profile', {token: doctor})).status, 403);
  });

  await t.test('Sport state is owner-derived, bounded and conditionally updated', async () => {
    assert.equal((await api.request('/v1/sport/state', {
      token: athleteA, method: 'PUT', body: {expected_version: 0, state: state('ATH-B')},
    })).status, 403);
    const created = await api.request('/v1/sport/state', {
      token: athleteA, method: 'PUT', body: {expected_version: 0, state: state('ATH-A')},
    });
    assert.equal(created.status, 200);
    assert.equal(created.body.snapshot.version, 1);
    assert.equal(created.body.replayed, false);
    const replay = await api.request('/v1/sport/state', {
      token: athleteA, method: 'PUT', body: {expected_version: 0, state: state('ATH-A')},
    });
    assert.equal(replay.status, 200);
    assert.equal(replay.body.replayed, true);
    assert.equal(replay.body.snapshot.version, 1);
    const changed = state('ATH-A');
    changed.profile.goal = '并发修改后的不同内容';
    assert.equal((await api.request('/v1/sport/state', {
      token: athleteA, method: 'PUT', body: {expected_version: 0, state: changed},
    })).status, 409);
    const oversized = state('ATH-A');
    oversized.notes = Array.from({length: 501}, (_, index) => `note-${index}`);
    assert.equal((await api.request('/v1/sport/state', {
      token: athleteA, method: 'PUT', body: {expected_version: 1, state: oversized},
    })).status, 400);
    assert.equal((await api.request('/v1/sport/state', {token: athleteB})).body.snapshot, null);
  });

  await t.test('Agent chat is local-model backed, minimal-context and idempotent', async () => {
    const payload = {
      client_message_id: 'message-00000001',
      message: '今天应该如何安排训练？',
    };
    const first = await api.request('/v1/agent/chat', {token: athleteA, method: 'POST', body: payload});
    assert.equal(first.status, 201);
    assert.equal(first.body.message.role, 'assistant');
    assert.equal(first.body.message.model, 'deepseek-local-test');
    assert.equal(api.aiCalls.length, 1);
    const serializedPrompt = JSON.stringify(api.aiCalls[0].messages);
    assert.match(serializedPrompt, /持续训练/);
    assert.equal(serializedPrompt.includes('170'), false);
    assert.equal(serializedPrompt.includes('62'), false);
    const replay = await api.request('/v1/agent/chat', {token: athleteA, method: 'POST', body: payload});
    assert.equal(replay.status, 200);
    assert.equal(replay.body.replayed, true);
    assert.equal(replay.body.message.id, first.body.message.id);
    assert.equal(api.aiCalls.length, 1);
    assert.equal((await api.request('/v1/agent/chat', {
      token: athleteA, method: 'POST', body: {...payload, message: '复用同一键但改变问题'},
    })).status, 409);
    assert.equal(api.aiCalls.length, 1);
    assert.equal((await api.request('/v1/agent/chat', {
      token: athleteA, method: 'POST',
      body: {client_message_id: 'message-00000001:assistant', message: '命名空间冲突'},
    })).status, 400);
    assert.equal(api.aiCalls.length, 1);
    const own = await api.request(`/v1/agent/conversations/${first.body.conversation.id}`, {token: athleteA});
    assert.equal(own.status, 200);
    assert.deepEqual(own.body.messages.map(item => item.role), ['user', 'assistant']);
    assert.equal((await api.request(`/v1/agent/conversations/${first.body.conversation.id}`, {
      token: athleteB,
    })).status, 403);
    assert.equal((await api.request('/v1/agent/conversations?limit=51', {token: athleteA})).status, 400);
  });

  await t.test('doctor-only AI drafts remain hidden until explicitly approved and retry safely', async () => {
    const payload = {client_request_id: 'advice-agent-0001'};
    const first = await api.request('/v1/patients/PAT-A/advice-draft', {
      token: doctor, method: 'POST', body: payload,
    });
    assert.equal(first.status, 200);
    assert.equal(first.body.advice.status, 'draft');
    const callCount = api.aiCalls.length;
    const replay = await api.request('/v1/patients/PAT-A/advice-draft', {
      token: doctor, method: 'POST', body: payload,
    });
    assert.equal(replay.body.replayed, true);
    assert.equal(api.aiCalls.length, callCount);
    assert.equal((await api.request('/v1/patients/PAT-A/advice', {token: patient})).body.advice.length, 0);
    assert.equal((await api.request('/v1/patients/PAT-A/advice', {token: doctor})).body.advice.length, 1);
  });

  await t.test('legacy writes are transactional/idempotent and DTOs do not expose internals', async () => {
    const advice = {content: '同一网络重试不得重复创建', status: 'approved'};
    const headers = {'Idempotency-Key': 'advice-create-0001'};
    const first = await api.request('/v1/patients/PAT-A/advice', {
      token: doctor, method: 'POST', body: advice, headers,
    });
    const second = await api.request('/v1/patients/PAT-A/advice', {
      token: doctor, method: 'POST', body: advice, headers,
    });
    assert.equal(second.body.replayed, true);
    assert.equal(second.body.advice.id, first.body.advice.id);
    assert.equal((await api.request('/v1/patients/PAT-A/advice', {
      token: doctor, method: 'POST', body: {...advice, content: '改变后的请求'}, headers,
    })).status, 409);
    assert.equal((await api.request('/v1/patients/PAT-A/advice', {
      token: doctor, method: 'POST',
      body: {...advice, session_id: 'SESSION-B'},
      headers: {'Idempotency-Key': 'advice-wrong-session'},
    })).status, 404);
    const otherPatient = await api.request('/v1/patients/PAT-B/advice', {
      token: doctor, method: 'POST', body: advice, headers,
    });
    assert.equal(otherPatient.status, 200);
    assert.notEqual(otherPatient.body.advice.id, first.body.advice.id);
    assert.equal(otherPatient.body.advice.patient_id, 'PAT-B');
    assert.equal(api.db.prepare("SELECT count(*) AS n FROM advice WHERE patient_id='PAT-A' AND content=?")
      .get(advice.content).n, 1);
    const accounts = await api.request('/v1/admin/accounts', {token: admin});
    assert.equal(accounts.status, 200);
    const raw = JSON.stringify(accounts.body);
    assert.equal(raw.includes('digest'), false);
    assert.equal(raw.includes('salt'), false);
    assert.equal(raw.includes('department'), false);
    const sessions = await api.request('/v1/patients/PAT-A/sessions', {token: doctor});
    assert.equal(typeof sessions.body.sessions[0].valid, 'number');
    assert.equal(sessions.body.sessions[0].valid, 1);
    assert.equal(sessions.body.sessions[0].needs_review, 0);
  });

  await t.test('invalid path input and request IDs produce bounded errors and correlated logs', async () => {
    const bad = await api.request('/v1/patients/%25ZZ/profile', {token: doctor});
    assert.equal(bad.status, 400);
    assert.equal(typeof bad.body.error, 'string');
    assert.equal(bad.body.request_id, bad.requestId);
    assert.ok(api.logs.some(entry => entry.event === 'http.request' && entry.requestId === bad.requestId));
    assert.ok(api.logs.every(entry => !JSON.stringify(entry).includes(password)));
  });
}));

test('USB local demo session is opt-in, loopback-only and passwordless', async () => {
  const db = database(':memory:');
  await provision(db, {id: 'ATH-USB', role: 'athlete', username: 'unused-usb-login', password, name: 'USB Demo'});
  const deepseekClient = {async complete(){return {content:'ok',model:'test',finishReason:'stop',usage:null};}};
  const disabled = service(db, {deepseekClient, logger: () => {}});
  await new Promise(resolve => disabled.listen(0, '127.0.0.1', resolve));
  const disabledBase = `http://127.0.0.1:${disabled.address().port}`;
  let response = await fetch(`${disabledBase}/v1/local-demo/session`, {method:'POST',headers:{'Content-Type':'application/json'},body:'{}'});
  assert.equal(response.status, 404);
  await new Promise(resolve => disabled.close(resolve));

  const enabled = service(db, {config:{localDemoUserId:'ATH-USB'}, deepseekClient, logger: () => {}});
  await new Promise(resolve => enabled.listen(0, '127.0.0.1', resolve));
  const base = `http://127.0.0.1:${enabled.address().port}`;
  try {
    response = await fetch(`${base}/v1/local-demo/session`, {method:'POST',headers:{'Content-Type':'application/json'},body:'{}'});
    assert.equal(response.status, 200);
    const session = await response.json();
    assert.equal(session.user.id, 'ATH-USB');
    assert.equal(session.user.role, 'athlete');
    const me = await fetch(`${base}/v1/me`, {headers:{Authorization:`Bearer ${session.token}`}});
    assert.equal(me.status, 200);
  } finally {
    await new Promise(resolve => enabled.close(resolve));
    db.close();
  }
});

test('Sport EMG HTTP roundtrip preserves same-owner report fields across legacy snapshot writes', async t => withApi(async api => {
  const athleteA = await api.login('ATH-A');
  const athleteB = await api.login('ATH-B');
  const doctor = await api.login('DOC-A');
  function emgReport(owner, id, firmware) {
    const movement = {
      id: 'emg-move', name: '推举', area: '肩部', group: '推', target: '三角肌', watch: '斜方肌',
      equipment: '哑铃', scenes: ['居家'], difficulty: '基础', cue: '保持稳定',
      sets: 2, reps: 10, rest: 30, version: 'v1', reviewed: false, emgSupport: 'preview',
    };
    return {
      id, owner, plan: [{movement, sets: 2, reps: 10, rest: 30}], at: 1, seconds: 30,
      feeling: '', source: 'ordinary', logs: [], skipped: [],
      emg: {
        version: 1, source: 'adc', transport: 'ble', firmware, configuredChannels: 2,
        observedFrames: 2, validFrames: 1, durationMs: 100, gaps: 0, interruptions: 0,
        truncated: false,
        lastFrame: {timestamp: 100, status: 'OK', quality: 'GOOD', target: 12, watch: 8, ratio: 1.5,
          event: '', movement: movement.id, set: 1, bootId: null, epoch: 1,
          source: 'adc', calibrated: true, simulated: false},
        metrics: Object.fromEntries(['ratio', 'difference', 'trend', 'rms', 'asymmetry', 'coactivation', 'iemg']
          .map(name => [name, {value: null, reason: 'unit_unknown'}])),
      },
    };
  }
  const put = (snapshot, version, token = athleteA) => api.request('/v1/sport/state', {
    token, method: 'PUT', body: {expected_version: version, state: snapshot},
  });
  const get = async (token = athleteA) => {
    const result = await api.request('/v1/sport/state', {token});
    assert.equal(result.status, 200);
    return result.body.snapshot;
  };
  let current = {...state('ATH-A'), reports: [emgReport('ATH-A', 'emg-a', 'A'), emgReport('ATH-A', 'emg-b', 'B')]};
  let version = 0;
  async function update(snapshot) {
    const result = await put(snapshot, version);
    assert.equal(result.status, 200, JSON.stringify(result.body));
    assert.equal(result.body.replayed, false);
    version += 1;
    assert.equal(result.body.snapshot.version, version);
    current = snapshot;
    assert.deepEqual(await get(), result.body.snapshot);
    assert.deepEqual(result.body.snapshot.state, snapshot);
    return result;
  }
  await t.test('nullable metrics and acquisition snapshot roundtrip without analysis synthesis', async () => {
    await update(current);
    assert.ok(Object.values((await get()).state.reports[0].emg.metrics).every(metric => metric.value === null));
  });
  await t.test('duplicate report IDs are rejected before EMG inheritance without changing the snapshot', async () => {
    const before = await get();
    const variants = [undefined, null, 'different-envelope'];
    for (const first of variants) {
      for (const second of variants) {
        const incoming = structuredClone(current);
        const original = incoming.reports[0];
        incoming.reports = [structuredClone(original), structuredClone(original)];
        for (const [index, emg] of [first, second].entries()) {
          if (emg === undefined) delete incoming.reports[index].emg;
          else if (emg === null) incoming.reports[index].emg = null;
          else incoming.reports[index].emg.firmware = `different-envelope-${index}`;
        }
        const result = await put(incoming, version);
        assert.equal(result.status, 400);
        assert.equal(result.body.error, 'invalid_sport_state');
        assert.deepEqual(await get(), before);
      }
    }
  });
  await t.test('omitted or null EMG inherits before equality and stale-version checking', async () => {
    for (const omitted of [true, false]) {
      const incoming = structuredClone(current);
      if (omitted) delete incoming.reports[0].emg;
      else incoming.reports[0].emg = null;
      const replay = await put(incoming, 0);
      assert.equal(replay.status, 200, 'same effective snapshot must replay with the old expected_version');
      assert.equal(replay.body.replayed, true);
      assert.equal(replay.body.snapshot.version, version);
      assert.deepEqual(replay.body.snapshot.state, current);
      assert.deepEqual((await get()).state, current);
    }
  });
  await t.test('different content still needs the current version after inheritance', async () => {
    const incoming = structuredClone(current);
    incoming.reports[0].emg = null;
    incoming.reports[0].feeling = 'new reflection';
    const stale = await put(incoming, 0);
    assert.equal(stale.status, 409);
    assert.equal(stale.body.error, 'sport_state_changed');
    assert.deepEqual((await get()).state, current);
    const result = await put(incoming, version);
    assert.equal(result.status, 200);
    assert.equal(result.body.replayed, false);
    version += 1;
    current.reports[0].feeling = 'new reflection';
    assert.equal(result.body.snapshot.version, version);
    assert.deepEqual(result.body.snapshot.state, current);
    assert.deepEqual((await get()).state, current);
  });
  await t.test('valid supplied EMG replaces the old object and its retry is idempotent', async () => {
    const next = structuredClone(current);
    next.reports[0].emg.firmware = 'replacement';
    next.reports[0].emg.metrics.ratio = {value: 25, reason: null};
    await update(next);
    const replay = await put(next, version - 1);
    assert.equal(replay.status, 200);
    assert.equal(replay.body.replayed, true);
    assert.equal(replay.body.snapshot.version, version);
    assert.deepEqual((await get()).state, current);
  });
  await t.test('inheritance matches report ID rather than array position and does not populate different IDs', async () => {
    const next = structuredClone(current);
    const fresh = emgReport('ATH-A', 'emg-new', 'not-inherited');
    delete fresh.emg;
    next.reports = [fresh, next.reports[1], next.reports[0]];
    const incoming = structuredClone(next);
    delete incoming.reports[1].emg;
    incoming.reports[2].emg = null;
    const result = await put(incoming, version);
    assert.equal(result.status, 200);
    assert.equal(result.body.replayed, false);
    version += 1;
    current = next;
    assert.equal(result.body.snapshot.version, version);
    assert.deepEqual(result.body.snapshot.state, current);
    assert.equal(Object.hasOwn(result.body.snapshot.state.reports[0], 'emg'), false);
    assert.deepEqual((await get()).state, current);
  });
  await t.test('same report ID in another account cannot inherit EMG or bypass owner and role checks', async () => {
    const other = {...state('ATH-B'), reports: [{...current.reports[2], owner: 'ATH-B'}]};
    delete other.reports[0].emg;
    const created = await put(other, 0, athleteB);
    assert.equal(created.status, 200);
    assert.deepEqual((await get(athleteB)).state, other);
    assert.equal(Object.hasOwn(created.body.snapshot.state.reports[0], 'emg'), false);
    const wrongOwner = structuredClone(current);
    wrongOwner.reports[2].owner = 'ATH-B';
    wrongOwner.reports[2].emg = null;
    assert.equal((await put(wrongOwner, version)).status, 403);
    assert.equal((await put(current, version, doctor)).status, 403);
    assert.equal((await api.request('/v1/sport/state', {token: athleteA, method: 'PUT', body: {expected_version: null, state: current}})).status, 428);
    assert.deepEqual((await get()).state, current);
  });
  await t.test('invalid supplied objects are rejected rather than hidden by preservation fallback', async () => {
    for (const invalid of [{}, false, {...current.reports[2].emg, version: 2}]) {
      const incoming = structuredClone(current);
      incoming.reports[2].emg = invalid;
      const result = await put(incoming, version);
      assert.equal(result.status, 400);
      assert.equal(result.body.error, 'invalid_sport_state');
      assert.deepEqual((await get()).state, current);
    }
  });
  await t.test('inherited EMG must remain valid against the incoming movement snapshot', async () => {
    const incoming = structuredClone(current);
    delete incoming.reports[2].emg;
    incoming.reports[2].plan[0].movement.id = 'changed-movement';
    const result = await put(incoming, version);
    assert.equal(result.status, 400);
    assert.equal(result.body.error, 'invalid_sport_state');
    assert.deepEqual((await get()).state, current);
  });
  await t.test('null remains legal for a new report and deleting reports does not resurrect them', async () => {
    const next = structuredClone(current);
    const fresh = emgReport('ATH-A', 'emg-null', 'unused');
    fresh.emg = null;
    next.reports = [fresh];
    await update(next);
    await update({...current, reports: []});
    assert.deepEqual((await get()).state.reports, []);
    assert.equal(api.aiCalls.length, 0);
  });
}));

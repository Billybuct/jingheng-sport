import {DatabaseSync} from 'node:sqlite';
import {mkdirSync} from 'node:fs';
import {dirname, resolve} from 'node:path';
import {randomUUID} from 'node:crypto';

const transactionDepth = new WeakMap();

export function transaction(db, fn, {mode = 'IMMEDIATE'} = {}) {
  const depth = transactionDepth.get(db) ?? 0;
  const savepoint = `sp_${depth}_${randomUUID().replaceAll('-', '')}`;
  if (depth === 0) db.exec(`BEGIN ${mode}`);
  else db.exec(`SAVEPOINT ${savepoint}`);
  transactionDepth.set(db, depth + 1);
  try {
    const result = fn();
    if (result && typeof result.then === 'function') throw new TypeError('database_transaction_callback_must_be_synchronous');
    if (depth === 0) db.exec('COMMIT');
    else db.exec(`RELEASE SAVEPOINT ${savepoint}`);
    return result;
  } catch (error) {
    try {
      if (depth === 0) db.exec('ROLLBACK');
      else db.exec(`ROLLBACK TO SAVEPOINT ${savepoint}; RELEASE SAVEPOINT ${savepoint}`);
    } catch (rollbackError) {
      if (error && typeof error === 'object') {
        Object.defineProperty(error, 'rollbackError', {value: rollbackError, enumerable: false});
      } else {
        throw new AggregateError([error, rollbackError], 'database_transaction_and_rollback_failed');
      }
    }
    throw error;
  } finally {
    if (depth === 0) transactionDepth.delete(db);
    else transactionDepth.set(db, depth);
  }
}

function tableColumns(db, table) {
  return new Set(db.prepare(`PRAGMA table_info("${table}")`).all().map(row => row.name));
}

function ensureColumn(db, table, name, declaration) {
  if (!tableColumns(db, table).has(name)) db.exec(`ALTER TABLE "${table}" ADD COLUMN "${name}" ${declaration}`);
}

const legacySchema = `
CREATE TABLE IF NOT EXISTS users(id TEXT PRIMARY KEY,name TEXT NOT NULL,role TEXT NOT NULL,identifier TEXT NOT NULL,affected_side TEXT,diagnosis TEXT,consent_at TEXT,created_at TEXT NOT NULL);
CREATE TABLE IF NOT EXISTS account_profiles(user_id TEXT PRIMARY KEY,department TEXT NOT NULL,status TEXT NOT NULL,last_login_at TEXT,updated_at TEXT NOT NULL);
CREATE TABLE IF NOT EXISTS patient_profiles(user_id TEXT PRIMARY KEY,sex TEXT NOT NULL,birth_date TEXT NOT NULL,phone TEXT,medical_record_no TEXT NOT NULL,rehab_start_date TEXT NOT NULL,stage TEXT NOT NULL,emergency_contact TEXT,emergency_phone TEXT,notes TEXT NOT NULL,updated_at TEXT NOT NULL);
CREATE TABLE IF NOT EXISTS prescriptions(patient_id TEXT PRIMARY KEY,doctor_id TEXT NOT NULL,duration_minutes INTEGER NOT NULL,frequency_per_week INTEGER NOT NULL,total_sessions INTEGER NOT NULL,timeline_json TEXT NOT NULL,source TEXT NOT NULL,status TEXT NOT NULL,updated_at TEXT NOT NULL);
CREATE TABLE IF NOT EXISTS sessions(id TEXT PRIMARY KEY,patient_id TEXT NOT NULL,session_id TEXT,source TEXT NOT NULL DEFAULT 'unknown',plan_id TEXT,mode TEXT NOT NULL,duration_seconds INTEGER NOT NULL,reliability REAL NOT NULL,symmetry REAL,ratio REAL,co_contraction REAL,pain_before INTEGER,pain_after INTEGER,valid INTEGER NOT NULL,needs_review INTEGER NOT NULL DEFAULT 0,invalid_reasons TEXT,quality_summary TEXT,algorithm_version TEXT,created_at TEXT NOT NULL);
CREATE TABLE IF NOT EXISTS session_data(session_id TEXT PRIMARY KEY,patient_id TEXT NOT NULL,raw_samples_json TEXT,processed_frames_json TEXT,frame_count INTEGER NOT NULL DEFAULT 0,valid_frame_count INTEGER NOT NULL DEFAULT 0,dropped_frame_count INTEGER NOT NULL DEFAULT 0,created_at TEXT NOT NULL,updated_at TEXT NOT NULL);
CREATE TABLE IF NOT EXISTS advice(id TEXT PRIMARY KEY,patient_id TEXT NOT NULL,doctor_id TEXT NOT NULL,session_id TEXT,content TEXT NOT NULL,status TEXT NOT NULL,created_at TEXT NOT NULL);
CREATE TABLE IF NOT EXISTS devices(id TEXT PRIMARY KEY,name TEXT NOT NULL,location TEXT,serial_port TEXT,baudrate INTEGER NOT NULL,firmware_version TEXT,status TEXT NOT NULL,last_seen_at TEXT,assigned_patient_id TEXT);
CREATE TABLE IF NOT EXISTS admin_tasks(id TEXT PRIMARY KEY,type TEXT NOT NULL,title TEXT NOT NULL,target_id TEXT NOT NULL,detail TEXT NOT NULL,priority TEXT NOT NULL,status TEXT NOT NULL,assignee TEXT,created_at TEXT NOT NULL,updated_at TEXT NOT NULL);
CREATE TABLE IF NOT EXISTS audit_logs(id TEXT PRIMARY KEY,actor_id TEXT NOT NULL,actor_role TEXT NOT NULL,action TEXT NOT NULL,target TEXT NOT NULL,created_at TEXT NOT NULL);
CREATE TABLE IF NOT EXISTS mobile_credentials(user_id TEXT PRIMARY KEY,username TEXT UNIQUE NOT NULL,salt TEXT NOT NULL,digest TEXT NOT NULL);
CREATE TABLE IF NOT EXISTS mobile_tokens(digest TEXT PRIMARY KEY,user_id TEXT NOT NULL,expires_at INTEGER NOT NULL);
CREATE TABLE IF NOT EXISTS mobile_assignments(doctor_id TEXT NOT NULL,patient_id TEXT NOT NULL,PRIMARY KEY(doctor_id,patient_id));
CREATE TABLE IF NOT EXISTS mobile_login_limits(key TEXT PRIMARY KEY,attempts INTEGER NOT NULL,reset_at INTEGER NOT NULL);
CREATE TABLE IF NOT EXISTS mobile_session_reviews(session_id TEXT PRIMARY KEY,doctor_id TEXT NOT NULL,content TEXT NOT NULL,status TEXT NOT NULL,updated_at TEXT NOT NULL);
CREATE TABLE IF NOT EXISTS schema_migrations(version INTEGER PRIMARY KEY,name TEXT NOT NULL,applied_at TEXT NOT NULL);
`;

function addLegacyColumns(db) {
  ensureColumn(db, 'account_profiles', 'version', 'INTEGER NOT NULL DEFAULT 1');
  ensureColumn(db, 'patient_profiles', 'version', 'INTEGER NOT NULL DEFAULT 1');
  ensureColumn(db, 'prescriptions', 'version', 'INTEGER NOT NULL DEFAULT 1');
  ensureColumn(db, 'sessions', 'version', 'INTEGER NOT NULL DEFAULT 1');
  ensureColumn(db, 'session_data', 'version', 'INTEGER NOT NULL DEFAULT 1');
  ensureColumn(db, 'advice', 'updated_at', 'TEXT');
  ensureColumn(db, 'advice', 'version', 'INTEGER NOT NULL DEFAULT 1');
  ensureColumn(db, 'advice', 'request_key', 'TEXT');
  ensureColumn(db, 'advice', 'request_hash', 'TEXT');
  ensureColumn(db, 'devices', 'version', 'INTEGER NOT NULL DEFAULT 1');
  ensureColumn(db, 'admin_tasks', 'version', 'INTEGER NOT NULL DEFAULT 1');
  ensureColumn(db, 'audit_logs', 'request_id', 'TEXT');
  ensureColumn(db, 'audit_logs', 'metadata_json', 'TEXT');
  ensureColumn(db, 'mobile_session_reviews', 'version', 'INTEGER NOT NULL DEFAULT 1');
}

const platformSchema = `
CREATE TABLE IF NOT EXISTS idempotency_keys(
 actor_id TEXT NOT NULL,scope TEXT NOT NULL,key TEXT NOT NULL,request_hash TEXT NOT NULL,
 response_status INTEGER,response_json TEXT,created_at TEXT NOT NULL,expires_at INTEGER NOT NULL,
 PRIMARY KEY(actor_id,scope,key)
);
CREATE TABLE IF NOT EXISTS sport_profiles(
 user_id TEXT PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
 name TEXT NOT NULL,level TEXT NOT NULL,goal TEXT NOT NULL,scene TEXT NOT NULL,minutes INTEGER NOT NULL,
 age INTEGER,height REAL,weight REAL,sex TEXT,equipment_json TEXT,version INTEGER NOT NULL DEFAULT 1,updated_at TEXT NOT NULL
);
CREATE TABLE IF NOT EXISTS sport_states(
 user_id TEXT PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
 schema_version INTEGER NOT NULL,state_json TEXT NOT NULL,version INTEGER NOT NULL DEFAULT 1,updated_at TEXT NOT NULL
);
CREATE TABLE IF NOT EXISTS sport_reports(
 id TEXT PRIMARY KEY,owner_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
 report_json TEXT NOT NULL,source TEXT NOT NULL,occurred_at INTEGER NOT NULL,
 coach_review TEXT,reviewed_by TEXT REFERENCES users(id),version INTEGER NOT NULL DEFAULT 1,
 created_at TEXT NOT NULL,updated_at TEXT NOT NULL,UNIQUE(owner_id,id)
);
CREATE TABLE IF NOT EXISTS sport_coach_grants(
 athlete_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
 coach_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,gym_id TEXT NOT NULL,
 plans_allowed INTEGER NOT NULL DEFAULT 0,reports_allowed INTEGER NOT NULL DEFAULT 0,active INTEGER NOT NULL DEFAULT 1,
 version INTEGER NOT NULL DEFAULT 1,created_at TEXT NOT NULL,updated_at TEXT NOT NULL,
 PRIMARY KEY(athlete_id,coach_id,gym_id)
);
CREATE TABLE IF NOT EXISTS sport_assignments(
 id TEXT PRIMARY KEY,athlete_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
 coach_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,gym_id TEXT NOT NULL,
 status TEXT NOT NULL,version INTEGER NOT NULL DEFAULT 1,plan_json TEXT NOT NULL,note TEXT NOT NULL DEFAULT '',
 report_id TEXT REFERENCES sport_reports(id),request_key TEXT,created_at TEXT NOT NULL,updated_at TEXT NOT NULL,
 UNIQUE(coach_id,request_key)
);
CREATE TABLE IF NOT EXISTS agent_conversations(
 id TEXT PRIMARY KEY,owner_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
 subject_user_id TEXT REFERENCES users(id) ON DELETE SET NULL,title TEXT NOT NULL,status TEXT NOT NULL DEFAULT 'active',
 version INTEGER NOT NULL DEFAULT 1,created_at TEXT NOT NULL,updated_at TEXT NOT NULL
);
CREATE TABLE IF NOT EXISTS agent_messages(
 id TEXT PRIMARY KEY,conversation_id TEXT NOT NULL REFERENCES agent_conversations(id) ON DELETE CASCADE,
 owner_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,role TEXT NOT NULL,content TEXT NOT NULL,
 model TEXT,client_message_id TEXT,created_at TEXT NOT NULL,UNIQUE(owner_id,client_message_id)
);
`;

const indexes = `
CREATE INDEX IF NOT EXISTS idx_sessions_patient_created ON sessions(patient_id,created_at DESC,id);
CREATE INDEX IF NOT EXISTS idx_advice_patient_status_created ON advice(patient_id,status,created_at DESC,id);
CREATE UNIQUE INDEX IF NOT EXISTS idx_advice_doctor_request ON advice(doctor_id,request_key) WHERE request_key IS NOT NULL;
CREATE INDEX IF NOT EXISTS idx_audit_created ON audit_logs(created_at DESC,id);
CREATE INDEX IF NOT EXISTS idx_tasks_updated ON admin_tasks(updated_at DESC,id);
CREATE INDEX IF NOT EXISTS idx_tokens_user ON mobile_tokens(user_id);
CREATE INDEX IF NOT EXISTS idx_tokens_expiry ON mobile_tokens(expires_at);
CREATE INDEX IF NOT EXISTS idx_assignments_patient ON mobile_assignments(patient_id,doctor_id);
CREATE INDEX IF NOT EXISTS idx_idempotency_expiry ON idempotency_keys(expires_at);
CREATE INDEX IF NOT EXISTS idx_sport_reports_owner_time ON sport_reports(owner_id,occurred_at DESC,id);
CREATE INDEX IF NOT EXISTS idx_sport_grants_coach ON sport_coach_grants(coach_id,active,gym_id,athlete_id);
CREATE INDEX IF NOT EXISTS idx_sport_assignments_athlete ON sport_assignments(athlete_id,updated_at DESC,id);
CREATE INDEX IF NOT EXISTS idx_sport_assignments_coach ON sport_assignments(coach_id,updated_at DESC,id);
CREATE INDEX IF NOT EXISTS idx_agent_conversations_owner ON agent_conversations(owner_id,updated_at DESC,id);
CREATE INDEX IF NOT EXISTS idx_agent_messages_conversation ON agent_messages(conversation_id,created_at,id);
`;

function strengthenAdviceIdempotency(db) {
  ensureColumn(db, 'advice', 'request_hash', 'TEXT');
  db.exec(`
    DROP INDEX IF EXISTS idx_advice_doctor_request;
    CREATE UNIQUE INDEX IF NOT EXISTS idx_advice_doctor_patient_request
      ON advice(doctor_id,patient_id,request_key) WHERE request_key IS NOT NULL;
  `);
}

const operationalIndexes = `
CREATE INDEX IF NOT EXISTS idx_login_limits_reset ON mobile_login_limits(reset_at);
CREATE INDEX IF NOT EXISTS idx_advice_patient_created ON advice(patient_id,created_at DESC,id);
`;

const migrations = [
  {version: 1, name: 'legacy-compatible-base', apply: db => db.exec(legacySchema)},
  {version: 2, name: 'legacy-version-and-request-columns', apply: addLegacyColumns},
  {version: 3, name: 'sport-agent-and-idempotency-schema', apply: db => db.exec(platformSchema)},
  {version: 4, name: 'query-indexes', apply: db => db.exec(indexes)},
  {version: 5, name: 'advice-resource-bound-idempotency', apply: strengthenAdviceIdempotency},
  {version: 6, name: 'login-and-doctor-advice-indexes', apply: db => db.exec(operationalIndexes)},
];

function migrate(db) {
  db.exec('CREATE TABLE IF NOT EXISTS schema_migrations(version INTEGER PRIMARY KEY,name TEXT NOT NULL,applied_at TEXT NOT NULL)');
  const applied = db.prepare('SELECT version FROM schema_migrations').all().map(row => row.version);
  const done = new Set(applied);
  for (const migration of migrations) {
    if (done.has(migration.version)) continue;
    transaction(db, () => {
      migration.apply(db);
      db.prepare('INSERT INTO schema_migrations(version,name,applied_at) VALUES(?,?,?)')
        .run(migration.version, migration.name, new Date().toISOString());
    });
  }
}

export function database(file, {busyTimeoutMs = 5000} = {}) {
  if (file !== ':memory:') mkdirSync(dirname(resolve(file)), {recursive: true});
  const db = new DatabaseSync(file);
  try {
    db.exec(`PRAGMA foreign_keys=ON; PRAGMA busy_timeout=${Number(busyTimeoutMs)};`);
    if (file !== ':memory:') db.exec('PRAGMA journal_mode=WAL; PRAGMA synchronous=NORMAL;');
    migrate(db);
    return db;
  } catch (error) {
    db.close();
    throw error;
  }
}

export function audit(db, {
  actorId,
  actorRole,
  action,
  target,
  requestId = null,
  metadata = null,
  createdAt = new Date().toISOString(),
}) {
  const metadataJson = metadata === null ? null : JSON.stringify(metadata);
  const id = randomUUID();
  db.prepare(`INSERT INTO audit_logs
    (id,actor_id,actor_role,action,target,created_at,request_id,metadata_json)
    VALUES(?,?,?,?,?,?,?,?)`)
    .run(id, actorId, actorRole, action, target, createdAt, requestId, metadataJson);
  return id;
}

export function migrationVersion(db) {
  return db.prepare('SELECT COALESCE(MAX(version),0) AS version FROM schema_migrations').get().version;
}


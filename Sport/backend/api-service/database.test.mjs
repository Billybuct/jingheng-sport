import test from 'node:test';
import assert from 'node:assert/strict';
import {DatabaseSync} from 'node:sqlite';
import {mkdtempSync, rmSync} from 'node:fs';
import {tmpdir} from 'node:os';
import {join} from 'node:path';
import {database, migrationVersion, transaction} from './lib/database.mjs';

test('legacy partial SQLite database migrates in place without losing rows', () => {
  const temporaryDirectory = mkdtempSync(join(tmpdir(), 'sport-api-migration-'));
  const file = join(temporaryDirectory, 'legacy.sqlite');
  let migrated;
  try {
    const legacy = new DatabaseSync(file);
    legacy.exec(`
      CREATE TABLE users(
        id TEXT PRIMARY KEY,name TEXT NOT NULL,role TEXT NOT NULL,identifier TEXT NOT NULL,
        affected_side TEXT,diagnosis TEXT,consent_at TEXT,created_at TEXT NOT NULL
      );
      CREATE TABLE advice(
        id TEXT PRIMARY KEY,patient_id TEXT NOT NULL,doctor_id TEXT NOT NULL,session_id TEXT,
        content TEXT NOT NULL,status TEXT NOT NULL,created_at TEXT NOT NULL
      );
    `);
    legacy.prepare(`INSERT INTO users(id,name,role,identifier,created_at)
      VALUES(?,?,?,?,?)`).run('PAT-LEGACY', 'Legacy Patient', 'patient', 'legacy-patient', '2026-01-01T00:00:00.000Z');
    legacy.prepare(`INSERT INTO advice(id,patient_id,doctor_id,session_id,content,status,created_at)
      VALUES(?,?,?,?,?,?,?)`).run(
      'ADV-LEGACY', 'PAT-LEGACY', 'DOC-LEGACY', null, 'Preserve this legacy row',
      'approved', '2026-01-02T00:00:00.000Z',
    );
    legacy.close();

    migrated = database(file);
    assert.equal(migrationVersion(migrated), 6);
    assert.deepEqual(
      {...migrated.prepare(`SELECT id,patient_id,doctor_id,session_id,content,status,created_at
        FROM advice WHERE id=?`).get('ADV-LEGACY')},
      {
        id: 'ADV-LEGACY', patient_id: 'PAT-LEGACY', doctor_id: 'DOC-LEGACY', session_id: null,
        content: 'Preserve this legacy row', status: 'approved', created_at: '2026-01-02T00:00:00.000Z',
      },
    );

    const columns = new Set(migrated.prepare('PRAGMA table_info(advice)').all().map(row => row.name));
    for (const column of ['updated_at', 'version', 'request_key', 'request_hash']) {
      assert.ok(columns.has(column), `missing migrated advice column: ${column}`);
    }
    const legacyRow = migrated.prepare(`SELECT version,updated_at,request_key,request_hash
      FROM advice WHERE id=?`).get('ADV-LEGACY');
    assert.equal(legacyRow.version, 1);
    assert.equal(legacyRow.updated_at, null);
    assert.equal(legacyRow.request_key, null);
    assert.equal(legacyRow.request_hash, null);

    const indexes = migrated.prepare('PRAGMA index_list(advice)').all();
    const compound = indexes.find(row => row.name === 'idx_advice_doctor_patient_request');
    assert.ok(compound);
    assert.equal(compound.unique, 1);
    assert.equal(indexes.some(row => row.name === 'idx_advice_doctor_request'), false);
    assert.ok(indexes.some(row => row.name === 'idx_advice_patient_created'));
    assert.deepEqual(
      migrated.prepare('PRAGMA index_info(idx_advice_doctor_patient_request)').all()
        .sort((left, right) => left.seqno - right.seqno)
        .map(row => row.name),
      ['doctor_id', 'patient_id', 'request_key'],
    );

    assert.ok(migrated.prepare(`SELECT 1 AS present FROM sqlite_master
      WHERE type='table' AND name='sport_profiles'`).get());
    assert.ok(migrated.prepare(`SELECT 1 AS present FROM sqlite_master
      WHERE type='table' AND name='agent_messages'`).get());
    assert.ok(migrated.prepare(`SELECT 1 AS present FROM sqlite_master
      WHERE type='index' AND name='idx_login_limits_reset'`).get());
  } finally {
    migrated?.close();
    rmSync(temporaryDirectory, {recursive: true, force: true});
  }
});

test('nested transactions isolate inner rollback and outer rollback', () => {
  const db = database(':memory:');
  try {
    db.exec('CREATE TABLE transaction_probe(id TEXT PRIMARY KEY)');
    transaction(db, () => {
      db.prepare('INSERT INTO transaction_probe(id) VALUES(?)').run('outer-kept');
      assert.throws(() => transaction(db, () => {
        db.prepare('INSERT INTO transaction_probe(id) VALUES(?)').run('inner-rolled-back');
        throw new Error('rollback-inner');
      }), /rollback-inner/u);
      db.prepare('INSERT INTO transaction_probe(id) VALUES(?)').run('outer-after-inner');
    });
    assert.deepEqual(
      db.prepare('SELECT id FROM transaction_probe ORDER BY id').all().map(row => row.id),
      ['outer-after-inner', 'outer-kept'],
    );

    assert.throws(() => transaction(db, () => {
      db.prepare('INSERT INTO transaction_probe(id) VALUES(?)').run('outer-rolled-back');
      transaction(db, () => {
        db.prepare('INSERT INTO transaction_probe(id) VALUES(?)').run('inner-also-rolled-back');
      });
      throw new Error('rollback-outer');
    }), /rollback-outer/u);
    assert.deepEqual(
      db.prepare('SELECT id FROM transaction_probe ORDER BY id').all().map(row => row.id),
      ['outer-after-inner', 'outer-kept'],
    );
  } finally {
    db.close();
  }
});

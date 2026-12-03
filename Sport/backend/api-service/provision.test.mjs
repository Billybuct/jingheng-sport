import assert from 'node:assert/strict';
import test from 'node:test';
import {database} from './lib/database.mjs';
import {provision, provisionMany, verifyPassword} from './lib/auth.mjs';

const account = (number, extra = {}) => ({
  id: `ATH-BATCH-${number}`,
  username: `batch${number}`,
  password: `TEST-only-batch-password-${number}`,
  name: `批量用户 ${number}`,
  role: 'athlete',
  ...extra,
});

test('provisionMany creates a complete batch with hashed passwords', async () => {
  const db = database(':memory:');
  try {
    const inputs = [account(1), account(2), account(3)];
    const result = await provisionMany(db, inputs);
    assert.equal(result.length, 3);
    assert.equal(db.prepare('SELECT count(*) AS n FROM users').get().n, 3);
    assert.equal(db.prepare('SELECT count(*) AS n FROM audit_logs WHERE action=?').get('account.provision').n, 3);
    for (const input of inputs) {
      const row = db.prepare('SELECT salt,digest FROM mobile_credentials WHERE username=?').get(input.username);
      assert.notEqual(row.digest, input.password);
      assert.equal(await verifyPassword(input.password, row), true);
    }
  } finally { db.close(); }
});

test('provisionMany rejects duplicates before making changes', async () => {
  const db = database(':memory:');
  try {
    await assert.rejects(provisionMany(db, [account(1), account(2, {username: 'batch1'})]), /duplicate_account_in_batch/u);
    assert.equal(db.prepare('SELECT count(*) AS n FROM users').get().n, 0);
  } finally { db.close(); }
});

test('provisionMany rolls back the whole batch on a role conflict', async () => {
  const db = database(':memory:');
  try {
    await provision(db, account(1));
    await assert.rejects(provisionMany(db, [account(2), account(1, {role: 'patient'})]), /role_change_requires_review/u);
    assert.equal(db.prepare('SELECT count(*) AS n FROM users').get().n, 1);
    assert.equal(db.prepare('SELECT role FROM users WHERE id=?').get('ATH-BATCH-1').role, 'athlete');
  } finally { db.close(); }
});

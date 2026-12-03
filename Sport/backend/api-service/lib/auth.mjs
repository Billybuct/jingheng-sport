import {createHash, randomBytes, scrypt, timingSafeEqual} from 'node:crypto';
import {promisify} from 'node:util';
import {audit, transaction} from './database.mjs';
import {fail} from './validation.mjs';

const derive = promisify(scrypt);
const ACCOUNT_ROLES = new Set(['patient', 'doctor', 'admin', 'athlete', 'coach', 'moderator']);

export const sha256 = value => createHash('sha256').update(String(value)).digest('hex');
export const publicUser = row => ({id: row.id, name: row.name, role: row.role});

function validAccountInput({id, username, password, name, role} = {}) {
  return ACCOUNT_ROLES.has(role)
    && typeof id === 'string' && /^[\p{L}\p{N}][\p{L}\p{N}._:@-]{0,99}$/u.test(id)
    && typeof username === 'string' && /^[\p{L}\p{N}][\p{L}\p{N}._@-]{2,63}$/u.test(username)
    && typeof password === 'string' && password.length >= 12 && password.length <= 128
    && typeof name === 'string' && name.trim().length >= 1 && name.trim().length <= 100;
}

async function preparedAccount(input) {
  if (!validAccountInput(input)) throw new Error('invalid_account');
  const salt = randomBytes(16).toString('hex');
  const digest = Buffer.from(await derive(input.password, salt, 64)).toString('hex');
  return {...input, name: input.name.trim(), salt, digest};
}

function writeProvisionedAccount(db, input, requestId, createdAt) {
  const {id, username, name, role, salt, digest} = input;
  const old = db.prepare('SELECT role FROM users WHERE id=?').get(id);
  if (old && old.role !== role) throw new Error('role_change_requires_review');
  db.prepare(`INSERT INTO users(id,name,role,identifier,created_at)
    VALUES(?,?,?,?,?) ON CONFLICT(id) DO NOTHING`).run(id, name, role, username, createdAt);
  db.prepare(`INSERT INTO mobile_credentials(user_id,username,salt,digest)
    VALUES(?,?,?,?) ON CONFLICT(user_id) DO UPDATE SET
    username=excluded.username,salt=excluded.salt,digest=excluded.digest`).run(id, username, salt, digest);
  db.prepare(`INSERT INTO account_profiles(user_id,department,status,last_login_at,updated_at,version)
    VALUES(?,'','active',NULL,?,1) ON CONFLICT(user_id) DO UPDATE SET
    status='active',updated_at=excluded.updated_at,version=account_profiles.version+1`).run(id, createdAt);
  db.prepare('DELETE FROM mobile_tokens WHERE user_id=?').run(id);
  audit(db, {actorId: id, actorRole: role, action: 'account.provision', target: id, requestId, createdAt});
}

/**
 * Provision a bounded account batch atomically. Password hashing happens before
 * the transaction so SQLite is not held while scrypt is running.
 */
export async function provisionMany(db, inputs, {requestId = null} = {}) {
  if (!Array.isArray(inputs) || inputs.length < 1 || inputs.length > 100) {
    throw new Error('invalid_account_batch');
  }
  const ids = new Set();
  const usernames = new Set();
  for (const input of inputs) {
    if (!validAccountInput(input)) throw new Error('invalid_account');
    const usernameKey = input.username.toLocaleLowerCase('en-US');
    if (ids.has(input.id) || usernames.has(usernameKey)) throw new Error('duplicate_account_in_batch');
    ids.add(input.id);
    usernames.add(usernameKey);
  }
  const prepared = await Promise.all(inputs.map(preparedAccount));
  const createdAt = new Date().toISOString();
  transaction(db, () => {
    for (const input of prepared) writeProvisionedAccount(db, input, requestId, createdAt);
  });
  return prepared.map(({id, username, name, role}) => ({id, username, name, role}));
}

export async function provision(db, input, options = {}) {
  return (await provisionMany(db, [input], options))[0];
}

export async function verifyPassword(password, row) {
  const salt = row?.salt || '00000000000000000000000000000000';
  const expected = row?.digest && /^[a-f0-9]{128}$/u.test(row.digest)
    ? Buffer.from(row.digest, 'hex')
    : Buffer.alloc(64);
  const actual = Buffer.from(await derive(typeof password === 'string' ? password : '', salt, 64));
  return Boolean(row) && expected.length === actual.length && timingSafeEqual(actual, expected);
}

export function issueToken() {
  const token = randomBytes(32).toString('base64url');
  return {token, digest: sha256(token)};
}

export function bearerToken(req) {
  const match = String(req.headers.authorization || '').match(/^Bearer ([A-Za-z0-9_-]{40,100})$/u);
  if (!match) fail(401, 'authentication_required');
  return match[1];
}

export function authenticate(db, req, at = Date.now()) {
  const token = bearerToken(req);
  const digest = sha256(token);
  const user = db.prepare(`SELECT u.id,u.name,u.role,t.expires_at
    FROM mobile_tokens t
    JOIN users u ON u.id=t.user_id
    JOIN account_profiles p ON p.user_id=u.id
    WHERE t.digest=? AND t.expires_at>? AND p.status='active'`).get(digest, at);
  if (!user) fail(401, 'session_expired');
  return {user, token, tokenDigest: digest};
}

export function scopePatient(db, user, patientId) {
  if (user.role === 'patient' && user.id === patientId) return;
  if (user.role === 'doctor' && db.prepare(
    'SELECT 1 FROM mobile_assignments WHERE doctor_id=? AND patient_id=?',
  ).get(user.id, patientId)) return;
  fail(403, 'forbidden_patient');
}

export function canUseSport(user) {
  return user?.role === 'athlete' || user?.role === 'patient';
}

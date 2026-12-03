import {randomBytes} from 'node:crypto';
import {spawnSync} from 'node:child_process';
import {open, readFile} from 'node:fs/promises';
import {platform} from 'node:os';
import {resolve} from 'node:path';
import {database} from './lib/database.mjs';
import {provisionMany} from './lib/auth.mjs';

function required(name) {
  const value = String(process.env[name] || '').trim();
  if (!value) throw new Error(`Set ${name} explicitly`);
  return value;
}

function integer(name, value, min, max) {
  if (!/^\d+$/u.test(String(value || ''))) throw new Error(`${name} must be an integer`);
  const parsed = Number(value);
  if (!Number.isSafeInteger(parsed) || parsed < min || parsed > max) throw new Error(`${name} must be ${min}-${max}`);
  return parsed;
}

function prefix(name, fallback, pattern) {
  const value = String(process.env[name] || fallback).trim();
  if (!pattern.test(value)) throw new Error(`Invalid ${name}`);
  return value;
}

function generatedAccounts(count) {
  const idPrefix = prefix('DUO_BATCH_ID_PREFIX', 'ATH-DEMO-', /^[\p{L}\p{N}][\p{L}\p{N}._:@-]{0,80}$/u);
  const usernamePrefix = prefix('DUO_BATCH_USERNAME_PREFIX', 'jingheng', /^[\p{L}\p{N}][\p{L}\p{N}._@-]{0,48}$/u);
  const namePrefix = prefix('DUO_BATCH_NAME_PREFIX', '竞衡体验用户', /^.{1,80}$/u);
  const width = Math.max(2, String(count).length);
  return Array.from({length: count}, (_, index) => {
    const number = String(index + 1).padStart(width, '0');
    return {
      id: `${idPrefix}${number}`,
      username: `${usernamePrefix}${number}`,
      password: randomBytes(18).toString('base64url'),
      name: `${namePrefix}${number}`,
      role: 'athlete',
    };
  });
}

function accountList(value) {
  if (!value || typeof value !== 'object' || !Array.isArray(value.accounts)) throw new Error('Batch JSON must contain accounts[]');
  return value.accounts;
}

function restrictWindowsAcl(path) {
  if (platform() !== 'win32') return;
  const domain = String(process.env.USERDOMAIN || '').trim();
  const username = String(process.env.USERNAME || '').trim();
  if (!domain || !username) throw new Error('Cannot determine the current Windows identity for credential-file ACL');
  const identity = `${domain}\\${username}`;
  const result = spawnSync('icacls.exe', [path, '/inheritance:r', '/grant:r', `${identity}:(F)`], {
    encoding: 'utf8', windowsHide: true,
  });
  if (result.status !== 0) throw new Error('Cannot restrict credential-file ACL to the current Windows user');
}

const sqlitePath = resolve(required('SQLITE_PATH'));
const inputPath = String(process.env.DUO_BATCH_FILE || '').trim();
const countText = String(process.env.DUO_BATCH_GENERATE_COUNT || '').trim();
if (Boolean(inputPath) === Boolean(countText)) {
  throw new Error('Set exactly one of DUO_BATCH_FILE or DUO_BATCH_GENERATE_COUNT');
}

let accounts;
let outputHandle = null;
let outputPath = null;
try {
  if (inputPath) {
    accounts = accountList(JSON.parse(await readFile(resolve(inputPath), 'utf8')));
  } else {
    accounts = generatedAccounts(integer('DUO_BATCH_GENERATE_COUNT', countText, 1, 50));
    outputPath = resolve(required('DUO_BATCH_OUTPUT'));
    // Reserve a new file before changing the database. Existing credential
    // handoff files are never overwritten.
    outputHandle = await open(outputPath, 'wx', 0o600);
    restrictWindowsAcl(outputPath);
  }
  const db = database(sqlitePath);
  let result;
  try { result = await provisionMany(db, accounts); }
  finally { db.close(); }
  if (outputHandle) {
    await outputHandle.writeFile(`${JSON.stringify({generated_at: new Date().toISOString(), accounts}, null, 2)}\n`, 'utf8');
  }
  console.log(JSON.stringify({provisioned: result.length, accounts: result.map(({id, username, role}) => ({id, username, role})), credentials_file: outputPath}));
} finally {
  await outputHandle?.close();
}

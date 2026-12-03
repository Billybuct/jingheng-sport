import test from 'node:test';
import assert from 'node:assert/strict';
import {spawnSync} from 'node:child_process';
import {mkdtempSync, mkdirSync, copyFileSync, writeFileSync, rmSync} from 'node:fs';
import {join} from 'node:path';
import {homedir} from 'node:os';
import {fileURLToPath} from 'node:url';

const launcher = fileURLToPath(new URL('../../start-deepseek.ps1', import.meta.url));
// Deliberately not os.tmpdir(): this workspace requires all probes here.
const scratch = join(process.env.LOCALAPPDATA ?? join(homedir(), 'AppData', 'Local'), 'hermes', 'cache', 'scratch');
const windows = process.platform === 'win32';
const ps = value => `'${String(value).replaceAll("'", "''")}'`;

function runPowerShell(source) {
  return spawnSync('powershell.exe', ['-NoProfile', '-NonInteractive', '-ExecutionPolicy', 'Bypass',
    '-Command', `$ErrorActionPreference = 'Stop'; [Console]::OutputEncoding = New-Object Text.UTF8Encoding; ${source}`], {encoding: 'utf8', timeout: 20_000, windowsHide: true});
}

function fixture(t) {
  mkdirSync(scratch, {recursive: true});
  const root = mkdtempSync(join(scratch, 'deepseek-launcher-'));
  t.after(() => rmSync(root, {recursive: true, force: true}));
  const project = join(root, 'project space \u8def\u5f84');
  mkdirSync(join(project, 'backend', 'api-service'), {recursive: true});
  mkdirSync(join(project, 'runtime'));
  writeFileSync(join(project, 'backend', 'api-service', 'server.mjs'), 'throw new Error("Test must never start a real server");');
  const script = join(project, 'start-deepseek.ps1');
  copyFileSync(launcher, script);
  return {root, project, script, key: join(root, 'key.dpapi')};
}

const winTest = (name, fn) => test(name, {skip: !windows}, fn);

const secureFixture = `
$fakeSecret = [Guid]::NewGuid().ToString('N')
$fakeSecure = ConvertTo-SecureString $fakeSecret -AsPlainText -Force
`;

winTest('configure securely writes the default DPAPI file without launching node', t => {
  const f = fixture(t);
  const result = runPowerShell(`${secureFixture}
$env:LOCALAPPDATA = ${ps(f.root)}
function Read-Host { param([string]$Prompt, [switch]$AsSecureString)
  if (-not $AsSecureString) { throw 'Prompt must be secure' }; return $fakeSecure
}
& ${ps(f.script)} -ConfigureKeyOnly -NodePath 'must-not-run.exe'
if ($LASTEXITCODE -ne 0) { exit 20 }
$path = Join-Path $env:LOCALAPPDATA 'JingHeng/deepseek-api-key.dpapi'
$encrypted = Get-Content -LiteralPath $path -Raw
if ($encrypted.Contains($fakeSecret)) { exit 21 }
$secure = ConvertTo-SecureString $encrypted.Trim()
$ptr = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($secure)
try { if ([Runtime.InteropServices.Marshal]::PtrToStringBSTR($ptr) -cne $fakeSecret) { exit 22 } }
finally { [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($ptr); $secure.Dispose(); $fakeSecure.Dispose() }
Write-Output 'DPAPI_ROUNDTRIP_OK'; exit 0`);
  assert.equal(result.status, 0, result.stderr);
  assert.match(result.stdout, /DPAPI_ROUNDTRIP_OK/);
});

winTest('configure rejects silent overwrite and noninteractive secure prompts', t => {
  const f = fixture(t);
  const result = runPowerShell(`${secureFixture}
$fakeSecure | ConvertFrom-SecureString | Set-Content -LiteralPath ${ps(f.key)} -Encoding ASCII
$before = Get-Content -LiteralPath ${ps(f.key)} -Raw
function Read-Host { throw 'PROMPT_MUST_NOT_RUN' }
& ${ps(f.script)} -ConfigureKeyOnly -KeyFile ${ps(f.key)}
if ($LASTEXITCODE -eq 0) { exit 23 }
if ((Get-Content -LiteralPath ${ps(f.key)} -Raw) -cne $before) { exit 24 }
& ${ps(f.script)} -ConfigureKeyOnly -OverwriteKey -NonInteractive -KeyFile ${ps(f.key)}
if ($LASTEXITCODE -eq 0) { exit 25 }
$fakeSecure.Dispose(); Write-Output 'NO_OVERWRITE_OR_PROMPT'; exit 0`);
  assert.equal(result.status, 0, result.stderr);
  assert.doesNotMatch(result.stderr, /PROMPT_MUST_NOT_RUN/);
  assert.match(result.stdout + result.stderr, /-OverwriteKey/);
  assert.match(result.stdout + result.stderr, /interactive/i);
});

winTest('key location must be outside the project including traversal and junction aliases', t => {
  const f = fixture(t);
  const result = runPowerShell(`
function Read-Host { throw 'PROMPT_MUST_NOT_RUN' }
$paths = @(${ps(join(f.project, 'inside.dpapi'))}, ${ps(join(f.project, 'runtime', '..', 'inside.dpapi'))})
$alias = ${ps(join(f.root, 'alias'))}
$null = New-Item -ItemType Junction -Path $alias -Target ${ps(f.project)}
$paths += (Join-Path $alias 'inside.dpapi')
foreach ($path in $paths) {
  & ${ps(f.script)} -ConfigureKeyOnly -KeyFile $path
  if ($LASTEXITCODE -eq 0) { exit 26 }
}
exit 0`);
  assert.equal(result.status, 0, result.stderr);
  assert.doesNotMatch(result.stderr, /PROMPT_MUST_NOT_RUN/);
  assert.match(result.stderr, /outside the project/);
  assert.match(result.stderr, /reparse/i);
});

winTest('launch sets official child-only configuration, restores environment, and preserves native exit code', t => {
  const f = fixture(t);
  writeFileSync(join(f.project, 'runtime', 'sport-local.sqlite'), 'test database: fake node never opens this');
  const names = ['HOST', 'PORT', 'SQLITE_PATH', 'DEEPSEEK_BASE_URL', 'DEEPSEEK_API_MODE',
    'DEEPSEEK_MODEL', 'DEEPSEEK_ALLOW_REMOTE', 'DEEPSEEK_DISABLE_THINKING', 'DEEPSEEK_TIMEOUT_MS',
    'DEEPSEEK_QUEUE_TIMEOUT_MS', 'DEEPSEEK_MAX_CONCURRENCY', 'AGENT_MAX_OUTPUT_TOKENS', 'DEEPSEEK_API_KEY'];
  writeFileSync(join(f.root, 'node probe.cmd'),
    '@echo off\r\necho NATIVE_STDERR_OK 1>&2\r\npowershell.exe -NoProfile -NonInteractive -ExecutionPolicy Bypass -File "%~dp0probe.ps1" %*\r\nexit /b %errorlevel%\r\n');
  writeFileSync(join(f.root, 'probe.ps1'), '\uFEFF' + `param([string]$ServerPath)
$expected = @{
HOST = '127.0.0.1'; PORT = $env:LAUNCHER_TEST_PORT
SQLITE_PATH = ${ps(join(f.project, 'runtime', 'sport-local.sqlite'))}
DEEPSEEK_BASE_URL = 'https://api.deepseek.com'; DEEPSEEK_API_MODE = 'openai'
DEEPSEEK_MODEL = 'deepseek-flash'; DEEPSEEK_ALLOW_REMOTE = 'true'; DEEPSEEK_DISABLE_THINKING = 'true'
DEEPSEEK_TIMEOUT_MS = '30000'; DEEPSEEK_QUEUE_TIMEOUT_MS = '5000'; DEEPSEEK_MAX_CONCURRENCY = '1'
AGENT_MAX_OUTPUT_TOKENS = '1000'
}
foreach ($name in $expected.Keys) {
  if ([Environment]::GetEnvironmentVariable($name, 'Process') -cne $expected[$name]) { Write-Error "Bad setting: $name"; exit 40 }
}
if ($ServerPath -cne ${ps(join(f.project, 'backend', 'api-service', 'server.mjs'))}) { exit 41 }
$secure = ConvertTo-SecureString ((Get-Content -LiteralPath ${ps(f.key)} -Raw).Trim())
$ptr = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($secure)
try { if ($env:DEEPSEEK_API_KEY -cne [Runtime.InteropServices.Marshal]::PtrToStringBSTR($ptr)) { exit 42 } }
finally { [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($ptr); $secure.Dispose() }
Write-Output 'CHILD_ENV_OK'; exit 37
`);
  const result = runPowerShell(`${secureFixture}
$fakeSecure | ConvertFrom-SecureString | Set-Content -LiteralPath ${ps(f.key)} -Encoding ASCII
$fakeSecure.Dispose()
$names = @(${names.map(ps).join(',')})
foreach ($name in $names) { [Environment]::SetEnvironmentVariable($name, ('parent-' + $name), 'Process') }
[Environment]::SetEnvironmentVariable('DEEPSEEK_API_KEY', [Guid]::NewGuid().ToString('N'), 'Process')
[Environment]::SetEnvironmentVariable('AGENT_MAX_OUTPUT_TOKENS', $null, 'Process')
$before = @{}; foreach ($name in $names) { $before[$name] = [Environment]::GetEnvironmentVariable($name, 'Process') }
$listener = New-Object Net.Sockets.TcpListener([Net.IPAddress]::Loopback, 0)
$listener.Start(); $port = $listener.LocalEndpoint.Port; $listener.Stop()
$env:LAUNCHER_TEST_PORT = [string]$port
& ${ps(f.script)} -NonInteractive -KeyFile ${ps(f.key)} -NodePath ${ps(join(f.root, 'node probe.cmd'))} -Port $port
if ($LASTEXITCODE -ne 37) { exit 43 }
foreach ($name in $names) {
  if ([Environment]::GetEnvironmentVariable($name, 'Process') -cne $before[$name]) { Write-Error "Not restored: $name"; exit 44 }
}
Write-Output 'RESTORE_OK'; exit 0`);
  assert.equal(result.status, 0, result.stderr);
  assert.match(result.stdout, /CHILD_ENV_OK/);
  assert.match(result.stdout, /RESTORE_OK/);
});

winTest('explicit overwrite replaces the encrypted key through a secure prompt', t => {
  const f = fixture(t);
  const result = runPowerShell(`${secureFixture}
$fakeSecure | ConvertFrom-SecureString | Set-Content -LiteralPath ${ps(f.key)} -Encoding ASCII
$before = Get-Content -LiteralPath ${ps(f.key)} -Raw
$fakeSecure.Dispose()
$fakeSecure = ConvertTo-SecureString ([Guid]::NewGuid().ToString('N')) -AsPlainText -Force
function Read-Host { param([string]$Prompt, [switch]$AsSecureString)
  if (-not $AsSecureString) { throw 'Prompt must be secure' }; return $fakeSecure
}
& ${ps(f.script)} -ConfigureKeyOnly -OverwriteKey -KeyFile ${ps(f.key)}
if ($LASTEXITCODE -ne 0) { exit 27 }
if ((Get-Content -LiteralPath ${ps(f.key)} -Raw) -ceq $before) { exit 28 }
exit 0`);
  assert.equal(result.status, 0, result.stderr);
});

winTest('empty secure input is rejected without creating a key file', t => {
  const f = fixture(t);
  const result = runPowerShell(`
function Read-Host { param([string]$Prompt, [switch]$AsSecureString); return (New-Object Security.SecureString) }
& ${ps(f.script)} -ConfigureKeyOnly -KeyFile ${ps(f.key)}
if ($LASTEXITCODE -eq 0 -or (Test-Path -LiteralPath ${ps(f.key)})) { exit 29 }; exit 0`);
  assert.equal(result.status, 0, result.stderr);
  assert.match(result.stderr, /must not be empty/);
});

winTest('missing database fails without creating it or invoking node', t => {
  const f = fixture(t);
  const probe = join(f.root, 'fail-if-called.cmd');
  writeFileSync(probe, '@echo NODE_MUST_NOT_RUN\r\n@exit /b 99\r\n');
  const result = runPowerShell(`${secureFixture}
$fakeSecure | ConvertFrom-SecureString | Set-Content -LiteralPath ${ps(f.key)} -Encoding ASCII
$fakeSecure.Dispose()
& ${ps(f.script)} -NonInteractive -KeyFile ${ps(f.key)} -NodePath ${ps(probe)}
if ($LASTEXITCODE -eq 0 -or (Test-Path -LiteralPath ${ps(join(f.project, 'runtime', 'sport-local.sqlite'))})) { exit 30 }
exit 0`);
  assert.equal(result.status, 0, result.stderr);
  assert.match(result.stderr, /database is missing/);
  assert.doesNotMatch(result.stdout, /NODE_MUST_NOT_RUN/);
});

winTest('occupied port fails without invoking node or stopping the listener', t => {
  const f = fixture(t);
  writeFileSync(join(f.project, 'runtime', 'sport-local.sqlite'), 'fixture');
  const probe = join(f.root, 'fail-if-called.cmd');
  writeFileSync(probe, '@echo NODE_MUST_NOT_RUN\r\n@exit /b 99\r\n');
  const result = runPowerShell(`${secureFixture}
$fakeSecure | ConvertFrom-SecureString | Set-Content -LiteralPath ${ps(f.key)} -Encoding ASCII
$fakeSecure.Dispose()
$listener = New-Object Net.Sockets.TcpListener([Net.IPAddress]::Loopback, 0)
$listener.Start(); $port = $listener.LocalEndpoint.Port
try {
  & ${ps(f.script)} -NonInteractive -KeyFile ${ps(f.key)} -NodePath ${ps(probe)} -Port $port
  if ($LASTEXITCODE -eq 0 -or -not $listener.Server.IsBound) { exit 31 }
} finally { $listener.Stop() }
exit 0`);
  assert.equal(result.status, 0, result.stderr);
  assert.match(result.stderr, /already occupied/);
  assert.doesNotMatch(result.stdout, /NODE_MUST_NOT_RUN/);
});

winTest('corrupt DPAPI key produces a sanitized error without invoking node', t => {
  const f = fixture(t);
  writeFileSync(join(f.project, 'runtime', 'sport-local.sqlite'), 'fixture');
  writeFileSync(f.key, 'not-a-valid-dpapi-fixture');
  const probe = join(f.root, 'fail-if-called.cmd');
  writeFileSync(probe, '@echo NODE_MUST_NOT_RUN\r\n@exit /b 99\r\n');
  const result = runPowerShell(`
$listener = New-Object Net.Sockets.TcpListener([Net.IPAddress]::Loopback, 0)
$listener.Start(); $port = $listener.LocalEndpoint.Port; $listener.Stop()
& ${ps(f.script)} -NonInteractive -KeyFile ${ps(f.key)} -NodePath ${ps(probe)} -Port $port
exit $LASTEXITCODE`);
  assert.equal(result.status, 1, result.stderr);
  assert.match(result.stderr.replaceAll(/\s+/g, ''), /CannotdecrypttheAPIkey/);
  assert.doesNotMatch(result.stdout + result.stderr, /NODE_MUST_NOT_RUN|not-a-valid-dpapi-fixture/);
});

winTest('missing key fails noninteractively with a safe setup command', t => {
  const f = fixture(t);
  const result = runPowerShell(`& ${ps(f.script)} -NonInteractive -KeyFile ${ps(f.key)}; exit $LASTEXITCODE`);
  assert.equal(result.status, 1, result.stderr);
  assert.match(result.stdout + result.stderr, /-ConfigureKeyOnly/);
});

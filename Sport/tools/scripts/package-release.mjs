import {readFileSync, readdirSync, mkdirSync, copyFileSync, existsSync, writeFileSync} from 'node:fs';
import path from 'node:path';
import {createHash} from 'node:crypto';
import {execFileSync} from 'node:child_process';
import assert from 'node:assert/strict';

const root = path.resolve(import.meta.dirname, '../..');
const destination = process.argv[2];
const qa = path.join(root, 'artifacts/qa');
const android = path.join(root, 'frontend/android-app');
const screenshots = path.join(root, 'docs/ui-screenshots');

assert(destination && path.isAbsolute(destination), '请显式指定一个尚不存在的交付目录绝对路径');
assert(!existsSync(destination), '交付目录已存在，停止覆盖');

const audit = execFileSync(process.execPath, [path.join(root, 'tools/scripts/audit-artifacts.mjs')], {encoding: 'utf8'});
const results = audit.trim().split('\n').map(line => JSON.parse(line));
assert.equal(results.length, 2);
assert(/pass 14/.test(readFileSync(path.join(qa, 'api-v06.log'), 'utf8')), 'API regression incomplete');
const protectedSource = JSON.parse(readFileSync(path.join(qa, 'protected-source-unchanged.json'), 'utf8'));
assert.equal(protectedSource.files.length, 29);
assert(protectedSource.files.every(item => item.unchanged));
assert.equal(protectedSource.protectedUiSections.length, 1);
assert(protectedSource.protectedUiSections.every(item => item.unchanged));

mkdirSync(destination);
copyFileSync(
  path.join(android, 'build/outputs/apk/rehab/debug/app-rehab-debug.apk'),
  path.join(destination, 'sport-rehab-0.6.0-internal.apk'),
);
copyFileSync(path.join(root, 'README.md'), path.join(destination, 'README.md'));
copyFileSync(path.join(root, 'docs/quality-assurance.md'), path.join(destination, 'QUALITY-ASSURANCE.md'));

const gallery = readFileSync(path.join(root, 'UI-GALLERY.html'), 'utf8');
for (const match of gallery.matchAll(/(?:href|src)="(docs\/ui-screenshots\/[^\"]+)"/g)) {
  assert(existsSync(path.join(root, match[1])), `Missing screenshot: ${match[1]}`);
}
writeFileSync(
  path.join(destination, 'UI-GALLERY.html'),
  gallery.replaceAll('docs/ui-screenshots/', 'qa-evidence/'),
);

const include = [
  '.gitignore', 'README.md', 'UI-GALLERY.html', 'build.gradle.kts', 'settings.gradle.kts',
  'gradle.properties', 'gradlew', 'gradlew.bat', 'docs/quality-assurance.md',
];
function collect(directory) {
  for (const item of readdirSync(path.join(root, directory), {withFileTypes: true})) {
    if (['build', '.gradle', '.kotlin', '.idea'].includes(item.name)) continue;
    const next = path.join(directory, item.name);
    if (item.isDirectory()) collect(next);
    else if (!/\.(jks|keystore|db|sqlite|apk)$/.test(next) && !item.name.startsWith('.env')) include.push(next);
  }
}
for (const directory of [
  'frontend/android-app/src', 'backend/api-service', 'tools/scripts', 'gradle', 'docs/ui-screenshots',
]) collect(directory);
include.push('frontend/android-app/build.gradle.kts');

const sourceArchive = path.join(destination, 'sport-0.6.0-source.zip');
execFileSync('zip', ['-q', sourceArchive, ...include], {cwd: root});
const archiveEntries = execFileSync('unzip', ['-Z1', sourceArchive], {encoding: 'utf8'});
assert(!/(^|\/)(local.properties|\.env[^/]*|[^/]*\.(jks|keystore|sqlite|db))$/m.test(archiveEntries));

const evidence = path.join(destination, 'qa-evidence');
mkdirSync(evidence);
for (const variant of ['rehab', 'sport']) {
  copyFileSync(path.join(qa, `${variant}-instrumentation-v06-final.log`), path.join(evidence, `${variant}-emulator-tests.log`));
  copyFileSync(
    path.join(android, `build/reports/lint-results-${variant}Debug.txt`),
    path.join(evidence, `${variant}-lint.txt`),
  );
}
for (const file of readdirSync(screenshots).filter(name => name.endsWith('.png'))) {
  copyFileSync(path.join(screenshots, file), path.join(evidence, file));
}
copyFileSync(path.join(qa, 'protected-source-unchanged.json'), path.join(evidence, 'protected-source-unchanged.json'));
copyFileSync(path.join(qa, 'api-v06.log'), path.join(evidence, 'api-tests.log'));
copyFileSync(path.join(qa, 'build-v06.log'), path.join(evidence, 'build-and-static-analysis.log'));
writeFileSync(
  path.join(destination, 'qa-results.json'),
  JSON.stringify({
    version: '0.6.0-task-journey',
    design: 'task-first',
    internalDebugBuild: true,
    realPhoneTested: false,
    realTrainingEnabled: false,
    cloudApiDeployed: false,
    webCloudUnchanged: true,
    apiChecks: 13,
    results,
  }, null, 2) + '\n',
);

function manifest(directory = '') {
  return readdirSync(path.join(destination, directory), {withFileTypes: true})
    .sort((left, right) => left.name.localeCompare(right.name))
    .flatMap(entry => {
      const name = path.join(directory, entry.name);
      return entry.isDirectory()
        ? manifest(name)
        : [`${createHash('sha256').update(readFileSync(path.join(destination, name))).digest('hex')}  ${name}`];
    });
}
writeFileSync(path.join(destination, 'SHA256SUMS.txt'), manifest().join('\n') + '\n');
console.log(destination);

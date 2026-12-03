import { readFileSync, readdirSync } from 'node:fs';
import { createHash } from 'node:crypto';
import { execFileSync } from 'node:child_process';
import assert from 'node:assert/strict';
import path from 'node:path';
import os from 'node:os';
const root = path.resolve(import.meta.dirname, '../..');
const tools = path.join(process.env.ANDROID_HOME || path.join(os.homedir(),'Library/Android/sdk'),'build-tools/35.0.0');
for (const variant of ['rehab', 'sport']) {
  const apk = path.join(root, `frontend/android-app/build/outputs/apk/${variant}/debug/app-${variant}-debug.apk`);
  const badging = execFileSync(`${tools}/aapt`, ['dump', 'badging', apk], { encoding: 'utf8' });
  assert(badging.includes(`package: name='com.myobalance.duo${variant}.preview'`));
  assert(badging.includes("sdkVersion:'26'"));
  assert(badging.includes("targetSdkVersion:'35'"));
  assert(badging.includes(`versionCode='${variant==='rehab'?6:2}'`));
  if(variant==='rehab')assert(badging.includes("versionName='0.6.0-task-journey'"));
  assert.equal(badging.includes('android.permission.INTERNET'),variant==='rehab');
  assert(!badging.includes('android.permission.ACCESS_FINE_LOCATION'));
  const sign = execFileSync(`${tools}/apksigner`, ['verify', '--verbose', '--print-certs', apk], { encoding: 'utf8',
    env: process.env });
  assert(sign.includes('Verifies'));
  assert(sign.includes('c536ed6d1296be9a959e9792b9967d63b97ed43eb467084bf7a91e119d3e49bb'),'Signing certificate changed');
  const unitDir=path.join(root, `frontend/android-app/build/test-results/test${variant[0].toUpperCase() + variant.slice(1)}DebugUnitTest`);
  let count=0;
  for(const name of readdirSync(unitDir).filter(x=>x.endsWith('.xml'))){const unit=readFileSync(path.join(unitDir,name),'utf8');const match=unit.match(/tests="(\d+)" skipped="0" failures="0" errors="0"/);assert(match, name);count+=Number(match[1]);}
  assert.equal(count,variant==='rehab'?43:34);
  const lint = readFileSync(path.join(root, `frontend/android-app/build/reports/lint-results-${variant}Debug.txt`), 'utf8');
  assert(/0 errors, \d+ warnings/.test(lint));
  const instrument = readFileSync(path.join(root, `artifacts/qa/${variant}-instrumentation-v06-final.log`), 'utf8');
  const emulatorTests=variant==='rehab'?35:7;
  assert(new RegExp(`^OK \\(${emulatorTests} tests\\)`,'m').test(instrument));
  const entries = execFileSync('unzip', ['-Z1', apk], { encoding: 'utf8' });
  assert(!/(^|\/)(\.env|.*\.keystore|.*\.jks|.*\.sqlite|.*\.db)$/m.test(entries));
  assert.equal(entries.includes('assets/web-catalog.json'),variant==='sport');
  const dex=Buffer.concat(entries.split('\n').filter(x=>/^classes\d*\.dex$/.test(x)).map(name=>execFileSync('unzip',['-p',apk,name],{maxBuffer:40*1024*1024})));
  assert(dex.includes(Buffer.from(`Lcom/myobalance/duo/${variant==='rehab'?'RehabMode':'SportPhase'};`)));
  assert(!dex.includes(Buffer.from(`Lcom/myobalance/duo/${variant==='rehab'?'SportPhase':'RehabMode'};`)));
  const bytes = readFileSync(apk);
  console.log(JSON.stringify({ variant, package: `com.myobalance.duo${variant}.preview`, size: bytes.length,
    sha256: createHash('sha256').update(bytes).digest('hex'), unitTests: count, emulatorTests, lintErrors: 0 }));
}

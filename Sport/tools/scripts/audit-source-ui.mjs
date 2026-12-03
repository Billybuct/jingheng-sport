// UI-only scope guard. Compare against an explicitly supplied, preserved source baseline.
import {readFileSync,readdirSync,writeFileSync,existsSync,mkdirSync} from 'node:fs';
import {createHash} from 'node:crypto';
import path from 'node:path';
import assert from 'node:assert/strict';
const root=path.resolve(import.meta.dirname,'../..'),baseline=process.argv[2];
assert(baseline&&path.isAbsolute(baseline)&&existsSync(baseline),'Supply the preserved baseline directory');
const files=[];
function walk(dir,include=()=>true){for(const e of readdirSync(path.join(root,dir),{withFileTypes:true})){const p=path.join(dir,e.name);if(e.isDirectory())walk(p,include);else if(include(e.name))files.push(p)}}
for(const d of ['frontend/android-app/src/main','frontend/android-app/src/sport'])walk(d);
walk('backend/api-service',name=>name.endsWith('.mjs')||name==='Dockerfile');
for(const f of ['PortalApi','PortalDomain','PortalModel','RehabDomain','RehabModel','ReportExport','RehabUi'])files.push(`frontend/android-app/src/rehab/java/com/myobalance/duo/${f}.kt`);
const hash=b=>createHash('sha256').update(b).digest('hex');
const baselinePath=file=>{
    const current=path.join(baseline,file);
    if(existsSync(current))return current;
    return path.join(baseline,file.replace(/^frontend\/android-app/,'app').replace(/^backend\/api-service/,'mobile-service'));
};
const result=files.map(file=>{const now=readFileSync(path.join(root,file)),old=readFileSync(baselinePath(file));assert(now.equals(old),`Unexpected business change: ${file}`);return{file,sha256:hash(now),unchanged:true}});
// Training and result presentation are approved for this release; device UI and plan editor stay unchanged.
const sections=[['frontend/android-app/src/rehab/java/com/myobalance/duo/ProductApp.kt','@Composable internal fun PlanEditor']].map(([file,marker])=>{
    const section=source=>{const s=readFileSync(source,'utf8'),i=s.indexOf(marker);assert(i>=0);return s.slice(i)};
    const current=section(path.join(root,file));
    assert.equal(current,section(baselinePath(file)),`Unexpected training/wave change: ${file}`);
    return{file,from:marker,unchanged:true,sha256:hash(current)};
});
const output={baseline,files:result,protectedUiSections:sections};
mkdirSync(path.join(root,'artifacts/qa'),{recursive:true});
writeFileSync(path.join(root,'artifacts/qa/protected-source-unchanged.json'),JSON.stringify(output,null,2)+'\n');
console.log(`${files.length} protected business/wave files and ${sections.length} device/plan UI section unchanged`);

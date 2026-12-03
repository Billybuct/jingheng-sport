// Mechanical content export from the last verified web delivery; never writes to web sources.
import {readFileSync, writeFileSync, mkdtempSync, mkdirSync} from 'node:fs';
import {tmpdir} from 'node:os';
import {isAbsolute, join, resolve} from 'node:path';
import {pathToFileURL} from 'node:url';
import {createRequire} from 'node:module';
import {createHash} from 'node:crypto';
import assert from 'node:assert/strict';
const root = resolve(import.meta.dirname, '../..');
const web = process.env.DUO_SPORT_WEB_SOURCE;
assert(web && isAbsolute(web),'目录导出会修改Sport资产；仅在明确需要同步时设置DUO_SPORT_WEB_SOURCE绝对路径');
const ts = createRequire(import.meta.url)(join(web, 'node_modules/typescript/lib/typescript.js'));
const dir = mkdtempSync(join(tmpdir(), 'duo-catalog-export-'));
const hashes = {};
for (const name of ['movement-metadata', 'movement-catalog']) {
  const source = readFileSync(join(web, `app/sport/${name}.ts`), 'utf8');
  hashes[name] = createHash('sha256').update(source).digest('hex');
  const js = ts.transpileModule(source, {compilerOptions: {target: ts.ScriptTarget.ES2022, module: ts.ModuleKind.ES2022}}).outputText;
  writeFileSync(join(dir, `${name}.mjs`), js.replaceAll('./movement-metadata.ts', './movement-metadata.mjs'));
}
const {allMovements} = await import(pathToFileURL(join(dir, 'movement-catalog.mjs')));
assert(new Set(allMovements.map(m => m.id)).size === allMovements.length);
assert(allMovements.every(m => ['肩部','胸部','背部','手臂'].includes(m.region.split(' · ')[0])));
const destination = join(root, 'frontend/android-app/src/sport/assets');
mkdirSync(destination, {recursive: true});
writeFileSync(join(destination, 'web-catalog.json'), JSON.stringify({sourceVersion:'20261026-connectfix1', hashes, movements:allMovements}, null, 2) + '\n');
console.log(`Exported ${allMovements.length} exact web movements; IDs, equipment, scenes, review flags preserved.`);

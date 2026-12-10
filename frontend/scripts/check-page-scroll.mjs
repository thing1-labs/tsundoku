#!/usr/bin/env node
// hl-67n.105.4.3: the app shell hides overflow, so every routed page must scroll itself with
// `:host { overflow-y: auto; }`. Fails when a Tsundoku page (features/tsundoku) leaves the rule out.
// Upstream pages are not checked: they scroll through their own containers.
import {existsSync, readFileSync} from 'node:fs';
import {dirname, join} from 'node:path';
import {fileURLToPath} from 'node:url';

const app = join(dirname(fileURLToPath(import.meta.url)), '..', 'src', 'app');
const routes = readFileSync(join(app, 'app.routes.ts'), 'utf8');
const pages = [...new Set([...routes.matchAll(/import\('\.\/(features\/tsundoku\/[^']+)'\)/g)].map(m => m[1]))];
const hostScrolls = /:host\s*\{[^}]*overflow(-y)?\s*:\s*auto/;

const missing = pages.filter(page => {
  const ts = join(app, `${page}.ts`);
  if (!existsSync(ts)) return true;
  let css = readFileSync(ts, 'utf8');
  for (const m of css.matchAll(/styleUrls?\s*:\s*\[?\s*'([^']+)'/g)) {
    const file = join(dirname(ts), m[1]);
    if (existsSync(file)) css += readFileSync(file, 'utf8');
  }
  return !hostScrolls.test(css);
});

if (pages.length === 0) {
  console.error('check-page-scroll: found no Tsundoku pages in app.routes.ts; has the route format changed?');
  process.exit(1);
}
if (missing.length) {
  console.error('These pages do not scroll (add `:host { overflow-y: auto; }`):');
  for (const page of missing) console.error(`  ${page}`);
  process.exit(1);
}
console.log(`check-page-scroll: ${pages.length} Tsundoku pages scroll themselves.`);

// hl-67n.105.10: Settings stretches each child of a tab panel to the panel's full height, so a panel with two
// components squeezes them and the first spills over the second. Two or more go in one box that scrolls.
const settings = readFileSync(join(app, 'features', 'settings', 'settings.component.html'), 'utf8')
  .replace(/<!--[\s\S]*?-->/g, '');
const crowded = [];
for (const m of settings.matchAll(/<p-tabpanel\b[^>]*\[value\]="([^"]+)"[^>]*>([\s\S]*?)<\/p-tabpanel>/g)) {
  // elements directly in the panel (inside its @if), not nested ones: count opening tags at depth 0
  let depth = 0;
  let top = 0;
  for (const tag of m[2].matchAll(/<(\/?)([a-z][\w-]*)[^>]*?(\/?)>/g)) {
    if (tag[1]) { depth--; continue; }
    if (depth === 0) top++;
    if (!tag[3]) depth++;
  }
  if (top > 1) crowded.push(m[1]);
}
if (crowded.length) {
  console.error('These settings tabs hold more than one element; wrap them in one box with overflow-y: auto:');
  for (const tab of crowded) console.error(`  ${tab}`);
  process.exit(1);
}
console.log('check-page-scroll: every settings tab holds one element.');

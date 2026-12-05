#!/usr/bin/env node
// Fails if a production build (client/dist) contains the Memorycard synthetic preview: its
// fixture marker, its recorded fixture file, the invented player names, or the preview's banner. The preview is
// development-only and must never be able to stand in for real data.
//
// Usage (after `cd client && npm run build`): node scripts/check-memorycard-build.mjs [distDir]
import { readdirSync, readFileSync, statSync } from "node:fs";
import { dirname, join, relative, resolve } from "node:path";
import { fileURLToPath } from "node:url";

const root = resolve(dirname(fileURLToPath(import.meta.url)), "..");
const dist = resolve(process.argv[2] ?? join(root, "client", "dist"));

const MARKER = "MEMORYCARD-SYNTHETIC-PREVIEW";
// The synthetic personas from MemorycardPreviewFixturesTest; whole words, as they would appear in data.
const NAMES = ["Falcon", "Otter", "Comet", "Juniper", "Pixel", "Maple"];
// The preview banner's wording (rendered only on the development server).
const PREVIEW_UI = ["Preview · Synthetic data", "Synthetic league"];
const TEXT = /\.(js|mjs|css|html|json|txt|map|svg)$/i;

function files(dir) {
  return readdirSync(dir).flatMap((name) => {
    const path = join(dir, name);
    return statSync(path).isDirectory() ? files(path) : [path];
  });
}

let all;
try {
  all = files(dist);
} catch {
  console.error(`check-memorycard-build: ${dist} not found; run "npm run build" in client/ first.`);
  process.exit(2);
}

const problems = [];
for (const path of all) {
  const rel = relative(dist, path);
  if (/fixtures.*\.json$/i.test(rel) || /previewFetch/i.test(rel)) problems.push(`${rel}: preview file in the build`);
  if (!TEXT.test(path)) continue;
  const text = readFileSync(path, "utf8");
  if (text.includes(MARKER)) problems.push(`${rel}: contains the synthetic fixture marker`);
  for (const phrase of PREVIEW_UI) {
    if (text.includes(phrase)) problems.push(`${rel}: contains the preview banner text "${phrase}"`);
  }
  for (const name of NAMES) {
    // Quoted, as a JSON or JS string value would be; avoids matching unrelated identifiers.
    if (new RegExp(`["'\`]${name}["'\`]`).test(text)) problems.push(`${rel}: contains the synthetic player name "${name}"`);
  }
}

if (problems.length > 0) {
  console.error("check-memorycard-build: FAIL");
  for (const p of problems) console.error(`  ${p}`);
  process.exit(1);
}
console.log(`check-memorycard-build: OK (${all.length} files in ${relative(root, dist) || dist}; no synthetic preview data)`);

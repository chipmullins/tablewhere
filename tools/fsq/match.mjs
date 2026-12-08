#!/usr/bin/env node
// Step 3 of the match-rate test: how many of Apple's restaurants match a
// Foursquare place, and how many would get a real cuisine label from it.
//
//   node tools/fsq/match.mjs            (after fetch-fsq.mjs and fetch-apple.mjs)
//
// The bar (decided Dec 4): ship Phase 2 only if 80% or more match.
// Writes tools/fsq/data/<area>-report.md and <area>-unmatched.csv, and prints
// the headline numbers.
import { readFileSync, writeFileSync } from "node:fs";
import { guessCuisine } from "../../web/public/food-filters.js";
import { bestMatch, gridIndex, labelForPlace } from "./match-lib.mjs";
import { arg, dataPath, savedPlaces } from "./areas.mjs";

const PASS = 0.8;
const name = arg("--area", "lexington");
const load = (file) => {
  try { return JSON.parse(readFileSync(dataPath(file), "utf8")); }
  catch { console.error(`Missing ${dataPath(file)}. Run the fetch scripts first (see tools/fsq/README.md).`); process.exit(1); }
};
const saved = savedPlaces(name);
if (!saved) { console.error(`No saved Foursquare places for ${name}. Run fetch-fsq.mjs first (see tools/fsq/README.md).`); process.exit(1); }
const fsq = { source: saved.source || "", places: [] };
for await (const p of saved.places()) fsq.places.push(p);
const apple = load(`${name}-apple.json`);

if (!apple.places.length) {
  console.error("Apple returned no places, so there's nothing to score. Rerun fetch-apple.mjs and send Claude what it prints.");
  if (apple.firstError) console.error(`Apple's first error: ${apple.firstError}`);
  process.exit(1);
}

const index = gridIndex(fsq.places);
const rows = apple.places.map((a) => {
  const m = bestMatch(a, index.near(a.lat, a.lon));
  const fsqLabel = m ? labelForPlace(m.place.categories) : null;
  return { apple: a, match: m, fsqLabel, nameLabel: guessCuisine(a.name) };
});

const n = rows.length;
const matched = rows.filter((r) => r.match);
const strong = matched.filter((r) => r.match.strength === "name").length;
const rate = n ? matched.length / n : 0;
const pct = (x, of = n) => (of ? `${Math.round((x / of) * 1000) / 10}%` : "–");

// The point of Phase 2: places the app shows as plain "Restaurant" today.
const unlabeled = rows.filter((r) => !r.nameLabel);
const gained = unlabeled.filter((r) => r.fsqLabel);
const withLabel = matched.filter((r) => r.fsqLabel);
const disagree = matched.filter((r) => r.fsqLabel && r.nameLabel && r.fsqLabel !== r.nameLabel
  && !(r.nameLabel === "Fast food"));   // a chain's name says fast food; Foursquare says what it serves

const byLabel = {};
for (const r of matched) byLabel[r.fsqLabel || "(no label)"] = (byLabel[r.fsqLabel || "(no label)"] || 0) + 1;
const labelTable = Object.entries(byLabel).sort((a, b) => b[1] - a[1]).map(([l, c]) => `| ${l} | ${c} |`).join("\n");

const verdict = rate >= PASS ? `PASS: ${pct(matched.length)} ≥ 80%` : `NOT YET: ${pct(matched.length)} < 80%`;
const sample = (list, k = 25) => list.slice(0, k);
const esc = (s) => String(s ?? "").replace(/\|/g, "\\|");

const report = `# Foursquare match-rate test: ${name}

${verdict}

- Apple places: ${n} (from ${apple.calls} Apple calls, ${apple.fetched.slice(0, 10)})
- Foursquare food and drink places in the area: ${fsq.places.length} (${fsq.source.split("/").pop()})
- **Matched: ${matched.length} (${pct(matched.length)})**: ${strong} by name, ${matched.length - strong} by most words
- Matched with a useful cuisine label: ${withLabel.length} (${pct(withLabel.length)} of all Apple places)
- **Plain "Restaurant" today that would get a cuisine: ${gained.length} of ${unlabeled.length} (${pct(gained.length, unlabeled.length)})**
- Name label and Foursquare label disagree: ${disagree.length}

## Labels from Foursquare (matched places)

| Label | Places |
|---|---|
${labelTable}

## Would gain a label (first 25)

| Apple name | Foursquare name | Label | Category |
|---|---|---|---|
${sample(gained).map((r) => `| ${esc(r.apple.name)} | ${esc(r.match.place.name)} | ${r.fsqLabel} | ${esc(r.match.place.categories[0])} |`).join("\n")}

## Disagreements (first 25): which is right?

| Apple name | Name says | Foursquare says | Category |
|---|---|---|---|
${sample(disagree).map((r) => `| ${esc(r.apple.name)} | ${r.nameLabel} | ${r.fsqLabel} | ${esc(r.match.place.categories[0])} |`).join("\n")}

## Fuzzy matches (first 25): check these are really the same place

| Apple name | Foursquare name | Meters |
|---|---|---|
${sample(matched.filter((r) => r.match.strength === "fuzzy")).map((r) => `| ${esc(r.apple.name)} | ${esc(r.match.place.name)} | ${r.match.meters} |`).join("\n")}

All unmatched Apple places are in ${name}-unmatched.csv.
`;

writeFileSync(dataPath(`${name}-report.md`), report);
const csv = ["apple_name,lat,lon,apple_category,address,query"]
  .concat(rows.filter((r) => !r.match).map(({ apple: a }) =>
    [a.name, a.lat, a.lon, a.category, a.address, a.query].map((v) => `"${String(v ?? "").replace(/"/g, '""')}"`).join(",")))
  .join("\n");
writeFileSync(dataPath(`${name}-unmatched.csv`), csv + "\n");

console.log(verdict);
console.log(`Matched ${matched.length} of ${n} Apple places (${strong} by name).`);
console.log(`"Restaurant" today that would get a cuisine: ${gained.length} of ${unlabeled.length} (${pct(gained.length, unlabeled.length)}).`);
console.log(`Report: ${dataPath(`${name}-report.md`)}`);

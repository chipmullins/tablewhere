#!/usr/bin/env node
// Turns Foursquare places (from fetch-fsq.mjs) into small static tiles the
// apps download to label Apple's results with a cuisine.
//
//   node tools/fsq/build-tiles.mjs                 (Lexington)
//   node tools/fsq/build-tiles.mjs --area lexington,kentucky
//   node tools/fsq/build-tiles.mjs --area us
//
// Tiles hold Foursquare data only (name, coordinates, label), so no Apple
// data is stored. Only places with a useful label or Foursquare's fast-food
// category are kept: anything else adds nothing. Each tile covers 0.1° × 0.1° (about 7 by 5 miles here).
//
// Writes web/public/fsq/v1/<lat10>_<lon10>.json and web/public/fsq/v1/index.json,
// which Firebase Hosting serves at /fsq/v1/... after `firebase deploy --only hosting`.
// The folder isn't committed (it's generated and can grow large).
import { readFileSync, writeFileSync, mkdirSync, rmSync } from "node:fs";
import { join, dirname } from "node:path";
import { fileURLToPath } from "node:url";
import { labelForPlace, isFastFoodCategory } from "./match-lib.mjs";
import { arg, savedPlaces, skippedLines } from "./areas.mjs";
import { LABELS, FAST_FOOD, tileKey } from "./tiles.mjs";
import { ChainCounter } from "./chains.mjs";

const here = dirname(fileURLToPath(import.meta.url));
const outDir = arg("--out", join(here, "../../web/public/fsq/v1"));
const areas = arg("--area", "lexington").split(",").map((s) => s.trim()).filter(Boolean);

const seen = new Set();
const tiles = new Map();
// Chains, for "Local spots only": every food place counts, labeled or not.
const counter = new ChainCounter();
let total = 0, kept = 0, release = null;
for (const area of areas) {
  const data = savedPlaces(area);
  if (!data) { console.error(`No saved places for ${area}. Run: HF_TOKEN=hf_... node fetch-fsq.mjs --area ${area}`); process.exit(1); }
  release = data.source?.split("/").pop() || release;
  for await (const p of data.places()) {
    if (seen.has(p.id)) continue;        // overlapping areas
    seen.add(p.id);
    total++;
    if (typeof p.name === "string") counter.add(p.name, p.website);
    const label = labelForPlace(p.categories);
    const flags = isFastFoodCategory(p.categories) ? FAST_FOOD : 0;
    if (!label && !flags) continue;      // nothing to add
    const code = label ? LABELS.indexOf(label) : -1;
    if (label && code < 0) throw new Error(`Label "${label}" isn't in tiles.mjs LABELS; add it there (at the end).`);
    const key = tileKey(p.lat, p.lon);
    if (!tiles.has(key)) tiles.set(key, []);
    tiles.get(key).push([p.name, Math.round(p.lat * 1e5) / 1e5, Math.round(p.lon * 1e5) / 1e5, code, flags]);
    kept++;
  }
}

rmSync(outDir, { recursive: true, force: true });
mkdirSync(outDir, { recursive: true });
let bytes = 0;
for (const [key, places] of tiles) {
  places.sort((a, b) => a[1] - b[1] || a[2] - b[2]);
  const body = JSON.stringify({ v: 1, p: places });
  bytes += body.length;
  writeFileSync(join(outDir, `${key}.json`), body);
}
const index = { v: 1, release, built: new Date().toISOString(), labels: LABELS, tiles: [...tiles.keys()].sort() };
writeFileSync(join(outDir, "index.json"), JSON.stringify(index));
// Chain names (normalized), for "Local spots only" in the apps and the web page.
const chains = counter.chains();
writeFileSync(join(outDir, "chains.json"), JSON.stringify({ v: 1, release, built: index.built, names: chains }));
// Apache 2.0: ship the license and say what changed (the apps link here).
const apache = readFileSync(join(here, "../../Licenses/Apache-2.0.txt"), "utf8");
writeFileSync(join(outDir, "LICENSE.txt"), `Cuisine data in Tablewhere comes from Foursquare Open Source Places
(${release || "latest release"}), Copyright 2024 Foursquare Labs, Inc., licensed under the
Apache License, Version 2.0 (below).

Changes: places were limited to food and drink in the covered areas, their
categories were mapped to Tablewhere's cuisine labels, and the data was cut
into map tiles that the apps match against Apple Maps results.

${apache}`);
if (skippedLines()) console.log(`Skipped ${skippedLines()} unreadable lines.`);
console.log(`${kept} of ${total} Foursquare places have a cuisine label or fast-food flag; wrote ${tiles.size} tiles (${Math.round(bytes / 1024)} KB) to ${outDir}.`);
console.log(`${chains.length} chain names in chains.json${chains.length ? ` (e.g. ${chains.slice(0, 5).join(", ")})` : ""}.`);
console.log("Next: firebase deploy --only hosting (from the web folder).");

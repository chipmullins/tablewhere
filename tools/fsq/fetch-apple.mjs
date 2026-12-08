#!/usr/bin/env node
// Step 2 of the match-rate test: the restaurants Apple Maps shows in an area,
// searched roughly the way the app searches (a grid of boxes, "restaurant"
// plus the app's type queries and a few cuisines, Apple's food categories).
//
//   node tools/fsq/fetch-apple.mjs ~/Keys/AuthKey_6GP6SL584A.p8
//
// Run it on your Mac. The .p8 key never leaves your computer: this signs a
// short-lived token with it, swaps that for an Apple Maps access token, and
// searches with the Apple Maps Server API. That shares the 25,000-a-day quota
// with MapKit JS; the default run is about 300 calls.
//
// Options: --area lexington (default) | --bbox south,west,north,east
//          --grid 5 (boxes per side)   --max 400 (call cap)
// Writes tools/fsq/data/<area>-apple.json.
import { readFileSync, writeFileSync, mkdirSync } from "node:fs";
import { createPrivateKey, sign } from "node:crypto";
import { isNotARestaurant } from "../../web/public/food-filters.js";
import { areaFromArgs, arg, dataPath } from "./areas.mjs";

const KEY_ID = "6GP6SL584A";
const TEAM_ID = "4XK3F69URN";
// The app's searches (PlaceSearch.typeQueries), plus a few cuisine chips.
const QUERIES = ["restaurant", "food", "burgers", "pizza", "mexican food", "chinese food", "sandwiches",
  "chicken", "fast food", "thai food", "japanese food", "indian food", "breakfast", "coffee"];
// PlaceSearch.foodCategories.
const CATEGORIES = "Restaurant,Cafe,Bakery,Brewery,Winery";

const keyPath = process.argv[2];
if (!keyPath || keyPath.startsWith("--")) {
  console.error(`Usage: node tools/fsq/fetch-apple.mjs /path/to/AuthKey_${KEY_ID}.p8 [--area lexington] [--grid 5] [--max 400]`);
  process.exit(1);
}
const area = areaFromArgs();
if (!area.bbox) { console.error("fetch-apple.mjs needs a city-sized area (--area lexington or --bbox), not a whole country."); process.exit(1); }
const grid = Math.max(1, Math.min(10, Number(arg("--grid", 5))));
const maxCalls = Number(arg("--max", 400));

const b64url = (data) => Buffer.from(data).toString("base64url");
function authToken() {
  const now = Math.floor(Date.now() / 1000);
  // No "origin": this token is for a script, not a web page. It lasts an hour.
  const unsigned = `${b64url(JSON.stringify({ alg: "ES256", kid: KEY_ID, typ: "JWT" }))}.` +
    b64url(JSON.stringify({ iss: TEAM_ID, iat: now, exp: now + 3600 }));
  const signature = sign("sha256", Buffer.from(unsigned), { key: createPrivateKey(readFileSync(keyPath)), dsaEncoding: "ieee-p1363" });
  return `${unsigned}.${b64url(signature)}`;
}

let calls = 0;
async function api(path, token) {
  calls++;
  const res = await fetch(`https://maps-api.apple.com${path}`, { headers: { Authorization: `Bearer ${token}` } });
  if (res.status === 429) throw new Error("Apple says too many requests (daily quota?). Try again tomorrow or lower --max.");
  if (!res.ok) throw new Error(`${res.status} ${(await res.text()).slice(0, 300)}`);
  return res.json();
}

const { accessToken } = await api("/v1/token", authToken());

// Find which search options Apple accepts before spending ~350 calls: try the
// full set on the middle of the area, then drop options one at a time.
const mid = { lat: (area.bbox.south + area.bbox.north) / 2, lon: (area.bbox.west + area.bbox.east) / 2 };
const OPTIONAL = ["includePoiCategories", "resultTypeFilter", "searchRegion", "limitToCountries", "lang"];
function paramsFor(q, center, box, drop) {
  const all = {
    q, searchLocation: center, searchRegion: `${box.n},${box.e},${box.s},${box.w}`,
    resultTypeFilter: "Poi", includePoiCategories: CATEGORIES, limitToCountries: "US", lang: "en-US",
  };
  for (const k of drop) delete all[k];
  return new URLSearchParams(all);
}
const probeBox = { n: mid.lat + 0.02, s: mid.lat - 0.02, e: mid.lon + 0.025, w: mid.lon - 0.025 };
const tries = [[], ...OPTIONAL.map((k) => [k]), ["includePoiCategories", "resultTypeFilter"], OPTIONAL];
let drop = null;
console.log("Checking which search options Apple accepts…");
for (const t of tries) {
  const label = t.length ? `without ${t.join(", ")}` : "all options";
  try {
    const data = await api(`/v1/search?${paramsFor("restaurant", `${mid.lat.toFixed(5)},${mid.lon.toFixed(5)}`, probeBox, t)}`, accessToken);
    const results = data.results || [];
    console.log(`  ${label}: ${results.length} results${results[0] ? ` (e.g. ${results[0].name})` : ""}`);
    if (results.length) { drop = t; break; }
  } catch (e) {
    if (String(e.message).includes("quota")) throw e;
    console.log(`  ${label}: error ${e.message}`);
  }
}
if (!drop) {
  console.error("\nApple returned no restaurants with any options. Send Claude everything printed above.");
  process.exit(1);
}
if (drop.length) console.log(`Searching ${`without ${drop.join(", ")}`}.`);

const { south, west, north, east } = area.bbox;
const latStep = (north - south) / grid, lonStep = (east - west) / grid;
const found = new Map();
let failures = 0, firstError = null, raw = 0, outside = 0, stores = 0;

outer: for (let r = 0; r < grid; r++) {
  for (let c = 0; c < grid; c++) {
    const box = { s: south + r * latStep, n: south + (r + 1) * latStep, w: west + c * lonStep, e: west + (c + 1) * lonStep };
    const center = `${((box.s + box.n) / 2).toFixed(5)},${((box.w + box.e) / 2).toFixed(5)}`;
    for (const q of QUERIES) {
      if (calls >= maxCalls) { console.log(`Stopped at --max ${maxCalls} calls.`); break outer; }
      const params = paramsFor(q, center, box, drop);
      let data;
      try { data = await api(`/v1/search?${params}`, accessToken); }
      catch (e) {
        if (String(e.message).includes("quota")) throw e;
        failures++;
        firstError ??= e.message;
        continue;
      }
      for (const p of data.results || []) {
        raw++;
        const lat = p.coordinate?.latitude, lon = p.coordinate?.longitude;
        if (!p.name || lat == null || lat < south || lat > north || lon < west || lon > east) { outside++; continue; }
        if (isNotARestaurant(p.name)) { stores++; continue; }   // the app drops these too
        // Without the category filter, keep only Apple's food categories (or none given).
        if (drop.includes("includePoiCategories") && p.poiCategory && !CATEGORIES.split(",").includes(p.poiCategory)) { stores++; continue; }
        const key = p.id || `${p.name}|${lat.toFixed(4)}|${lon.toFixed(4)}`;
        if (!found.has(key)) found.set(key, { id: p.id || null, name: p.name, lat, lon, category: p.poiCategory || null,
          address: (p.formattedAddressLines || [])[0] || null, query: q });
      }
      await new Promise((ok) => setTimeout(ok, process.env.FAST ? 0 : 120));   // be gentle
    }
    process.stdout.write(`\rBox ${r * grid + c + 1}/${grid * grid}: ${found.size} places, ${calls} calls`);
  }
}

mkdirSync(dataPath(""), { recursive: true });
const out = dataPath(`${area.name}-apple.json`);
writeFileSync(out, JSON.stringify({ area: area.name, bbox: area.bbox, fetched: new Date().toISOString(), calls,
  dropped: drop, failures, firstError, raw, outside, stores, places: [...found.values()] }, null, 1));
console.log(`\nWrote ${found.size} Apple places to ${out} (${calls} calls${failures ? `, ${failures} failed` : ""}).`);
console.log(`Apple sent ${raw} results: ${outside} outside the area, ${stores} not restaurants, the rest kept (duplicates merged).`);
if (firstError) console.log(`First error: ${firstError}`);
console.log("Next: node tools/fsq/match.mjs");

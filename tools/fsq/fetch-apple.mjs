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
  if (!res.ok) throw new Error(`${res.status} ${await res.text()}`);
  return res.json();
}

const { accessToken } = await api("/v1/token", authToken());

const { south, west, north, east } = area.bbox;
const latStep = (north - south) / grid, lonStep = (east - west) / grid;
const found = new Map();
let failures = 0;

outer: for (let r = 0; r < grid; r++) {
  for (let c = 0; c < grid; c++) {
    const box = { s: south + r * latStep, n: south + (r + 1) * latStep, w: west + c * lonStep, e: west + (c + 1) * lonStep };
    const center = `${((box.s + box.n) / 2).toFixed(5)},${((box.w + box.e) / 2).toFixed(5)}`;
    for (const q of QUERIES) {
      if (calls >= maxCalls) { console.log(`Stopped at --max ${maxCalls} calls.`); break outer; }
      const params = new URLSearchParams({
        q, searchLocation: center, searchRegion: `${box.n},${box.e},${box.s},${box.w}`,
        resultTypeFilter: "Poi", includePoiCategories: CATEGORIES, limitToCountries: "US", lang: "en-US",
      });
      let data;
      try { data = await api(`/v1/search?${params}`, accessToken); }
      catch (e) { if (String(e.message).includes("quota")) throw e; failures++; continue; }
      for (const p of data.results || []) {
        const lat = p.coordinate?.latitude, lon = p.coordinate?.longitude;
        if (!p.name || lat == null || lat < south || lat > north || lon < west || lon > east) continue;
        if (isNotARestaurant(p.name)) continue;   // the app drops these too
        const key = p.id || `${p.name}|${lat.toFixed(4)}|${lon.toFixed(4)}`;
        if (!found.has(key)) found.set(key, { id: p.id || null, name: p.name, lat, lon, category: p.poiCategory || null,
          address: (p.formattedAddressLines || [])[0] || null, query: q });
      }
      await new Promise((ok) => setTimeout(ok, 120));   // be gentle
    }
    process.stdout.write(`\rBox ${r * grid + c + 1}/${grid * grid}: ${found.size} places, ${calls} calls`);
  }
}

mkdirSync(dataPath(""), { recursive: true });
const out = dataPath(`${area.name}-apple.json`);
writeFileSync(out, JSON.stringify({ area: area.name, bbox: area.bbox, fetched: new Date().toISOString(), calls, places: [...found.values()] }, null, 1));
console.log(`\nWrote ${found.size} Apple places to ${out} (${calls} calls${failures ? `, ${failures} failed` : ""}).`);
console.log("Next: node tools/fsq/match.mjs");

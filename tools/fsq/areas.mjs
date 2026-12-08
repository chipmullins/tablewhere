// Areas for the Foursquare scripts, and small argument helpers.
import { join, dirname } from "node:path";
import { fileURLToPath } from "node:url";

export const AREAS = {
  // Fayette County, KY (Lexington), with a little margin.
  lexington: { south: 37.90, west: -84.66, north: 38.16, east: -84.32 },
  // The whole state (a bigger pull: expect 10+ minutes in fetch-fsq.mjs).
  kentucky: { south: 36.49, west: -89.58, north: 39.15, east: -81.96 },
};

/** Whole countries, by Foursquare's country code (fetch-fsq.mjs only). */
export const COUNTRIES = {
  us: "US",
};

export function arg(name, fallback) {
  const i = process.argv.indexOf(name);
  return i > 0 && process.argv[i + 1] != null ? process.argv[i + 1] : fallback;
}

/** --area NAME, or --bbox south,west,north,east (named "custom"). */
export function areaFromArgs() {
  const bbox = arg("--bbox", null);
  if (bbox) {
    const [south, west, north, east] = bbox.split(",").map(Number);
    if (![south, west, north, east].every(Number.isFinite) || south >= north || west >= east) {
      throw new Error("--bbox must be south,west,north,east, e.g. 37.9,-84.66,38.16,-84.32");
    }
    return { name: arg("--area", "custom"), bbox: { south, west, north, east } };
  }
  const name = arg("--area", "lexington");
  if (COUNTRIES[name]) return { name, country: COUNTRIES[name] };
  if (!AREAS[name]) throw new Error(`Unknown --area ${name}. Known: ${[...Object.keys(AREAS), ...Object.keys(COUNTRIES)].join(", ")}, or use --bbox.`);
  return { name, bbox: AREAS[name] };
}

const here = dirname(fileURLToPath(import.meta.url));
/** tools/fsq/data/<file> (git ignores this folder). */
export const dataPath = (file) => join(here, "data", file);

import { existsSync, readFileSync, createReadStream } from "node:fs";

/**
 * The places fetch-fsq.mjs saved for an area: { source, places() }, where
 * places() yields one place at a time (JSON Lines, so the whole US fits).
 * Also reads the older single-file <area>-fsq.json. Null if neither exists.
 */
export function savedPlaces(area) {
  const lines = dataPath(`${area}-fsq.jsonl`), old = dataPath(`${area}-fsq.json`);
  if (existsSync(lines)) {
    const metaPath = dataPath(`${area}-fsq.meta.json`);
    const meta = existsSync(metaPath) ? JSON.parse(readFileSync(metaPath, "utf8")) : {};
    return {
      source: meta.source || null,
      async *places() {
        // Split on "\n" only: some addresses hold a raw carriage return or
        // Unicode line separator, which readline would treat as a line break.
        // A record split by a raw line break inside a string is joined back up.
        let rest = "", pending = "", joins = 0;
        const take = (line) => {
          const text = pending ? `${pending} ${line}` : line;
          let place = parseLine(text);
          if (place === undefined && pending) {
            // The broken piece wasn't the start of this record: drop it, keep this line.
            const alone = parseLine(line);
            if (alone !== undefined) { skipped++; pending = ""; joins = 0; return alone; }
          }
          if (place !== undefined || joins >= 4) { pending = ""; joins = 0; if (place === undefined) skipped++; return place || null; }
          pending = text; joins++;
          return null;
        };
        for await (const chunk of createReadStream(lines, { encoding: "utf8" })) {
          const parts = (rest + chunk).split("\n");
          rest = parts.pop();
          for (const line of parts) { const place = take(line); if (place) yield place; }
        }
        const last = take(rest);
        if (last) yield last;
        if (pending) skipped++;
      },
    };
  }
  if (existsSync(old)) {
    const data = JSON.parse(readFileSync(old, "utf8"));
    return { source: data.source || null, async *places() { yield* data.places; } };
  }
  return null;
}

/** One JSON Lines record (stray control characters become spaces): the place, null if blank, undefined if it doesn't parse. */
function parseLine(line) {
  const text = line.replace(/[\u0000-\u001f\u2028\u2029]/g, " ").trim();
  if (!text) return null;
  try { return JSON.parse(text); }
  catch { return undefined; }
}
let skipped = 0;
/** How many saved lines couldn't be read (shown by build-tiles.mjs). */
export const skippedLines = () => skipped;

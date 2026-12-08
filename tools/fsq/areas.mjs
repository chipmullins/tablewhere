// Areas for the Foursquare scripts, and small argument helpers.
import { join, dirname } from "node:path";
import { fileURLToPath } from "node:url";

export const AREAS = {
  // Fayette County, KY (Lexington), with a little margin.
  lexington: { south: 37.90, west: -84.66, north: 38.16, east: -84.32 },
  // The whole state (a bigger pull: expect 10+ minutes in fetch-fsq.mjs).
  kentucky: { south: 36.49, west: -89.58, north: 39.15, east: -81.96 },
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
  if (!AREAS[name]) throw new Error(`Unknown --area ${name}. Known: ${Object.keys(AREAS).join(", ")}, or use --bbox.`);
  return { name, bbox: AREAS[name] };
}

const here = dirname(fileURLToPath(import.meta.url));
/** tools/fsq/data/<file> (git ignores this folder). */
export const dataPath = (file) => join(here, "data", file);

// Cuisine labels from Foursquare OS Places (Apache 2.0), served as static
// tiles at https://tablewhere-cuisine.web.app/fsq/v1/ (refreshed monthly by
// .github/workflows/cuisine-tiles.yml), or the older copy at /fsq/v1/. Apple says only
// "Restaurant" for most places; when one of our results matches a Foursquare
// place, it gets that place's cuisine (rules in fsq-match.js).
//
// Tiles are fetched once per visit and only where the index says they exist,
// so outside the covered area this costs one small request and does nothing.
import { tilesFor, bestMatch, gridIndex, relabel, FAST_FOOD } from "./fsq-match.js?v=5";
import { chainKey, isBuiltInChain } from "./food-filters.js?v=48";

// Its own site first; then the copy on this site (until that one exists).
const BASES = ["https://tablewhere-cuisine.web.app/fsq/v1/", "/fsq/v1/"];
let BASE = BASES[0];
let index;                        // Promise<{ labels, tiles: Set } | null>
const tiles = new Map();          // key → Promise<places[]>

function fetchIndex(base) {
  return fetch(`${base}index.json`, { cache: "no-cache" })
    .then((r) => (r.ok ? r.json() : null))
    .then((data) => (data && data.v === 1 && Array.isArray(data.tiles) ? { labels: data.labels || [], tiles: new Set(data.tiles) } : null))
    .catch(() => null);
}

function loadIndex() {
  index ??= (async () => {
    for (const base of BASES) {
      const found = await fetchIndex(base);
      if (found) { BASE = base; return found; }
    }
    return null;
  })();
  return index;
}

function loadTile(key, labels) {
  if (!tiles.has(key)) {
    tiles.set(key, fetch(`${BASE}${key}.json`)
      .then((r) => (r.ok ? r.json() : { p: [] }))
      .then((data) => (data.p || []).map(([name, lat, lon, code, flags]) => ({
        name, lat, lon, label: labels[code] ?? null, fastFood: !!((flags || 0) & FAST_FOOD),
      })))
      .catch(() => { tiles.delete(key); return []; }));   // try again next time
  }
  return tiles.get(key);
}

/** The Foursquare places within about `radiusM` of a point, as a lookup (or null if none). */
export async function foursquareNear(lat, lon, radiusM) {
  const idx = await loadIndex();
  if (!idx) return null;
  const dLat = radiusM / 111_000 + 0.002;
  const dLon = dLat / Math.max(0.2, Math.cos(lat * Math.PI / 180));
  const keys = tilesFor(lat - dLat, lon - dLon, lat + dLat, lon + dLon).filter((k) => idx.tiles.has(k));
  if (!keys.length) return null;
  const places = (await Promise.all(keys.map((k) => loadTile(k, idx.labels)))).flat();
  return places.length ? gridIndex(places) : null;
}

/**
 * Restaurant names to check a misspelling against (name-search.js `respell`):
 * the ones around a point first, then the chains.
 */
export async function namesNear(lat, lon, radiusM) {
  const [lookup] = await Promise.all([foursquareNear(lat, lon, radiusM), loadChains()]);
  return [...new Set(lookup ? lookup.names : [])].sort().concat([...chainNames].sort());
}

/** Relabels `places` ({ name, latitude, longitude, category }) in place. Returns how many changed. */
export function applyFoursquare(places, lookup) {
  if (!lookup) return 0;
  let changed = 0;
  for (const place of places) {
    const apple = { name: place.name, lat: place.latitude, lon: place.longitude };
    const match = bestMatch(apple, lookup.near(apple.lat, apple.lon));
    const label = relabel(place, match && match.place);
    if (label) { place.category = label; changed++; }
  }
  return changed;
}

// "Local spots only": names at 10+ US places that share their own website
// (chains.json, built with the tiles), plus the big chains built into
// food-filters.js, so it works even when that file can't load. Same rules
// as Chains in the apps.
let chainNames = new Set();
let chainsLoad;

/** Fetches the chain list once per visit (resolves either way). */
export function loadChains() {
  chainsLoad ??= (async () => {
    for (const base of BASES) {
      try {
        const r = await fetch(`${base}chains.json`, { cache: "no-cache" });
        const data = r.ok ? await r.json() : null;
        if (data?.v === 1 && Array.isArray(data.names) && data.names.length) {
          chainNames = new Set(data.names.map((n) => chainKey(n)).filter((n) => n.length >= 3));
          return;
        }
      } catch { /* try the next copy */ }
    }
    chainsLoad = undefined;  // offline: try again next time
  })();
  return chainsLoad;
}

/** A chain: a built-in one, or a listed name alone or followed by more words. */
export function isChain(name, list = chainNames) {
  if (isBuiltInChain(name)) return true;
  if (!list.size) return false;
  const words = chainKey(name).split(" ").filter(Boolean);
  for (let count = words.length; count >= 1; count--) {
    const prefix = words.slice(0, count).join(" ");
    // One short word ("pho", "taco") is too general to call a prefix a chain.
    if (count < words.length && prefix.length < 4) break;
    if (list.has(prefix)) return true;
  }
  return false;
}

// Cuisine labels from Foursquare OS Places (Apache 2.0), served as static
// tiles at https://tablewhere-cuisine.web.app/fsq/v1/ (refreshed monthly by
// .github/workflows/cuisine-tiles.yml), or the older copy at /fsq/v1/. Apple says only
// "Restaurant" for most places; when one of our results matches a Foursquare
// place, it gets that place's cuisine (rules in fsq-match.js).
//
// Tiles are fetched once per visit and only where the index says they exist,
// so outside the covered area this costs one small request and does nothing.
import { tilesFor, bestMatch, gridIndex, relabel, FAST_FOOD } from "./fsq-match.js?v=2";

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

// Apple's own place card (MapKit JS PlaceDetail): real hours, ratings and
// photos, free. The page can show this data but can't read it.
//
// Plans keep only a name and coordinates, so we find the Apple place with one
// search by name around that spot and keep the closest result whose name
// matches. Same rules as PlaceNameMatch.swift (iOS) and mapkit.html (Android).

/** Results farther than this from our coordinate aren't the same place. */
export const MAX_METERS = 150;

/** Lowercased, no accents or punctuation, "&" as "and", no leading "the". */
export function normalizeName(name) {
  const words = String(name || "")
    .normalize("NFD").replace(/[̀-ͯ]/g, "")
    .toLowerCase()
    .replace(/&/g, " and ")
    .replace(/['’]/g, "")
    .split(/[^\p{L}\p{N}]+/u)
    .filter(Boolean);
  if (words[0] === "the" && words.length > 1) words.shift();
  return words.join(" ");
}

/** "McDonald's" = "McDonalds"; "Sora Ramen" = "Sora Ramen - Hamburg"; "Taco" ≠ "Taco Bell". */
export function sameName(a, b) {
  const x = normalizeName(a), y = normalizeName(b);
  if (!x || !y) return false;
  if (x === y) return true;
  const [short, long] = x.length <= y.length ? [x, y] : [y, x];
  return short.length >= 5 && long.startsWith(short + " ");
}

function meters(a, b) {
  const R = 6371000, toR = Math.PI / 180;
  const dLat = (b.lat - a.lat) * toR, dLon = (b.lon - a.lon) * toR;
  const h = Math.sin(dLat / 2) ** 2 + Math.cos(a.lat * toR) * Math.cos(b.lat * toR) * Math.sin(dLon / 2) ** 2;
  return 2 * R * Math.asin(Math.sqrt(h));
}

/** The closest matching Apple result with a Place ID, or null. */
export function pickApplePlace(results, place) {
  const here = { lat: Number(place.latitude), lon: Number(place.longitude) };
  let best = null, bestMeters = Infinity;
  for (const r of results || []) {
    if (!r || !r.id || !r.coordinate || !sameName(r.name, place.name)) continue;
    const m = meters(here, { lat: r.coordinate.latitude, lon: r.coordinate.longitude });
    if (m <= MAX_METERS && m < bestMeters) { best = r; bestMeters = m; }
  }
  return best;
}

const found = new Map();   // our place id → Apple place (or null), for this visit

/**
 * Finds `place` ({ id, name, latitude, longitude }) in Apple Maps. Resolves to
 * a mapkit.Place or null; rejects if the search itself failed (try again later).
 * One MapKit JS call per place per visit.
 */
export function findApplePlace(mk, place) {
  const key = place.id || `${place.name}|${place.latitude}|${place.longitude}`;
  if (found.has(key)) return Promise.resolve(found.get(key));
  return new Promise((resolve, reject) => {
    const center = new mk.Coordinate(Number(place.latitude), Number(place.longitude));
    const region = new mk.CoordinateRegion(center, new mk.CoordinateSpan(0.008, 0.01));
    const search = new mk.Search({ region, includePointsOfInterest: true, includeAddresses: false, includeQueries: false });
    search.search(place.name, (error, data) => {
      if (error) return reject(error);
      const hit = pickApplePlace(data?.places, place);
      found.set(key, hit);
      resolve(hit);
    }, { region });
  });
}

/** PlaceDetail lives in a library the page doesn't load up front. */
export async function ensurePlaceDetail(mk) {
  if (typeof mk.PlaceDetail === "function") return true;
  if (typeof mk.load !== "function") return false;
  try { await mk.load(["full-map", "services"]); } catch { return false; }
  return typeof mk.PlaceDetail === "function";
}

/**
 * Shows Apple's card for `applePlace` inside `parent`. Returns the PlaceDetail
 * (call destroy() when closing). displaysMap: the card covers our map, and
 * Apple asks for one when the place isn't already on screen in a map.
 */
export function showPlaceDetail(mk, parent, applePlace, { dark = true } = {}) {
  const schemes = mk.PlaceDetail.ColorSchemes || {};
  return new mk.PlaceDetail(parent, applePlace, {
    displaysMap: true,
    colorScheme: (dark ? schemes.Dark : schemes.Light) ?? undefined,
  });
}

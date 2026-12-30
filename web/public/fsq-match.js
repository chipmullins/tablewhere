// Matching our Apple results to Foursquare places, and the cuisine tiles
// format. Used by the web page (fsq-labels.js) and by tools/fsq (the
// match-rate test and the tile builder). Ported to Swift (PickerCore
// CuisineMatch) and Kotlin (core CuisineMatch); keep the three in step.
import { sameName, normalizeName } from "./place-card.js?v=1";
import { isFastFood, isKnownChain, guessCuisine } from "./food-filters.js?v=47";

/** Exact or prefix name matches count up to this far apart. */
export const NAME_METERS = 150;
/** Looser "most of the words match" names must be this close. */
export const FUZZY_METERS = 60;

export function meters(a, b) {
  const R = 6371000, toR = Math.PI / 180;
  const dLat = (b.lat - a.lat) * toR, dLon = (b.lon - a.lon) * toR;
  const h = Math.sin(dLat / 2) ** 2 + Math.cos(a.lat * toR) * Math.cos(b.lat * toR) * Math.sin(dLon / 2) ** 2;
  return 2 * R * Math.asin(Math.sqrt(h));
}

// Words that say what kind of place it is, not which one it is.
const FILLER = new Set(["restaurant", "restaurants", "grill", "bar", "and", "cafe", "kitchen", "eatery",
  "co", "company", "inc", "llc", "lexington", "ky", "of", "at", "on", "express"]);

function words(name) {
  return normalizeName(name).split(" ").filter((w) => w && !FILLER.has(w));
}

/** Share of the shorter name's meaningful words found in the other name (0…1). */
export function wordOverlap(a, b) {
  const x = words(a), y = new Set(words(b));
  const shorter = x.length <= y.size ? x : [...y];
  const other = x.length <= y.size ? y : new Set(x);
  if (!shorter.length) return 0;
  return shorter.filter((w) => other.has(w)).length / shorter.length;
}

/**
 * How strongly two names say "same place": "name" (same or whole-word prefix,
 * the place-card rules), "fuzzy" (most meaningful words shared), or null.
 */
export function nameStrength(a, b) {
  if (sameName(a, b)) return "name";
  const x = words(a), y = words(b);
  if (x.length && y.length && x.join(" ") === y.join(" ")) return "name";  // "Joe's Grill" = "Joe's"
  // Two or more words, so "Joe's Pizza" isn't "Joe's Grill".
  if (wordOverlap(a, b) >= 0.67 && Math.min(x.length, y.length) >= 2) return "fuzzy";
  return null;
}

/**
 * The Foursquare place that is this Apple place, or null.
 * apple: { name, lat, lon }; candidates: [{ name, lat, lon, ... }].
 * Strong name matches win over fuzzy ones; then the closest.
 */
export function bestMatch(apple, candidates) {
  let best = null, bestRank = Infinity;
  for (const c of candidates) {
    const strength = nameStrength(apple.name, c.name);
    if (!strength) continue;
    const m = meters(apple, c);
    if (m > (strength === "name" ? NAME_METERS : FUZZY_METERS)) continue;
    const rank = (strength === "name" ? 0 : 1_000_000) + m;
    if (rank < bestRank) { best = { place: c, meters: Math.round(m), strength }; bestRank = rank; }
  }
  return best;
}

/** A simple grid so matching 10,000 places doesn't compare every pair. */
export function gridIndex(places, cellDegrees = 0.005) {
  const cells = new Map();
  const key = (lat, lon) => `${Math.floor(lat / cellDegrees)}:${Math.floor(lon / cellDegrees)}`;
  for (const p of places) {
    const k = key(p.lat, p.lon);
    if (!cells.has(k)) cells.set(k, []);
    cells.get(k).push(p);
  }
  return {
    /** Every place's name, for checking a misspelling (name-search.js). */
    get names() { return places.map((p) => p.name); },
    near(lat, lon) {
      const r = Math.floor(lat / cellDegrees), c = Math.floor(lon / cellDegrees);
      const out = [];
      for (let dr = -1; dr <= 1; dr++) for (let dc = -1; dc <= 1; dc++) out.push(...(cells.get(`${r + dr}:${c + dc}`) || []));
      return out;
    },
  };
}

// ---------------------------------------------------------------- Tiles
// Tile file: { v: 1, p: [[name, lat, lon, labelCode, flags], ...] }
//   labelCode: index into index.json's labels, or -1 for none.
//   flags: FAST_FOOD = Foursquare files it as fast food.
// index.json: { v: 1, release, built, labels: LABELS, tiles: ["380_-846", ...] }

/** Label codes. Append only: apps map codes through index.json's labels. */
export const LABELS = ["Hot dogs", "Buffet", "Korean", "Ramen", "Japanese", "Vietnamese", "Thai", "Indian",
  "Chinese", "Mexican", "Latin", "Pizza", "Italian", "Burgers", "BBQ", "Steakhouse", "Seafood", "Chicken",
  "Sandwiches", "Mediterranean", "Breakfast", "Dessert", "Bakery", "Café", "Fast food"];

export const FAST_FOOD = 1;

/** Tiles are 0.1° squares named by their south-west corner in tenths: "380_-846". */
export function tileKey(lat, lon) {
  return `${Math.floor(lat * 10)}_${Math.floor(lon * 10)}`;
}

/** Every tile key touching a box. */
export function tilesFor(south, west, north, east) {
  const keys = [];
  for (let a = Math.floor(south * 10); a <= Math.floor(north * 10); a++) {
    for (let o = Math.floor(west * 10); o <= Math.floor(east * 10); o++) keys.push(`${a}_${o}`);
  }
  return keys;
}

// ---------------------------------------------------------------- Relabel
/** Labels Foursquare never replaces: Apple's own categories and diets. */
export const KEEP = new Set(["Café", "Bakery", "Brewery", "Winery", "Bar", "Market", "Vegetarian", "Vegan", "Gluten-free"]);
/** Name labels that describe the format, not the food. */
const FORMAT = new Set(["Fast food", "Buffet"]);

/**
 * The label a search result should show once matched to a Foursquare place
 * ({ label, fastFood }), or null to keep its own.
 * Kept: Apple's own category (café, bakery…), a diet, and a cuisine the name
 * itself gives ("Taqueria" → Mexican). Everything else is a guess and
 * Foursquare wins: "Restaurant", "Fast food", "Buffet", and labels from the
 * app's word searches (Apple returns an Italian place for "chicken").
 * Foursquare's fast-food places become "Fast food" so "No fast food" leaves
 * them out, unless the chain list already catches the name (Taco Bell is Mexican).
 */
export function relabel(place, match) {
  if (!match || KEEP.has(place.category)) return null;
  const fromName = guessCuisine(place.name || "");
  if (fromName && fromName === place.category && !FORMAT.has(fromName)) return null;
  // A local place whose own name says "fast food" stays fast food; chains keep their cuisine.
  if (isFastFood(place.name) && !isKnownChain(place.name)) return place.category === "Fast food" ? null : "Fast food";
  const wanted = match.fastFood && !isFastFood(place.name) ? "Fast food"
    : match.label || (match.fastFood ? "Fast food" : null);
  return wanted && wanted !== place.category ? wanted : null;
}

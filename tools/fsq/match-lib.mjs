// Shared rules for matching Apple Maps places to Foursquare OS Places and for
// turning a Foursquare category into one of the app's existing cuisine labels.
// Used by match.mjs (the Lexington match-rate test) and, later, by the tile
// builder. Pure functions only; tested by test.mjs.
import { sameName, normalizeName } from "../../web/public/place-card.js";
import { guessCuisine } from "../../web/public/food-filters.js";

export { normalizeName };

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
    near(lat, lon) {
      const r = Math.floor(lat / cellDegrees), c = Math.floor(lon / cellDegrees);
      const out = [];
      for (let dr = -1; dr <= 1; dr++) for (let dc = -1; dc <= 1; dc++) out.push(...(cells.get(`${r + dr}:${c + dc}`) || []));
      return out;
    },
  };
}

// Foursquare names the existing cuisine rules don't catch. Checked before them,
// on each level of the category path from most specific up.
const FSQ_EXTRA = [
  ["Fast food", ["fast food restaurant"]],
  ["Mediterranean", ["middle eastern restaurant", "turkish restaurant", "persian restaurant", "israeli restaurant",
    "afghan restaurant", "moroccan restaurant", "kebab restaurant"]],
  ["Indian", ["pakistani restaurant", "bangladeshi restaurant", "sri lankan restaurant"]],
  ["Latin", ["south american restaurant", "central american restaurant", "brazilian restaurant", "argentinian restaurant"]],
  ["Dessert", ["dessert shop", "frozen yogurt shop", "ice cream parlor", "cupcake shop", "pie shop"]],
  ["Bakery", ["bagel shop", "donut shop"]],
  ["Café", ["coffee shop", "café", "cafe", "tea room"]],
  ["Chicken", ["fried chicken joint", "wings joint"]],
  ["Hot dogs", ["hot dog joint"]],
  ["Sandwiches", ["sandwich spot", "deli"]],
  ["Breakfast", ["breakfast spot", "diner", "pancake house"]],
];

/** Generic levels that say nothing about the food ("Restaurant", "Asian Restaurant"). */
const GENERIC = new Set(["dining and drinking", "restaurant", "asian restaurant", "american restaurant",
  "new american restaurant", "food court", "food truck", "comfort food restaurant", "southern food restaurant",
  "european restaurant", "bar", "pub", "fusion restaurant", "vegan and vegetarian restaurant"]);

/**
 * One of the app's cuisine labels for a Foursquare category path such as
 * "Dining and Drinking > Restaurant > Asian Restaurant > Japanese Restaurant > Ramen Restaurant",
 * or null when it says nothing useful (the place stays "Restaurant").
 */
export function labelForCategory(path) {
  const levels = String(path || "").split(">").map((s) => s.trim()).filter(Boolean).reverse();
  for (const level of levels) {
    const lower = level.toLowerCase();
    if (GENERIC.has(lower)) continue;
    for (const [label, names] of FSQ_EXTRA) if (names.includes(lower)) return label;
    // The app's own name rules know "Ramen", "Sushi", "Pizzeria", "Burger", "BBQ"…
    const guess = guessCuisine(level.replace(/\b(Restaurant|Joint|Place|Spot|Shop)\b/g, " "));
    if (guess && guess !== "Fast food") return guess;
  }
  return null;
}

/** Foursquare files it as fast food, whatever cuisine it also has. */
export function isFastFoodCategory(categoryPaths) {
  return (categoryPaths || []).some((p) => /(^|>)\s*Fast Food Restaurant\s*($|>)/i.test(p));
}

/** The most useful label across a place's categories (most specific path first). */
export function labelForPlace(categoryPaths) {
  const sorted = [...(categoryPaths || [])].sort((a, b) => b.split(">").length - a.split(">").length);
  let fallback = null;
  for (const path of sorted) {
    const label = labelForCategory(path);
    // A cuisine beats "Fast food" (the tile's fast-food flag keeps that signal).
    if (label && label !== "Fast food") return label;
    fallback ??= label;
  }
  return fallback;
}

/**
 * The label a place shows. Order (from the Lexington test, Dec 7): Apple's
 * own category when it says something (Cafe, Bakery), then the name rules
 * (they won the disagreements 7 to 4, and the 4 were name-rule bugs since
 * fixed), then the Foursquare label to fill the gap. A "Fast food" or
 * "Buffet" name label gives way to a Foursquare cuisine (a taco chain is
 * Mexican), matching the app's rule that cuisine beats "fast food".
 */
const FORMAT_LABELS = new Set(["Fast food", "Buffet"]);
export function pickLabel({ appleCategory, nameLabel, fsqLabel }) {
  if (appleCategory === "Cafe") return "Café";
  if (appleCategory === "Bakery") return "Bakery";
  // "Fast food" and "Buffet" describe the format, not the food, so a
  // Foursquare cuisine beats them ("Golden Buffet" → Chinese).
  if (nameLabel && !(FORMAT_LABELS.has(nameLabel) && fsqLabel)) return nameLabel;
  return fsqLabel || nameLabel || null;
}

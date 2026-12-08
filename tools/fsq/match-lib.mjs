// Shared rules for matching Apple Maps places to Foursquare OS Places and for
// turning a Foursquare category into one of the app's existing cuisine labels.
// Used by match.mjs (the Lexington match-rate test) and, later, by the tile
// builder. Pure functions only; tested by test.mjs.
import { guessCuisine } from "../../web/public/food-filters.js";
import { normalizeName } from "../../web/public/place-card.js";

// The matching rules live with the web page, which uses them too.
export { NAME_METERS, FUZZY_METERS, meters, wordOverlap, nameStrength, bestMatch, gridIndex }
  from "../../web/public/fsq-match.js";
export { normalizeName };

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

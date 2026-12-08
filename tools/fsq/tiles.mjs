// The tile format, shared by build-tiles.mjs and the apps' readers
// (web/public/fsq-labels.js, and the Swift and Kotlin ports).
//
// Tile file: { v: 1, p: [[name, lat, lon, labelCode, flags], ...] }
//   labelCode: index into LABELS, or -1 for none.
//   flags: bit 1 (FAST_FOOD) = Foursquare files it as fast food, so
//   "No fast food" leaves it out even when it shows a cuisine.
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

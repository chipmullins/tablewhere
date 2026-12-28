// node tools/fsq/test.mjs — checks the matching and category rules.
import assert from "node:assert/strict";
import { bestMatch, nameStrength, labelForCategory, labelForPlace, gridIndex } from "./match-lib.mjs";

const D = "Dining and Drinking > Restaurant";
const labels = {
  [`${D} > Asian Restaurant > Japanese Restaurant > Ramen Restaurant`]: "Ramen",
  [`${D} > Asian Restaurant > Japanese Restaurant > Sushi Restaurant`]: "Japanese",
  [`${D} > Asian Restaurant > Korean Restaurant > Korean BBQ Restaurant`]: "Korean",
  [`${D} > Pizzeria`]: "Pizza",
  [`${D} > Burger Joint`]: "Burgers",
  [`${D} > BBQ Joint`]: "BBQ",
  [`${D} > Mexican Restaurant > Taco Restaurant`]: "Mexican",
  [`${D} > Mexican Restaurant > Tex-Mex Restaurant`]: "Mexican",
  [`${D} > Mediterranean Restaurant > Greek Restaurant`]: "Mediterranean",
  [`${D} > Middle Eastern Restaurant`]: "Mediterranean",
  [`${D} > Fast Food Restaurant`]: "Fast food",
  [`${D} > Fried Chicken Joint`]: "Chicken",
  [`${D} > Steakhouse`]: "Steakhouse",
  [`${D} > Seafood Restaurant`]: "Seafood",
  [`${D} > Breakfast Spot`]: "Breakfast",
  [`${D} > Sandwich Spot`]: "Sandwiches",
  [`${D} > Asian Restaurant > Thai Restaurant`]: "Thai",
  ["Dining and Drinking > Cafe, Coffee, and Tea House > Coffee Shop"]: "Café",
  ["Dining and Drinking > Dessert Shop > Ice Cream Parlor"]: "Dessert",
  ["Dining and Drinking > Bakery"]: "Bakery",
  [`${D} > American Restaurant`]: null,
  [`${D} > Asian Restaurant`]: null,
  [D]: null,
  ["Dining and Drinking > Bar > Sports Bar"]: null,
};
for (const [path, want] of Object.entries(labels)) assert.equal(labelForCategory(path), want, path);
assert.equal(labelForPlace([`${D} > American Restaurant`, `${D} > Burger Joint`]), "Burgers");
assert.equal(labelForPlace([`${D} > Fast Food Restaurant`, `${D} > Burger Joint`]), "Burgers");
assert.equal(labelForPlace([`${D} > Fast Food Restaurant`]), "Fast food");

assert.equal(nameStrength("McDonald's", "McDonalds"), "name");
assert.equal(nameStrength("Joe's Grill", "Joe's"), "name");
assert.equal(nameStrength("Chick-fil-A", "Chick-fil-A Hamburg Pavilion"), "name");
assert.equal(nameStrength("Sav's Grill & West African Cuisine", "Sav's West African Grill"), "fuzzy");
assert.equal(nameStrength("Five Guys", "Five Below"), null);
assert.equal(nameStrength("Taco Bell", "Taco Tico"), null);
assert.equal(nameStrength("Joe's Pizza", "Joe's Grill"), null);

const at = { lat: 38.04, lon: -84.5 };
const off = (m) => ({ lat: at.lat + m / 111_320, lon: at.lon });
const fsq = [
  { id: "a", name: "Sora Ramen", ...off(40) },
  { id: "b", name: "Sora Ramen", ...off(400) },
  { id: "c", name: "Sorakaze", ...off(5) },
  { id: "d", name: "Sora Ramen Noodle Bar", ...off(10) },
];
assert.equal(bestMatch({ name: "Sora Ramen", ...at }, fsq).place.id, "d", "closest strong match");
assert.equal(bestMatch({ name: "Kizuna Sushi", ...at }, fsq), null);
assert.equal(bestMatch({ name: "Sav's West African Grill", ...at },
  [{ id: "x", name: "Sav's Grill & West African Cuisine", ...off(100) }]), null, "fuzzy needs ≤60 m");
const grid = gridIndex(fsq);
assert.equal(grid.near(at.lat, at.lon).length, 4);

console.log("fsq rules: all checks pass");

import { pickLabel } from "./match-lib.mjs";
assert.equal(pickLabel({ appleCategory: "Restaurant", nameLabel: "Mexican", fsqLabel: "Latin" }), "Mexican");
assert.equal(pickLabel({ appleCategory: "Restaurant", nameLabel: null, fsqLabel: "Indian" }), "Indian");
assert.equal(pickLabel({ appleCategory: "Restaurant", nameLabel: "Fast food", fsqLabel: "Chicken" }), "Chicken");
assert.equal(pickLabel({ appleCategory: "Cafe", nameLabel: null, fsqLabel: "Breakfast" }), "Café");
assert.equal(pickLabel({ appleCategory: "Restaurant", nameLabel: "Buffet", fsqLabel: "Chinese" }), "Chinese");
assert.equal(pickLabel({ appleCategory: "Restaurant", nameLabel: "Buffet", fsqLabel: null }), "Buffet");
assert.equal(pickLabel({ appleCategory: null, nameLabel: null, fsqLabel: null }), null);
console.log("label order: all checks pass");

import { tileKey, tilesFor, LABELS } from "./tiles.mjs";
assert.equal(tileKey(38.04, -84.5), "380_-845");
assert.equal(tileKey(38.04, -84.51), "380_-846");
assert.deepEqual(tilesFor(38.01, -84.52, 38.12, -84.49), ["380_-846", "380_-845", "381_-846", "381_-845"]);
for (const path of Object.keys(labels)) { const l = labelForCategory(path); if (l) assert.ok(LABELS.includes(l), l); }
import { isFastFoodCategory } from "./match-lib.mjs";
assert.ok(isFastFoodCategory(["Dining and Drinking > Restaurant > Fast Food Restaurant", "Dining and Drinking > Restaurant > Burger Joint"]));
assert.ok(!isFastFoodCategory(["Dining and Drinking > Restaurant > Burger Joint"]));
console.log("tiles: all checks pass");

import { relabel } from "../../web/public/fsq-match.js";
assert.equal(relabel({ name: "Bella Notte", category: "Restaurant" }, { label: "Italian", fastFood: false }), "Italian");
assert.equal(relabel({ name: "Bella Pizza", category: "Pizza" }, { label: "Italian", fastFood: false }), null, "a name label stays");
assert.equal(relabel({ name: "Golden Buffet", category: "Buffet" }, { label: "Chinese", fastFood: false }), "Chinese");
assert.equal(relabel({ name: "Local Burger Hut", category: "Restaurant" }, { label: "Burgers", fastFood: true }), "Fast food", "filter must catch it");
assert.equal(relabel({ name: "Taco Bell", category: "Fast food" }, { label: "Mexican", fastFood: true }), "Mexican", "chain list catches it");
assert.equal(relabel({ name: "Plain", category: "Restaurant" }, { label: null, fastFood: false }), null);
assert.equal(relabel({ name: "Plain", category: "Restaurant" }, null), null);
assert.equal(relabel({ name: "Bella Notte", category: "Chicken" }, { label: "Italian", fastFood: false }), "Italian", "word-search guess loses");
assert.equal(relabel({ name: "Goodfellas Pizzeria", category: "Pizza" }, { label: "Italian", fastFood: false }), null, "the name says pizza");
assert.equal(relabel({ name: "Blue Door", category: "Café" }, { label: "Breakfast", fastFood: false }), null, "Apple's café stays");
assert.equal(relabel({ name: "Plain", category: "Vegan" }, { label: "Thai", fastFood: false }), null, "diet stays");
console.log("relabel: all checks pass");

// Chains ("Local spots only"): 10+ places sharing their own website.
import { ChainCounter, siteOf } from "./chains.mjs";
assert.equal(siteOf("https://www.olivegarden.com/locations/ky/lexington"), "olivegarden.com");
assert.equal(siteOf("locations.olivegarden.com"), "olivegarden.com");
assert.equal(siteOf("http://www.pizzahut.co.uk/"), "pizzahut.co.uk");
assert.equal(siteOf("https://www.facebook.com/ChinaGardenKY"), null);
assert.equal(siteOf("https://china-garden.toasttab.com"), null);
assert.equal(siteOf(""), null);
assert.equal(siteOf(undefined), null);
{
  const c = new ChainCounter();
  // A chain: 12 places, most on its own site, a few with none or a Facebook page.
  for (let i = 0; i < 12; i++) c.add("Olive Garden", i < 9 ? `https://www.olivegarden.com/l/${i}` : i === 9 ? "https://facebook.com/og" : null);
  // Same name, unrelated restaurants: each its own site or none.
  for (let i = 0; i < 30; i++) c.add("China Garden", i % 3 ? `https://chinagarden${i}.com` : null);
  // Too few places to be a chain.
  for (let i = 0; i < 4; i++) c.add("Ramsey's Diner", "https://ramseysdiners.com");
  // A chain with no websites in the data: not enough to say.
  for (let i = 0; i < 15; i++) c.add("Mystery Burger", null);
  // Names are compared like the apps compare them.
  for (let i = 0; i < 10; i++) c.add(i % 2 ? "Chuy's" : "CHUYS", "https://www.chuys.com");
  assert.deepEqual(c.chains(), ["chuys", "olive garden"]);
}
console.log("chains ok");

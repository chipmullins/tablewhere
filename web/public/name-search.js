// The search box's own rules, on top of Apple's results: the name you typed
// comes first, and a misspelling gets a second try with the right spelling.
// Ported to Swift (PickerCore NameSearch) and Kotlin (core NameSearch); keep
// the three in step.
import { normalizeName } from "./place-card.js?v=1";

/** Foods and kinds of place people search for, and get misspelled ("resturant"). */
const FOODS = `taco tacos burrito burritos quesadilla pizza burger burgers sushi ramen noodle noodles dumplings
  thai chinese mexican italian indian japanese korean vietnamese greek mediterranean american cuban peruvian
  seafood steak steaks steakhouse chicken wings barbecue breakfast brunch lunch dinner bakery donut donuts
  doughnut doughnuts bagel bagels coffee dessert desserts sandwich sandwiches salad salads buffet diner brewery
  winery vegan vegetarian falafel shawarma kebab hibachi pasta spaghetti pancakes waffles lobster oysters
  smoothie smoothies gelato restaurant restaurants`.split(/\s+/);
/** Other words that describe what you want rather than name a place. */
const OTHER = `food foods place places eat eats best good great top new near nearby me my in the and a to for with
  open now late night fast quick cheap fancy local spicy healthy family kid kids friendly date romantic outdoor
  patio rooftop seating live music bar bars pub grill deli sub subs cafe tea boba beer wine cocktail cocktails
  drink drinks juice ice cream hot dog dogs fish crab shrimp poke bbq pho gyro gyros curry soup chili crepe
  crepes pita tapas dim sum wok halal kosher gluten free latin southern soul cajun texmex tex mex bowl bowls
  rice egg eggs wing pie pies cake cakes dine dining takeout delivery drive thru`.split(/\s+/);
const FOOD_SET = new Set(FOODS);
const CRAVING = new Set([...FOODS, ...OTHER]);
/** Words that don't help find a name ("malones restaurant near me"). */
const EXTRA = new Set(["restaurant", "restaurants", "near", "nearby", "me"]);

const words = (text) => normalizeName(text).split(" ").filter(Boolean);
function nameWords(query) {
  const all = words(query), kept = all.filter((w) => !EXTRA.has(w));
  return kept.length ? kept : all;
}

/** "tacos", "late night pizza": a craving, not a place's name. Those stay nearest first. */
export function isCraving(query) {
  const w = words(query);
  return w.length > 0 && w.every((x) => CRAVING.has(x));
}

/** The name has what was typed: "pf chang" → "P.F. Chang's", "cane" → "Raising Cane's". */
export function nameMatches(name, query) {
  const q = nameWords(query), n = words(name);
  if (!q.length || !n.length) return false;
  const typed = q.join("");
  if (n.some((_, i) => n.slice(i).join("").startsWith(typed))) return true;
  return q.length > 1 && q.every((x) => n.some((y) => y.startsWith(x)));
}

/** Letters that differ (a swap of two neighbors counts once), or more than `max`. */
export function edits(a, b, max) {
  if (Math.abs(a.length - b.length) > max) return max + 1;
  let before = [], last = Array.from({ length: b.length + 1 }, (_, j) => j);
  for (let i = 1; i <= a.length; i++) {
    const row = [i];
    for (let j = 1; j <= b.length; j++) {
      let d = Math.min(last[j] + 1, row[j - 1] + 1, last[j - 1] + (a[i - 1] === b[j - 1] ? 0 : 1));
      if (i > 1 && j > 1 && a[i - 1] === b[j - 2] && a[i - 2] === b[j - 1]) d = Math.min(d, before[j - 2] + 1);
      row.push(d);
    }
    before = last; last = row;
  }
  return last[b.length];
}

/** How many wrong letters still count as a misspelling: none under 4 letters, 1, then 2 from 7. */
const allowed = (typed) => (typed.length < 4 ? 0 : typed.length < 7 ? 1 : 2);

/** Two wrong letters, in a short word or with the first one wrong: a different word. */
const stretch = (typed, word, d) => d === 2 && (word.length < 8 || word[0] !== typed[0]);

/** The part of `name` that looks like a misspelled `typed`: { text, edits, start }, or null. */
function closest(name, typed) {
  const max = allowed(typed), n = words(name);
  if (!max) return null;
  let best = null;
  for (let start = 0; start < n.length; start++) {
    let joined = "";
    for (let end = start; end < n.length; end++) {
      joined += n[end];
      if (joined.length > typed.length + max) break;
      const d = edits(typed, joined, max);
      // Two wrong letters is a stretch: only in longer words with the first letter right.
      if (d > max || stretch(typed, joined, d)) continue;
      if (!best || d < best.edits) best = { text: n.slice(start, end + 1).join(" "), edits: d, start };
    }
  }
  return best;
}

/** The name is one misspelling away from what was typed. */
export function soundsLike(name, query) {
  return closest(name, nameWords(query).join("")) !== null;
}

/**
 * The name you typed first, then close spellings, then the rest; nearest
 * first within each. A craving is only ever nearest first.
 * `places` must already be nearest first.
 */
export function rankByName(places, query) {
  if (isCraving(query)) return places;
  const tiers = [[], [], []];
  for (const p of places) tiers[nameMatches(p.name, query) ? 0 : soundsLike(p.name, query) ? 1 : 2].push(p);
  return tiers.flat();
}

/** Worth looking for another spelling: nothing Apple found is what was typed. */
export function needsSpelling(places, query) {
  return !isCraving(query) && nameWords(query).join("").length >= 4
    && !places.some((p) => nameMatches(p.name, query) || soundsLike(p.name, query));
}

/**
 * What a misspelling probably meant: { query, isName }, or null.
 * `names`: restaurants around here first, then chains. Null when one of them
 * is what was typed: that's a real place, just not one Apple has here.
 */
export function respell(query, names) {
  const typed = nameWords(query).join("");
  let best = null;
  for (const name of names) {
    if (nameMatches(name, query)) return null;
    const c = closest(name, typed);
    if (c && (!best || c.edits < best.edits || (c.edits === best.edits && c.start === 0 && best.start > 0))) best = c;
  }
  // "mexcian resturant": each word fixed on its own.
  let changed = 0;
  const fixed = [];
  for (const w of words(query)) {
    if (CRAVING.has(w)) { fixed.push(w); continue; }
    const max = allowed(w);
    let word = null, off = max + 1;
    for (const f of FOODS) {
      const d = edits(w, f, max);
      if (d < off && !stretch(w, f, d)) { word = f; off = d; }
    }
    if (!word) { fixed.length = 0; break; }
    changed += off; fixed.push(word);
  }
  if (fixed.length && fixed.some((w) => FOOD_SET.has(w)) && (!best || fixed.length > 1 || changed <= best.edits)) {
    return { query: fixed.join(" "), isName: false };
  }
  return best && { query: best.text, isName: true };
}

// Web page tests (Playwright, stubbed Firebase + MapKit JS). node web/tests/run.mjs
import { loadPlaywright, serve, openPlan, test, assert, summary, seedScript } from "./harness.mjs";

const { chromium } = await loadPlaywright();
const browser = await chromium.launch();
const { server, base } = await serve();

const LEX = { lat: 38.0406, lon: -84.5037 };
const near = (dLat, dLon) => ({ lat: LEX.lat + dLat, lon: LEX.lon + dLon });
const HOUR = 3600 * 1000;

/** A plan in the fake Firestore plus MapKit results, set before the page loads. */
function setupScript({ session = {}, members = {}, places = {}, delay = {}, extra = {} } = {}) {
  const now = Date.now();
  const s = {
    title: "Friday dinner", joinCode: "K7Q4MZ", createdBy: "host", createdByName: "Chip",
    createdAt: { __ts: now }, mode: "spin", status: "open", options: [],
    area: { name: "Lexington", latitude: LEX.lat, longitude: LEX.lon },
    ...session,
  };
  const seed = { "sessions/s1": s, "sessions/s1/members/host": { id: "host", name: "Chip" } };
  for (const [id, m] of Object.entries(members)) seed[`sessions/s1/members/${id}`] = m;
  Object.assign(seed, extra);
  return `window.__seed = ${JSON.stringify(seed)};
    window.__mk = { places: ${JSON.stringify(places)}, delay: ${JSON.stringify(delay)}, calls: [] };`;
}

const P = (name, at, extra = {}) => ({ name, lat: at.lat, lon: at.lon, pointOfInterestCategory: "Restaurant", ...extra });
const basePlaces = {
  restaurant: [P("Sora Ramen", near(0.002, 0.001)), P("McDonald's", near(0.004, 0)), P("Kroger Deli", near(0.001, 0))],
  __poi: [P("Sora Ramen", near(0.002, 0.001)), P("Starbucks", near(0.003, 0.002), { pointOfInterestCategory: "Cafe" })],
  burgers: [P("Five Guys", near(0.006, 0.001))],
  pizza: [P("Goodfellas Pizzeria", near(0.008, 0.002))],
  // Same McDonald's, a few meters off: one place, typed "Fast food".
  "fast food": [P("McDonald's", near(0.0042, 0)), P("Far Away Burger", near(0.2, 0.2))],
};
const named = { "forkroad.name": "Sam" };

// ---------------------------------------------------------------------------
// #2 Web map / Nearby

await test("Nearby searches start in the background, before Add your pick", async () => {
  const { page, context, errors } = await openPlan(browser, base, { setup: setupScript({ places: basePlaces }), storage: named });
  await page.waitForSelector("#vote-step:not([hidden])");
  await page.waitForFunction(() => window.__mk.calls.length >= 5, null, { timeout: 4000 });
  const calls = await page.evaluate(() => window.__mk.calls.slice().sort());
  assert(JSON.stringify(calls) === JSON.stringify(["__poi", "burgers", "fast food", "pizza", "restaurant"]), `calls: ${calls}`);
  assert(await page.isHidden("#suggest-panel"), "panel stays closed");
  assert(!errors.length, errors.join("; "));
  await context.close();
});

await test("Panel opens with the list ready, merged and nearest first", async () => {
  const { page, context, errors } = await openPlan(browser, base, { setup: setupScript({ places: basePlaces }), storage: named });
  await page.waitForFunction(() => window.__mk.calls.length >= 5);
  await page.waitForTimeout(50);
  await page.click("#suggest-open");
  const names = await page.$$eval("#suggest-results .result:not(.skeleton) .name", (els) => els.map((e) => e.textContent));
  assert(names.join("|") === "Sora Ramen|Starbucks|McDonald's|Five Guys|Goodfellas Pizzeria", `rows: ${names.join("|")}`);
  const sub = await page.$eval("#suggest-results .result[data-id^=\"mcdonald\"] .sub", (e) => e.textContent);
  assert(sub.startsWith("Fast food"), `McDonald's typed from the fast food search: ${sub}`);
  const pizza = await page.$eval("#suggest-results .result[data-id^=\"goodfellas\"] .sub", (e) => e.textContent);
  assert(pizza.startsWith("Pizza"), `pizza label: ${pizza}`);
  assert(!names.includes("Kroger Deli"), "stores dropped");
  assert(!names.includes("Far Away Burger"), "outside the 2-mile circle dropped");
  await page.waitForFunction(() => window.__mk.map && window.__mk.annotations.length === 5);
  assert(await page.evaluate(() => window.__mk.fits) === 1, "map fit once");
  assert(!errors.length, errors.join("; "));
  await context.close();
});

await test("Foursquare tiles give a cuisine where Apple only says Restaurant", async () => {
  const bella = near(0.003, -0.001), hut = near(0.005, 0.002);
  const places = { ...basePlaces, restaurant: [...basePlaces.restaurant, P("Bella Notte", bella), P("Speedy Joe's", hut)] };
  const key = (pt) => `${Math.floor(pt.lat * 10)}_${Math.floor(pt.lon * 10)}`;
  const tiles = {};
  const add = (k, row) => { (tiles[k] ||= []).push(row); };
  add(key(bella), ["Bella Notte", bella.lat + 0.0002, bella.lon, 12, 0]);            // Italian, ~20 m off
  add(key(hut), ["Speedy Joe's", hut.lat, hut.lon, 13, 1]);                        // Burgers, fast food
  add(key(LEX), ["Sora Ramen", LEX.lat, LEX.lon, 4, 0]);                               // name says Ramen: kept
  const context = await browser.newContext({ viewport: { width: 420, height: 900 } });
  let tileRequests = 0;
  await context.route(/\/fsq\/v1\/index\.json/, (r) => r.fulfill({ contentType: "application/json",
    body: JSON.stringify({ v: 1, labels: ["Hot dogs", "Buffet", "Korean", "Ramen", "Japanese", "Vietnamese", "Thai", "Indian", "Chinese", "Mexican", "Latin", "Pizza", "Italian", "Burgers", "BBQ", "Steakhouse", "Seafood", "Chicken", "Sandwiches", "Mediterranean", "Breakfast", "Dessert", "Bakery", "Café", "Fast food"], tiles: Object.keys(tiles) }) }));
  await context.route(/\/fsq\/v1\/(-?\d+_-?\d+)\.json/, (r) => {
    tileRequests++;
    const k = r.request().url().match(/(-?\d+_-?\d+)\.json/)[1];
    r.fulfill({ contentType: "application/json", body: JSON.stringify({ v: 1, p: tiles[k] || [] }) });
  });
  const { page, errors } = await openPlan(browser, base, { context, setup: setupScript({ places }), storage: named });
  await page.waitForFunction(() => window.__mk.calls.length >= 5);
  await page.click("#suggest-open");
  const sub = (id) => page.$eval(`#suggest-results .result[data-id^="${id}"] .sub`, (e) => e.textContent);
  await page.waitForFunction(() => document.querySelector('#suggest-results .result[data-id^="bella"] .sub')?.textContent.startsWith("Italian"));
  assert((await sub("speedy")).startsWith("Fast food"), `fast-food flag: ${await sub("speedy")}`);
  assert((await sub("sora")).startsWith("Ramen"), `name label kept: ${await sub("sora")}`);
  assert((await sub("goodfellas")).startsWith("Pizza"), "unmatched keeps its label");
  assert(tileRequests >= 1 && tileRequests <= 4, `tiles fetched: ${tileRequests}`);
  assert(!errors.length, errors.join("; "));
  await context.close();
});

await test("No Foursquare tiles: nothing changes, no errors", async () => {
  const { page, context, errors } = await openPlan(browser, base, { setup: setupScript({ places: basePlaces }), storage: named });
  await page.waitForFunction(() => window.__mk.calls.length >= 5);
  await page.click("#suggest-open");
  const sub = await page.$eval('#suggest-results .result[data-id^="mcdonald"] .sub', (e) => e.textContent);
  assert(sub.startsWith("Fast food"), sub);
  assert(!errors.length, errors.join("; "));
  await context.close();
});

await test("Skeleton rows while loading, then rows as batches land; pins added once", async () => {
  const delay = { restaurant: 150, __poi: 400, burgers: 700, pizza: 700, "fast food": 700 };
  const { page, context, errors } = await openPlan(browser, base, { setup: setupScript({ places: basePlaces, delay }), storage: named });
  await page.waitForSelector("#suggest-open:not([hidden])");
  await page.click("#suggest-open");
  assert(await page.locator("#suggest-results .skeleton").count() >= 3, "skeleton while searching");
  await page.waitForFunction(() => document.querySelectorAll("#suggest-results .result:not(.skeleton)").length === 2, null, { timeout: 2000 });
  assert(await page.locator("#suggest-results .skeleton").count() > 0, "still loading: skeletons at the bottom");
  await page.waitForFunction(() => document.querySelectorAll("#suggest-results .result:not(.skeleton)").length === 5, null, { timeout: 3000 });
  assert(await page.locator("#suggest-results .skeleton").count() === 0, "skeletons gone when done");
  await page.waitForTimeout(50);
  const { removed, fits } = await page.evaluate(() => ({ removed: window.__mk.removed || 0, fits: window.__mk.fits }));
  assert(removed === 0, `pins kept as batches arrive (removed ${removed})`);
  assert(fits === 1, `fit once (${fits})`);
  assert(!errors.length, errors.join("; "));
  await context.close();
});

await test("Cached for the area: reload doesn't search again", async () => {
  const { page, context } = await openPlan(browser, base, { setup: setupScript({ places: basePlaces }), storage: named });
  await page.waitForFunction(() => window.__mk.calls.length >= 5);
  await page.waitForTimeout(100);
  await page.reload();
  await page.waitForSelector("#suggest-open:not([hidden])");
  await page.click("#suggest-open");
  await page.waitForSelector("#suggest-results .result:not(.skeleton)");
  await page.waitForTimeout(100);
  const calls = await page.evaluate(() => window.__mk.calls.length);
  assert(calls === 0, `no searches after reload (${calls})`);
  assert(await page.locator("#suggest-results .result").count() === 5, "same list from the cache");
  await context.close();
});

await test("Adding from the list works; Change my pick reopens instantly", async () => {
  const { page, context, errors } = await openPlan(browser, base, { setup: setupScript({ places: basePlaces }), storage: named });
  await page.waitForFunction(() => window.__mk.calls.length >= 5);
  await page.click("#suggest-open");
  await page.click("#suggest-results .result[data-id^=\"sora\"] button.add");
  await page.waitForSelector("#pick-confirm:not([hidden])");
  const opt = await page.evaluate(() => window.__fake.get("sessions/s1").options[0]);
  assert(opt.name === "Sora Ramen" && opt.addedBy === "Sam" && opt.id.startsWith("sora ramen|"), JSON.stringify(opt));
  const before = await page.evaluate(() => window.__mk.calls.length);
  await page.click("#pick-change");
  await page.waitForSelector("#suggest-results .result:not(.skeleton)");
  assert(await page.evaluate(() => window.__mk.calls.length) === before, "no new searches");
  const names = await page.$$eval("#suggest-results .result .name", (els) => els.map((e) => e.textContent));
  assert(!names.includes("Sora Ramen"), "the place in the wheel isn't offered again");
  assert(!errors.length, errors.join("; "));
  await context.close();
});

await test("Name search still works and clearing it brings Nearby back", async () => {
  const places = { ...basePlaces, tacos: [P("Kroger Deli", near(0.001, 0)), P("Taco Tico", near(0.01, 0))] };
  const { page, context, errors } = await openPlan(browser, base, { setup: setupScript({ places }), storage: named });
  await page.waitForFunction(() => window.__mk.calls.length >= 5);
  await page.click("#suggest-open");
  await page.fill("#suggest-input", "tacos");
  await page.press("#suggest-input", "Enter");
  await page.waitForFunction(() => document.querySelector("#suggest-list-label").textContent === "Results");
  const names = await page.$$eval("#suggest-results .result .name", (els) => els.map((e) => e.textContent));
  assert(names.join("|") === "Kroger Deli|Taco Tico", `a name search finds stores too: ${names}`);
  const sub = await page.$eval("#suggest-results .result[data-id^=\"taco tico\"] .sub", (e) => e.textContent);
  assert(sub.startsWith("Mexican"), `labeled from the name: ${sub}`);
  await page.fill("#suggest-input", "");
  await page.press("#suggest-input", "Enter");
  await page.waitForFunction(() => document.querySelector("#suggest-list-label").textContent === "Nearby");
  if (process.env.SHOTS) await page.screenshot({ path: "/tmp/shot-nearby.png", fullPage: true });
  assert(!errors.length, errors.join("; "));
  await context.close();
});

await test("Apple's food filter comes back empty: search again without it, keep food only", async () => {
  const gas = P("Shell", near(0.0015, 0), { pointOfInterestCategory: "GasStation" });
  const places = {
    restaurant: [], __poi: [], burgers: [], pizza: [], "fast food": [], joellas: [],
    "restaurant|nofilter": [P("Sora Ramen", near(0.002, 0.001)), gas],
    "__poi|nofilter": [P("Starbucks", near(0.003, 0.002), { pointOfInterestCategory: "Cafe" })],
    "joellas|nofilter": [P("Joella's Hot Chicken", near(0.01, 0), { pointOfInterestCategory: undefined }), gas,
      P("H&R Block", near(0.004, 0), { pointOfInterestCategory: undefined }),
      P("Kroger", near(0.005, 0), { pointOfInterestCategory: "FoodMarket" })],
  };
  const { page, context, errors } = await openPlan(browser, base, { setup: setupScript({ places }), storage: named });
  await page.click("#suggest-open");
  await page.waitForFunction(() => document.querySelectorAll("#suggest-results .result").length >= 2, null, { timeout: 4000 });
  let names = await page.$$eval("#suggest-results .result .name", (els) => els.map((e) => e.textContent));
  assert(names.includes("Sora Ramen") && names.includes("Starbucks") && !names.includes("Shell"), `nearby: ${names}`);
  await page.fill("#suggest-input", "joellas");
  await page.press("#suggest-input", "Enter");
  await page.waitForFunction(() => document.querySelector("#suggest-list-label").textContent === "Results");
  names = await page.$$eval("#suggest-results .result .name", (els) => els.map((e) => e.textContent));
  assert(names.join("|") === "Joella's Hot Chicken", `name search: ${names}`);
  assert(!errors.length, errors.join("; "));
  await context.close();
});

await test("Search: nearest first, every result gets a pin, the map fits the nearest", async () => {
  // Apple's order isn't distance: the closest place comes back last.
  const far = Array.from({ length: 13 }, (_, i) => P(`Wing Spot ${i + 1}`, near(0.03 + i * 0.004, 0)));
  const places = { ...basePlaces, wings: [...far, P("Wing House", near(0.001, 0))] };
  const { page, context, errors } = await openPlan(browser, base, { setup: setupScript({ places }), storage: named });
  await page.click("#suggest-open");
  await page.type("#suggest-input", "wings", { delay: 40 });   // no Enter
  await page.waitForFunction(() => document.querySelector("#suggest-list-label").textContent === "Results", null, { timeout: 4000 });
  const first = await page.$eval("#suggest-results .result .name", (e) => e.textContent);
  assert(first === "Wing House", `nearest first: ${first}`);
  await page.waitForFunction(() => (window.__mk.fitNames || []).includes("Wing House"), null, { timeout: 3000 });
  const pins = await page.evaluate(() => window.__mk.annotations.filter((a) => a.title?.startsWith("Wing")).map((a) => a.displayPriority));
  assert(pins.length === 14 && pins.every((p) => p === 1000), `all 14 pins shown: ${pins}`);
  assert(!errors.length, errors.join("; "));
  await context.close();
});

/** Opens Suggest a place, searches, and returns the result names in order. */
async function searchFor(page, query) {
  await page.click("#suggest-open");
  await page.fill("#suggest-input", query);
  await page.press("#suggest-input", "Enter");
  await page.waitForFunction(() => document.querySelector("#suggest-list-label").textContent === "Results"
    && !document.querySelector("#suggest-status").textContent.includes("Searching"));
  return page.$$eval("#suggest-results .result .name", (els) => els.map((e) => e.textContent));
}
/** A context whose Foursquare tiles hold these names around the group. */
async function withTileNames(names) {
  const context = await browser.newContext({ viewport: { width: 420, height: 900 } });
  const key = `${Math.floor(LEX.lat * 10)}_${Math.floor(LEX.lon * 10)}`;
  await context.route(/\/fsq\/v1\/index\.json/, (r) => r.fulfill({ contentType: "application/json",
    body: JSON.stringify({ v: 1, labels: ["Italian"], tiles: [key] }) }));
  await context.route(/\/fsq\/v1\/-?\d+_-?\d+\.json/, (r) => r.fulfill({ contentType: "application/json",
    body: JSON.stringify({ v: 1, p: names.map((n) => [n, LEX.lat, LEX.lon, 0, 0]) }) }));
  return context;
}

await test("Search: the name you typed comes before closer places", async () => {
  const places = { ...basePlaces, malones: [P("Steak Corner", near(0.001, 0)), P("Malone's", near(0.05, 0))] };
  const { page, context, errors } = await openPlan(browser, base, { setup: setupScript({ places }), storage: named });
  const names = await searchFor(page, "malones");
  assert(names.join() === "Malone's,Steak Corner", names.join());
  assert(!errors.length, errors.join("; "));
  await context.close();
});

await test("Search: a misspelling finds the restaurant, above what Apple guessed", async () => {
  const context = await withTileNames(["Carrabba's Italian Grill", "Sora Ramen"]);
  const places = { ...basePlaces, carabas: [P("Car Bar", near(0.001, 0))],
    carrabbas: [P("Carrabba's Italian Grill", near(0.04, 0)), P("Pasta Place", near(0.002, 0))] };
  const { page, errors } = await openPlan(browser, base, { context, setup: setupScript({ places }), storage: named });
  const names = await searchFor(page, "carabas");
  assert(names.join() === "Carrabba's Italian Grill,Car Bar", names.join());
  assert(!errors.length, errors.join("; "));
  await context.close();
});

await test("Search: a real match is never swapped for another spelling", async () => {
  const context = await withTileNames(["Tony's", "Toni's"]);
  const places = { ...basePlaces, tonis: [P("Toni's", near(0.01, 0))], tonys: [P("Tony's", near(0.001, 0))] };
  const { page, errors } = await openPlan(browser, base, { context, setup: setupScript({ places }), storage: named });
  const names = await searchFor(page, "tonis");
  assert(names.join() === "Toni's", names.join());
  assert(!(await page.evaluate(() => window.__mk.calls.includes("tonys"))), "searched another spelling");
  assert(!errors.length, errors.join("; "));
  await context.close();
});

await test("Map leaves far-off results out of the fit; the pin bubble shows the name and Add", async () => {
  const places = { ...basePlaces, "pf chang": [P("P.F. Chang's", near(0.03, 0.01)), P("P.F. Chang's", near(0.031, 0.012)), P("P.F. Chang's", near(0.9, -0.5))] };
  const { page, context, errors } = await openPlan(browser, base, { setup: setupScript({ places }), storage: named });
  await page.click("#suggest-open");
  await page.fill("#suggest-input", "pf chang");
  await page.press("#suggest-input", "Enter");
  await page.waitForFunction(() => document.querySelector("#suggest-list-label").textContent === "Results");
  await page.waitForFunction(() => (window.__mk.fitNames || []).length === 2, null, { timeout: 3000 });
  const rows = await page.$$eval("#suggest-results .result .name", (els) => els.length);
  assert(rows === 2, `the one ~60 miles away is left out: ${rows}`);
  const bubble = await page.evaluate(() => {
    const pin = window.__mk.annotations.find((a) => a.title === "P.F. Chang's");
    const el = pin.callout.calloutElementForAnnotation(pin);
    return { name: el.querySelector(".pc-name").textContent, add: el.querySelector(".pin-add").textContent };
  });
  assert(bubble.name === "P.F. Chang's" && bubble.add === "Add", JSON.stringify(bubble));
  assert(!errors.length, errors.join("; "));
  await context.close();
});

await test("Search error: Try again searches again", async () => {
  const places = { ...basePlaces, wings: "error" };
  const { page, context, errors } = await openPlan(browser, base, { setup: setupScript({ places }), storage: named });
  await page.click("#suggest-open");
  await page.fill("#suggest-input", "wings");
  await page.press("#suggest-input", "Enter");
  await page.waitForSelector("#suggest-status .status-retry", { timeout: 4000 });
  assert((await page.textContent("#suggest-status")).includes("Couldn’t search right now"), "transient message");
  await page.evaluate(() => { window.__mk.places.wings = [{ name: "Wing House", lat: 38.0406, lon: -84.5037, pointOfInterestCategory: "Restaurant" }]; });
  await page.click("#suggest-status .status-retry");
  await page.waitForFunction(() => document.querySelector("#suggest-list-label").textContent === "Results", null, { timeout: 4000 });
  assert(!errors.length, errors.join("; "));
  await context.close();
});

await test("Search quota used up: its own message, no Try again", async () => {
  const places = { ...basePlaces, wings: "limit" };
  const { page, context, errors } = await openPlan(browser, base, { setup: setupScript({ places }), storage: named });
  await page.click("#suggest-open");
  await page.fill("#suggest-input", "wings");
  await page.press("#suggest-input", "Enter");
  await page.waitForFunction(() => document.querySelector("#suggest-status").textContent.includes("limit for today"), null, { timeout: 4000 });
  assert(!(await page.$("#suggest-status .status-retry")), "no retry button");
  assert(!errors.length, errors.join("; "));
  await context.close();
});

await test("Failed Nearby: Try again searches right away", async () => {
  const places = { restaurant: "error", __poi: "error", burgers: "error", pizza: "error", "fast food": "error" };
  const { page, context } = await openPlan(browser, base, { setup: setupScript({ places }), storage: named });
  await page.waitForFunction(() => window.__mk.calls.length >= 10);
  await page.click("#suggest-open");
  await page.waitForSelector("#suggest-status .status-retry", { timeout: 4000 });
  await page.evaluate(() => { window.__mk.places.restaurant = [{ name: "Corner Grill", lat: 38.0406, lon: -84.5037, pointOfInterestCategory: "Restaurant" }]; });
  await page.click("#suggest-status .status-retry");
  await page.waitForFunction(() => [...document.querySelectorAll("#suggest-results .result .name")].some((e) => e.textContent === "Corner Grill"), null, { timeout: 4000 });
  await context.close();
});

await test("Failed Nearby isn't retried on every update", async () => {
  const places = { restaurant: "error", __poi: "error", burgers: "error", pizza: "error", "fast food": "error" };
  const { page, context } = await openPlan(browser, base, { setup: setupScript({ places }), storage: named });
  // Each of the 5 searches tries once more without Apple's category filter, then stops.
  await page.waitForFunction(() => window.__mk.calls.length >= 10);
  for (let i = 0; i < 3; i++) {
    await page.evaluate((n) => { const s = window.__fake.get("sessions/s1"); s.title = "Dinner " + n; window.__fake.set("sessions/s1", s); }, i);
    await page.waitForTimeout(150);
  }
  assert(await page.evaluate(() => window.__mk.calls.length) === 10, "no retry storm");
  await page.click("#suggest-open");
  await page.waitForFunction(() => document.querySelector("#suggest-status").textContent.includes("Couldn’t load places nearby"));
  await context.close();
});

await test("No prefetch for Surprise us or decided plans", async () => {
  const { page, context } = await openPlan(browser, base, { setup: setupScript({ places: basePlaces, session: { surprise: true, options: [{ id: "a|1.0|1.0", name: "A", category: "Restaurant", latitude: 1, longitude: 1, addedBy: "Chip" }] } }), storage: named });
  await page.waitForSelector("#vote-step:not([hidden])");
  await page.waitForTimeout(400);
  assert(await page.evaluate(() => (window.__mk?.calls || []).length) === 0, "no searches");
  await context.close();
});

// ---------------------------------------------------------------------------
// #1 Group filters

const opt = (name, at, extra = {}) => ({ id: `${name.toLowerCase()}|${at.lat}|${at.lon}`, name, category: "Restaurant",
  latitude: at.lat, longitude: at.lon, addedBy: "Chip", addedByID: "host", ...extra });

await test("Group filters: hidden from Nearby, greyed in a name search, line under the title", async () => {
  const places = { ...basePlaces, coffee: [P("Starbucks", near(0.003, 0.002), { pointOfInterestCategory: "Cafe" })],
    mcdonalds: [P("McDonald's", near(0.004, 0))] };
  const session = { groupFilters: { noFastFood: true, noCoffeeSweets: true } };
  const { page, context, errors } = await openPlan(browser, base, { setup: setupScript({ places, session }), storage: named });
  await page.waitForSelector("#filters-line:not([hidden])");
  assert((await page.textContent("#filters-line")).includes("No fast food or coffee & sweets in this group"), "line");
  await page.waitForFunction(() => window.__mk.calls.length >= 5);
  await page.click("#suggest-open");
  const names = await page.$$eval("#suggest-results .result .name", (els) => els.map((e) => e.textContent));
  assert(names.join("|") === "Sora Ramen|Goodfellas Pizzeria", `nearby: ${names}`);
  await page.fill("#suggest-input", "mcdonalds");
  await page.press("#suggest-input", "Enter");
  await page.waitForFunction(() => document.querySelector("#suggest-list-label").textContent === "Results");
  const row = page.locator("#suggest-results .result").first();
  assert(await row.locator("button.add").isHidden(), "greyed row can't be added");
  assert((await row.locator(".sub").textContent()) === "Not allowed in this group (no fast food)", await row.locator(".sub").textContent());
  assert(!errors.length, errors.join("; "));
  await context.close();
});

await test("Local spots only: chains from chains.json are ruled out, the line says so", async () => {
  const context = await browser.newContext({ viewport: { width: 420, height: 900 } });
  await context.route(/\/fsq\/v1\/chains\.json/, (r) => r.fulfill({ contentType: "application/json",
    body: JSON.stringify({ v: 1, names: ["olive garden"] }) }));
  const options = [opt("Sora Ramen", near(0.002, 0.001)), opt("Olive Garden Italian Restaurant", near(0.003, 0), { addedBy: "Old app", addedByID: "old" }),
    opt("Taco Bell", near(0.001, 0.003), { addedBy: "Old app", addedByID: "old" })];
  const session = { mode: "vote", options, groupFilters: { localOnly: true } };
  const { page, errors } = await openPlan(browser, base, { context, setup: setupScript({ places: basePlaces, session }), storage: named });
  await page.waitForSelector("#filters-line:not([hidden])");
  assert((await page.textContent("#filters-line")).includes("Local spots only in this group"), await page.textContent("#filters-line"));
  await page.waitForFunction(() => document.querySelectorAll("#options .ruled-out").length === 2);
  const out = await page.$$eval("#options .ruled-out", (els) => els.map((e) => e.textContent));
  assert(out.some((t) => t.includes("Olive Garden")) && out.some((t) => t.includes("Taco Bell")), out.join(" / "));
  assert(!errors.length, errors.join("; "));
  await context.close();
});

await test("Local spots only: the big chains are ruled out even when chains.json is missing", async () => {
  const context = await browser.newContext({ viewport: { width: 420, height: 900 } });
  await context.route(/\/fsq\/v1\/chains\.json/, (r) => r.fulfill({ status: 404, body: "" }));
  const old = { addedBy: "Old app", addedByID: "old" };
  const options = [opt("Sora Ramen", near(0.002, 0.001)), opt("Chili’s Grill & Bar", near(0.003, 0), old)];
  const { page, errors } = await openPlan(browser, base, { context, storage: named,
    setup: setupScript({ places: basePlaces, session: { mode: "vote", options, groupFilters: { localOnly: true } } }) });
  await page.waitForFunction(() => document.querySelectorAll("#options .ruled-out").length === 1);
  assert((await page.textContent("#options .ruled-out")).includes("Chili’s"), "Chili's is ruled out");
  assert(!errors.length, errors.join("; "));
  await context.close();
});

await test("Bars: hidden nearby unless the organizer shows them; a name search finds one", async () => {
  const bar = P("West Sixth Taproom", near(0.002, 0.002), { pointOfInterestCategory: "Nightlife" });
  const club = P("Deja Vu Gentlemen's Club", near(0.003, 0.001), { pointOfInterestCategory: "Nightlife" });
  const places = { ...basePlaces, restaurant: [...basePlaces.restaurant, bar, club], taproom: [bar], bar: [bar, club] };
  // Off: no bar nearby, but searching its name finds it (and it can be added).
  {
    const { page, context, errors } = await openPlan(browser, base, { setup: setupScript({ places }), storage: named });
    await page.waitForFunction(() => window.__mk.calls.length >= 4);
    await page.click("#suggest-open");
    await page.waitForFunction(() => document.querySelectorAll("#suggest-results .result:not(.skeleton)").length > 0);
    const names = await page.$$eval("#suggest-results .result .name", (els) => els.map((e) => e.textContent));
    assert(!names.includes("West Sixth Taproom") && !names.some((n) => n.includes("Deja Vu")), `nearby: ${names}`);
    assert(!(await page.evaluate(() => window.__mk.calls.some((c) => JSON.stringify(c).includes('"bar"')))), "no bar search when bars are off");
    await page.fill("#suggest-input", "taproom");
    await page.press("#suggest-input", "Enter");
    await page.waitForFunction(() => document.querySelector("#suggest-list-label").textContent === "Results");
    const row = page.locator("#suggest-results .result").first();
    assert((await row.locator(".name").textContent()) === "West Sixth Taproom", "found by name");
    assert((await row.locator(".sub").textContent()).startsWith("Bar ·"), await row.locator(".sub").textContent());
    assert(!(await row.locator("button.add").isDisabled()), "a bar you searched for can be added");
    assert(!errors.length, errors.join("; "));
    await context.close();
  }
  // On: the bar shows nearby (the club never does), and the line says so.
  {
    const session = { groupFilters: { bars: true } };
    const { page, context, errors } = await openPlan(browser, base, { setup: setupScript({ places, session }), storage: named });
    await page.waitForSelector("#filters-line:not([hidden])");
    assert((await page.textContent("#filters-line")).includes("Bars included in this group"), await page.textContent("#filters-line"));
    await page.waitForFunction(() => window.__mk.calls.length >= 5);
    await page.click("#suggest-open");
    await page.waitForFunction(() => [...document.querySelectorAll("#suggest-results .result .name")].some((e) => e.textContent === "West Sixth Taproom"));
    const names = await page.$$eval("#suggest-results .result .name", (els) => els.map((e) => e.textContent));
    assert(!names.some((n) => n.includes("Deja Vu")), `club left out: ${names}`);
    assert(!errors.length, errors.join("; "));
    await context.close();
  }
});

await test("Distance limit: far places hidden nearby, greyed by name, line says so", async () => {
  const far = P("Far Grill", near(0.1, 0));   // about 7 mi north
  const places = { ...basePlaces, restaurant: [...basePlaces.restaurant, far], "far grill": [far] };
  const box = { minLat: LEX.lat - 2 / 69, maxLat: LEX.lat + 2 / 69, minLon: LEX.lon - 0.04, maxLon: LEX.lon + 0.04 };
  const session = { mode: "vote", options: [opt("Sora Ramen", near(0.002, 0.001)), opt("Goodfellas Pizzeria", near(0.008, 0.002))],
    groupFilters: { maxMiles: 2, box } };
  const { page, context, errors } = await openPlan(browser, base, { setup: setupScript({ places, session }), storage: named });
  await page.waitForSelector("#filters-line:not([hidden])");
  assert((await page.textContent("#filters-line")).includes("Picks within 2 mi in this group"), await page.textContent("#filters-line"));
  await page.waitForFunction(() => window.__mk.calls.length >= 4);
  await page.click("#suggest-open");
  await page.waitForFunction(() => document.querySelectorAll("#suggest-results .result:not(.skeleton)").length > 0);
  const names = await page.$$eval("#suggest-results .result .name", (els) => els.map((e) => e.textContent));
  assert(!names.includes("Far Grill"), `nearby: ${names}`);
  await page.fill("#suggest-input", "far grill");
  await page.press("#suggest-input", "Enter");
  await page.waitForFunction(() => document.querySelector("#suggest-list-label").textContent === "Results");
  const row = page.locator("#suggest-results .result").first();
  assert(await row.locator("button.add").isHidden(), "too far: can't be added");
  assert((await row.locator(".sub").textContent()) === "Not allowed in this group (over 2 mi away)", await row.locator(".sub").textContent());
  // Places already in the vote aren't ruled out by the limit (the organizer added them).
  assert(!(await page.locator("#options .ruled-out").count()), "nothing ruled out");
  assert(!errors.length, errors.join("; "));
  await context.close();
});

await test("Group filters off by default: nothing hidden", async () => {
  const { page, context } = await openPlan(browser, base, { setup: setupScript({ places: basePlaces }), storage: named });
  await page.waitForFunction(() => window.__mk.calls.length >= 5);
  await page.click("#suggest-open");
  assert(await page.locator("#suggest-results .result").count() === 5, "all five");
  assert(await page.isHidden("#filters-line"), "no line");
  await context.close();
});

await test("Safety net: a place that breaks the filters is ruled out (vote and spin)", async () => {
  const options = [opt("Sora Ramen", near(0.002, 0.001)), opt("Wendy's", near(0.003, 0), { addedBy: "Old app", addedByID: "old" })];
  for (const mode of ["vote", "spin"]) {
    const session = { mode, options, groupFilters: { noFastFood: true } };
    const { page, context, errors } = await openPlan(browser, base, { setup: setupScript({ places: basePlaces, session }), storage: named });
    await page.waitForSelector("#options .ruled-out");
    const text = await page.textContent("#options .ruled-out");
    assert(text.includes("RULED OUT") && text.includes("group’s filters"), `${mode}: ${text}`);
    if (mode === "vote") assert(await page.locator("#options .ruled-out").isDisabled(), "can't vote for it");
    assert(!errors.length, errors.join("; "));
    await context.close();
  }
});

await test("Organizer turns a filter on after the page loaded: the add is refused", async () => {
  const { page, context } = await openPlan(browser, base, { setup: setupScript({ places: basePlaces }), storage: named });
  await page.waitForFunction(() => window.__mk.calls.length >= 5);
  await page.click("#suggest-open");
  // Sneak the filter in without telling the page (as if the snapshot hadn't landed yet).
  await page.evaluate(() => { window.__fake.docs.get("sessions/s1").groupFilters = { noFastFood: true }; });
  await page.click("#suggest-results .result[data-id^=\"mcdonald\"] button.add");
  await page.waitForFunction(() => document.querySelector("#suggest-status").textContent.includes("isn’t allowed"));
  assert((await page.evaluate(() => window.__fake.get("sessions/s1").options.length)) === 0, "not added");
  await context.close();
});

// ---------------------------------------------------------------------------
// #4 On my way (web: one-shot)

function decidedSeed(meetInMin, extra = {}) {
  const sora = opt("Sora Ramen", near(0.05, 0.05));
  return { mode: "plan", status: "decided", options: [sora], winnerID: sora.id,
    meetTime: { __ts: Date.now() + meetInMin * 60000 }, announced: true, ...extra };
}

await test("On my way: one tap shares an arrival time; the list shows it", async () => {
  const { page, context, errors } = await openPlan(browser, base, {
    setup: setupScript({ session: decidedSeed(30) }) + "window.__mk.travelSeconds = 600;",
    storage: named, geo: { latitude: LEX.lat, longitude: LEX.lon } });
  await page.waitForSelector("#omw:not([hidden])");
  assert((await page.textContent("#omw-line")) === "Nobody’s left yet", await page.textContent("#omw-line"));
  await page.click("#omw-go");
  await page.waitForFunction(() => window.__fake.get("sessions/s1/eta/web-user"));
  const e = await page.evaluate(() => window.__fake.get("sessions/s1/eta/web-user"));
  assert(e.status === "onTheWay" && e.name === "Sam" && e.userID === "web-user", JSON.stringify(e));
  assert(Math.abs(e.eta.__ts - (Date.now() + 600000)) < 15000, `eta ~10 min: ${e.eta.__ts - Date.now()}`);
  assert(typeof e.etaLabel === "string" && e.etaLabel.length > 3, "label");
  await page.waitForFunction(() => document.querySelector("#omw-line").textContent.startsWith("You ~"));
  const line = await page.textContent("#omw-line");
  assert(line.includes("Chip hasn’t left") && line.includes("you") === false, line);
  assert(await page.isHidden("#omw-go"), "button swaps for the late / here row");
  assert(!errors.length, errors.join("; "));

  await page.click("#omw [data-late='15']");
  await page.waitForFunction(() => window.__fake.get("sessions/s1/eta/web-user").status === "late");
  const late = await page.evaluate(() => window.__fake.get("sessions/s1/eta/web-user"));
  assert(late.lateMinutes === 15 && late.leftAt, JSON.stringify(late));
  await page.waitForFunction(() => document.querySelector("#omw-line").textContent.includes("You ~15 min late"));

  await page.click("#omw-here");
  await page.waitForFunction(() => window.__fake.get("sessions/s1/eta/web-user").status === "arrived");
  await page.waitForFunction(() => document.querySelector("#omw-help").textContent.includes("You’re here"));
  if (process.env.SHOTS) await page.screenshot({ path: "/tmp/shot-omw.png", fullPage: true });
  await context.close();
});

await test("On my way: others' times, and no card far from the meet time", async () => {
  const extra = { "sessions/s1/eta/alex": { userID: "alex", name: "Alex Smith", status: "onTheWay", eta: { __ts: Date.now() + 12 * 60000 } } };
  const members = { alex: { id: "alex", name: "Alex Smith" }, jo: { id: "jo", name: "Jo" } };
  const { page, context } = await openPlan(browser, base, { setup: setupScript({ session: decidedSeed(30), members, extra }), storage: named });
  await page.waitForSelector("#omw:not([hidden])");
  await page.waitForFunction(() => document.querySelector("#omw-line").textContent.startsWith("Alex ~"));
  const line = await page.textContent("#omw-line");
  // Opening an "I'll pick" plan with your name puts you in the group, so you're listed too.
  assert(/(Chip, Jo|Jo, Chip), you haven’t left|you, (Chip, Jo|Jo, Chip) haven’t left/.test(line), line);
  await context.close();
  const far = await openPlan(browser, base, { setup: setupScript({ session: decidedSeed(6 * 60) }), storage: named });
  await far.page.waitForSelector("#decided-step:not([hidden])");
  assert(await far.page.isHidden("#omw"), "hidden 6 hours out");
  await far.context.close();
});

await test("Why it was picked: votes for a vote, whose pick for a spin, none for I'll pick", async () => {
  const sora = opt("Sora Ramen", near(0.05, 0.05));
  const five = opt("Five Guys", near(0.06, 0.05), { addedBy: "Sam" });
  const reasonsOf = (page) => page.$$eval("#winner-reasons li", (lis) => lis.map((li) => li.textContent));
  const vote = (id, who, option) => ({ [`sessions/s1/votes/${id}`]: { voterID: id, voterName: who, optionID: option.id } });

  // A vote: "3 of 4 votes", the group's filters, and no "how" repeated in the line under the name.
  let r = await openPlan(browser, base, { setup: setupScript({
    session: { mode: "vote", status: "decided", options: [sora, five], winnerID: sora.id, groupFilters: { noFastFood: true } },
    extra: { ...vote("a", "Ann", sora), ...vote("b", "Bo", sora), ...vote("c", "Cy", sora), ...vote("d", "Di", five) },
  }), storage: named });
  await r.page.waitForSelector("#winner-reasons:not([hidden])");
  let got = await reasonsOf(r.page);
  assert(got.join("|") === "3 of 4 votes|Fits the group’s filters", got.join("|"));
  assert((await r.page.textContent("#winner-detail")) === "Restaurant", await r.page.textContent("#winner-detail"));
  await r.context.close();

  // Spin our picks: whose pick, and how many were on the wheel.
  r = await openPlan(browser, base, { setup: setupScript({ session: { mode: "spin", status: "decided", options: [sora, five], winnerID: five.id } }), storage: named });
  await r.page.waitForSelector("#winner-reasons:not([hidden])");
  got = await reasonsOf(r.page);
  assert(got.join("|") === "Sam’s pick|Out of 2 places", got.join("|"));
  await r.context.close();

  // Surprise us: nobody's pick, places nearby.
  r = await openPlan(browser, base, { setup: setupScript({ session: { mode: "spin", surprise: true, status: "decided", options: [sora, five], winnerID: five.id } }), storage: named });
  await r.page.waitForSelector("#winner-reasons:not([hidden])");
  got = await reasonsOf(r.page);
  assert(got.join("|") === "Out of 2 places nearby", got.join("|"));
  await r.context.close();

  // I'll pick: no reasons; the line under the name says who picked it.
  r = await openPlan(browser, base, { setup: setupScript({ session: decidedSeed(6 * 60) }), storage: named });
  await r.page.waitForSelector("#decided-step:not([hidden])");
  assert(await r.page.isHidden("#winner-reasons"), "no pills for I'll pick");
  assert((await r.page.textContent("#winner-detail")).includes("Picked by Chip"), "who picked it");
  await r.context.close();
});

await test("On my way without a name asks for it first, then shares", async () => {
  const { page, context } = await openPlan(browser, base, {
    setup: setupScript({ session: decidedSeed(20) }), geo: { latitude: LEX.lat, longitude: LEX.lon } });
  await page.waitForSelector("#omw:not([hidden])");
  await page.click("#omw-go");
  await page.waitForSelector("#name-step:not([hidden])");
  await page.fill("#name-input", "Jo");
  await page.click("#name-form button[type=submit]");
  await page.waitForFunction(() => window.__fake.get("sessions/s1/eta/web-user")?.status === "onTheWay");
  assert((await page.evaluate(() => window.__fake.get("sessions/s1/eta/web-user").name)) === "Jo", "name");
  assert(await page.evaluate(() => !!window.__fake.get("sessions/s1/members/web-user")), "joined");
  await context.close();
});

await test("Surprise us: opening the link with a name joins the group", async () => {
  const { page, context } = await openPlan(browser, base, { setup: setupScript({ session: { surprise: true } }), storage: named });
  await page.waitForFunction(() => window.__fake.get("sessions/s1/members/web-user")?.name === "Sam", null, { timeout: 4000 });
  await context.close();
});

await test("Surprise us: typing your name joins the group", async () => {
  const { page, context } = await openPlan(browser, base, { setup: setupScript({ session: { surprise: true } }) });
  await page.waitForSelector("#name-step:not([hidden])");
  await page.fill("#name-input", "Jo");
  await page.click("#name-form button[type=submit]");
  await page.waitForFunction(() => window.__fake.get("sessions/s1/members/web-user")?.name === "Jo", null, { timeout: 4000 });
  await context.close();
});

await test("Vote: just looking doesn't join (you join when you vote)", async () => {
  const { page, context } = await openPlan(browser, base, { setup: setupScript({ session: { mode: "vote" } }), storage: named });
  await page.waitForTimeout(600);
  assert(await page.evaluate(() => !window.__fake.get("sessions/s1/members/web-user")), "not joined");
  await context.close();
});

await test("On my way: everyone's here", async () => {
  const extra = { "sessions/s1/eta/host": { userID: "host", name: "Chip", status: "arrived", eta: { __ts: Date.now() } } };
  const { page, context } = await openPlan(browser, base, { setup: setupScript({ session: decidedSeed(10), extra }), storage: named });
  await page.waitForSelector("#omw:not([hidden])");
  await page.click("#omw-go").catch(() => {});
  await page.waitForFunction(() => window.__fake.get("sessions/s1/eta/web-user"));
  await page.click("#omw-here");
  await page.waitForFunction(() => document.querySelector("#omw-line").textContent.startsWith("Everyone’s here (2)"));
  await context.close();
});

// ---------------------------------------------------------------------------
// The restaurant card from the picker and the vote list

await test("Card: tap a place in Suggest a place for its card, then add it from there", async () => {
  const { page, context, errors } = await openPlan(browser, base, { setup: setupScript({ places: basePlaces }), storage: named });
  await page.waitForFunction(() => window.__mk.calls.length >= 5);
  await page.click("#suggest-open");
  await page.waitForSelector('#suggest-results .result[data-id^="sora"]');
  await page.click('#suggest-results .result[data-id^="sora"] .result-main');
  await page.waitForSelector("#place-card[open]");
  assert((await page.textContent("#place-card-title")) === "Sora Ramen", "card title");
  assert(await page.isVisible("#place-card-action"), "action shows");
  assert((await page.textContent("#place-card-action")) === "Add it to the wheel", await page.textContent("#place-card-action"));
  assert((await page.evaluate(() => window.__fake.get("sessions/s1").options.length)) === 0, "opening the card adds nothing");
  await page.click("#place-card-action");
  await page.waitForFunction(() => window.__fake.get("sessions/s1").options.length === 1);
  assert(!(await page.isVisible("#place-card")), "card closes");
  assert(!errors.length, errors.join("; "));
  await context.close();
});

await test("Card: a vote's place opens its card with Vote for this", async () => {
  const opts = [
    { id: "a", name: "Sora Ramen", category: "Ramen", latitude: LEX.lat, longitude: LEX.lon, addedBy: "Chip", addedByID: "host",
      phoneNumber: "(859) 555-0100", websiteURL: "https://sora.example" },
    { id: "b", name: "Corner Grill", category: "American", latitude: LEX.lat + 0.01, longitude: LEX.lon, addedBy: "Chip", addedByID: "host" },
  ];
  const { page, context, errors } = await openPlan(browser, base, {
    setup: setupScript({ session: { mode: "vote", options: opts }, places: basePlaces }), storage: named });
  await page.waitForSelector("#options .option-wrap");
  await page.click("#options .option-wrap:first-child .option-info");
  await page.waitForSelector("#place-card[open]");
  assert((await page.textContent("#place-card-action")) === "Vote for this", "vote action");
  await page.click("#place-card-action");
  await page.waitForFunction(() => window.__fake.get("sessions/s1/votes/web-user")?.optionID === "a");
  await page.click("#options .option-wrap:first-child .option-info");
  await page.waitForSelector("#place-card[open]");
  assert((await page.textContent("#place-card-action")) === "Take my vote back", "take back");
  await page.click("#place-card-close");
  // Tapping the row itself still votes, as before.
  await page.click("#options .option-wrap:nth-child(2) .option");
  await page.waitForFunction(() => window.__fake.get("sessions/s1/votes/web-user")?.optionID === "b");
  assert(!errors.length, errors.join("; "));
  await context.close();
});

// ---------------------------------------------------------------------------
// Order together: add, change, take back, closed, what you owe

function orderSeed({ order = {}, closesIn = 30 * 60000, mine = null, status = "open" } = {}) {
  const now = Date.now();
  const extra = {};
  if (mine) extra["sessions/s1/orders/web-user"] = mine;
  return {
    session: { title: "Lunch order", mode: "order", status,
      options: [{ id: "p1", name: "Pepper's Mexican Grill", category: "Mexican", latitude: LEX.lat, longitude: LEX.lon,
        websiteURL: "https://peppers.example", phoneNumber: "(859) 555-0100", addedBy: "Chip", addedByID: "host" }],
      closesAt: closesIn === null ? null : { __ts: now + closesIn },
      order: { stage: "collecting", kind: "pickup", venmo: "chip-m", cashApp: "chipm", ordered: {}, splitEvenly: false, ...order },
      note: "Ordering at 12:15" },
    extra,
  };
}

await test("Order: add your order, privately, and it counts you in", async () => {
  const { page, context, errors } = await openPlan(browser, base, { setup: setupScript(orderSeed()), storage: named });
  await page.waitForSelector("#order-step:not([hidden])");
  assert((await page.textContent("#od-place")) === "Pepper's Mexican Grill", "place");
  assert((await page.textContent("#od-stage-line")).startsWith("0 orders in · closes in"), await page.textContent("#od-stage-line"));
  assert((await page.textContent("#od-private")).includes("Only you and Chip"), "privacy line");
  await page.fill("#od-text", "Chicken burrito bowl, extra guac");
  await page.fill("#od-price", "13.25");
  await page.click("#od-save");
  await page.waitForFunction(() => window.__fake.get("sessions/s1/orders/web-user")?.text);
  const o = await page.evaluate(() => window.__fake.get("sessions/s1/orders/web-user"));
  assert(o.priceCents === 1325 && o.name === "Sam" && !("note" in o), JSON.stringify(o));
  const s = await page.evaluate(() => window.__fake.get("sessions/s1"));
  assert(s.order.ordered["web-user"] === true, "marked ordered");
  assert(await page.evaluate(() => !!window.__fake.get("sessions/s1/members/web-user")), "joined");
  await page.waitForSelector("#od-mine:not([hidden])");
  assert((await page.textContent("#od-mine-sub")).includes("About $13.25"), "price shown");
  assert(!errors.length, errors.join("; "));
  await context.close();
});

await test("Order: a bad price is caught; change and take back", async () => {
  const mine = { name: "Sam", text: "Steak quesadilla", priceCents: 1225 };
  const { page, context, errors } = await openPlan(browser, base, {
    setup: setupScript(orderSeed({ mine, order: { ordered: { "web-user": true } } })), storage: named });
  await page.waitForSelector("#od-mine:not([hidden])");
  await page.click("#od-edit");
  assert((await page.inputValue("#od-price")) === "12.25", "price prefilled");
  await page.fill("#od-price", "twelve");
  await page.click("#od-save");
  await page.waitForSelector("#od-error:not([hidden])");
  await page.fill("#od-price", "");
  await page.fill("#od-text", "Steak quesadilla, no onions");
  await page.click("#od-save");
  await page.waitForFunction(() => window.__fake.get("sessions/s1/orders/web-user")?.text === "Steak quesadilla, no onions");
  assert(await page.evaluate(() => !("priceCents" in window.__fake.get("sessions/s1/orders/web-user"))), "price cleared");
  page.once("dialog", (d) => d.accept());
  await page.click("#od-remove");
  await page.waitForFunction(() => !window.__fake.get("sessions/s1/orders/web-user"));
  assert(await page.evaluate(() => !("web-user" in window.__fake.get("sessions/s1").order.ordered)), "unmarked");
  await page.waitForSelector("#od-form:not([hidden])");
  assert(!errors.length, errors.join("; "));
  await context.close();
});

await test("Order: after the order-by time there's no form, and it says so", async () => {
  const { page, context, errors } = await openPlan(browser, base, { setup: setupScript(orderSeed({ closesIn: -60000 })), storage: named });
  await page.waitForSelector("#order-step:not([hidden])");
  assert(await page.isHidden("#od-form"), "no form");
  assert((await page.textContent("#od-closed-text")).includes("Orders are closed"), "closed note");
  assert((await page.textContent("#od-stage-line")).includes("orders closed"), "stage line");
  assert(!errors.length, errors.join("; "));
  await context.close();
});

await test("Order: food's here shows what you owe, pay links, and I paid", async () => {
  const mine = { name: "Sam", text: "Chicken burrito bowl", shareCents: 1676, itemsCents: 1325,
    lines: [{ text: "CHKN BRTO BWL", cents: 1075, quantity: 1, isModifier: false }, { text: "GUAC", cents: 250, quantity: 1, isModifier: true }] };
  const { page, context, errors } = await openPlan(browser, base, {
    setup: setupScript(orderSeed({ mine, order: { stage: "arrived", totalCents: 7400, arrivedNote: "Front desk", ordered: { "web-user": true } } })),
    storage: named });
  await page.waitForSelector("#od-owe:not([hidden])");
  assert((await page.textContent("#od-stage-line")) === "Food’s here · Front desk", "stage");
  assert((await page.textContent("#od-owe-amount")) === "$16.76", "amount");
  assert((await page.textContent("#od-owe-label")) === "You owe Chip", "label");
  const hrefs = await page.$$eval("#od-pay a", (as) => as.map((a) => a.href));
  assert(hrefs[0] === "https://venmo.com/chip-m?txn=pay&amount=16.76&note=Pepper%27s%20Mexican%20Grill%20%28Tablewhere%29", hrefs[0]);
  assert(hrefs[1] === "https://cash.app/$chipm/16.76", hrefs[1]);
  assert(await page.isHidden("#od-edit"), "can't change after placing");
  assert((await page.$$eval("#od-mine-lines div", (d) => d.length)) === 2, "receipt lines");
  await page.click("#od-paid");
  await page.waitForFunction(() => window.__fake.get("sessions/s1/orders/web-user")?.paid === true);
  assert(await page.evaluate(() => window.__fake.get("sessions/s1/orders/web-user").paidBy === "web-user"), "signed");
  await page.waitForFunction(() => document.querySelector("#od-owe-label").textContent === "Paid");
  assert(!errors.length, errors.join("; "));
  await context.close();
});

await test("Order: no name yet asks for it, then saves", async () => {
  const { page, context, errors } = await openPlan(browser, base, { setup: setupScript(orderSeed()) });
  await page.waitForSelector("#order-step:not([hidden])");
  await page.fill("#od-text", "3 veggie tacos");
  await page.click("#od-save");
  await page.waitForSelector("#name-step:not([hidden])");
  await page.fill("#name-input", "Priya");
  await page.press("#name-input", "Enter");
  await page.waitForFunction(() => window.__fake.get("sessions/s1/orders/web-user")?.name === "Priya");
  assert(!errors.length, errors.join("; "));
  await context.close();
});

// ---------------------------------------------------------------------------
// Order together on the web: the organizer's side, covered, late prices, /order

function hostedOrder({ order = {}, orders = {} } = {}) {
  const seed = orderSeed({ order });
  seed.session.createdBy = "web-user";
  seed.session.createdByName = "Chip";
  seed.members = { "web-user": { id: "web-user", name: "Chip" }, sam: { id: "sam", name: "Sam" },
    priya: { id: "priya", name: "Priya" }, dana: { id: "dana", name: "Dana" } };
  for (const [id, data] of Object.entries(orders)) seed.extra[`sessions/s1/orders/${id}`] = data;
  return seed;
}
const SAM = { name: "Sam", text: "Chicken burrito bowl, extra guac" };
const PRIYA = { name: "Priya", text: "3 veggie tacos" };
const RECEIPT = ["CHKN BRTO BWL 10.75", "+ GUAC 2.50", "3 VEG TACO 11.00", "CHIPS/SALSA 3.50", "SUBTOTAL 27.75", "TAX 1.67", "TIP 4.00", "TOTAL 33.42"].join("\n");

await test("Order organizer: sees every order, places it, pastes the receipt, sends shares", async () => {
  const { page, context, errors } = await openPlan(browser, base, {
    setup: setupScript(hostedOrder({ orders: { sam: SAM, priya: PRIYA }, order: { ordered: { sam: true, priya: true } } })), storage: named });
  await page.waitForSelector("#od-org:not([hidden])");
  await page.waitForFunction(() => document.querySelectorAll("#od-list > div").length === 2);
  assert((await page.textContent("#od-waiting")).includes("Dana"), "still deciding");
  // The restaurant's name and the button once shared an id, which hid the button.
  assert((await page.textContent("#od-place")) === "Pepper's Mexican Grill", "the restaurant keeps its name");
  assert((await page.textContent("#od-place-open")) === "I placed the order", "button");
  await page.click("#od-place-open");
  await page.click("#od-place-yes");
  await page.waitForFunction(() => window.__fake.get("sessions/s1").order.stage === "placed");
  await page.waitForSelector("#od-receipt-open:not([hidden])");
  await page.click("#od-receipt-open");
  await page.fill("#od-rc-paste", RECEIPT);
  await page.click("#od-rc-read");
  await page.waitForSelector("#od-rc-review:not([hidden])");
  const owners = await page.$$eval(".od-rc-line select", (s) => s.map((x) => x.value));
  assert(JSON.stringify(owners) === JSON.stringify(["sam", "sam", "priya", ""]), JSON.stringify(owners));
  assert(await page.isDisabled("#od-rc-send"), "can't send with an unmatched line");
  await page.selectOption(".od-rc-line:nth-child(4) select", "*");
  await page.waitForFunction(() => !document.querySelector("#od-rc-send").disabled);
  await page.click("#od-rc-send");
  await page.waitForFunction(() => typeof window.__fake.get("sessions/s1").order.totalCents === "number");
  const s = await page.evaluate(() => window.__fake.get("sessions/s1"));
  assert(s.order.totalCents === 3342, String(s.order.totalCents));
  assert(s.order.receipt.lines.length === 1 && s.order.receipt.lines[0].owner === "*", JSON.stringify(s.order.receipt));
  const sam = await page.evaluate(() => window.__fake.get("sessions/s1/orders/sam"));
  const priya = await page.evaluate(() => window.__fake.get("sessions/s1/orders/priya"));
  assert(sam.lines.length === 2 && sam.itemsCents === 1325 + 117, JSON.stringify(sam));
  // Everyone's shares plus the organizer's third of the chips add up to the receipt.
  const chipPart = 3342 - sam.shareCents - priya.shareCents;
  assert(chipPart > 0 && chipPart < 200, `organizer's part ${chipPart}`);
  await page.waitForSelector("#od-totals:not([hidden])");
  assert((await page.textContent("#od-totals-paid")).includes("0 of 2 paid"), await page.textContent("#od-totals-paid"));
  await page.click("#od-list > div:first-child .linkish");
  await page.waitForFunction(() => window.__fake.get("sessions/s1/orders/priya")?.paid === true);
  assert(!errors.length, errors.join("; "));
  await context.close();
});

await test("Order organizer: prices can go in after Food's here, and reopen as sent", async () => {
  const { page, context, errors } = await openPlan(browser, base, {
    setup: setupScript(hostedOrder({ orders: { sam: SAM, priya: PRIYA }, order: { stage: "arrived", ordered: { sam: true, priya: true } } })), storage: named });
  await page.waitForSelector("#od-receipt-open:not([hidden])");
  assert((await page.textContent("#od-receipt-open")) === "Add prices from the receipt", await page.textContent("#od-receipt-open"));
  await page.click("#od-receipt-open");
  await page.click("#od-rc-blank");
  for (const [text, price, who] of [["Bowl", "12.00", "sam"], ["Tacos", "9.00", "priya"]]) {
    await page.click("#od-rc-add");
    const row = page.locator(".od-rc-line").last();
    await row.locator("input").first().fill(text);
    await row.locator("input").nth(1).fill(price);
    await row.locator("select").selectOption(who);
  }
  await page.fill("#od-rc-tip", "3.00");
  await page.waitForFunction(() => !document.querySelector("#od-rc-send").disabled);
  await page.click("#od-rc-send");
  await page.waitForFunction(() => window.__fake.get("sessions/s1").order.totalCents === 2400);
  assert(await page.evaluate(() => window.__fake.get("sessions/s1/orders/sam").shareCents === 1371), "sam's share");
  await page.click("#od-change-receipt");
  await page.waitForSelector("#od-rc-review:not([hidden])");
  assert((await page.$$eval(".od-rc-line", (r) => r.length)) === 2, "reopened with the lines");
  assert((await page.inputValue("#od-rc-tip")) === "3.00", "tip kept");
  assert(!errors.length, errors.join("; "));
  await context.close();
});

await test("Order: covered means no receipt and nobody owes", async () => {
  const org = await openPlan(browser, base, {
    setup: setupScript(hostedOrder({ orders: { sam: SAM }, order: { stage: "placed", covered: true, ordered: { sam: true } } })), storage: named });
  await org.page.waitForSelector("#od-org:not([hidden])");
  assert(await org.page.isHidden("#od-receipt-open"), "no receipt when covered");
  assert((await org.page.textContent("#od-covered")) === "Split the cost instead", "toggle label");
  assert((await org.page.textContent("#od-place-sub")).includes("It’s covered"), "says covered");
  await org.page.click("#od-covered");
  await org.page.waitForFunction(() => window.__fake.get("sessions/s1").order.covered === false);
  await org.page.waitForSelector("#od-receipt-open:not([hidden])");
  assert(!org.errors.length, org.errors.join("; "));
  await org.context.close();
  const mine = { name: "Sam", text: "Bowl", shareCents: 1200 };
  const guest = await openPlan(browser, base, {
    setup: setupScript(orderSeed({ mine, order: { stage: "arrived", covered: true, totalCents: 2400, ordered: { "web-user": true } } })), storage: named });
  await guest.page.waitForSelector("#order-step:not([hidden])");
  assert(await guest.page.isHidden("#od-owe"), "no You owe when covered");
  assert(await guest.page.isHidden("#od-org"), "guests don't see organizer tools");
  await guest.context.close();
});

await test("Order: start one on the web at /order", async () => {
  const { page, context, errors } = await openPlan(browser, base, { path: "/order", storage: named,
    setup: seedScript((f) => { window.__mk = { places: { "Peppers": [{ name: "Pepper's Mexican Grill", lat: 38.04, lon: -84.5,
      formattedAddress: "123 Main St, Lexington, KY", telephone: "(859) 555-0100", pointOfInterestCategory: "Restaurant" }] } }; }) });
  await page.waitForSelector("#no-form");
  await page.fill("#no-search", "Peppers");
  await page.click("#no-search-go");
  await page.waitForSelector(".no-result");
  await page.click(".no-result");
  await page.waitForSelector("#no-chosen:not([hidden])");
  await page.click("[data-covered='true']");
  assert(await page.isHidden("#no-handles"), "no handles when covered");
  await page.click("#no-create");
  await page.waitForURL(/\/v\/.+\?new=1/);
  const id = page.url().match(/\/v\/([^?]+)/)[1];
  const s = await page.evaluate((id) => window.__fake.get(`sessions/${id}`), id);
  assert(s.mode === "order" && s.options.length === 1 && s.options[0].id === "pepper's mexican grill|38.04|-84.5", JSON.stringify(s.options));
  assert(s.order.covered === true && s.order.stage === "collecting" && !s.order.venmo, JSON.stringify(s.order));
  assert(s.closesAt && s.title === "Lunch order", "closes and title");
  assert(!errors.length, errors.join("; "));
  await context.close();
});

// ---------------------------------------------------------------------------
// Potluck: claim, give back, extras, not needed anymore

function potluckSeed({ allowsExtras = true, extraItems = {}, startsIn = 18 * 24 * HOUR, members = {} } = {}) {
  const now = Date.now();
  const item = (id, name, minute, fields = {}) => ({
    [`sessions/s1/items/${id}`]: { id, name, addedBy: "Chip", addedByID: "host", status: "needed", extra: false,
      createdAt: { __ts: now - 3600000 + minute * 60000 }, ...fields },
  });
  return {
    session: { title: "Christmas dinner", mode: "potluck", status: "open", options: [], hosts: ["sam"],
      address: "12 Elm St, Lexington", allowsExtras, meetTime: { __ts: now + startsIn }, note: "Doors at 3:30" },
    members: { sam: { id: "sam", name: "Sam" }, ...members },
    extra: {
      ...item("turkey", "Turkey", 1, { claimedBy: "Chip", claimedByID: "host" }),
      ...item("mac", "Mac & cheese", 2, { claimedBy: "Jess", claimedByID: "jess" }),
      ...item("pie", "Apple pie", 3),
      ...item("rolls", "Rolls", 4, { addedBy: "Sam", addedByID: "sam" }),
      ...item("ice", "Ice", 5, { status: "notNeeded", reason: "Rob’s bringing a cooler", claimedBy: "Sam", claimedByID: "sam" }),
      ...extraItems,
    },
  };
}

await test("Potluck: shows what's needed, who's bringing what, and what's not needed", async () => {
  const { page, context, errors } = await openPlan(browser, base, { setup: setupScript(potluckSeed()), storage: named });
  await page.waitForSelector("#potluck-step:not([hidden])");
  const needed = await page.$$eval("#pl-needed .pl-row .name", (els) => els.map((e) => e.textContent));
  assert(needed.join("|") === "Apple pie|Rolls", `needed: ${needed.join("|")}`);
  const bringing = await page.$$eval("#pl-bringing .pl-row .name", (els) => els.map((e) => e.textContent));
  assert(bringing.join("|") === "Turkey|Mac & cheese", `bringing: ${bringing.join("|")}`);
  const sub = await page.$eval("#pl-bringing .pl-row .sub", (e) => e.textContent);
  assert(sub === "Chip · Organizer", `sub: ${sub}`);
  assert((await page.textContent("#pl-progress-line")) === "2 of 4 claimed", "progress");
  assert((await page.textContent("#pl-hosts")) === "Organized by Chip, with Sam", "hosts");
  assert((await page.textContent("#pl-not-needed .sub")).includes("Rob’s bringing a cooler"), "reason");
  assert(await page.isVisible("#pl-extra"), "extras on");
  assert((await page.getAttribute("#pl-apple-maps", "href")).includes("12%20Elm%20St"), "directions");
  assert(!errors.length, errors.join("; "));
  await context.close();
});

await test("Potluck: claiming joins and puts your name on it; give back clears it", async () => {
  const { page, context, errors } = await openPlan(browser, base, { setup: setupScript(potluckSeed()), storage: named });
  await page.waitForSelector("#pl-needed [data-claim='pie']");
  await page.click("#pl-needed [data-claim='pie']");
  await page.waitForFunction(() => window.__fake.get("sessions/s1/items/pie")?.claimedByID === "web-user");
  const pie = await page.evaluate(() => window.__fake.get("sessions/s1/items/pie"));
  // Sam the co-host is already in the group, so this Sam is "Sam 2" (same as the app).
  assert(pie.claimedBy === "Sam 2", `claimedBy ${pie.claimedBy}`);
  assert(await page.evaluate(() => !!window.__fake.get("sessions/s1/members/web-user")), "joined");
  await page.waitForSelector("#pl-bringing [data-give='pie']");
  await page.click("#pl-bringing [data-give='pie']");
  await page.waitForFunction(() => !window.__fake.get("sessions/s1/items/pie")?.claimedByID);
  // Says who gave it back, so a host clearing it isn't mistaken for you.
  assert(await page.evaluate(() => window.__fake.get("sessions/s1/items/pie").changedByID === "web-user"), "stamped");
  assert(!errors.length, errors.join("; "));
  await context.close();
});

await test("Potluck: someone claims it first", async () => {
  const { page, context } = await openPlan(browser, base, { setup: setupScript(potluckSeed()), storage: named });
  await page.waitForSelector("#pl-needed [data-claim='rolls']");
  // Claimed elsewhere a moment before the tap (the page hasn't heard yet).
  await page.evaluate(() => {
    const d = window.__fake.docs.get("sessions/s1/items/rolls");
    window.__fake.docs.set("sessions/s1/items/rolls", { ...d, claimedBy: "Ana", claimedByID: "ana" });
  });
  await page.click("#pl-needed [data-claim='rolls']");
  await page.waitForSelector("#pl-error:not([hidden])");
  assert((await page.textContent("#pl-error")).startsWith("Ana just claimed that"), "taken message");
  assert(await page.evaluate(() => window.__fake.get("sessions/s1/items/rolls").claimedByID === "ana"), "not overwritten");
  await context.close();
});

await test("Potluck: no name yet asks for one, then claims", async () => {
  const { page, context } = await openPlan(browser, base, { setup: setupScript(potluckSeed()) });
  await page.waitForSelector("#potluck-step:not([hidden])");
  await page.click("#pl-needed [data-claim='pie']");
  await page.waitForSelector("#name-step:not([hidden])");
  await page.fill("#name-input", "Jo");
  await page.click("#name-form button[type=submit]");
  await page.waitForFunction(() => window.__fake.get("sessions/s1/items/pie")?.claimedBy === "Jo");
  await page.waitForSelector("#potluck-step:not([hidden])");
  await context.close();
});

await test("Potluck: extras warn about duplicates and add with your name", async () => {
  const { page, context, errors } = await openPlan(browser, base, { setup: setupScript(potluckSeed()), storage: named });
  await page.waitForSelector("#pl-extra:not([hidden])");
  await page.fill("#pl-extra-input", "mac and cheese");
  await page.waitForSelector("#pl-dup:not([hidden])");
  assert((await page.textContent("#pl-dup")).startsWith("Jess is already bringing Mac & cheese"), "dup text");
  await page.fill("#pl-extra-input", "Deviled eggs");
  assert(await page.isHidden("#pl-dup"), "no dup");
  await page.click("#pl-extra-add");
  await page.waitForFunction(() => [...window.__fake.docs.entries()].some(([p, d]) => p.startsWith("sessions/s1/items/") && d.name === "Deviled eggs"));
  const egg = await page.evaluate(() => [...window.__fake.docs.entries()].find(([, d]) => d.name === "Deviled eggs"));
  const [path, d] = egg;
  assert(path.endsWith(d.id), "doc id matches id field");
  assert(d.extra === true && d.claimedByID === "web-user" && d.addedByID === "web-user" && d.status === "needed", JSON.stringify(d));
  await page.waitForFunction(() => [...document.querySelectorAll("#pl-bringing .name")].some((e) => e.textContent === "Deviled eggs"));
  const sub = await page.$$eval("#pl-bringing .pl-row .sub", (els) => els.map((e) => e.textContent));
  assert(sub.includes("You · Extra"), `subs: ${sub.join("|")}`);
  // Removing your own extra deletes it.
  await page.click(`#pl-bringing [data-give='${d.id}']`);
  await page.waitForFunction((p) => !window.__fake.get(p), path);
  assert(!errors.length, errors.join("; "));
  await context.close();
});

await test("Potluck: extras off, guests can only suggest (and take it back)", async () => {
  const { page, context, errors } = await openPlan(browser, base, { setup: setupScript(potluckSeed({ allowsExtras: false })), storage: named });
  await page.waitForSelector("#potluck-step:not([hidden])");
  assert(await page.isVisible("#pl-extra"), "the form shows, to suggest");
  assert(await page.isHidden("#pl-modes"), "no I'll-bring-it choice with extras off");
  assert((await page.textContent("#pl-extra-label")) === "Add to the potluck", "label");
  assert((await page.textContent("#pl-extra-add")) === "Suggest", "button");
  await page.fill("#pl-extra-input", "Bag of ice");
  await page.fill("#pl-suggest-note", "Cooler's empty");
  await page.click("#pl-extra-add");
  await page.waitForFunction(() => [...window.__fake.docs.values()].some((d) => d.name === "Bag of ice"));
  const it = await page.evaluate(() => [...window.__fake.docs.values()].find((d) => d.name === "Bag of ice"));
  assert(it.status === "suggested" && it.extra === false && !it.claimedByID && it.reason === "Cooler's empty" && it.addedByID === "web-user",
    JSON.stringify(it));
  await page.waitForSelector("#pl-suggested-wrap:not([hidden])");
  assert((await page.textContent("#pl-suggested-label")) === "Your suggestions", "guest label");
  assert((await page.textContent("#pl-suggested")).includes("Waiting for an organizer"), "waiting");
  assert(!(await page.textContent("#pl-needed")).includes("Bag of ice"), "not on the list yet");
  await page.click(`[data-decline='${it.id}']`);
  await page.waitForFunction((id) => !window.__fake.get(`sessions/s1/items/${id}`), it.id);
  assert(!errors.length, errors.join("; "));
  await context.close();
});

await test("Potluck: with extras on, guests choose to bring it or suggest it", async () => {
  const { page, context, errors } = await openPlan(browser, base, { setup: setupScript(potluckSeed()), storage: named });
  await page.waitForSelector("#potluck-step:not([hidden])");
  assert(await page.isVisible("#pl-modes"), "both choices");
  assert(await page.isHidden("#pl-suggest-note"), "no note when bringing it");
  assert((await page.textContent("#pl-extra-add")) === "Add", "Add");
  await page.check("#pl-mode-suggest");
  await page.waitForSelector("#pl-suggest-note:not([hidden])");
  assert((await page.textContent("#pl-extra-add")) === "Suggest", "Suggest");
  assert(!errors.length, errors.join("; "));
  await context.close();
});

await test("Potluck: locked once it starts (no claiming, giving back, or extras)", async () => {
  const { page, context, errors } = await openPlan(browser, base, {
    setup: setupScript(potluckSeed({ startsIn: -10 * 60 * 1000, extraItems: {
      "sessions/s1/items/salad": { id: "salad", name: "Salad", addedBy: "Chip", addedByID: "host", status: "needed", extra: false,
        claimedBy: "Me", claimedByID: "web-user", createdAt: { __ts: Date.now() - 1000 } },
    } })), storage: named });
  await page.waitForSelector("#potluck-step:not([hidden])");
  assert((await page.textContent("#pl-needed")).includes("list is locked"), "locked note");
  assert((await page.$$("[data-claim]")).length === 0, "no claim buttons");
  assert((await page.$$("[data-give]")).length === 0, "no give back");
  assert(await page.isHidden("#pl-extra"), "no extras");
  assert((await page.textContent("#pl-countdown-label")) === "STARTED", "started");
  assert(!errors.length, errors.join("; "));
  await context.close();
});

await test("Potluck: shows people's current names", async () => {
  const { page, context, errors } = await openPlan(browser, base, {
    setup: setupScript(potluckSeed({ members: { jess: { id: "jess", name: "Jessica" } } })), storage: named });
  await page.waitForSelector("#potluck-step:not([hidden])");
  const subs = await page.$$eval("#pl-bringing .pl-row .sub", (els) => els.map((e) => e.textContent));
  assert(subs.includes("Jessica"), `subs: ${subs.join("|")}`);
  assert(!errors.length, errors.join("; "));
  await context.close();
});

// ---------------------------------------------------------------------------
// Potluck categories (1.4): "Desserts × 3", claim a spot, say what you're bringing

function categorySeed(fields = {}, members = {}) {
  const now = Date.now();
  const spot = (id, of, who, name, minute, extra = {}) => ({
    [`sessions/s1/items/${id}`]: { id, name, addedBy: who, addedByID: who.toLowerCase(), claimedBy: who,
      claimedByID: who.toLowerCase(), status: "needed", extra: false, spotOf: of,
      createdAt: { __ts: now - 3000000 + minute * 60000 }, ...extra },
  });
  return potluckSeed({ members, extraItems: {
    "sessions/s1/items/desserts": { id: "desserts", name: "Desserts", addedBy: "Chip", addedByID: "host", status: "needed",
      extra: false, spots: 3, createdAt: { __ts: now - 3500000 } },
    "sessions/s1/items/sides": { id: "sides", name: "Sides", addedBy: "Chip", addedByID: "host", status: "needed",
      extra: false, spots: 2, createdAt: { __ts: now - 3400000 } },
    ...spot("d1", "desserts", "Jess", "Brownies", 10),
    ...spot("d2", "desserts", "Rob", "Desserts", 11, { tbd: true }),
    ...spot("s1a", "sides", "Ana", "Green beans", 12),
    ...spot("s1b", "sides", "Lee", "Corn", 13),
    ...fields,
  } });
}

await test("Potluck categories: open spots, who's bringing what, and the count", async () => {
  const { page, context, errors } = await openPlan(browser, base, { setup: setupScript(categorySeed()), storage: named });
  await page.waitForSelector("#potluck-step:not([hidden])");
  const needed = await page.$$eval("#pl-needed .pl-row", (rows) => rows.map((r) =>
    `${r.querySelector(".name").textContent}:${r.querySelector(".sub").textContent}`));
  assert(needed.includes("Desserts:2 of 3 · 1 spot open"), `needed: ${needed.join("|")}`);
  assert(!needed.some((n) => n.startsWith("Sides")), "a full category isn't needed");
  const bringing = await page.$$eval("#pl-bringing .pl-row .name", (els) => els.map((e) => e.textContent));
  for (const want of ["Brownies", "Desserts, TBD", "Green beans", "Corn"]) assert(bringing.includes(want), `bringing: ${bringing.join("|")}`);
  // Turkey, Mac (claimed) + pie, rolls (open) = 4 dishes; Desserts 2 of 3; Sides 2 of 2 → 6 of 9.
  assert((await page.textContent("#pl-progress-line")) === "6 of 9 claimed", await page.textContent("#pl-progress-line"));
  assert(!errors.length, errors.join("; "));
  await context.close();
});

await test("Potluck categories: claim a spot with what you're bringing, change it, give it back", async () => {
  const { page, context, errors } = await openPlan(browser, base, { setup: setupScript(categorySeed()), storage: named });
  await page.waitForSelector("[data-spot='desserts']");
  await page.click("[data-spot='desserts']");
  await page.fill("#pl-spot-input", "Pecan pie");
  await page.click(".pl-spot-form .pl-claim");
  await page.waitForFunction(() => [...window.__fake.docs.values()].some((d) => d.spotOf === "desserts" && d.claimedByID === "web-user"));
  const mine = await page.evaluate(() => [...window.__fake.docs.values()].find((d) => d.spotOf === "desserts" && d.claimedByID === "web-user"));
  assert(mine.name === "Pecan pie" && mine.extra === false && !mine.tbd, JSON.stringify(mine));
  assert(await page.evaluate(() => !!window.__fake.get("sessions/s1/members/web-user")), "claiming joins");
  // Full now: Desserts leaves Still needed.
  await page.waitForFunction(() => ![...document.querySelectorAll("#pl-needed .name")].some((e) => e.textContent === "Desserts"));
  await page.click(`[data-edit-spot='${mine.id}']`);
  await page.fill("#pl-spot-input", "");
  await page.click(".pl-spot-form .pl-claim");
  await page.waitForFunction((id) => window.__fake.get(`sessions/s1/items/${id}`)?.tbd === true, mine.id);
  assert((await page.textContent("#pl-bringing")).includes("Desserts, TBD"), "blank is TBD");
  await page.click(`[data-give='${mine.id}']`);
  await page.waitForFunction((id) => !window.__fake.get(`sessions/s1/items/${id}`), mine.id);
  assert(!errors.length, errors.join("; "));
  await context.close();
});

await test("You're bringing: your dishes, your spot, and Say which for a TBD spot", async () => {
  const seed = categorySeed({
    "sessions/s1/items/mine": { id: "mine", name: "Desserts", addedBy: "Sam", addedByID: "web-user", claimedBy: "Sam",
      claimedByID: "web-user", status: "needed", extra: false, spotOf: "desserts", tbd: true, createdAt: { __ts: Date.now() - 60000 } },
  });
  seed.extra["sessions/s1/items/pie"].claimedBy = "Sam";
  seed.extra["sessions/s1/items/pie"].claimedByID = "web-user";
  const { page, context, errors } = await openPlan(browser, base, { setup: setupScript(seed), storage: named });
  await page.waitForSelector("#pl-mine-wrap:not([hidden])");
  const rows = await page.$$eval("#pl-mine .pl-row", (rs) => rs.map((r) =>
    `${r.querySelector(".name").textContent}:${r.querySelector(".sub").textContent}`));
  assert(rows.join("|") === "Apple pie:From the list|Desserts · TBD:Desserts · spot 3 of 3", rows.join("|"));
  assert((await page.textContent("#pl-mine-count")) === "2 things", "count");
  await page.click("#pl-mine [data-edit-spot='mine']");
  assert((await page.$$("#pl-mine .pl-spot-form")).length === 1, "form opens in the card");
  assert((await page.$$("#pl-bringing .pl-spot-form")).length === 0, "and only there");
  await page.fill("#pl-spot-input", "Fudge");
  await page.click(".pl-spot-form .pl-claim");
  await page.waitForFunction(() => window.__fake.get("sessions/s1/items/mine")?.name === "Fudge");
  assert(!errors.length, errors.join("; "));
  await context.close();
});

await test("You're bringing: hidden until you've claimed something", async () => {
  const { page, context } = await openPlan(browser, base, { setup: setupScript(categorySeed()), storage: named });
  await page.waitForSelector("#potluck-step:not([hidden])");
  assert(await page.isHidden("#pl-mine-wrap"), "hidden");
  await context.close();
});

await test("Claiming a general item asks which one", async () => {
  const { page, context } = await openPlan(browser, base, { setup: setupScript(categorySeed()), storage: named });
  await page.waitForSelector("[data-spot='desserts']");
  await page.click("[data-spot='desserts']");
  const prompt = await page.textContent("#pl-spot-prompt");
  assert(prompt.startsWith("That’s a general item. Which dessert are you bringing? 2 of 3 claimed."), prompt);
  await context.close();
});

await test("Suggestions: organizers add one to the list or say it isn't needed", async () => {
  // Same as hostSeed() below (defined later in this file).
  const seed = categorySeed();
  seed.session.createdBy = "web-user";
  seed.members["web-user"] = { id: "web-user", name: "Sam" };
  const s = (id, name, minute, reason) => ({ id, name, addedBy: "Jess", addedByID: "jess", status: "suggested", extra: false,
    createdAt: { __ts: Date.now() - 600000 + minute * 60000 }, ...(reason ? { reason } : {}) });
  seed.extra["sessions/s1/items/ice2"] = s("ice2", "Bag of ice", 1, "Cooler's empty");
  seed.extra["sessions/s1/items/plates"] = s("plates", "Paper plates", 2);
  seed.members.jess = { id: "jess", name: "Jess" };
  const { page, context, errors } = await openPlan(browser, base, { setup: setupScript(seed), storage: named });
  await page.waitForSelector("#pl-suggested-wrap:not([hidden])");
  assert((await page.textContent("#pl-suggested-label")) === "Suggestions · 2", "label");
  assert((await page.textContent("#pl-suggested")).includes("Jess: “Cooler's empty”"), "who and why");
  assert(await page.isHidden("#pl-modes"), "organizers don't suggest");
  await page.click("[data-accept='ice2']");
  await page.waitForFunction(() => window.__fake.get("sessions/s1/items/ice2")?.status === "needed");
  const ice = await page.evaluate(() => window.__fake.get("sessions/s1/items/ice2"));
  assert(!ice.reason && ice.changedByID === "web-user", JSON.stringify(ice));
  await page.waitForFunction(() => [...document.querySelectorAll("#pl-needed .pl-row")].some((r) =>
    r.textContent.includes("Bag of ice") && r.textContent.includes("suggested by Jess")));
  await page.click("[data-decline='plates']");
  await page.waitForFunction(() => !window.__fake.get("sessions/s1/items/plates"));
  await page.waitForSelector("#pl-suggested-wrap", { state: "hidden" });
  assert(!errors.length, errors.join("; "));
  await context.close();
});

await test("Potluck with no list: everyone says what they're bringing", async () => {
  const seed = potluckSeed();
  seed.extra = {
    "sessions/s1/items/e1": { id: "e1", name: "Chili", addedBy: "Sam", addedByID: "sam", claimedBy: "Sam", claimedByID: "sam",
      status: "needed", extra: true, createdAt: { __ts: Date.now() - 60000 } },
  };
  const { page, context, errors } = await openPlan(browser, base, { setup: setupScript(seed), storage: named });
  await page.waitForSelector("#potluck-step:not([hidden])");
  assert(await page.isHidden("#pl-needed-wrap"), "no empty Still needed");
  assert(await page.isHidden("#pl-progress"), "no 0 of 0 bar");
  assert((await page.textContent("#pl-open-line")) === "1 person is bringing something", await page.textContent("#pl-open-line"));
  assert((await page.textContent("#pl-extra-label")) === "What are you bringing?", "label");
  assert(!(await page.textContent("#pl-bringing")).includes("Extra"), "no Extra tag without a list");
  await page.fill("#pl-extra-input", "Cornbread");
  await page.click("#pl-extra-add");
  await page.waitForFunction(() => [...window.__fake.docs.values()].some((d) => d.name === "Cornbread" && d.claimedByID === "web-user"));
  await page.waitForFunction(() => document.querySelector("#pl-open-line").textContent === "2 people are bringing something");
  assert(!errors.length, errors.join("; "));
  await context.close();
});

// ---------------------------------------------------------------------------
// The home page (tablewhere.app/)

await test("Home page: App Store badge, Android coming soon, the developer, and working images", async () => {
  const { page, context, errors } = await openPlan(browser, base, { path: "/" });
  await page.waitForSelector("h1");
  assert((await page.textContent("h1")).includes("Let the table"), "headline");
  assert(await page.getAttribute('img[alt="Download on the App Store"]', "src") === "/img/app-store-badge.webp", "official badge");
  assert((await page.textContent("body")).includes("Coming soon"), "Android coming soon");
  for (const href of ["https://chipmullins.com", "https://github.com/chipmullins", "https://www.linkedin.com/in/chipmullins", "/potluck"]) {
    assert(await page.$(`a[href="${href}"]`), `link ${href}`);
  }
  await page.evaluate(() => window.scrollTo(0, document.body.scrollHeight));
  await page.waitForFunction(() => [...document.images].every((i) => i.complete), null, { timeout: 5000 });
  const broken = await page.evaluate(() => [...document.images].filter((i) => !i.naturalWidth).map((i) => i.getAttribute("src")));
  assert(!broken.length, `broken images: ${broken.join(", ")}`);
  assert(!(await page.content()).includes("/_blob/"), "no design-tool image links left");
  assert(page.url().endsWith("/"), "stays on the home page (no redirect to /potluck)");
  assert(!errors.length, errors.join("; "));
  await context.close();
});

// ---------------------------------------------------------------------------
// Hosting on the web (/potluck, then host tools on the potluck page)

await test("Plan a potluck: creates it like the app does and opens it as the host", async () => {
  const { page, context, errors } = await openPlan(browser, base, { path: "/potluck" });
  await page.waitForSelector("#np-form");
  await page.fill("#np-name", "Chip");
  await page.fill("#np-title", "Team potluck");
  await page.fill("#np-address", "Break room");
  await page.fill("#np-item", "Main dish");
  await page.press("#np-item", "Enter");
  await page.click("text=+ Desserts");
  await page.selectOption(".np-spots >> nth=1", "3");
  await page.click("#np-create");
  await page.waitForURL(/\/v\/[A-Za-z0-9]+$/);
  const id = page.url().split("/v/")[1];
  const s = await page.evaluate((id) => window.__fake.get(`sessions/${id}`), id);
  assert(s && s.mode === "potluck" && s.status === "open" && s.createdBy === "web-user" && s.createdByName === "Chip", JSON.stringify(s));
  assert(s.title === "Team potluck" && s.address === "Break room" && s.allowsExtras === true && s.meetTime?.__ts > Date.now(), "fields");
  assert(typeof s.meetTimeLabel === "string" && s.joinCode.length === 6 && Array.isArray(s.options) && s.options.length === 0, "label + code");
  const code = await page.evaluate((c) => window.__fake.get(`joinCodes/${c}`), s.joinCode);
  assert(code?.sessionId === id, "join code");
  const items = await page.evaluate((id) => [...window.__fake.docs.entries()].filter(([p]) => p.startsWith(`sessions/${id}/items/`)).map(([, d]) => d), id);
  assert(items.length === 2 && items.find((i) => i.name === "Desserts")?.spots === 3 && !items.find((i) => i.name === "Main dish").spots, JSON.stringify(items));
  assert(items.every((i) => i.addedByID === "web-user" && i.status === "needed" && i.extra === false), "items as host");
  // Opens as the host, with the invite ready to share.
  await page.waitForSelector("#pl-host:not([hidden])");
  assert((await page.textContent("#pl-invite-title")).includes("ready"), "ready card");
  assert((await page.inputValue("#pl-invite-url")).endsWith(`/v/${id}`), "invite link");
  assert(!page.url().includes("new=1"), "drops ?new=1");
  assert(!errors.length, errors.join("; "));
  await context.close();
});

await test("Plan a potluck: no list means guests add their own, and a past time is caught", async () => {
  const { page, context } = await openPlan(browser, base, { path: "/potluck" });
  await page.waitForSelector("#np-form");
  assert(await page.isDisabled("#np-extras") && await page.isChecked("#np-extras"), "forced on with no list");
  await page.fill("#np-name", "Chip");
  await page.fill("#np-title", "Lunch");
  await page.fill("#np-date", "2020-01-01");
  await page.click("#np-create");
  await page.waitForSelector("#np-error:not([hidden])");
  assert((await page.textContent("#np-error")).includes("already passed"), "past");
  await context.close();
});

const hostSeed = () => {
  const seed = categorySeed();
  seed.session.createdBy = "web-user";
  seed.members["web-user"] = { id: "web-user", name: "Sam" };
  return seed;
};

await test("Hosting: guests don't see host tools", async () => {
  const { page, context } = await openPlan(browser, base, { setup: setupScript(categorySeed()), storage: named });
  await page.waitForSelector("#potluck-step:not([hidden])");
  assert(await page.isHidden("#pl-host"), "no host tools for guests");
  await context.close();
});

await test("Hosting: add to the list with ×N, change spots, remove a category and its spots", async () => {
  const { page, context, errors } = await openPlan(browser, base, { setup: setupScript(hostSeed()), storage: named });
  await page.waitForSelector("#pl-host:not([hidden])");
  await page.click("#pl-list-toggle");
  await page.fill("#pl-add-input", "Drinks");
  await page.selectOption("#pl-add-spots", "4");
  await page.click("#pl-add-form .pl-claim");
  await page.waitForFunction(() => [...window.__fake.docs.values()].some((d) => d.name === "Drinks" && d.spots === 4 && d.addedByID === "web-user"));
  // Desserts × 3 → × 5.
  await page.selectOption("[data-spots-for='desserts']", "5");
  await page.waitForFunction(() => window.__fake.get("sessions/s1/items/desserts")?.spots === 5);
  // Removing Desserts takes Jess's and Rob's spots with it (they hear about it).
  await page.click("[data-item-menu='desserts']");
  await page.click("[data-remove-item='desserts']");
  await page.waitForFunction(() => !window.__fake.get("sessions/s1/items/desserts") && !window.__fake.get("sessions/s1/items/d1") && !window.__fake.get("sessions/s1/items/d2"));
  const stamped = await page.evaluate(() => window.__fake.writes.filter((w) => w.data?.removedByID === "web-user").map((w) => w.path));
  assert(stamped.includes("sessions/s1/items/d1") && stamped.includes("sessions/s1/items/d2"), JSON.stringify(stamped));
  assert(!errors.length, errors.join("; "));
  await context.close();
});

await test("Hosting: rename, not needed with a reason, and put back", async () => {
  const { page, context, errors } = await openPlan(browser, base, { setup: setupScript(hostSeed()), storage: named });
  await page.waitForSelector("#pl-host:not([hidden])");
  await page.click("#pl-list-toggle");
  await page.click("[data-item-menu='pie']");
  await page.click("[data-item-mode='rename']");
  await page.fill("#pl-rename-input", "Pumpkin pie");
  await page.click(".pl-rename-form .pl-claim");
  await page.waitForFunction(() => window.__fake.get("sessions/s1/items/pie")?.name === "Pumpkin pie");
  // Mac & cheese is Jess's: marking it not needed tells her.
  await page.click("[data-item-menu='mac']");
  await page.click("[data-item-mode='reason']");
  assert((await page.textContent(".pl-item-note")).includes("Jess"), "says Jess will hear");
  await page.fill("#pl-reason-input", "Ana’s making a big batch");
  await page.click(".pl-reason-form .pl-claim");
  await page.waitForFunction(() => window.__fake.get("sessions/s1/items/mac")?.status === "notNeeded");
  assert((await page.evaluate(() => window.__fake.get("sessions/s1/items/mac"))).reason === "Ana’s making a big batch", "reason");
  await page.click("[data-put-back='mac']");
  await page.waitForFunction(() => window.__fake.get("sessions/s1/items/mac")?.status === "needed" && !("reason" in window.__fake.get("sessions/s1/items/mac")));
  assert(!errors.length, errors.join("; "));
  await context.close();
});

await test("Hosting: choose planners, and merge someone who joined twice", async () => {
  const seed = hostSeed();
  seed.members.jess = { id: "jess", name: "Jess" };
  seed.members.jess2 = { id: "jess2", name: "Jess 2" };
  const { page, context, errors } = await openPlan(browser, base, {
    setup: setupScript(seed), storage: named, callables: `{ mergeMembers: (d) => ({ ok: true, ...d }) }`,
  });
  await page.waitForSelector("#pl-host:not([hidden])");
  await page.click("#pl-people-open");
  await page.waitForSelector("#pl-people:not([hidden])");
  await page.click("[data-planner='jess'][data-make='1']");
  await page.waitForFunction(() => (window.__fake.get("sessions/s1").hosts || []).includes("jess"));
  await page.click("[data-merge-open='jess2']");
  await page.selectOption("#pl-merge-into", "jess");
  await page.click(".pl-merge-form .pl-claim");
  await page.waitForFunction(() => (window.__fake.calls || []).some((c) => c.name === "mergeMembers"));
  const call = await page.evaluate(() => window.__fake.calls.find((c) => c.name === "mergeMembers").data);
  assert(call.sessionId === "s1" && call.from === "jess2" && call.into === "jess", JSON.stringify(call));
  // The host can't be merged away.
  assert(!(await page.$(`[data-merge-open='web-user']`)), "no merge for the creator");
  assert(!errors.length, errors.join("; "));
  await context.close();
});

await test("Hosting: edit details, copy for Slack, and end the potluck", async () => {
  const { page, context, errors } = await openPlan(browser, base, { setup: setupScript(hostSeed()), storage: named });
  await page.waitForSelector("#pl-host:not([hidden])");
  await page.click("#pl-edit-open");
  await page.fill("#pl-edit-address", "Conference room B");
  await page.fill("#pl-edit-title", "Christmas lunch");
  await page.click("#pl-edit-save");
  await page.waitForFunction(() => window.__fake.get("sessions/s1")?.address === "Conference room B");
  const s = await page.evaluate(() => window.__fake.get("sessions/s1"));
  assert(s.title === "Christmas lunch" && typeof s.meetTimeLabel === "string", JSON.stringify(s));
  await page.waitForSelector("#pl-edit", { state: "hidden" });
  await context.grantPermissions(["clipboard-read", "clipboard-write"]);
  await page.click("#pl-invite-slack");
  const text = await page.evaluate(() => navigator.clipboard.readText());
  assert(text.startsWith("*Christmas lunch*") && text.includes("/v/s1"), text);
  await page.click("#pl-end-open");
  await page.click("#pl-end-yes");
  await page.waitForFunction(() => !window.__fake.get("sessions/s1"));
  const left = await page.evaluate(() => [...window.__fake.docs.keys()].filter((p) => p.startsWith("sessions/s1/items/") || p.startsWith("sessions/s1/members/")));
  assert(!left.length, `left behind: ${left.join(", ")}`);
  assert(!errors.length, errors.join("; "));
  await context.close();
});

await test("Desktop: the potluck goes two columns, with the app card in the side column", async () => {
  const context = await browser.newContext({ viewport: { width: 1440, height: 900 } });
  const { page, errors } = await openPlan(browser, base, { context, setup: setupScript(categorySeed()), storage: named });
  await page.waitForSelector("#potluck-step:not([hidden])");
  await page.waitForFunction(() => document.body.classList.contains("potluck-wide"));
  assert(await page.evaluate(() => document.getElementById("get-app").parentElement.id === "pl-side-extras"), "app card in side column");
  const [side, main] = await page.evaluate(() => [".pl-side", ".pl-main"].map((s) => document.querySelector(s).getBoundingClientRect().left));
  assert(main > side + 300, `columns: ${side} ${main}`);
  await page.setViewportSize({ width: 420, height: 900 });
  await page.waitForFunction(() => !document.body.classList.contains("potluck-wide"));
  assert(await page.evaluate(() => document.getElementById("get-app").parentElement.tagName === "MAIN"), "back under the list on a phone");
  assert(!errors.length, errors.join("; "));
  await context.close();
});

// ---------------------------------------------------------------------------
// The same you on every device (1.4)

await test("Personal link: opens as you, with your name, and drops the secret from the address", async () => {
  const { page, context, errors } = await openPlan(browser, base, {
    setup: setupScript(categorySeed({}, { jess: { id: "jess", name: "Jess" } })), query: "?me=secret123",
    callables: `{ useLink: (d) => d.secret === "secret123" ? { sessionId: "s1", token: "token:jess" } : Promise.reject(new Error("no")) }`,
  });
  await page.waitForSelector("#potluck-step:not([hidden])");
  assert(!page.url().includes("me="), `url still has the secret: ${page.url()}`);
  await page.waitForFunction(() => document.querySelector("#pl-you")?.textContent === "You’re Jess.");
  const subs = await page.$$eval("#pl-bringing .pl-row .sub", (els) => els.map((e) => e.textContent));
  assert(subs.some((s) => s.startsWith("You")), `Jess's dishes are yours: ${subs.join("|")}`);
  assert(!errors.length, errors.join("; "));
  await context.close();
});

await test("Personal link: a bad link joins as someone new and says so", async () => {
  const { page, context } = await openPlan(browser, base, {
    setup: setupScript(categorySeed()), query: "?me=nope", storage: named,
    callables: `{ useLink: () => Promise.reject(new Error("not-found")) }`,
  });
  await page.waitForSelector("#potluck-step:not([hidden])");
  await page.waitForSelector("#link-notice:not([hidden])");
  assert((await page.textContent("#link-notice")).includes("didn’t work"), "notice");
  await context.close();
});

await test("On another device: members get their personal link", async () => {
  const { page, context, errors } = await openPlan(browser, base, {
    setup: setupScript(potluckSeed({ members: { "web-user": { id: "web-user", name: "Sam" } } })), storage: named,
    callables: `{ personalLink: (d) => ({ url: "https://forkroad-app.web.app/v/" + d.sessionId + "?me=abc" }) }`,
  });
  await page.waitForSelector("#device-link:not([hidden])");
  await page.click("#device-open");
  await page.waitForFunction(() => document.querySelector("#device-email")?.href.includes("me%3Dabc"));
  const calls = await page.evaluate(() => window.__fake.calls);
  assert(calls.some((c) => c.name === "personalLink" && c.data.sessionId === "s1"), JSON.stringify(calls));
  assert(!errors.length, errors.join("; "));
  await context.close();
});

await test("Same name: asks if it's you, and a different person joins as Sam 2", async () => {
  const { page, context, errors } = await openPlan(browser, base, { setup: setupScript(potluckSeed()) });
  await page.waitForSelector("#potluck-step:not([hidden])");
  await page.click("[data-claim='pie']");
  await page.waitForSelector("#name-step:not([hidden])");
  await page.fill("#name-input", "sam");
  await page.click("#name-form button[type=submit]");
  await page.waitForSelector("#same-name:not([hidden])");
  assert((await page.textContent("#same-name-q")).includes("already a Sam here"), await page.textContent("#same-name-q"));
  await page.click("#same-yes");
  assert(await page.isVisible("#same-name-help"), "explains the personal link");
  await page.click("#same-new");
  await page.waitForFunction(() => window.__fake.get("sessions/s1/members/web-user")?.name === "sam 2");
  await page.waitForFunction(() => window.__fake.get("sessions/s1/items/pie")?.claimedByID === "web-user");
  assert(!errors.length, errors.join("; "));
  await context.close();
});

await test("Get the app: the App Store card and the credit", async () => {
  const { page, context } = await openPlan(browser, base, { setup: setupScript(potluckSeed()), storage: named });
  await page.waitForSelector("#get-app:not([hidden])");
  assert((await page.getAttribute("#get-app", "href")).includes("apps.apple.com"), "App Store link");
  assert((await page.textContent(".made-by")).includes("Chip Mullins"), "credit");
  await context.close();
});

// ---------------------------------------------------------------------------
// Apple's place card (Phase 1)

const sora = near(0.05, 0.05);
await test("Place card: finds the winner in Apple Maps and shows Apple's card", async () => {
  const places = { "Sora Ramen": [
    P("Sora Ramen", { lat: sora.lat + 0.0003, lon: sora.lon }, { id: "Ifar" }),      // ~33 m
    P("Sorakaze Ramen", { lat: sora.lat, lon: sora.lon }, { id: "Iother" }),        // closer, other name
    P("Sora Ramen", { lat: sora.lat + 0.0001, lon: sora.lon }),                     // no Place ID
    P("The Sora Ramen", { lat: sora.lat + 0.0001, lon: sora.lon }, { id: "Ibest" }), // ~11 m: this one
    P("Sora Ramen", { lat: sora.lat + 0.01, lon: sora.lon }, { id: "Itoofar" }),     // ~1.1 km
  ] };
  const { page, context, errors } = await openPlan(browser, base, { setup: setupScript({ session: decidedSeed(30), places }), storage: named });
  await page.waitForSelector("#apple-card:not([hidden])");
  assert((await page.textContent("#website")) === "Menu", "website row is just the menu now");
  const before = await page.evaluate(() => window.__mk.calls.filter((c) => c === "Sora Ramen").length);
  assert(before === 0, "no lookup until tapped");
  await page.click("#apple-card");
  await page.waitForSelector("#place-card[open] .stub-place-detail");
  const shown = await page.evaluate(() => window.__mk.placeDetail);
  assert(shown.id === "Ibest" && shown.displaysMap === true, JSON.stringify(shown));
  await page.click("#place-card-close");
  await page.waitForFunction(() => !document.querySelector("#place-card").open);
  await page.waitForFunction(() => window.__mk.placeDetailDestroyed === 1);   // the close event is async
  await page.click("#apple-card");   // second open: no second search
  await page.waitForSelector("#place-card[open] .stub-place-detail");
  const after = await page.evaluate(() => window.__mk.calls.filter((c) => c === "Sora Ramen").length);
  assert(after === 1, `searches: ${after}`);
  assert(!errors.length, errors.join("; "));
  await context.close();
});

await test("Place card: says so when Apple Maps doesn't have it", async () => {
  const places = { "Sora Ramen": [P("Sora Sushi", sora, { id: "Ix" })] };
  const { page, context, errors } = await openPlan(browser, base, { setup: setupScript({ session: decidedSeed(30), places }), storage: named });
  await page.click("#apple-card");
  await page.waitForFunction(() => document.querySelector("#apple-card").textContent === "Not on Apple Maps");
  assert(await page.isDisabled("#apple-card"), "disabled");
  assert(!(await page.evaluate(() => document.querySelector("#place-card").open)), "no card");
  assert(!errors.length, errors.join("; "));
  await context.close();
});

await test("Place card: hidden for your own places", async () => {
  const mine = { ...opt("Grandma's", sora), id: "custom|abc" };
  const session = decidedSeed(30, { options: [mine], winnerID: mine.id });
  const { page, context } = await openPlan(browser, base, { setup: setupScript({ session }), storage: named });
  await page.waitForSelector("#decided-step:not([hidden])");
  assert(await page.isHidden("#apple-card"), "no Apple card for a custom place");
  assert((await page.textContent("#website")) === "Menu & hours", "website keeps its label");
  await context.close();
});

// ---------------------------------------------------------------------------
// Light and dark (theme.js), and the lines between an order's steps

await test("Light mode: follows the device, the button switches it, and it's remembered", async () => {
  for (const device of ["light", "dark"]) {
    const other = device === "light" ? "dark" : "light";
    const context = await browser.newContext({ colorScheme: device });
    const { page, errors } = await openPlan(browser, base, { context, storage: named,
      setup: setupScript({ session: { mode: "vote", status: "decided", winnerID: "w",
        options: [{ id: "w", name: "Sora Ramen", category: "Ramen", latitude: LEX.lat, longitude: LEX.lon }] } }) });
    await page.waitForFunction(() => window.__mk.map);
    const look = () => page.evaluate(() => ({ theme: document.documentElement.dataset.theme, map: window.__mk.map?.colorScheme,
      bg: getComputedStyle(document.body).backgroundColor, bar: document.querySelector('meta[name="theme-color"]').content,
      label: document.getElementById("theme-toggle").getAttribute("aria-label") }));
    const want = { light: ["rgb(247, 244, 238)", "#F7F4EE", "Switch to dark mode"], dark: ["rgb(11, 11, 15)", "#0B0B0F", "Switch to light mode"] };
    const check = (l, t) => assert(l.theme === t && l.map === t && [l.bg, l.bar, l.label].join() === want[t].join(), `${device} device, want ${t}: ${JSON.stringify(l)}`);
    check(await look(), device);
    await page.click("#theme-toggle");
    check(await look(), other);
    // Remembered on the setup pages too, before anything else runs.
    for (const path of ["/order", "/potluck"]) {
      await page.goto(base + path);
      assert(await page.evaluate(() => document.documentElement.dataset.theme) === other, `${path} remembers ${other}`);
    }
    assert(!errors.length, errors.join("; "));
    await context.close();
  }
});

await test("Order: the lines between steps fill as it moves along", async () => {
  for (const [stage, filled] of [["collecting", 0], ["placed", 1], ["arrived", 2]]) {
    const { page, context, errors } = await openPlan(browser, base, { setup: setupScript(orderSeed({ order: { stage } })), storage: named });
    await page.waitForSelector("#order-step:not([hidden])");
    assert(await page.$$eval(".od-line", (l) => l.length) === 2, "two lines");
    assert(await page.$$eval(".od-line.filled", (l) => l.length) === filled, `${stage}: ${filled} filled`);
    assert(!errors.length, errors.join("; "));
    await context.close();
  }
});

export { browser, base, setupScript, basePlaces, named, P, near, LEX, HOUR };
if (!process.env.MORE_TESTS) {
  const failed = summary();
  await browser.close();
  server.close();
  process.exit(failed ? 1 : 0);
}

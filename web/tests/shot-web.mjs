// node web/tests/shot-web.mjs: screenshots of /potluck and the potluck page (host and guest) at desktop and phone sizes.
import { loadPlaywright, serve, openPlan } from "./harness.mjs";
const { chromium } = await loadPlaywright();
const { server, base } = await serve();
const browser = await chromium.launch();
const now = Date.now();
const seed = (host) => ({
  "sessions/s1": { title: "PayHOA holiday potluck", mode: "potluck", status: "open", options: [], hosts: [], joinCode: "K7Q4MZ",
    createdBy: host ? "web-user" : "host", createdByName: "Chip", createdAt: { __ts: now }, address: "Break room, 2nd floor", allowsExtras: true,
    meetTime: { __ts: now + 3 * 86400000 }, note: "Bring a container for leftovers" },
  "sessions/s1/members/host": { id: "host", name: host ? "Ana" : "Chip" },
  "sessions/s1/members/web-user": { id: "web-user", name: host ? "Chip" : "Dana" },
  "sessions/s1/items/main": { id: "main", name: "Main dish", addedBy: "Chip", addedByID: "host", claimedBy: "Chip", claimedByID: "host", status: "needed", extra: false, createdAt: { __ts: now - 9000 } },
  "sessions/s1/items/desserts": { id: "desserts", name: "Desserts", addedBy: "Chip", addedByID: "host", status: "needed", extra: false, spots: 3, createdAt: { __ts: now - 8000 } },
  "sessions/s1/items/sides": { id: "sides", name: "Sides", addedBy: "Chip", addedByID: "host", status: "needed", extra: false, spots: 4, createdAt: { __ts: now - 7000 } },
  "sessions/s1/items/drinks": { id: "drinks", name: "Drinks", addedBy: "Chip", addedByID: "host", status: "needed", extra: false, createdAt: { __ts: now - 6500 } },
  "sessions/s1/items/plates": { id: "plates", name: "Plates & cups", addedBy: "Chip", addedByID: "host", status: "needed", extra: false, createdAt: { __ts: now - 6400 } },
  "sessions/s1/items/d1": { id: "d1", name: "Brownies", addedBy: "Sam", addedByID: "sam", claimedBy: "Sam", claimedByID: "sam", status: "needed", extra: false, spotOf: "desserts", createdAt: { __ts: now - 2000 } },
  "sessions/s1/items/s1": { id: "s1", name: "Mac & cheese", addedBy: "Jo", addedByID: "jo", claimedBy: "Jo", claimedByID: "jo", status: "needed", extra: false, spotOf: "sides", createdAt: { __ts: now - 1500 } },
  "sessions/s1/items/e1": { id: "e1", name: "Deviled eggs", addedBy: "Rob", addedByID: "rob", claimedBy: "Rob", claimedByID: "rob", status: "needed", extra: true, createdAt: { __ts: now - 1000 } },
});
const shots = [];
async function plan(name, width, host, extra = async () => {}) {
  const context = await browser.newContext({ viewport: { width, height: width > 900 ? 900 : 860 } });
  const { page, errors } = await openPlan(browser, base, { context,
    setup: `window.__seed = ${JSON.stringify(seed(host))}; window.__mk = { places: {}, delay: {}, calls: [] };`,
    storage: { "forkroad.name": host ? "Chip" : "Dana" }, query: host ? "?new=1" : "" });
  await page.waitForSelector("#potluck-step:not([hidden])");
  await extra(page);
  await page.waitForTimeout(250);
  await page.screenshot({ path: `/tmp/${name}.png`, fullPage: true });
  if (errors.length) console.log(name, errors);
  shots.push(name);
  await context.close();
}
async function create(name, width) {
  const context = await browser.newContext({ viewport: { width, height: width > 900 ? 900 : 860 } });
  const { readFileSync } = await import("node:fs");
  const stub = readFileSync(new URL("./stubs/firebase.js", import.meta.url), "utf8");
  await context.route(/gstatic\.com\/firebasejs/, (r) => r.fulfill({ contentType: "text/javascript", body: stub }));
  await context.route(/fonts\.(googleapis|gstatic)\.com/, (r) => r.fulfill({ body: "" }));
  const page = await context.newPage();
  await page.goto(`${base}/potluck`);
  await page.fill("#np-title", "PayHOA holiday potluck");
  await page.fill("#np-item", "Main dish"); await page.click("#np-item-add");
  await page.fill("#np-item", "Desserts"); await page.click("#np-item-add");
  await page.selectOption(".np-spots >> nth=1", "3");
  await page.screenshot({ path: `/tmp/${name}.png`, fullPage: true });
  shots.push(name);
  await context.close();
}
await create("create-desktop", 1440);
await create("create-phone", 400);
await plan("host-desktop", 1440, true);
await plan("host-desktop-edit", 1440, true, async (p) => { await p.click("#pl-list-toggle"); await p.click("[data-item-menu='drinks']"); await p.click("#pl-people-open"); });
await plan("host-phone-edit", 400, true, async (p) => { await p.click("#pl-list-toggle"); await p.click("[data-item-menu='drinks']"); await p.click("[data-item-mode='reason']"); });
await plan("guest-desktop", 1440, false);
await plan("host-phone", 400, true);
await plan("guest-phone", 400, false);
console.log(shots.join(" "));
await browser.close();
server.close();

// node web/tests/shot-potluck.mjs: screenshots of the potluck page (categories, device link, get-app card).
import { loadPlaywright, serve, openPlan } from "./harness.mjs";
const { chromium } = await loadPlaywright();
const { server, base } = await serve();
const browser = await chromium.launch();
const now = Date.now();
const seed = {
  "sessions/s1": { title: "PayHOA holiday potluck", mode: "potluck", status: "open", options: [], hosts: [], joinCode: "K7Q4MZ",
    createdBy: "host", createdByName: "Chip", createdAt: { __ts: now }, address: "Break room", allowsExtras: true,
    meetTime: { __ts: now + 3 * 86400000 } },
  "sessions/s1/members/host": { id: "host", name: "Chip" },
  "sessions/s1/members/web-user": { id: "web-user", name: "Dana" },
  "sessions/s1/items/main": { id: "main", name: "Main dish", addedBy: "Chip", addedByID: "host", claimedBy: "Chip", claimedByID: "host", status: "needed", extra: false, createdAt: { __ts: now - 5000 } },
  "sessions/s1/items/desserts": { id: "desserts", name: "Desserts", addedBy: "Chip", addedByID: "host", status: "needed", extra: false, spots: 3, createdAt: { __ts: now - 4000 } },
  "sessions/s1/items/sides": { id: "sides", name: "Sides", addedBy: "Chip", addedByID: "host", status: "needed", extra: false, spots: 4, createdAt: { __ts: now - 3000 } },
  "sessions/s1/items/d1": { id: "d1", name: "Brownies", addedBy: "Sam", addedByID: "sam", claimedBy: "Sam", claimedByID: "sam", status: "needed", extra: false, spotOf: "desserts", createdAt: { __ts: now - 2000 } },
  "sessions/s1/items/d2": { id: "d2", name: "Desserts", addedBy: "Dana", addedByID: "web-user", claimedBy: "Dana", claimedByID: "web-user", status: "needed", extra: false, spotOf: "desserts", tbd: true, createdAt: { __ts: now - 1000 } },
};
const { page } = await openPlan(browser, base, {
  setup: `window.__seed = ${JSON.stringify(seed)}; window.__mk = { places: {}, delay: {}, calls: [] };`,
  storage: { "forkroad.name": "Dana" },
  callables: `{ personalLink: () => ({ url: "https://forkroad-app.web.app/v/s1?me=abc" }) }`,
});
await page.setViewportSize({ width: 420, height: 900 });
await page.waitForSelector("#potluck-step:not([hidden])");
await page.click("[data-spot='desserts']").catch(() => {});
await page.screenshot({ path: "/tmp/potluck-top.png", fullPage: true });
await page.click("#device-open");
await page.waitForTimeout(400);
await page.locator("#device-link").scrollIntoViewIfNeeded();
await page.screenshot({ path: "/tmp/potluck-bottom.png", fullPage: true });
await browser.close();
server.close();

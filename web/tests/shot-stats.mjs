// Renders the stats page with made-up numbers (no Firebase) and saves a
// screenshot: node tests/shot-stats.mjs /tmp/stats.png
import { serve, loadPlaywright } from "./harness.mjs";

const out = process.argv[2] || "/tmp/stats.png";
const days = [];
for (let i = 40; i >= 0; i--) days.push(new Date(Date.now() - i * 86400000).toISOString().slice(0, 10));
const stats = {}, groups = {};
days.forEach((d, i) => {
  stats[d] = { activeDevices: 20 + (i % 7), activeIos: 14 + (i % 5), activeAndroid: 6 + (i % 3), newDevices: 4, newIos: 3, newAndroid: 1,
    returnD1: 2, returnD7: 1, returnD30: i % 3 === 0 ? 1 : 0, spins: 30 + i, groupsVote: 2, groupsSpin: 1, groupsOrder: i % 4 === 0 ? 1 : 0,
    webVisitors: 5, webVotes: 3, webPicks: 1 };
  groups[d] = { funnel: { vote: { started: 2, withFriends: 2, decided: 1, timed: 1, people: 7 }, spin: { started: 1, withFriends: 1, decided: 1, timed: 0, people: 3 },
    order: { started: i % 4 === 0 ? 1 : 0, withFriends: i % 4 === 0 ? 1 : 0, decided: i % 4 === 0 ? 1 : 0, timed: 0, people: i % 4 === 0 ? 5 : 0 } },
    filters: { any: 1, noFastFood: 1, localOnly: 1, noCoffeeSweets: 0, bars: 0, maxMiles: 0 },
    orders: { groups: i % 4 === 0 ? 1 : 0, orders: i % 4 === 0 ? 4 : 0, placed: i % 4 === 0 ? 1 : 0, receipts: i % 4 === 0 ? 1 : 0,
      arrived: i % 4 === 0 ? 1 : 0, shares: i % 4 === 0 ? 3 : 0, paid: i % 4 === 0 ? 2 : 0, totalCents: i % 4 === 0 ? 7400 : 0 } };
});
const fake = `
const data = { stats: ${JSON.stringify(stats)}, statsGroups: ${JSON.stringify(groups)} };
export const initializeApp = () => ({}); export const getAuth = () => ({});
export const onAuthStateChanged = (a, cb) => setTimeout(() => cb({ uid: "me", email: "chip@example.com", isAnonymous: false }), 0);
export const signInWithPopup = async () => {}; export class GoogleAuthProvider {} export const signOut = async () => {};
export const getFirestore = () => ({}); export const doc = (db, ...p) => ({ path: p.join("/") });
export const getDoc = async () => ({ exists: () => true, data: () => ({}) });
export const collection = (db, name) => ({ name }); export const documentId = () => "id";
export const where = (f, op, v) => ({ v }); export const query = (c, w) => ({ name: c.name, from: w.v });
export const getDocs = async (q) => ({ docs: Object.entries(data[q.name]).filter(([d]) => d >= q.from).map(([id, v]) => ({ id, data: () => v })) });
`;
const pw = await loadPlaywright();
const { server, base } = await serve();
const browser = await pw.chromium.launch();
const context = await browser.newContext({ viewport: { width: 1100, height: 900 } });
await context.route(/gstatic\.com\/firebasejs/, (r) => r.fulfill({ contentType: "text/javascript", body: fake }));
await context.route(/fonts\.(googleapis|gstatic)\.com/, (r) => r.fulfill({ body: "" }));
const page = await context.newPage();
const errors = [];
page.on("pageerror", (e) => errors.push(String(e)));
await page.goto(`${base}/stats.html`);
await page.waitForSelector("#dashboard:not([hidden])");
await page.waitForSelector("#funnel tbody tr");
await page.screenshot({ path: out, fullPage: true });
console.log(errors.length ? "ERRORS: " + errors.join("; ") : "no errors");
await browser.close();
server.close();

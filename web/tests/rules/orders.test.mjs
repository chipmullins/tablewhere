// Firestore rules checks for Order together.
// Run from web/:  npx firebase emulators:exec --only firestore "node tests/rules/orders.test.mjs"
// (needs: npm i -D @firebase/rules-unit-testing firebase)
import { readFileSync } from "node:fs";
import assert from "node:assert/strict";
import { initializeTestEnvironment, assertSucceeds, assertFails } from "@firebase/rules-unit-testing";
import { doc, setDoc, updateDoc, getDoc, getDocs, deleteDoc, collection, deleteField, Timestamp } from "firebase/firestore";

const env = await initializeTestEnvironment({
  projectId: "tablewhere-rules-test",
  firestore: { rules: readFileSync(new URL("../../firestore.rules", import.meta.url), "utf8") },
});

const place = { id: "p1", name: "Pepper's Mexican Grill", category: "Mexican", latitude: 38.04, longitude: -84.5, addedBy: "Chip", addedByID: "chip" };
const later = Timestamp.fromMillis(Date.now() + 60 * 60 * 1000);
const session = (extra = {}) => ({
  title: "Lunch order", joinCode: "ABC123", createdBy: "chip", createdByName: "Chip", mode: "order", status: "open",
  options: [place], winnerID: "p1", closesAt: later,
  order: { stage: "collecting", kind: "pickup", venmo: "chip-m", ordered: {}, splitEvenly: false }, ...extra,
});
const as = (uid) => env.authenticatedContext(uid).firestore();
let passed = 0;
async function check(name, fn) { await env.clearFirestore(); await fn(); passed++; console.log("ok -", name); }
async function seed(data = session()) {
  await env.withSecurityRulesDisabled(async (ctx) => { await setDoc(doc(ctx.firestore(), "sessions/s1"), data); });
}
const sam = { name: "Sam", text: "Chicken burrito bowl, extra guac", priceCents: 1325 };

await check("organizer creates an order group", async () => {
  await assertSucceeds(setDoc(doc(as("chip"), "sessions/s1"), session()));
});
await check("an order needs exactly one place and a valid stage", async () => {
  await assertFails(setDoc(doc(as("chip"), "sessions/s1"), session({ options: [] })));
  await assertFails(setDoc(doc(as("chip"), "sessions/s1"), session({ order: { stage: "arrived" } })));
  await assertFails(setDoc(doc(as("chip"), "sessions/s1"), session({ order: { stage: "collecting", secret: 1 } })));
});
await check("a friend adds their order and marks only themselves ordered", async () => {
  await seed();
  await assertSucceeds(setDoc(doc(as("sam"), "sessions/s1/orders/sam"), sam));
  await assertSucceeds(updateDoc(doc(as("sam"), "sessions/s1"), { "order.ordered.sam": true }));
  await assertFails(updateDoc(doc(as("sam"), "sessions/s1"), { "order.ordered.priya": true }));
  await assertFails(updateDoc(doc(as("sam"), "sessions/s1"), { "order.stage": "placed" }));
  await assertSucceeds(updateDoc(doc(as("sam"), "sessions/s1"), { "order.ordered.sam": deleteField() }));
});
await check("no writing someone else's order, or a share for yourself", async () => {
  await seed();
  await assertFails(setDoc(doc(as("sam"), "sessions/s1/orders/priya"), sam));
  await assertFails(setDoc(doc(as("sam"), "sessions/s1/orders/sam"), { ...sam, shareCents: 0 }));
  await assertFails(setDoc(doc(as("sam"), "sessions/s1/orders/sam"), { ...sam, text: "x".repeat(301) }));
});
await check("orders are private to their owner and the organizer", async () => {
  await seed();
  await assertSucceeds(setDoc(doc(as("sam"), "sessions/s1/orders/sam"), sam));
  await assertSucceeds(getDoc(doc(as("sam"), "sessions/s1/orders/sam")));
  await assertSucceeds(getDoc(doc(as("chip"), "sessions/s1/orders/sam")));
  await assertSucceeds(getDocs(collection(as("chip"), "sessions/s1/orders")));
  await assertFails(getDoc(doc(as("priya"), "sessions/s1/orders/sam")));
  await assertFails(getDocs(collection(as("priya"), "sessions/s1/orders")));
});
await check("after the order-by time, no new or changed orders", async () => {
  await seed(session({ closesAt: Timestamp.fromMillis(Date.now() - 1000) }));
  await assertFails(setDoc(doc(as("sam"), "sessions/s1/orders/sam"), sam));
  await assertFails(updateDoc(doc(as("sam"), "sessions/s1"), { "order.ordered.sam": true }));
});
await check("once placed: organizer sets shares, friend can only say they paid", async () => {
  await seed();
  await assertSucceeds(setDoc(doc(as("sam"), "sessions/s1/orders/sam"), sam));
  await assertSucceeds(updateDoc(doc(as("chip"), "sessions/s1"), { "order.stage": "placed", "order.totalCents": 7400 }));
  await assertFails(updateDoc(doc(as("sam"), "sessions/s1/orders/sam"), { text: "Changed my mind" }));
  await assertFails(updateDoc(doc(as("sam"), "sessions/s1/orders/sam"), { shareCents: 1 }));
  await assertSucceeds(updateDoc(doc(as("chip"), "sessions/s1/orders/sam"), { shareCents: 1676, itemsCents: 1325, lines: [] }));
  await assertFails(updateDoc(doc(as("sam"), "sessions/s1/orders/sam"), { paid: true, paidBy: "chip" }));
  await assertSucceeds(updateDoc(doc(as("sam"), "sessions/s1/orders/sam"), { paid: true, paidBy: "sam" }));
});
await check("friends can't add places to an order or turn it into a vote", async () => {
  await seed();
  await assertFails(updateDoc(doc(as("sam"), "sessions/s1"), {
    options: [place, { ...place, id: "p2", addedByID: "sam" }], picksBy: { sam: "p2" } }));
  await assertFails(updateDoc(doc(as("chip"), "sessions/s1"), { mode: "vote" }));
});

await check("only the organizer marks it covered or saves the receipt", async () => {
  await seed(session({ order: { stage: "placed", kind: "pickup", ordered: {}, splitEvenly: false } }));
  await assertFails(updateDoc(doc(as("sam"), "sessions/s1"), { "order.covered": true }));
  await assertSucceeds(updateDoc(doc(as("chip"), "sessions/s1"), { "order.covered": true }));
  await assertSucceeds(updateDoc(doc(as("chip"), "sessions/s1"), {
    "order.totalCents": 2400, "order.receipt": { tax: 0, fees: 0, tip: 300, discount: 0, lines: [] } }));
  await assertFails(updateDoc(doc(as("chip"), "sessions/s1"), { "order.receipt": { secret: 1 } }));
});

// Every step the 1.5 apps take, in order: they list orders even when there can't be any.
for (const mode of ["vote", "spin", "plan", "potluck", "order"]) {
  await check(`the organizer can end a ${mode} group for everyone`, async () => {
    const { order, ...rest } = session({ mode });
    await seed(mode === "order" ? { ...rest, order } : rest);
    await env.withSecurityRulesDisabled(async (ctx) => {
      const at = (path, data) => setDoc(doc(ctx.firestore(), `sessions/s1/${path}`), data);
      await at("members/chip", { name: "Chip" });
      await at("members/sam", { name: "Sam" });
      if (mode === "vote") await at("votes/sam", { voterID: "sam", optionID: "p1" });
      if (mode === "order") await at("orders/sam", sam);
    });
    await assertFails(getDocs(collection(as("sam"), "sessions/s1/orders")));
    for (const name of ["votes", "rsvps", "eta", "items", "orders", "members"]) {
      const found = await assertSucceeds(getDocs(collection(as("chip"), `sessions/s1/${name}`)));
      for (const d of found.docs) await assertSucceeds(deleteDoc(d.ref));
    }
    await assertSucceeds(deleteDoc(doc(as("chip"), "sessions/s1")));
  });
}

await env.cleanup();
assert.ok(passed > 0);
console.log(`${passed} rules checks passed`);

// Order together's JS logic against the same cases as the Kotlin and Swift
// tests (OrderTogetherTests): node web/tools/test-order-core.mjs
import assert from "node:assert/strict";
import * as O from "../public/order-core.js";

let passed = 0;
const test = (name, fn) => { fn(); passed++; };

const receiptText = [
  "PEPPER'S MEXICAN GRILL", "ORDER #4471 PICKUP", "CHKN BRTO BWL        10.75", "  + GUAC              2.50",
  "3 VEG TACO           11.00", "STK QUESADILLA       12.25", "CARNE ASADA BWL      12.50", "CHIPS/SALSA           3.50",
  "LG QUESO              6.00", "SUBTOTAL             58.50", "TAX                   3.51", "SERVICE FEE           2.99",
  "TIP                   9.00", "TOTAL                74.00", "VISA ****4417        74.00",
].join("\n");

test("money", () => {
  assert.equal(O.parseMoney("$13.25"), 1325); assert.equal(O.parseMoney("13"), 1300); assert.equal(O.parseMoney("13.5"), 1350);
  assert.equal(O.parseMoney("13,25"), 1325); assert.equal(O.parseMoney("-2.50"), -250);
  assert.equal(O.parseMoney("thirteen"), null); assert.equal(O.parseMoney(""), null);
  assert.equal(O.formatMoney(1325), "$13.25"); assert.equal(O.formatMoney(5), "$0.05"); assert.equal(O.formatMoney(-250), "-$2.50");
});
test("parses the receipt", () => {
  const r = O.parseReceipt(receiptText);
  assert.deepEqual(r.lines.map((l) => l.text), ["CHKN BRTO BWL", "GUAC", "VEG TACO", "STK QUESADILLA", "CARNE ASADA BWL", "CHIPS/SALSA", "LG QUESO"]);
  assert.ok(r.lines[1].isModifier); assert.equal(r.lines[2].quantity, 3);
  assert.equal(O.itemsCents(r), 5850); assert.equal(r.subtotal, 5850);
  assert.equal(r.tax, 351); assert.equal(r.fees, 299); assert.equal(r.tip, 900); assert.equal(r.total, 7400);
  assert.ok(O.addsUp(r));
});
test("parses an order email", () => {
  const r = O.parseReceipt(["1x Pad Thai $14.00", "Add shrimp $3.00", "2 x Spring Rolls $8.00", "Subtotal: $25.00",
    "Delivery Fee: $3.99", "Service Fee: $2.25", "Promo: -$5.00", "Taxes: $1.75", "Dasher Tip: $4.00", "Total: $31.99", "Paid with Visa"].join("\n"));
  assert.deepEqual(r.lines.map((l) => l.text), ["Pad Thai", "Add shrimp", "Spring Rolls"]);
  assert.ok(r.lines[1].isModifier); assert.equal(r.lines[2].quantity, 2);
  assert.equal(r.fees, 624); assert.equal(r.discount, 500); assert.equal(r.tax, 175); assert.equal(r.tip, 400);
  assert.equal(O.expectedTotal(r), 3199); assert.ok(O.addsUp(r));
});
test("tax flags and lowercase", () => {
  const r = O.parseReceipt(["cheeseburger 9.50 T", "fries $ 3.25 T", "subtotal 12.75", "sales tax 0.77", "total 13.52"].join("\n"));
  assert.deepEqual(r.lines.map((l) => l.text), ["cheeseburger", "fries"]);
  assert.equal(O.itemsCents(r), 1275); assert.equal(r.tax, 77); assert.ok(O.addsUp(r));
});
test("doesn't add up", () => { assert.ok(!O.addsUp(O.parseReceipt("BURGER 10.00\nTOTAL 12.00"))); });
test("food that sounds like a payment", () => {
  const r = O.parseReceipt("Cashew Chicken 13.50\nTri Tip Sandwich 14.00\nBag of Chips 2.00\nDelivery Special Pizza 9.00\nKick Off Platter 20.00\nTax 1.00\nTotal 59.50");
  assert.deepEqual(r.lines.map((l) => l.cents), [1350, 1400, 200, 900, 2000]);
  assert.deepEqual([r.tax, r.tip, r.fees, r.discount, r.total], [100, 0, 0, 0, 5950]); assert.ok(O.addsUp(r));
});
test("real payment lines still skipped", () => {
  const r = O.parseReceipt("Burger 10.00\nTax 0.60\nTotal 10.60\nCash 20.00\nVISA1234 10.60\nChange 9.40");
  assert.deepEqual(r.lines.map((l) => l.cents), [1000]);
  assert.deepEqual([r.tax, r.tip, r.fees, r.discount, r.total], [60, 0, 0, 0, 1060]); assert.ok(O.addsUp(r));
});
test("bag fee and discount between items", () => {
  const r = O.parseReceipt("Paper Bag 0.10\nBurger 10.00\n20% off 2.00\nFries 3.00\nTotal 11.10");
  assert.deepEqual(r.lines.map((l) => l.cents), [1000, 300]);
  assert.deepEqual([r.tax, r.tip, r.fees, r.discount, r.total], [0, 0, 10, 200, 1110]); assert.ok(O.addsUp(r));
});
test("suggested tips aren't added", () => {
  const r = O.parseReceipt("Burger 10.00\nTax 0.60\nTotal 10.60\n18% Tip 1.80\n20% Tip 2.00\n22% Tip 2.20");
  assert.deepEqual(r.lines.map((l) => l.cents), [1000]);
  assert.deepEqual([r.tax, r.tip, r.fees, r.discount, r.total], [60, 0, 0, 0, 1060]); assert.ok(O.addsUp(r));
});
test("one percentage tip counts", () => {
  const r = O.parseReceipt("Burger 10.00\nGratuity (18%) 1.80\nTotal 11.80");
  assert.deepEqual(r.lines.map((l) => l.cents), [1000]);
  assert.deepEqual([r.tax, r.tip, r.fees, r.discount, r.total], [0, 180, 0, 0, 1180]); assert.ok(O.addsUp(r));
});
test("total after the tip", () => {
  const r = O.parseReceipt("Burger 10.00\nTotal before tax 10.00\nTax 0.60\nTotal 10.60\nTip 2.00\nTotal 12.60");
  assert.deepEqual(r.lines.map((l) => l.cents), [1000]);
  assert.deepEqual([r.tax, r.tip, r.fees, r.discount, r.total], [60, 200, 0, 0, 1260]); assert.ok(O.addsUp(r));
});
test("thousands", () => {
  const r = O.parseReceipt("Catering 1,150.00\nTax 69.00\nTotal $1,219.00");
  assert.deepEqual(r.lines.map((l) => l.cents), [115000]);
  assert.deepEqual([r.tax, r.tip, r.fees, r.discount, r.total], [6900, 0, 0, 0, 121900]); assert.ok(O.addsUp(r));
});
test("shorthand fits", () => {
  for (const [a, b] of [["chkn", "chicken"], ["brto", "burrito"], ["bwl", "bowl"], ["veg", "veggie"], ["stk", "steak"]]) assert.ok(O.fits(a, b), a);
  assert.ok(!O.fits("taco", "tamale")); assert.ok(!O.fits("bwl", "bagel"));
});
test("matches lines to people", () => {
  const r = O.parseReceipt(receiptText);
  const orders = [["sam", "Chicken burrito bowl, no beans, extra guac"], ["priya", "3 veggie tacos, mild"], ["marcus", "Steak quesadilla"],
    ["dana", "Large queso"], ["chip", "Carne asada bowl"]].map(([id, text]) => ({ id, text }));
  assert.deepEqual(O.matchLines(r.lines, orders), ["sam", "sam", "priya", "marcus", "chip", null, "dana"]);
});
test("two people, same thing", () => {
  const owners = O.matchLines([O.line("CHKN BOWL", 1000), O.line("CHKN BOWL", 1000)], [{ id: "a", text: "chicken bowl" }, { id: "b", text: "Chicken bowl please" }]);
  assert.deepEqual(new Set(owners), new Set(["a", "b"]));
});
test("split adds up exactly", () => {
  const items = { sam: 1325, priya: 1100, marcus: 1225, dana: 950, chip: 1250 };
  const s = O.shares(items, 351 + 299 + 900);
  assert.equal(Object.values(s).reduce((a, b) => a + b), 7400); assert.equal(s.sam, 1676);
  const even = O.shares(items, 1001, true);
  assert.deepEqual(Object.keys(items).map((k) => even[k] - items[k]).sort(), [200, 200, 200, 200, 201]);
});
test("discount bigger than tip", () => { assert.deepEqual(O.shares({ a: 1000, b: 500 }, -300), { a: 800, b: 400 }); });
test("shared line", () => {
  const items = O.itemCents([O.line("BOWL", 1000), O.line("CHIPS", 350)], ["a", O.EVERYONE], ["a", "b", "c"]);
  assert.equal(items.a + items.b + items.c, 1350); assert.equal(items.a, 1117);
});
test("pay links", () => {
  assert.equal(O.cleanHandle("@chip-m", "@"), "chip-m"); assert.equal(O.cleanHandle("$chipm", "$"), "chipm");
  assert.equal(O.cleanHandle("no spaces allowed", "@"), null);
  assert.equal(O.venmoLink("chip-m", 1676, "Lunch at Pepper's"), "https://venmo.com/chip-m?txn=pay&amount=16.76&note=Lunch%20at%20Pepper%27s");
  assert.equal(O.cashAppLink("chipm", 1676), "https://cash.app/$chipm/16.76");
});
test("saved receipt round trip", () => {
  const r = O.receipt({ lines: [O.line("BOWL", 1000), O.line("GUAC", 250, 1, true), O.line("CHIPS", 350), O.line("TACO", 400)], tax: 100, fees: 50, tip: 200, total: 2350 });
  const owners = ["sam", "sam", O.EVERYONE, "chip"];
  const saved = O.savedReceipt(r, owners, new Set(["sam"]));
  assert.deepEqual(saved.lines.map((l) => l.text), ["CHIPS", "TACO"]);
  const back = O.rebuildReceipt(JSON.parse(JSON.stringify(saved)), [{ id: "sam", lines: [r.lines[0], r.lines[1]] }]);
  assert.equal(O.expectedTotal(back.receipt), O.expectedTotal(r));
  assert.deepEqual(back.owners, owners); assert.ok(O.addsUp(back.receipt));
});
console.log(`order core: ${passed} passed`);

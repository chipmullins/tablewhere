// Order together's shared logic for the web: the same rules as
// OrderTogether.swift (PickerCore) and OrderTogether.kt (android/core), kept
// in step by hand. Tested by web/tools/test-order-core.mjs with the same cases.

export const EVERYONE = "*";
export const MAX_TEXT = 300;
export const MAX_NOTE = 120;

// MARK: Money (whole cents)

/** "$13.25", "13", "13.5", "13,25", "-2.50" → cents; null when it isn't a price. */
export function parseMoney(text) {
  const t = String(text ?? "").trim().replace(/ /g, "").replace(/\$/g, "");
  const m = t.match(/^(-)?(\d{1,5})(?:[.,](\d{1,2}))?$/);
  if (!m) return null;
  const frac = !m[3] ? 0 : m[3].length === 1 ? Number(m[3]) * 10 : Number(m[3]);
  const cents = Number(m[2]) * 100 + frac;
  return m[1] === "-" ? -cents : cents;
}

/** 1325 → "$13.25", -250 → "-$2.50". */
export function formatMoney(cents) {
  const sign = cents < 0 ? "-" : "";
  const a = Math.abs(Math.round(cents));
  return `${sign}$${Math.floor(a / 100)}.${String(a % 100).padStart(2, "0")}`;
}

/** 1676 → "16.76" (for pay links and number fields). */
export const plainMoney = (cents) => `${Math.floor(Math.abs(cents) / 100)}.${String(Math.abs(cents) % 100).padStart(2, "0")}`;

// MARK: Receipts

export const line = (text, cents, quantity = 1, isModifier = false) => ({ text, cents, quantity, isModifier });

export function receipt({ lines = [], subtotal = null, tax = 0, fees = 0, tip = 0, discount = 0, total = null } = {}) {
  return { lines, subtotal, tax, fees, tip, discount, total };
}
export const itemsCents = (r) => r.lines.reduce((a, l) => a + l.cents, 0);
/** Tax, fees and tip, less any discount: what's split on top of the items. */
export const extrasCents = (r) => r.tax + r.fees + r.tip - r.discount;
export const expectedTotal = (r) => itemsCents(r) + extrasCents(r);
/** The receipt's total, if it printed one, matches what was read. */
export const addsUp = (r) => r.total === null || r.total === undefined || r.total === expectedTotal(r);

const PRICE = /(-?)\$?\s?(\d{1,4}[.,]\d{2})\s*(?:[A-Z]{1,2})?\s*$/;
const QTY = /^(\d{1,2})\s*(?:x|×|@)?\s+(?=\D)/i;
const SKIP = ["visa", "mastercard", "amex", "discover card", "debit", "credit", "card #", "change due", "change",
  "cash", "tendered", "auth", "approval", "approved", "payment", "paid", "acct", "account", "ref #", "transaction"];
const MODIFIER_START = ["+", "add ", "extra ", "no ", "sub ", "w/ ", "with ", "side of ", "- ", "* ", "~ "];

function kindOf(label) {
  const l = label.toLowerCase();
  if (/\bsub\s*-?\s*total\b/.test(l)) return "subtotal";
  if (/\b(tax|taxes|sales tax|hst|gst|vat)\b/.test(l)) return "tax";
  if (/\b(tip|tips|gratuity)\b/.test(l)) return "tip";
  if (/\b(discount|promo|coupon|savings|off)\b/.test(l)) return "discount";
  if (/\b(fee|fees|delivery|service|bag|bags|small order|surcharge)\b/.test(l)) return "fee";
  if (/\b(total|amount due|balance due|grand total|order total)\b/.test(l)) return "total";
  return null;
}

const trimEndChars = (s, chars) => { let e = s.length; while (e > 0 && chars.includes(s[e - 1])) e--; return s.slice(0, e); };
const trimStartChars = (s, chars) => { let b = 0; while (b < s.length && chars.includes(s[b])) b++; return s.slice(b); };

/**
 * Reads receipt text (a photo's text, a screenshot or an order email) into
 * lines and amounts, like ReceiptParser in the apps.
 */
export function parseReceipt(text) {
  const lines = [];
  let subtotal = null, tax = 0, fees = 0, tip = 0, discount = 0, total = null;
  let inSummary = false;
  for (const raw of String(text ?? "").split(/\r?\n/)) {
    if (!raw.trim()) continue;
    const indented = raw.startsWith("  ") || raw.startsWith("\t");
    const ln = raw.trim();
    const pm = ln.match(PRICE);
    const label = trimEndChars((pm ? ln.slice(0, pm.index) : ln).trim(), ".: ").trim();
    const lower = label.toLowerCase();
    if (SKIP.some((s) => lower.startsWith(s) || lower === s.trim())) continue;
    const kind = kindOf(label);
    if (!pm) continue;
    let cents = parseMoney(pm[2]);
    if (cents === null) continue;
    if (pm[1] === "-") cents = -cents;
    if (kind) {
      inSummary = true;
      if (kind === "subtotal") subtotal = cents;
      else if (kind === "tax") tax += cents;
      else if (kind === "tip") tip += cents;
      else if (kind === "fee") fees += cents;
      else if (kind === "discount") discount += Math.abs(cents);
      else if (kind === "total" && total === null) total = cents;
      continue;
    }
    if (inSummary || !label) continue;
    if (cents < 0) { discount += -cents; continue; }
    const isModifier = lines.length > 0 && (indented || MODIFIER_START.some((m) => lower.startsWith(m)));
    const qty = isModifier ? null : label.match(QTY);
    const name = trimStartChars(qty ? label.slice(qty.index + qty[0].length) : label, "+-*~ ").trim();
    if (!name) continue;
    const quantity = qty ? Math.min(Math.max(Number(qty[1]), 1), 99) : 1;
    lines.push(line(name, cents, quantity, isModifier));
  }
  return receipt({ lines, subtotal, tax, fees, tip, discount, total });
}

/** Lowercase, "&" → "and", no apostrophes, other punctuation → spaces (Text.normalize). */
export function normalize(text) {
  const lowered = String(text ?? "").toLowerCase().replace(/&/g, " and ").replace(/[’']/g, "");
  return lowered.replace(/[^\p{L}\p{N}]/gu, " ").split(" ").filter(Boolean).join(" ");
}

const STOP = new Set(["a", "an", "the", "and", "with", "w", "of", "on", "no", "extra", "add", "side", "please", "pls",
  "my", "i", "want", "get", "large", "lg", "small", "sm", "medium", "md", "reg", "regular", "order"]);
export const MATCH_THRESHOLD = 0.5;

export const words = (text) => normalize(text).split(" ").filter((w) => w && !STOP.has(w) && /\p{L}/u.test(w));

/** "chkn" fits "chicken" (same first letter, its letters in order); "veg" fits "veggie". */
export function fits(short, long) {
  if (short === long) return true;
  if (short.length < 2 || long.length < 2 || short[0] !== long[0]) return false;
  if (long.startsWith(short) && short.length >= 3) return true;
  if (short.startsWith(long) && long.length >= 3) return true;
  if (short.length >= long.length) return false;
  let i = 0;
  for (const c of long) if (i < short.length && c === short[i]) i++;
  return i === short.length && short.length >= 3;
}

const stripS = (w) => w.replace(/s+$/, "");

/** 0…1: how much of the line's wording this order explains. */
export function matchScore(lineText, orderText) {
  const lw = words(lineText).map(stripS);
  const ow = words(orderText).map(stripS);
  if (!lw.length || !ow.length) return 0;
  const hits = lw.filter((l) => ow.some((o) => fits(l, o) || fits(o, l))).length;
  return hits / lw.length;
}

/**
 * For each receipt line, the id of the order it belongs to, or null. Best
 * matches first; on a tie the person with fewer lines so far gets it.
 * Modifiers follow the item above them. orders: [{ id, text }].
 */
export function matchLines(lines, orders) {
  const result = lines.map(() => null);
  const count = new Map();
  const scored = lines.map((l, i) => i).filter((i) => !lines[i].isModifier)
    .map((i) => ({ i, scores: orders.map((o) => ({ id: o.id, s: matchScore(lines[i].text, o.text) })) }))
    .map((x) => ({ ...x, best: x.scores.length ? Math.max(...x.scores.map((s) => s.s)) : 0 }))
    .sort((a, b) => b.best - a.best);
  for (const { i, scores, best } of scored) {
    if (best < MATCH_THRESHOLD) continue;
    const ties = scores.filter((s) => Math.abs(s.s - best) < 1e-9);
    ties.sort((a, b) => ((count.get(a.id) || 0) - (count.get(b.id) || 0))
      || (orders.findIndex((o) => o.id === a.id) - orders.findIndex((o) => o.id === b.id)));
    const pick = ties[0];
    result[i] = pick.id;
    count.set(pick.id, (count.get(pick.id) || 0) + 1);
  }
  let owner = null;
  for (let i = 0; i < lines.length; i++) {
    if (lines[i].isModifier) result[i] = owner; else owner = result[i];
  }
  return result;
}

// MARK: Splitting the bill

/** Splits cents by weights into whole cents that add up exactly (largest remainder). */
export function spread(cents, weights) {
  if (!weights.length) return [];
  const sum = weights.reduce((a, b) => a + b, 0);
  if (sum <= 0) return spread(cents, weights.map(() => 1));
  const raw = weights.map((w) => (cents * w) / sum);
  const base = raw.map((r) => (cents >= 0 ? Math.floor(r) : Math.ceil(r)));
  let left = cents - base.reduce((a, b) => a + b, 0);
  const step = left >= 0 ? 1 : -1;
  const order = raw.map((_, i) => i).sort((a, b) =>
    (Math.abs(raw[b] - base[b]) - Math.abs(raw[a] - base[a])) || (weights[b] - weights[a]) || (a - b));
  let k = 0;
  while (left !== 0 && order.length) {
    base[order[k % order.length]] += step;
    left -= step;
    k++;
  }
  return base;
}

/** Each person's share: their items plus a part of the extras, by order size or evenly. */
export function shares(itemCentsBy, extras, even = false) {
  const ids = Object.keys(itemCentsBy).sort();
  if (!ids.length) return {};
  const itemsTotal = ids.reduce((a, id) => a + itemCentsBy[id], 0);
  const weights = ids.map((id) => (even || itemsTotal <= 0 ? 1 : itemCentsBy[id]));
  const parts = spread(extras, weights);
  return Object.fromEntries(ids.map((id, i) => [id, itemCentsBy[id] + parts[i]]));
}

/** Each person's items from the matched receipt; a line owned by EVERYONE is shared evenly. */
export function itemCents(lines, owners, people) {
  const out = Object.fromEntries(people.map((p) => [p, 0]));
  lines.forEach((l, i) => {
    const who = owners[i];
    if (who === null || who === undefined) return;
    if (who === EVERYONE) spread(l.cents, people.map(() => 1)).forEach((c, j) => { out[people[j]] += c; });
    else out[who] = (out[who] || 0) + l.cents;
  });
  return out;
}

// MARK: Saved receipt (order.receipt) and pay links

/** What to save after sending: the bottom, and the lines no order holds (SavedReceipt). */
export function savedReceipt(r, owners, ordersHeld) {
  const lines = [];
  r.lines.forEach((l, i) => {
    const owner = owners[i];
    if (owner && !ordersHeld.has(owner)) lines.push({ ...l, owner });
  });
  const out = { tax: r.tax, fees: r.fees, tip: r.tip, discount: r.discount, lines: lines.slice(0, 40) };
  if (typeof r.total === "number") out.total = r.total;
  return out;
}

/** The receipt as sent, back together: each order's lines, then the others. orders: [{ id, lines }]. */
export function rebuildReceipt(saved, orders) {
  const lines = [], owners = [];
  for (const o of orders) for (const l of o.lines || []) { lines.push(line(l.text, l.cents, l.quantity || 1, !!l.isModifier)); owners.push(o.id); }
  for (const l of saved?.lines || []) {
    if (typeof l.text !== "string" || typeof l.cents !== "number" || typeof l.owner !== "string") continue;
    lines.push(line(l.text, l.cents, l.quantity || 1, !!l.isModifier));
    owners.push(l.owner);
  }
  const n = (k) => (typeof saved?.[k] === "number" ? saved[k] : 0);
  return { receipt: receipt({ lines, tax: n("tax"), fees: n("fees"), tip: n("tip"), discount: n("discount"),
    total: typeof saved?.total === "number" ? saved.total : null }), owners };
}

/** "@chip-m" → "chip-m"; null if it isn't a plausible handle. */
export function cleanHandle(raw, prefix) {
  if (raw === null || raw === undefined) return null;
  const h = trimStartChars(String(raw).trim(), prefix + "@$").trim();
  return /^[A-Za-z0-9_.-]{1,30}$/.test(h) ? h : null;
}

const formEncode = (s) => encodeURIComponent(s).replace(/[!'()]/g, (c) => "%" + c.charCodeAt(0).toString(16).toUpperCase());
export const venmoLink = (handle, cents, note) => `https://venmo.com/${handle}?txn=pay&amount=${plainMoney(cents)}&note=${formEncode(note)}`;
export const cashAppLink = (handle, cents) => `https://cash.app/$${handle}/${plainMoney(cents)}`;

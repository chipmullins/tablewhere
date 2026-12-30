// Tablewhere stats page: https://forkroad-app.web.app/stats
// Reads stats/{yyyy-mm-dd} (anonymous daily counts written by the app, the
// iMessage app, and the vote page). Only admins can read them; an admin is a
// Google account with a document at admins/{uid} (see firestore.rules).
import { initializeApp } from "https://www.gstatic.com/firebasejs/10.12.2/firebase-app.js";
import {
  getAuth, onAuthStateChanged, signInWithPopup, GoogleAuthProvider, signOut
} from "https://www.gstatic.com/firebasejs/10.12.2/firebase-auth.js";
import {
  getFirestore, doc, getDoc, collection, query, where, getDocs, documentId
} from "https://www.gstatic.com/firebasejs/10.12.2/firebase-firestore.js";

const $ = (id) => document.getElementById(id);
const sections = ["loading", "signin", "not-admin", "error", "dashboard"];
const show = (id) => sections.forEach((s) => { $(s).hidden = s !== id; });
const fail = (message) => { $("error-text").textContent = message; show("error"); };

let firebaseConfig;
try {
  ({ firebaseConfig } = await import("./firebase-config.js"));
} catch {
  fail("This page isn’t set up yet. (Missing firebase-config.js — see the README.)");
  throw new Error("Missing firebase-config.js");
}

const app = initializeApp(firebaseConfig);
const auth = getAuth(app);
const db = getFirestore(app);

// What's counted, in the order the table shows it. Matches UsageStat in the app.
const FIELDS = [
  ["activeDevices", "Active devices"],
  ["newDevices", "New devices"],
  ["spins", "Spins"],
  ["eatInSpins", "Eat in spins"],
  ["groupsVote", "Group votes"],
  ["groupsSpin", "Group spins"],
  ["groupsPlan", "Plans sent (I’ll pick)"],
  ["groupsPotluck", "Potlucks started"],
  ["groupsOrder", "Group orders started"],
  ["rsvps", "RSVPs"],
  ["groupPicks", "Places added to groups"],
  ["customPlaces", "Own restaurants added"],
  ["plansWithTime", "Plans with a time"],
  ["countdownsStarted", "Lock Screen countdowns"],
  ["mapsTokens", "Android Maps tokens"],
  ["onMyWay", "On my way"],
  ["runningLate", "Running late"],
  ["everyoneHere", "Everyone’s here"],
  ["tourFinished", "Tour finished"],
  ["tourSkipped", "Tour skipped"],
  ["activeIos", "Active iPhones"],
  ["activeAndroid", "Active Androids"],
  ["newIos", "New iPhones"],
  ["newAndroid", "New Androids"],
  ["returnD1", "Back after 1 day"],
  ["returnD7", "Back after 7 days"],
  ["returnD30", "Back after 30 days"],
  ["webVisitors", "Web visitors"],
  ["webVotes", "Web votes"],
  ["webPicks", "Web picks"],
];

let days = 30;
let rows = [];  // [{ day: "2026-10-31", activeDevices: 3, ... }], oldest first
let allDays = new Map();   // day → counts, including the 30 days before the range (for returns)
let groups = [];           // statsGroups/{day} in the range (the server's group funnel)

// ---------------------------------------------------------------- auth

$("sign-in").addEventListener("click", async () => {
  $("signin-error").textContent = "";
  try {
    await signInWithPopup(auth, new GoogleAuthProvider());
  } catch (e) {
    $("signin-error").textContent = e?.code === "auth/operation-not-allowed"
      ? "Google sign-in isn’t turned on yet: Firebase console → Authentication → Sign-in method → Google."
      : "Couldn’t sign in. Try again.";
  }
});
$("sign-out").addEventListener("click", () => signOut(auth));
$("copy-uid").addEventListener("click", () => {
  navigator.clipboard?.writeText($("my-uid").textContent);
  $("copy-uid").textContent = "Copied";
});

onAuthStateChanged(auth, async (user) => {
  if (!user || user.isAnonymous) {
    $("who").hidden = true;
    show("signin");
    return;
  }
  $("who").hidden = false;
  $("who-email").textContent = user.email || "Signed in";
  try {
    const admin = await getDoc(doc(db, "admins", user.uid));
    if (!admin.exists()) {
      $("my-uid").textContent = user.uid;
      show("not-admin");
      return;
    }
  } catch {
    $("my-uid").textContent = user.uid;
    show("not-admin");
    return;
  }
  show("dashboard");
  await load();
});

// ---------------------------------------------------------------- data

const isoDay = (date) => date.toISOString().slice(0, 10);
function lastDays(n) {
  const out = [];
  const today = new Date();
  for (let i = n - 1; i >= 0; i--) {
    const d = new Date(Date.UTC(today.getUTCFullYear(), today.getUTCMonth(), today.getUTCDate() - i));
    out.push(isoDay(d));
  }
  return out;
}

async function load() {
  $("updated").textContent = "Loading…";
  const range = lastDays(days);
  try {
    // 30 extra days back: "back after 30 days" divides by devices that were new then.
    const from = lastDays(days + 30)[0];
    const [snap, groupSnap] = await Promise.all([
      getDocs(query(collection(db, "stats"), where(documentId(), ">=", from))),
      getDocs(query(collection(db, "statsGroups"), where(documentId(), ">=", range[0]))).catch(() => null),
    ]);
    const byDay = new Map(snap.docs.map((d) => [d.id, d.data()]));
    allDays = byDay;
    groups = groupSnap ? groupSnap.docs.map((d) => d.data()) : [];
    rows = range.map((day) => {
      const data = byDay.get(day) || {};
      const row = { day };
      for (const [key] of FIELDS) row[key] = Number(data[key] || 0);
      return row;
    });
    render();
    $("updated").textContent = `Updated ${new Date().toLocaleTimeString([], { hour: "numeric", minute: "2-digit" })}`;
  } catch {
    $("updated").textContent = "";
    fail("Couldn’t load stats. Check that this account is an admin and the latest rules are deployed.");
  }
}

$("range").addEventListener("click", (e) => {
  const button = e.target.closest("button[data-days]");
  if (!button) return;
  days = Number(button.dataset.days);
  for (const b of $("range").querySelectorAll("button")) b.setAttribute("aria-pressed", String(b === button));
  load();
});
$("refresh").addEventListener("click", load);

// ---------------------------------------------------------------- render

const fmt = (n) => n.toLocaleString();
const plural = (n, word) => `${fmt(n)} ${word}${n === 1 ? "" : "s"}`;
const sum = (key) => rows.reduce((a, r) => a + r[key], 0);
// "—" until there's something to divide by.
const pct = (part, whole) => (whole ? `${Math.min(100, Math.round((part / whole) * 100))}%` : "—");
const shortDate = (day) => new Date(day + "T12:00:00Z").toLocaleDateString([], { month: "short", day: "numeric", timeZone: "UTC" });

function render() {
  renderTiles();
  renderCharts();
  renderPlatforms();
  renderRetention();
  renderFunnel();
  renderOrders();
  renderTable();
}

const avgOf = (key) => (rows.length ? sum(key) / rows.length : 0);
const oneDecimal = (n) => (n < 10 ? n.toFixed(1) : fmt(Math.round(n)));
const dayBefore = (day, n) => isoDay(new Date(Date.parse(day + "T00:00:00Z") - n * 86400000));
const countOn = (day, key) => Number(allDays.get(day)?.[key] || 0);

function renderPlatforms() {
  const ios = avgOf("activeIos"), android = avgOf("activeAndroid");
  const both = ios + android;
  $("platforms").replaceChildren(
    tile("iPhone", oneDecimal(ios), `a day · ${pct(ios, both)} of app devices · ${plural(sum("newIos"), "new one")}`),
    tile("Android", oneDecimal(android), `a day · ${pct(android, both)} of app devices · ${plural(sum("newAndroid"), "new one")}`),
    tile("Web page", fmt(sum("webVisitors")), `${plural(sum("webVotes"), "vote")} · ${plural(sum("webPicks"), "pick")} without the app`),
  );
}

function cell(tr, text, tag = "td") {
  const c = document.createElement(tag);
  c.textContent = text;
  tr.append(c);
  return c;
}

function meterCell(tr, part, whole) {
  const c = cell(tr, pct(part, whole));
  if (whole) {
    const m = document.createElement("span"); m.className = "meter";
    const f = document.createElement("span"); f.style.width = `${Math.min(100, Math.round((part / whole) * 100))}%`;
    m.append(f); c.append(m);
  }
  return c;
}

function miniTable(id, headers, body) {
  const table = $(id);
  table.replaceChildren();
  const head = document.createElement("tr");
  headers.forEach((h) => cell(head, h, "th"));
  const thead = document.createElement("thead"); thead.append(head);
  const tbody = document.createElement("tbody");
  body(tbody);
  table.append(thead, tbody);
}

function renderRetention() {
  miniTable("retention", ["", "Came back", "Of new devices", "Rate"], (tbody) => {
    for (const n of [1, 7, 30]) {
      let back = 0, cohort = 0;
      for (const r of rows) {
        back += countOn(r.day, `returnD${n}`);
        const then = dayBefore(r.day, n);
        cohort += countOn(then, "newIos") + countOn(then, "newAndroid");
      }
      const tr = document.createElement("tr");
      cell(tr, n === 1 ? "Next day" : `After ${n} days`);
      cell(tr, fmt(back));
      cell(tr, fmt(cohort));
      if (cohort) meterCell(tr, back, cohort); else cell(tr, "Not enough yet");
      tbody.append(tr);
    }
  });
}

const MODE_LABELS = [["vote", "Vote"], ["spin", "Spin"], ["plan", "I’ll pick"], ["potluck", "Potluck"], ["order", "Order together"]];

function renderFunnel() {
  const total = (mode, key) => groups.reduce((a, g) => a + Number(g.funnel?.[mode]?.[key] || 0), 0);
  miniTable("funnel", ["Kind", "Started", "With friends", "Decided", "People each"], (tbody) => {
    let any = false;
    for (const [mode, label] of MODE_LABELS) {
      const started = total(mode, "started");
      if (!started) continue;
      any = true;
      const tr = document.createElement("tr");
      cell(tr, label);
      cell(tr, fmt(started));
      meterCell(tr, total(mode, "withFriends"), started);
      meterCell(tr, total(mode, "decided"), started);
      cell(tr, (total(mode, "people") / started).toFixed(1));
      tbody.append(tr);
    }
    if (!any) {
      const tr = document.createElement("tr");
      const c = cell(tr, groups.length ? "No groups started in this range." : "Counted from 1.5 on, every 15 minutes once it’s deployed.");
      c.colSpan = 5; c.className = "empty";
      tbody.append(tr);
    }
  });
  const f = (key) => groups.reduce((a, g) => a + Number(g.filters?.[key] || 0), 0);
  const pickGroups = total("vote", "started") + total("spin", "started");
  miniTable("filters", ["Group filter", "Groups", "Of votes & spins"], (tbody) => {
    for (const [key, label] of [["any", "Any filter"], ["noFastFood", "No fast food"], ["localOnly", "Local spots only"],
      ["noCoffeeSweets", "No coffee & sweets"], ["bars", "Show bars"], ["maxMiles", "Distance limit"]]) {
      const tr = document.createElement("tr");
      cell(tr, label);
      cell(tr, fmt(f(key)));
      meterCell(tr, f(key), pickGroups);
      tbody.append(tr);
    }
  });
}

function renderOrders() {
  const o = (key) => groups.reduce((a, g) => a + Number(g.orders?.[key] || 0), 0);
  const groupsN = o("groups");
  const money = (cents) => `$${(cents / 100).toLocaleString(undefined, { minimumFractionDigits: 2, maximumFractionDigits: 2 })}`;
  $("orders").replaceChildren(
    tile("Group orders", fmt(groupsN), `${plural(o("orders"), "order")} added · ${groupsN ? (o("orders") / groupsN).toFixed(1) : "—"} each`),
    tile("Placed", pct(o("placed"), groupsN), `${fmt(o("placed"))} of ${fmt(groupsN)} were ordered`),
    tile("Receipt scanned", pct(o("receipts"), o("placed")), `of placed orders · ${o("receipts") ? money(o("totalCents") / o("receipts")) : "—"} average`),
    tile("Food’s here sent", pct(o("arrived"), o("placed")), "of placed orders"),
    tile("Shares paid back", pct(o("paid"), o("shares")), `${fmt(o("paid"))} of ${plural(o("shares"), "share")} marked paid`),
  );
}

function tile(label, value, sub) {
  const el = document.createElement("div");
  el.className = "card tile";
  const l = document.createElement("div"); l.className = "label"; l.textContent = label;
  const v = document.createElement("div"); v.className = "value"; v.textContent = value;
  const s = document.createElement("div"); s.className = "sub"; s.textContent = sub;
  el.append(l, v, s);
  return el;
}

function renderTiles() {
  const today = rows[rows.length - 1] || {};
  const avg = rows.length ? sum("activeDevices") / rows.length : 0;
  const range = `last ${days} days`;
  const started = sum("groupsVote") + sum("groupsSpin") + sum("groupsPlan") + sum("groupsPotluck") + sum("groupsOrder");
  $("tiles").replaceChildren(
    tile("Active today", fmt(today.activeDevices || 0), "devices that opened Tablewhere"),
    tile("Daily active", avg < 10 ? avg.toFixed(1) : fmt(Math.round(avg)), `average, ${range}`),
    tile("New devices", fmt(sum("newDevices")), range),
    tile("Spins", fmt(sum("spins")), range),
    tile("Groups started", fmt(sum("groupsVote") + sum("groupsSpin") + sum("groupsPlan") + sum("groupsPotluck") + sum("groupsOrder")),
      `${plural(sum("groupsVote"), "vote")} · ${plural(sum("groupsSpin"), "spin")} · ${plural(sum("groupsPlan"), "plan")}` +
      (sum("groupsPotluck") ? ` · ${plural(sum("groupsPotluck"), "potluck")}` : "") +
      (sum("groupsOrder") ? ` · ${plural(sum("groupsOrder"), "order")}` : "")),
    tile("Web visitors", fmt(sum("webVisitors")), `friends without the app, ${range}`),
    tile("Groups that became plans", pct(sum("plansWithTime"), started),
      `${plural(sum("plansWithTime"), "plan")} with a time, of ${plural(started, "group")}`),
    tile("Everyone made it", fmt(sum("everyoneHere")), `plans where the whole table showed up, ${range}`),
    tile("Lock Screen countdowns", fmt(sum("countdownsStarted")),
      `${plural(sum("onMyWay"), "On my way tap")} · ${plural(sum("runningLate"), "late tap")}`),
    tile("Tour finished", pct(sum("tourFinished"), sum("tourFinished") + sum("tourSkipped")),
      `${fmt(sum("tourFinished"))} finished · ${fmt(sum("tourSkipped"))} skipped`),
  );
}

// One small bar chart per measure: a single series, so the title names it
// and there's no legend. Same scale rules everywhere; hover for exact values.
const CHARTS = [
  { title: "Active devices", key: "activeDevices" },
  { title: "Spins", key: "spins" },
  { title: "Groups started", key: (r) => r.groupsVote + r.groupsSpin + (r.groupsPlan || 0) + (r.groupsPotluck || 0) + (r.groupsOrder || 0), note: "votes + spins + plans + potlucks + orders" },
  { title: "Web visitors", key: "webVisitors" },
  { title: "Plans with a time", key: "plansWithTime" },
  { title: "Lock Screen countdowns", key: "countdownsStarted" },
];

function niceMax(max) {
  if (max <= 4) return 4;
  const pow = 10 ** Math.floor(Math.log10(max));
  for (const step of [1, 2, 5, 10]) {
    if (step * pow >= max) return step * pow;
  }
  return 10 * pow;
}

function renderCharts() {
  const host = $("charts");
  host.replaceChildren();
  for (const chart of CHARTS) {
    const value = typeof chart.key === "function" ? chart.key : (r) => r[chart.key];
    const values = rows.map(value);
    const total = values.reduce((a, b) => a + b, 0);
    const card = document.createElement("div");
    card.className = "card chart";
    const h = document.createElement("h2"); h.textContent = chart.title;
    const t = document.createElement("div"); t.className = "total";
    t.textContent = `${fmt(total)} in the last ${days} days${chart.note ? ` (${chart.note})` : ""}`;
    card.append(h, t);
    card.dataset.title = chart.title;
    card._values = values;
    host.append(card);
  }
  // Measure after every card is in the grid, so each chart is drawn at its
  // real width (text stays the same size in every chart).
  for (const card of host.children) {
    card.append(barChart(card._values, card.clientWidth - 34, card.dataset.title));
  }
}

const SVG = "http://www.w3.org/2000/svg";
function el(name, attrs) {
  const node = document.createElementNS(SVG, name);
  for (const [k, v] of Object.entries(attrs)) node.setAttribute(k, v);
  return node;
}

function barChart(values, width, title) {
  const height = 150, left = 30, bottom = 20, top = 8;
  const plotW = Math.max(100, width - left), plotH = height - bottom - top;
  const max = niceMax(Math.max(0, ...values));
  const svg = el("svg", { viewBox: `0 0 ${width} ${height}`, width, height, role: "img",
    "aria-label": `${title} per day. The table below has every value.` });

  // Recessive grid: 0, half, max.
  for (const f of [0, 0.5, 1]) {
    const y = top + plotH - f * plotH;
    svg.append(el("line", { class: "grid", x1: left, x2: left + plotW, y1: y, y2: y }));
    const label = el("text", { class: "axis", x: left - 6, y: y + 4, "text-anchor": "end" });
    label.textContent = fmt(Math.round(max * f));
    svg.append(label);
  }

  const band = plotW / values.length;
  const gap = 2;
  const barW = Math.min(24, Math.max(2, band - gap));
  values.forEach((v, i) => {
    const x = left + i * band + (band - barW) / 2;
    const h = v === 0 ? 0 : Math.max(2, (v / max) * plotH);
    const y = top + plotH - h;
    // Hit target is the whole column, bigger than the bar.
    const hit = el("rect", { class: "hit", x: left + i * band, y: top, width: band, height: plotH });
    const r = Math.min(4, barW / 2, h);
    const bar = el("path", { class: "bar", d: roundedTop(x, y, barW, h, r) });
    hit.addEventListener("pointermove", (e) => showTip(e, rows[i].day, v, title, bar));
    hit.addEventListener("pointerleave", () => hideTip(bar));
    // The hit target sits on top of the bar so hovering the bar itself works.
    svg.append(bar, hit);
  });

  // A few date labels along the bottom.
  const ticks = values.length <= 7 ? values.map((_, i) => i) : [0, Math.floor(values.length / 2), values.length - 1];
  for (const i of ticks) {
    const label = el("text", { class: "axis", x: left + i * band + band / 2, y: height - 4,
      "text-anchor": i === 0 && values.length > 7 ? "start" : i === values.length - 1 && values.length > 7 ? "end" : "middle" });
    label.textContent = shortDate(rows[i].day);
    svg.append(label);
  }
  return svg;
}

// Bar with a 4px rounded top and a square base on the baseline.
function roundedTop(x, y, w, h, r) {
  if (h <= 0) return "";
  return `M${x},${y + h} V${y + r} Q${x},${y} ${x + r},${y} H${x + w - r} Q${x + w},${y} ${x + w},${y + r} V${y + h} Z`;
}

function showTip(e, day, value, title, bar) {
  const tip = $("tip");
  tip.replaceChildren();
  const b = document.createElement("b"); b.textContent = fmt(value);
  const s = document.createElement("span"); s.textContent = `${title} · ${shortDate(day)}`;
  tip.append(b, s);
  tip.hidden = false;
  const x = Math.min(e.clientX + 12, window.innerWidth - tip.offsetWidth - 8);
  tip.style.left = `${x}px`;
  tip.style.top = `${e.clientY - tip.offsetHeight - 10}px`;
  document.querySelectorAll(".bar.on").forEach((n) => n.classList.remove("on"));
  bar.classList.add("on");
}
function hideTip(bar) {
  $("tip").hidden = true;
  bar.classList.remove("on");
}

function renderTable() {
  const table = $("table");
  table.replaceChildren();
  const head = document.createElement("tr");
  for (const label of ["Day (UTC)", ...FIELDS.map(([, l]) => l)]) {
    const th = document.createElement("th"); th.textContent = label; head.append(th);
  }
  const thead = document.createElement("thead"); thead.append(head);
  const tbody = document.createElement("tbody");
  for (const row of [...rows].reverse()) {
    const tr = document.createElement("tr");
    const d = document.createElement("td"); d.textContent = row.day; tr.append(d);
    for (const [key] of FIELDS) {
      const td = document.createElement("td"); td.textContent = fmt(row[key]); tr.append(td);
    }
    tbody.append(tr);
  }
  table.append(thead, tbody);
}

let resizeTimer;
window.addEventListener("resize", () => {
  clearTimeout(resizeTimer);
  resizeTimer = setTimeout(() => { if (rows.length) renderCharts(); }, 150);
});

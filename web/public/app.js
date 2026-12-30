// Tablewhere web vote page: https://<host>/v/<sessionId>
// Same Firestore data as the app and iMessage extension.
import { initializeApp } from "https://www.gstatic.com/firebasejs/10.12.2/firebase-app.js";
import { getAuth, signInAnonymously, onAuthStateChanged, signInWithCustomToken } from "https://www.gstatic.com/firebasejs/10.12.2/firebase-auth.js";
import { getFunctions, httpsCallable } from "https://www.gstatic.com/firebasejs/10.12.2/firebase-functions.js";
import {
  getFirestore, doc, collection, onSnapshot, setDoc, updateDoc, deleteDoc, deleteField, serverTimestamp, runTransaction, increment,
  writeBatch
} from "https://www.gstatic.com/firebasejs/10.12.2/firebase-firestore.js";
import { isFastFood, isCoffeeOrSweets, isNotARestaurant, guessCuisine, normalize } from "./food-filters.js?v=48";
import { findApplePlace, ensurePlaceDetail, showPlaceDetail } from "./place-card.js?v=1";
import { foursquareNear, applyFoursquare, loadChains, isChain, namesNear } from "./fsq-labels.js?v=6";
import { rankByName, needsSpelling, respell, nameMatches } from "./name-search.js?v=1";
import { meetTimeLabel, inputDate, inputTime } from "./meet-label.js?v=1";
import * as OC from "./order-core.js?v=2";

const $ = (id) => document.getElementById(id);
const sections = ["loading", "error", "name-step", "vote-step", "decided-step", "potluck-step", "order-step"];

function show(id) {
  sections.forEach((s) => { $(s).hidden = s !== id; });
}

$("error-retry")?.addEventListener("click", () => location.reload());

function fail(message, canRetry = false) {
  $("error-text").textContent = message;
  const retry = $("error-retry");
  if (retry) retry.hidden = !canRetry;
  show("error");
}

// Which of the app's 7 monogram tile colors a name gets (a stable hash, same as
// the app). The colors for light and dark are in app.css.
function tileTone(name) {
  let h = 0;
  for (const ch of name) h = ((h * 31) + ch.codePointAt(0)) & 0x7fffffff;
  return String(h % 7);
}

const isLight = () => document.documentElement.dataset.theme === "light";
const mapScheme = (mk) => (isLight() ? mk.Map.ColorSchemes.Light : mk.Map.ColorSchemes.Dark);
// Maps already on screen follow the sun/moon button too.
window.addEventListener("themechange", () => {
  for (const map of [winnerMap, pickMap]) if (map) map.colorScheme = mapScheme(window.mapkit);
});

function formatCode(code) {
  return code && code.length === 6 ? `${code.slice(0, 3)}·${code.slice(3)}` : code || "";
}

// "7:00 PM" today, "tomorrow at 7:00 PM", or "Sat at 7:00 PM" (same as the app).
function formatTime(ts) {
  if (!ts) return null;
  const date = ts.toDate ? ts.toDate() : new Date(ts);
  const time = date.toLocaleTimeString([], { hour: "numeric", minute: "2-digit" });
  const startOf = (d) => new Date(d.getFullYear(), d.getMonth(), d.getDate()).getTime();
  const days = Math.round((startOf(date) - startOf(new Date())) / 86400000);
  if (days <= 0) return `at ${time}`;
  if (days === 1) return `tomorrow at ${time}`;
  if (days <= 6) return `${date.toLocaleDateString([], { weekday: "short" })} at ${time}`;
  // A week or more out (plans made ahead): "Sat, Nov 14 at 7:00 PM".
  return `${date.toLocaleDateString([], { weekday: "short", month: "short", day: "numeric" })} at ${time}`;
}

// ---------------------------------------------------------------------------
// Group blacklist: app users share their blacklisted places, scrambled per
// group (SHA-256 of "<sessionId>|<placeId>", first 8 bytes as hex; same as
// GroupBlacklist.hash in the app). Places anyone blocked are "ruled out":
// shown, but they can't win and can't be voted for or added.
const hashCache = new Map();
async function blockedHash(placeId) {
  const key = `${sessionId}|${placeId}`;
  if (!hashCache.has(key)) {
    const bytes = new Uint8Array(await crypto.subtle.digest("SHA-256", new TextEncoder().encode(key)));
    hashCache.set(key, [...bytes.slice(0, 8)].map((b) => b.toString(16).padStart(2, "0")).join(""));
  }
  return hashCache.get(key);
}
function groupBlocked() {
  return new Set(members.flatMap((m) => Array.isArray(m.blockedHashes) ? m.blockedHashes : []));
}
let ruledOut = new Set();
let filteredOut = new Set();   // the part of ruledOut that's the group's filters
let everythingRuledOut = false;

// A timed vote whose time is up (it stays "open" until the creator locks it in).
function isTimeUp() {
  const closes = session?.closesAt?.toDate ? session.closesAt.toDate() : null;
  return !!closes && session.status === "open" && closes <= Date.now();
}
function acceptsChanges() { return session.status === "open" && !isTimeUp(); }
async function refreshRuledOut() {
  if (!session) return;
  // "Local spots only" needs the chain list (fetched once; a no-op after).
  if (session.groupFilters?.localOnly === true) await loadChains();
  // Places that break the organizer's group filters (added on an older app or
  // a page opened before the filter was turned on): ruled out, like the app.
  const filtered = new Set((session.options || []).filter((o) => groupFilterRule(o)).map((o) => o.id));
  const next = new Set(filtered);
  const blocked = globalThis.crypto?.subtle ? groupBlocked() : new Set();  // hashing needs https; the live page always is
  if (blocked.size) {
    for (const o of session.options || []) {
      if (blocked.has(await blockedHash(o.id))) next.add(o.id);
    }
  }
  // If every place is ruled out, they all count again.
  const all = next.size > 0 && next.size === (session.options || []).length;
  const effective = all ? new Set() : next;
  const changed = all !== everythingRuledOut || effective.size !== ruledOut.size
    || [...effective].some((id) => !ruledOut.has(id))
    || filtered.size !== filteredOut.size || [...filtered].some((id) => !filteredOut.has(id));
  ruledOut = effective;
  filteredOut = all ? new Set() : filtered;
  everythingRuledOut = all;
  if (changed) render();
}

const sessionId = (location.pathname.match(/^\/v\/([^/]+)/) || [])[1];
if (!sessionId) {
  // The home page: plan a potluck.
  location.replace("/potluck");
  throw new Error("No session id");
}
// Just made on /potluck: show the host "Your potluck is ready" (once).
const justCreated = new URLSearchParams(location.search).get("new") === "1";
if (justCreated) history.replaceState(null, "", location.pathname + location.hash);

// Loaded dynamically so a missing config shows a message instead of hanging on "Loading…".
let firebaseConfig;
try {
  ({ firebaseConfig } = await import("./firebase-config.js"));
} catch {
  fail("This page isn’t set up yet. (Missing firebase-config.js — see the README.)");
  throw new Error("Missing firebase-config.js");
}

// Optional: the MapKit JS token for "Suggest a place" (web/tools/make-mapkit-token.mjs).
// Without it, friends on the web can still vote; they just can't add places.
let mapkitToken = null;
try {
  // One token per website (forkroad-app.web.app, tablewhere.app): use this page's.
  const tokens = await import("./mapkit-token.js");
  mapkitToken = tokens.mapkitTokens?.[location.origin] ?? tokens.mapkitToken ?? null;
} catch { /* no token yet */ }

const app = initializeApp(firebaseConfig);
const auth = getAuth(app);
const db = getFirestore(app);
const functions = getFunctions(app, "us-central1");
const sessionRef = doc(db, "sessions", sessionId);

let uid = null;
let session = null;
let votes = [];
let members = [];
let rsvps = [];
let etas = [];          // "On my way" (sessions/{id}/eta)
let items = [];         // potluck dishes (sessions/{id}/items)
let busy = false;
// An RSVP tapped before we knew your name: sent once you've typed it.
let pendingRSVP = null;
const NAME_KEY = "forkroad.name";
let membersLoaded = false;

// localStorage throws in some private / cookies-blocked browsers; fall back to memory.
const memoryStore = new Map();
const store = {
  get(k) { try { return localStorage.getItem(k); } catch { return memoryStore.get(k) ?? null; } },
  set(k, v) { try { localStorage.setItem(k, v); } catch { memoryStore.set(k, v); } },
  remove(k) { try { localStorage.removeItem(k); } catch { /* ignore */ } memoryStore.delete(k); },
};

// Your personal link (/v/{id}?me={secret}, from "Open on another device")
// signs this browser in as you, with your name, votes, and dishes.
// Otherwise you're an anonymous guest, remembered by this browser.
let linkNotice = null;
(async () => {
  await auth.authStateReady();
  const secret = new URLSearchParams(location.search).get("me");
  if (secret) {
    // Keep the secret out of the address bar (and out of anything shared from it).
    history.replaceState(null, "", location.pathname + location.hash);
    try {
      const { data } = await httpsCallable(functions, "useLink")({ secret });
      if (data && data.sessionId === sessionId && data.token) await signInWithCustomToken(auth, data.token);
      else linkNotice = "That personal link is for a different plan.";
    } catch {
      linkNotice = "That personal link didn’t work, so you’re joining as someone new.";
    }
  }
  if (!auth.currentUser) await signInAnonymously(auth);
  onAuthStateChanged(auth, (user) => {
    if (user) { uid = user.uid; start(); }
  });
})().catch(() => fail("Couldn’t connect. Check your connection and try again.", true));

// Anonymous daily counts for the stats page (stats/{yyyy-mm-dd}, UTC): one
// number per thing per day, nothing about who. Same as UsageStats in the app.
function bumpStat(field) {
  const day = new Date().toISOString().slice(0, 10);
  setDoc(doc(db, "stats", day), { [field]: increment(1) }, { merge: true }).catch(() => {});
}
function countVisitOncePerDay() {
  const day = new Date().toISOString().slice(0, 10);
  try {
    if (localStorage.getItem("forkroad.visitDay") === day) return;
    localStorage.setItem("forkroad.visitDay", day);
  } catch { /* private mode: count anyway */ }
  bumpStat("webVisitors");
}

let started = false;
function start() {
  if (started) return;
  started = true;
  countVisitOncePerDay();

  onSnapshot(sessionRef, (snap) => {
    if (!snap.exists()) return fail("This group plan has ended. Whoever started it ended it, or it no longer exists.");
    session = snap.data();
    render();
    refreshRuledOut();
    autoJoin();
  }, () => fail("Couldn’t load this plan. Check your connection and try again.", true));

  onSnapshot(collection(sessionRef, "votes"), (snap) => {
    votes = snap.docs.map((d) => d.data());
    render();
  });

  onSnapshot(collection(sessionRef, "rsvps"), (snap) => {
    rsvps = snap.docs.map((d) => d.data());
    render();
  }, () => {});

  onSnapshot(collection(sessionRef, "eta"), (snap) => {
    etas = snap.docs.map((d) => d.data());
    render();
  }, () => {});

  onSnapshot(collection(sessionRef, "items"), (snap) => {
    items = snap.docs.map((d) => ({ ...d.data(), id: d.data().id || d.id }));
    render();
  }, () => {});
  // Order together: your own order (the rules keep everyone else's private).
  onSnapshot(doc(sessionRef, "orders", uid), (snap) => {
    myOrder = snap.exists() ? snap.data() : null;
    myOrderLoaded = true;
    render();
  }, () => { myOrderLoaded = true; });
  wireOrder();
  wirePotluck();
  wireOnMyWay();
  wirePlaceCard();

  $("rsvp-in").addEventListener("click", () => {
    const mine = rsvps.find((r) => r.userID === uid);
    answerRSVP(true, mine?.going ? mine.guests || 0 : 0);
  });
  $("rsvp-out").addEventListener("click", () => answerRSVP(false, 0));
  $("guests-minus").addEventListener("click", () => {
    const mine = rsvps.find((r) => r.userID === uid);
    answerRSVP(true, Math.max(0, (mine?.guests || 0) - 1));
  });
  $("guests-plus").addEventListener("click", () => {
    const mine = rsvps.find((r) => r.userID === uid);
    answerRSVP(true, Math.min(MAX_GUESTS, (mine?.guests || 0) + 1));
  });
  $("calendar").addEventListener("click", downloadCalendar);

  onSnapshot(collection(sessionRef, "members"), (snap) => {
    members = snap.docs.map((d) => d.data());
    membersLoaded = true;
    // Already in this plan (a personal link, or this browser joined before):
    // go by the name you have here.
    const me = members.find((m) => m.id === uid);
    if (me && me.name && !store.get(sessionNameKey())) {
      store.set(sessionNameKey(), me.name);
      if (!store.get(NAME_KEY)) store.set(NAME_KEY, me.name);
    }
    render();
    refreshRuledOut();
    autoJoin();
  }, () => { membersLoaded = true; render(); });

  $("name-form").addEventListener("submit", async (event) => {
    event.preventDefault();
    const name = $("name-input").value.trim().slice(0, 30);
    if (!name) return;
    // Someone by this name is already in: probably you on another device.
    const twin = !members.some((m) => m.id === uid) && sameNameMember(name);
    if (twin && differentPersonOK !== name.toLowerCase()) { askSameName(twin, name); return; }
    $("same-name").hidden = true;
    store.set(NAME_KEY, name);
    // You join the group when you vote, add a pick, or RSVP (just looking
    // doesn't put you on the "waiting on" list). A rename updates it now.
    if (members.some((m) => m.id === uid)) await join(name);
    else store.remove(sessionNameKey());
    render();
    autoJoin();
  });

  wireAround();

  // "Not you? Change name": back to the name step (a shared phone, a typo).
  $("change-name").addEventListener("click", () => {
    store.remove(NAME_KEY);
    store.remove(sessionNameKey());
    $("name-input").value = "";
    render();
    $("name-input").focus();
  });
}

function sessionNameKey() { return `forkroad.name.${sessionId}`; }

// MARK: The same you on every device

/** A typed name that's already in the plan ("Dana", or "Dana 2"), not you. */
let differentPersonOK = null;   // a name you said is a different person
function sameNameMember(name) {
  const key = name.trim().toLowerCase();
  return members.find((m) => m.id !== uid && String(m.name || "").trim().toLowerCase().replace(/ \d+$/, "") === key) || null;
}

function askSameName(member, name) {
  const bringing = items.filter((i) => i.claimedByID === member.id && i.status === "needed").map(dishLabel);
  const doing = bringing.length ? ` (bringing ${joinNames(bringing)})`
    : votes.some((v) => v.voterID === member.id) ? " (they’ve voted)" : "";
  $("same-name-q").textContent = `There’s already a ${member.name} here${doing}. Is that you?`;
  $("same-no").textContent = `No, I’m a different ${name}`;
  $("same-name-ask").hidden = false;
  $("same-name-help").hidden = true;
  $("same-name").hidden = false;
}

let personalURL = null;
async function openDevicePanel() {
  const panel = $("device-panel");
  if (!panel.hidden) { panel.hidden = true; return; }
  $("device-error").hidden = true;
  panel.hidden = false;
  try {
    if (!personalURL) {
      const { data } = await httpsCallable(functions, "personalLink")({ sessionId });
      personalURL = data.url;
    }
    $("device-email").href = `mailto:?subject=${encodeURIComponent(`My link for ${session?.title || "the plan"}`)}`
      + `&body=${encodeURIComponent(`Open this on my laptop: ${personalURL}`)}`;
    drawQR(personalURL);
  } catch {
    $("device-error").textContent = "Couldn’t get your link right now. Try again in a moment.";
    $("device-error").hidden = false;
  }
}

async function drawQR(url) {
  try {
    const { default: qrcode } = await import("https://cdn.jsdelivr.net/npm/qrcode-generator@1.4.4/+esm");
    const qr = qrcode(0, "M");
    qr.addData(url);
    qr.make();
    const canvas = $("device-qr");
    const n = qr.getModuleCount();
    const size = canvas.width;
    const cell = size / n;
    const ctx = canvas.getContext("2d");
    ctx.fillStyle = "#fff";
    ctx.fillRect(0, 0, size, size);
    ctx.fillStyle = "#15171A";
    for (let r = 0; r < n; r++) for (let c = 0; c < n; c++) {
      if (qr.isDark(r, c)) ctx.fillRect(Math.floor(c * cell), Math.floor(r * cell), Math.ceil(cell), Math.ceil(cell));
    }
  } catch { $("device-qr").hidden = true; }
}

const isAndroid = /Android/i.test(navigator.userAgent);
function updateAround() {
  // Your personal link, once you're in the plan.
  $("device-link").hidden = !members.some((m) => m.id === uid);
  $("link-notice").hidden = !linkNotice;
  $("link-notice").textContent = linkNotice || "";
  // The app card: iPhone now, Android soon.
  $("get-app").hidden = false;
  if (isAndroid) {
    $("get-app").removeAttribute("href");
    $("get-app").querySelector(".get-app-kicker").textContent = "ON IPHONE · ANDROID COMING SOON";
    $("get-app-cta").hidden = true;
  }
}

function wireAround() {
  $("device-open").addEventListener("click", openDevicePanel);
  $("device-copy").addEventListener("click", async () => {
    if (!personalURL) return;
    try { await navigator.clipboard.writeText(personalURL); $("device-copy").textContent = "Copied"; }
    catch { window.prompt("Copy your link:", personalURL); }
    setTimeout(() => { $("device-copy").textContent = "Copy link"; }, 2000);
  });
  $("same-yes").addEventListener("click", () => {
    $("same-name-ask").hidden = true;
    $("same-name-help").hidden = false;
  });
  const asNew = () => {
    differentPersonOK = $("name-input").value.trim().slice(0, 30).toLowerCase();
    $("same-name").hidden = true;
    $("name-form").requestSubmit();
  };
  $("same-no").addEventListener("click", asNew);
  $("same-new").addEventListener("click", asNew);
}

// Two Sams in one group become "Sam" and "Sam 2" (same as the app).
function uniqueName(name) {
  const taken = new Set(members.filter((m) => m.id !== uid).map((m) => String(m.name || "").toLowerCase()));
  if (!taken.has(name.toLowerCase())) return name;
  for (let n = 2; n <= 20; n++) {
    if (!taken.has(`${name} ${n}`.toLowerCase())) return `${name} ${n}`;
  }
  return name;
}

// Surprise us, and "I'll pick" without RSVPs, have nothing to tap: giving
// your name (or opening the link with one saved) is how you join, so you
// show up in the group and in "N in the group".
function joinsOnName() {
  return !!session && (isSurprise() || isPotluck() || isOrder() || (isPlan() && session.asksRSVP !== true));
}

let autoJoining = false;
async function autoJoin() {
  if (endingNow || autoJoining || !uid || !membersLoaded || !joinsOnName()) return;
  if (members.some((m) => m.id === uid)) return;
  const name = myName();
  if (!name) return;
  autoJoining = true;
  try { await join(name); } catch { /* offline: tries again on the next update */ }
  finally { autoJoining = false; }
}

/** Join the group the first time you do something (vote, add a pick, RSVP). */
async function ensureJoined() {
  if (members.some((m) => m.id === uid)) return;
  const name = myName();
  if (name) await join(name);
}

async function join(name) {
  const unique = uniqueName(name);
  store.set(sessionNameKey(), unique);
  await setDoc(doc(sessionRef, "members", uid), { id: uid, name: unique, joinedAt: serverTimestamp() }, { merge: true });
  // Changed your name after voting: your vote shows the new one too.
  if (votes.some((v) => v.voterID === uid)) {
    await setDoc(doc(sessionRef, "votes", uid), { voterName: unique }, { merge: true }).catch(() => {});
  }
}

function myName() {
  return store.get(sessionNameKey()) || store.get(NAME_KEY);
}

// MARK: Spin reveal
// Someone watching an open spin sees the wheel land, like in the app. Someone
// opening the link afterward gets a quick version, once per device (reopening
// the link later goes straight to the result).
let sawUndecided = false;   // this page has shown the plan before it was decided
let revealedFor = null;     // the winner we already played (or skipped) the reveal for
let revealing = false;

function revealKey() { return `forkroad.revealed.${sessionId}.${session.winnerID}`; }

function shouldReveal() {
  if (!isSpin() || revealing || revealedFor === session.winnerID || (session.options || []).length < 2) return false;
  return sawUndecided || !store.get(revealKey());
}

/** `quick`: opened after the spin, so a short version (about 2.5 seconds). */
function playReveal(quick = false) {
  revealing = true;
  const winnerId = session.winnerID;
  store.set(revealKey(), "1");
  const winner = (session.options || []).find((o) => o.id === winnerId);
  const pool = (session.options || []).filter((o) => !ruledOut.has(o.id)).map((o) => o.name);
  const names = pool.length > 1 ? pool : (session.options || []).map((o) => o.name);
  const reduce = window.matchMedia && matchMedia("(prefers-reduced-motion: reduce)").matches;

  const overlay = document.createElement("div");
  overlay.className = "reveal";
  overlay.setAttribute("role", "dialog");
  overlay.setAttribute("aria-live", "assertive");
  overlay.setAttribute("aria-label", "Spinning");
  overlay.innerHTML = `<div><div class="icon" aria-hidden="true">✨</div><div class="label">SPINNING…</div>`
    + `<div class="name"></div><div class="skip">Tap to skip</div></div>`;
  document.body.append(overlay);
  const nameBox = overlay.querySelector(".name");
  const showName = (text, ms) => {
    const span = document.createElement("span");
    span.textContent = text;
    // Slides in about as fast as the wheel is turning (like the app).
    if (ms) span.style.animationDuration = `${Math.min(220, Math.round(ms * 0.7))}ms`;
    nameBox.replaceChildren(span);
  };

  let finished = false;
  const finish = () => {
    if (finished) return;
    finished = true;
    overlay.remove();
    revealing = false;
    revealedFor = winnerId;
    render();
  };
  overlay.addEventListener("click", finish);

  const land = () => {
    if (finished) return;
    overlay.classList.add("landed");
    overlay.querySelector(".icon").textContent = "🎉";
    overlay.querySelector(".label").textContent = "THE WHEEL PICKED";
    overlay.setAttribute("aria-label", `The wheel picked ${winner ? winner.name : "a place"}`);
    showName(winner ? winner.name : "");
    if (navigator.vibrate) navigator.vibrate(30);
    setTimeout(finish, quick ? 1400 : 2000);
  };

  if (reduce || names.length < 2) { land(); return; }
  // Live: the app's pacing, 20 steps easing out (about 8 seconds).
  // Quick: 8 faster steps (about 1 second), then the landing.
  const steps = quick ? 8 : 20;
  const growth = quick ? 1.25 : 1.17;
  let index = Math.floor(Math.random() * names.length);
  let delay = quick ? 50 : 60;
  let step = 0;
  const tick = () => {
    if (finished) return;
    if (step++ >= steps) { land(); return; }
    index = (index + 1) % names.length;
    showName(names[index], delay);
    setTimeout(tick, delay);
    delay *= growth;
  };
  tick();
}

// A live update rebuilds the place buttons. While a finger is on one, wait,
// so a tap in a busy group doesn't land on a button that just got replaced.
let pressing = false;
let renderWaiting = false;
document.addEventListener("pointerdown", (e) => {
  if (e.target.closest && e.target.closest("#options")) pressing = true;
}, true);
const endPress = () => {
  if (!pressing) return;
  pressing = false;
  // After the click has fired on the button that was pressed.
  if (renderWaiting) setTimeout(() => { renderWaiting = false; render(); }, 0);
};
document.addEventListener("pointerup", endPress, true);
document.addEventListener("pointercancel", endPress, true);

// The browser tab (not the link preview, which never changes once sent).
function updateTabTitle() {
  const decided = session.status === "decided" && session.winnerID && session.announced !== false;
  const stage = isPotluck() ? "Potluck" : isOrder() ? "Order" : decided ? "Results" : isPlan() ? "Plan" : isSpin() ? "Spin" : "Vote";
  document.title = `Tablewhere · ${stage}`;
}

function render() {
  if (!session) return;
  updateTabTitle();
  schedulePrefetch();
  if (pressing) { renderWaiting = true; return; }
  $("code").textContent = formatCode(session.joinCode);
  $("footer").hidden = false;
  updateAround();
  if (isPotluck()) return renderPotluckFlow();
  if (isOrder()) return renderOrderFlow();

  // The organizer has the result but hasn't shared it yet (watching the spin,
  // or setting the time in iMessage): show the places, locked, for a moment.
  const held = session.status === "decided" && session.announced === false;

  // Anyone opening the link after the group decided sees the result right away.
  if (session.status === "decided" && session.winnerID && !held) {
    // Watching when the spin landed: play the wheel first (the places stay behind it).
    if (shouldReveal()) { playReveal(!sawUndecided); return; }
    if (revealing) return;
    // Tapped I'm in / Can't make it / On my way without a name yet: ask for it first.
    if ((pendingRSVP || pendingOMW) && !myName()) {
      $("name-title").textContent = session.title || "The plan";
      $("name-sub").textContent = `Your name, so ${session.createdByName || "the organizer"} knows who’s coming.`;
      show("name-step");
      return;
    }
    renderDecided();
    if (pendingRSVP && myName()) {
      const { going, guests } = pendingRSVP;
      pendingRSVP = null;
      answerRSVP(going, guests);
    }
    if (pendingOMW && myName()) {
      const next = pendingOMW;
      pendingOMW = null;
      next();
    }
    return;
  }

  sawUndecided = true;
  const name = myName();
  if (!name) {
    $("name-title").textContent = session.title || "Help pick where to eat";
    // What happens next, so a first-timer knows why they're typing a name.
    const next = isSurprise() ? "The wheel picks from places nearby, and the winner shows up right here."
      : isSpin() ? "Add your pick to the wheel, and the winner shows up right here."
      : "Vote for a place, and the winner shows up right here.";
    $("name-sub").textContent = `${session.createdByName || "A friend"} wants help deciding where to eat. ${next}`;
    show("name-step");
    return;
  }

  renderVote();
  if (held) {
    $("vote-help").textContent = `${session.createdByName || "The organizer"} is locking it in. The result shows here in a moment.`;
  }
}

function tally() {
  const ids = new Set((session.options || []).map((o) => o.id));
  const counts = {}, voters = {};
  for (const v of votes) {
    if (!ids.has(v.optionID)) continue;
    counts[v.optionID] = (counts[v.optionID] || 0) + 1;
    (voters[v.optionID] = voters[v.optionID] || []).push(v.voterName);
  }
  // The leader only counts places that can still win.
  const eligible = Object.keys(counts).filter((id) => !ruledOut.has(id));
  const top = Math.max(0, ...eligible.map((id) => counts[id]));
  const leaders = top === 0 ? [] : eligible.filter((id) => counts[id] === top);
  return { counts, voters, leader: leaders.length === 1 ? leaders[0] : null, total: Object.values(counts).reduce((a, b) => a + b, 0) };
}

function isSpin() { return session.mode === "spin"; }
// "Surprise us": a spin whose wheel is places nearby; nobody adds a pick.
function isSurprise() { return isSpin() && session.surprise === true; }
function isPlan() { return session.mode === "plan"; }
function isPotluck() { return !!session && session.mode === "potluck"; }
function isOrder() { return !!session && session.mode === "order"; }

// "How many are eating?" (the creator's count, or the iMessage chat's size).
// Joins can only raise it. Null when unknown: count people as they join.
function groupSize() {
  const n = session.expectedCount;
  if (typeof n !== "number" || !Number.isFinite(n) || isSurprise() || isPlan()) return null;
  return Math.max(n, members.length);
}
// Expected people who haven't opened the link yet.
function notJoinedYet() {
  const h = groupSize();
  return h === null ? 0 : Math.max(0, h - members.length);
}
// "Sam, Alex, Jo + 2 more"; `extra` unnamed people add to the "more".
function whoList(names, extra = 0) {
  const shown = names.slice(0, 3);
  const more = names.length - shown.length + extra;
  if (!shown.length) return `${more} more`;
  return shown.join(", ") + (more > 0 ? ` + ${more} more` : "");
}
function groupCountText() {
  const h = groupSize();
  return h !== null && h > members.length ? `${members.length} of ${h} here` : `${members.length} in the group`;
}

function statusText() {
  if (isSurprise()) {
    const n = (session.options || []).length;
    return `${n} places nearby on the wheel · ${session.createdByName || "the organizer"} spins when everyone’s here`;
  }
  const h = groupSize();
  if (isSpin()) {
    const n = (session.options || []).length;
    const picks = session.picksBy || {};
    const hasPick = (m) => !!picks[m.id] || (session.options || []).some((o) => o.addedByID === m.id);
    // A full wheel can't take more picks, so nobody is waited on.
    const full = n >= MAX_OPTIONS;
    const waiting = full ? [] : members.filter((m) => !hasPick(m));
    const extra = full ? 0 : notJoinedYet();
    const names = waiting.map((m) => (m.id === uid ? "you" : m.name));
    const tail = full ? "the wheel is full" : !waiting.length && !extra ? "everyone’s pick is in"
      : h !== null ? `${members.filter(hasPick).length} of ${h} picks in · waiting on ${whoList(names, extra)}`
      : `waiting on picks from ${whoList(names)}`;
    return `${n} place${n === 1 ? "" : "s"} in the wheel · ${tail}`;
  }
  const voted = new Set(votes.map((v) => v.voterID));
  const names = members.filter((m) => !voted.has(m.id)).map((m) => (m.id === uid ? "you" : m.name));
  const extra = notJoinedYet();
  let text = `${groupCountText()} · ` +
    (!names.length && !extra ? "everyone has voted"
      : h !== null ? `${voted.size} of ${h} voted · waiting on ${whoList(names, extra)}`
      : `waiting on ${whoList(names)}`);
  const closes = session.closesAt && session.closesAt.toDate ? session.closesAt.toDate() : null;
  if (closes) {
    const left = Math.max(0, Math.floor((closes - Date.now()) / 1000));
    text += left > 0 ? ` · closes in ${Math.floor(left / 60)}:${String(left % 60).padStart(2, "0")}` : " · voting closed";
  }
  return text;
}

// Keep the countdown ticking without rebuilding the buttons.
let wasTimeUp = false;
setInterval(() => {
  if (!session || $("vote-step").hidden) return;
  $("status").textContent = statusText();
  const up = isTimeUp();
  if (up !== wasTimeUp) { wasTimeUp = up; render(); }  // lock the buttons when time runs out
}, 1000);

function renderVote() {
  $("you-are").textContent = myName() ? `You’re ${myName()}.` : "";
  if (isSpin()) return renderSpin();
  const t = tally();
  const mine = votes.find((v) => v.voterID === uid)?.optionID;
  const slots = Math.max(groupSize() || 0, members.length, t.total, 1);

  $("title").textContent = session.title;
  showMeetLine();
  showFiltersLine();
  $("status").textContent = statusText();
  const closed = !acceptsChanges();
  const notes = [];
  if (isTimeUp()) notes.push(`Time’s up! ${session.createdByName || "The organizer"} will lock it in.`);
  if (everythingRuledOut) notes.push("Every place here is ruled out (a blacklist or the group’s filters), so they’re all back in.");
  if (mine && ruledOut.has(mine) && !closed) notes.push("Your vote is on a place someone ruled out, so it can’t win. Tap another place.");
  if (!closed) notes.push("Tap a place to vote. Tap it again to take your vote back. Tap ⓘ for hours, photos and directions. The winner shows up right here, and ties are broken fairly.");
  $("vote-help").textContent = notes.join(" ");

  const list = $("options");
  list.replaceChildren();
  for (const option of session.options || []) {
    const count = t.counts[option.id] || 0;
    const lead = t.leader === option.id;
    const button = document.createElement("button");
    button.type = "button";
    const out = ruledOut.has(option.id);
    button.className = "option" + (mine === option.id ? " mine" : "") + (lead && !out ? " lead" : "") + (out ? " ruled-out" : "");
    button.disabled = busy || closed || (out && mine !== option.id);
    button.setAttribute("aria-pressed", mine === option.id ? "true" : "false");
    button.setAttribute("aria-label", `${option.name}, ${count} vote${count === 1 ? "" : "s"}${mine === option.id ? ", your vote" : ""}`);

    const row = document.createElement("div");
    row.className = "row";
    const tile = document.createElement("div");
    tile.className = "tile";
    tile.dataset.tone = tileTone(option.name);
    tile.textContent = option.name.charAt(0).toUpperCase();
    const text = document.createElement("div");
    const nameEl = document.createElement("div");
    nameEl.className = "name";
    nameEl.textContent = option.name;
    if (out || lead) {
      const pill = document.createElement("span");
      pill.className = out ? "pill muted-pill" : "pill";
      pill.textContent = out ? "RULED OUT" : "LEADING";
      nameEl.append(pill);
    }
    const sub = document.createElement("div");
    sub.className = "sub";
    sub.textContent = out ? (filteredOut.has(option.id) ? "Doesn’t fit the group’s filters, so it can’t win" : "Someone in the group blacklisted it, so it can’t win")
      : (t.voters[option.id] || []).join(", ") || `${option.category} · added by ${option.addedBy}`;
    text.append(nameEl, sub);
    const countEl = document.createElement("div");
    countEl.className = "count";
    countEl.textContent = String(count);
    row.append(tile, text, countEl);

    const bar = document.createElement("div");
    bar.className = "bar";
    const fill = document.createElement("span");
    fill.style.width = `${Math.min(100, (count / slots) * 100)}%`;
    bar.append(fill);

    button.append(row, bar);
    button.addEventListener("click", () => vote(option.id, mine));
    // The restaurant card, with voting at the bottom.
    const wrap = document.createElement("div");
    wrap.className = "option-wrap";
    wrap.append(button, infoButton(option, () => {
      const current = votes.find((v) => v.voterID === uid)?.optionID;
      if (!acceptsChanges()) return null;
      if (ruledOut.has(option.id) && current !== option.id) return { disabledReason: "Ruled out, so it can’t win" };
      return current === option.id
        ? { label: "Take my vote back", run: () => vote(option.id, current) }
        : { label: current ? "Vote for this instead" : "Vote for this", run: () => vote(option.id, current) };
    }));
    list.append(wrap);
  }
  updateSuggest();
  show("vote-step");
}

// Group spin: everyone adds their pick, then whoever started it spins the
// wheel in the app and one is picked at random. Nothing to vote on here.
// A date & time set up front: everyone sees when while deciding where.
function showMeetLine() {
  const el = $("meet-line");
  const meet = toDate(session.meetTime);
  el.hidden = !meet;
  if (meet) {
    const day = meet.toLocaleDateString(undefined, { weekday: "short", month: "short", day: "numeric" });
    const time = meet.toLocaleTimeString(undefined, { hour: "numeric", minute: "2-digit" });
    el.textContent = `📅 ${day} · ${time}`;
  }
}

function renderSpin() {
  $("title").textContent = session.title;
  showMeetLine();
  showFiltersLine();
  $("status").textContent = statusText();
  const me = (myName() || "").trim().toLowerCase();
  const creator = session.createdByName || "Whoever started it";
  const options = session.options || [];
  const havePick = !!myPick();
  $("vote-help").textContent = isSurprise()
    ? `${creator} let the wheel fill itself with places nearby. When they spin, it picks one at random and the result shows up right here.`
    : havePick
    ? `${creator} spins when everyone’s ready, and the app picks one at random.`
    : mapkitToken
      ? `Add your pick to the wheel. ${creator} spins when everyone’s ready, and the app picks one at random.`
      : `${creator} spins when everyone’s ready, and the app picks one at random. To add a pick, join in the Tablewhere app with the code below.`;

  const list = $("options");
  list.replaceChildren();
  if (!options.length) {
    const empty = document.createElement("p");
    empty.className = "muted";
    empty.textContent = "The wheel is empty. Add the first pick!";
    list.append(empty);
  }
  for (const option of options) {
    const mine = !isSurprise() && (option.addedByID ? option.addedByID === uid
      : (option.addedBy || "").trim().toLowerCase() === me);
    const card = document.createElement("div");
    card.className = "option static" + (mine ? " mine-pick" : "");
    card.setAttribute("role", "listitem");
    const row = document.createElement("div");
    row.className = "row";
    const tile = document.createElement("div");
    tile.className = "tile";
    tile.dataset.tone = tileTone(option.name);
    tile.textContent = option.name.charAt(0).toUpperCase();
    const text = document.createElement("div");
    const nameEl = document.createElement("div");
    nameEl.className = "name";
    nameEl.textContent = option.name;
    const out = ruledOut.has(option.id);
    if (mine || out) {
      const pill = document.createElement("span");
      pill.className = out ? "pill muted-pill" : "pill soft";
      pill.textContent = out ? "RULED OUT" : "YOUR PICK";
      nameEl.append(pill);
    }
    if (out) card.classList.add("ruled-out");
    const sub = document.createElement("div");
    sub.className = "sub";
    sub.textContent = out ? `Added by ${option.addedBy} · ${filteredOut.has(option.id) ? "doesn’t fit the group’s filters" : "someone in the group blacklisted it"}, so the spin skips it`
      : isSurprise() ? option.category : `${option.category} · added by ${option.addedBy}`;
    text.append(nameEl, sub);
    row.append(tile, text);
    card.append(row);
    const wrap = document.createElement("div");
    wrap.className = "option-wrap";
    wrap.setAttribute("role", "listitem");
    card.removeAttribute("role");
    wrap.append(card, infoButton(option, () => null));
    list.append(wrap);
  }
  list.setAttribute("role", "list");
  updateSuggest();
  show("vote-step");
}

async function vote(optionId, currentVote) {
  if (busy) return;
  busy = true;
  renderVote();
  const ref = doc(sessionRef, "votes", uid);
  try {
    if (currentVote === optionId) {
      await deleteDoc(ref);
    } else {
      await ensureJoined();
      await setDoc(ref, { voterID: uid, voterName: myName(), optionID: optionId, votedAt: serverTimestamp() });
      bumpStat("webVotes");
    }
  } catch {
    $("vote-help").textContent = navigator.onLine === false
      ? "You’re offline. Check your connection and try again."
      : "That didn’t go through. Voting may have closed. Reload to see the latest.";
  } finally {
    busy = false;
    render();
  }
}

// A small map of where you're going, on the result. Tap it for directions.
let winnerMap = null;
let winnerMapFor = "";
async function showWinnerMap(winner) {
  const box = $("winner-map");
  const lat = Number(winner.latitude), lon = Number(winner.longitude);
  if (!mapkitToken || !Number.isFinite(lat) || !Number.isFinite(lon) || (lat === 0 && lon === 0)) {
    box.hidden = true;
    return;
  }
  const key = `${winner.id}|${lat}|${lon}`;
  if (key === winnerMapFor) return;  // live updates re-render; don't rebuild the map
  winnerMapFor = key;
  let mk;
  try { mk = await loadMapKit(); } catch { box.hidden = true; winnerMapFor = ""; return; }
  if (winnerMapFor !== key) return;  // the plan changed while MapKit loaded
  box.hidden = false;
  const spot = new mk.Coordinate(lat, lon);
  const region = new mk.CoordinateRegion(spot, new mk.CoordinateSpan(0.008, 0.008));
  if (!winnerMap) {
    winnerMap = new mk.Map(box, {
      region,
      colorScheme: mapScheme(mk),
      isZoomEnabled: false,
      isScrollEnabled: false,
      isRotationEnabled: false,
      showsCompass: mk.FeatureVisibility.Hidden,
      showsZoomControl: false,
      showsMapTypeControl: false,
      showsPointsOfInterest: true,
    });
    box.addEventListener("click", () => {
      const link = isApple ? $("apple-maps") : $("google-maps");
      if (link.href) window.open(link.href, "_blank", "noopener");
    });
  } else {
    winnerMap.removeAnnotations(winnerMap.annotations);
    winnerMap.region = region;
  }
  winnerMap.addAnnotation(new mk.MarkerAnnotation(spot, {
    color: "#FFB23F",
    glyphText: "🍴",
    title: winner.name,
  }));
  box.setAttribute("aria-label", `Map of ${winner.name}. Tap for directions.`);
}

function renderDecided() {
  const winner = (session.options || []).find((o) => o.id === session.winnerID);
  if (!winner) return renderVote();
  $("winner-name").textContent = winner.name;
  $("winner-label").textContent = isPlan() ? "THE PLAN" : isSpin() ? "THE WHEEL PICKED" : "THE GROUP PICKED";
  const time = formatTime(session.meetTime);
  // Why it was picked ("3 of 4 votes", "Sam’s pick"), as pills. How it was
  // decided stays in the line under the name only when no pill says so.
  const reasons = pickReasons(winner);
  renderReasons(reasons);
  const how = reasons.length ? winner.category
    : isPlan() ? `Picked by ${session.createdByName || "the organizer"} · ${winner.category}`
    : isSurprise() ? `Picked by the spin · ${winner.category}`
    : isSpin() ? `Picked by the spin · ${winner.addedBy ? winner.addedBy + "’s pick" : winner.category}` : winner.category;
  $("winner-detail").textContent = time ? `Meet ${time} · ${how}` : how;

  const q = encodeURIComponent(winner.name);
  $("apple-maps").href = `https://maps.apple.com/?daddr=${winner.latitude},${winner.longitude}&q=${q}`;
  $("google-maps").href = `https://www.google.com/maps/dir/?api=1&destination=${winner.latitude},${winner.longitude}`;
  if (!isApple) {
    // Google Maps is the main button on Android.
    $("google-maps").className = "btn light";
    $("apple-maps").className = "btn ghost";
    $("google-maps").after($("apple-maps"));
  }
  const hasCard = setupPlaceCard(winner);
  const site = $("website");
  // With Apple's card showing hours, the website is just the menu.
  site.textContent = hasCard ? "Menu" : "Menu & hours";
  if (winner.websiteURL && /^https?:\/\//i.test(winner.websiteURL)) {
    site.href = winner.websiteURL;
    site.hidden = false;
  } else {
    site.hidden = true;
  }

  // The creator's note ("Bring a gift!"), if there is one.
  const note = typeof session.note === "string" ? session.note.trim() : "";
  $("note").hidden = !note;
  $("note-text").textContent = note;
  $("note-by").textContent = note ? `— ${session.createdByName || "the organizer"}` : "";

  const meet = toDate(session.meetTime);
  $("calendar").hidden = !meet || meet.getTime() < Date.now() - 15 * 60 * 1000;
  // With a time to be somewhere, the app's leave-by reminder is worth a mention.
  $("app-pitch").hidden = !meet || meet.getTime() < Date.now();
  showWinnerMap(winner);
  renderRSVP();
  renderOnMyWay(winner);
  renderBreakdown(winner.id);
  show("decided-step");
}

/**
 * Why it was picked: up to three facts about the winner, the same as the apps
 * (PickReasons.swift / PickReasons.kt). Facts, never claims about the dice.
 */
function pickReasons(winner) {
  const reasons = [];
  if (session.mode === "vote") {
    const t = tally();
    if (t.total > 0) reasons.push(["check", `${t.counts[winner.id] || 0} of ${t.total} vote${t.total === 1 ? "" : "s"}`]);
  } else if (isSpin()) {
    const who = typeof winner.addedBy === "string" ? winner.addedBy.trim() : "";
    if (!isSurprise() && who) reasons.push(["person", `${who}’s pick`]);
  } else {
    return [];
  }
  const f = session.groupFilters;
  if (f && (f.noFastFood === true || f.noCoffeeSweets === true || f.localOnly === true)) reasons.push(["filter", "Fits the group’s filters"]);
  const n = (session.options || []).length;
  if (isSpin() && n > 1) reasons.push(["list", isSurprise() ? `Out of ${n} places nearby` : `Out of ${n} places`]);
  return reasons.slice(0, 3);
}

const REASON_ICONS = {
  check: '<path d="M5 12.5l4.5 4.5L19 7.5"/>',
  person: '<circle cx="12" cy="8" r="4"/><path d="M4 21a8 8 0 0 1 16 0"/>',
  filter: '<path d="M4 6h16M7 12h10M10 18h4"/>',
  list: '<path d="M9 6h11M9 12h11M9 18h11M4 6h.01M4 12h.01M4 18h.01"/>',
};

function renderReasons(reasons) {
  const list = $("winner-reasons");
  list.replaceChildren();
  list.hidden = !reasons.length;
  for (const [icon, text] of reasons) {
    const li = document.createElement("li");
    const svg = document.createElementNS("http://www.w3.org/2000/svg", "svg");
    svg.setAttribute("viewBox", "0 0 24 24");
    svg.setAttribute("aria-hidden", "true");
    svg.innerHTML = REASON_ICONS[icon] || "";
    li.append(svg, document.createTextNode(text));
    list.append(li);
  }
}

// Apple's place card for the winner: real hours, ratings and photos. Looked
// up only when tapped (one MapKit JS call), since the quota is shared.
const PLACE_CARD_LABEL = "Hours, photos & reviews";
let placeCardFor = "";
let placeCardWinner = null;
let placeDetail = null;

function setupPlaceCard(winner) {
  const btn = $("apple-card");
  const lat = Number(winner.latitude), lon = Number(winner.longitude);
  const ok = !!mapkitToken && Number.isFinite(lat) && Number.isFinite(lon) && !(lat === 0 && lon === 0)
    && !String(winner.id || "").startsWith("custom|");   // your own places aren't in Apple Maps
  btn.hidden = !ok;
  placeCardWinner = ok ? winner : null;
  const key = `${winner.id}|${lat}|${lon}`;
  if (ok && key !== placeCardFor) {
    placeCardFor = key;
    btn.disabled = false;
    btn.textContent = PLACE_CARD_LABEL;
  }
  return ok;
}

async function openPlaceCard() {
  const winner = placeCardWinner;
  const btn = $("apple-card");
  if (!winner || btn.disabled) return;
  btn.disabled = true;
  btn.textContent = "Looking it up…";
  try {
    const mk = await loadMapKit();
    const [applePlace, ready] = await Promise.all([findApplePlace(mk, winner), ensurePlaceDetail(mk)]);
    if (placeCardWinner !== winner) return;   // the plan changed meanwhile
    if (!applePlace || !ready) {
      btn.textContent = applePlace ? "Apple’s card won’t load here" : "Not on Apple Maps";
      return;  // stays disabled
    }
    const dialog = $("place-card");
    $("place-card-body").replaceChildren();
    $("place-card-title").textContent = "From Apple Maps";
    setCardAction(null);
    if (typeof dialog.showModal === "function") dialog.showModal(); else dialog.setAttribute("open", "");
    placeDetail = showPlaceDetail(mk, $("place-card-body"), applePlace, { dark: !isLight() });
    btn.disabled = false;
    btn.textContent = PLACE_CARD_LABEL;
  } catch {
    btn.disabled = false;
    btn.textContent = "Couldn’t load it. Tap to try again";
  }
}

// MARK: The restaurant card from the picker and the vote list (like the app's
// PlaceDetailView with a pick button): Apple's card when the place is on Apple
// Maps, else a simple one, plus what you can do with it at the bottom.

let cardSeq = 0;
let cardAction = null;   // { run } for the footer button

/** action: { label, run, disabledReason } or null for no button. */
function setCardAction(action) {
  cardAction = action && !action.disabledReason ? action : null;
  $("place-card-foot").hidden = !action;
  $("place-card-note").textContent = action?.disabledReason || "";
  $("place-card-action").hidden = !action || !!action.disabledReason;
  $("place-card-action").textContent = action?.label || "";
  $("place-card-action").disabled = false;
}

function basicCard(option, note) {
  const box = document.createElement("div");
  box.className = "pc-basic";
  const h = document.createElement("h2");
  h.textContent = option.name;
  const sub = document.createElement("div");
  sub.className = "sub";
  sub.textContent = [option.category, option.address].filter(Boolean).join(" · ");
  const links = document.createElement("div");
  links.className = "pc-links";
  const link = (label, href) => {
    const a = document.createElement("a");
    a.className = "pl-pill";
    a.textContent = label;
    a.href = href;
    a.target = "_blank";
    a.rel = "noopener";
    links.append(a);
  };
  const lat = Number(option.latitude), lon = Number(option.longitude);
  if (option.phoneNumber) link("Call", `tel:${String(option.phoneNumber).replace(/[^+\d]/g, "")}`);
  if (option.websiteURL && /^https?:\/\//i.test(option.websiteURL)) link("Website", option.websiteURL);
  if (Number.isFinite(lat) && Number.isFinite(lon) && !(lat === 0 && lon === 0)) {
    link("Apple Maps", `https://maps.apple.com/?daddr=${lat},${lon}&q=${encodeURIComponent(option.name)}`);
    link("Google Maps", `https://www.google.com/maps/dir/?api=1&destination=${lat},${lon}`);
  }
  box.append(h, sub, links);
  if (note) { const n = document.createElement("p"); n.className = "pc-note"; n.textContent = note; box.append(n); }
  return box;
}

async function openPlaceCardFor(option, action) {
  const seq = ++cardSeq;
  const dialog = $("place-card");
  const body = $("place-card-body");
  try { placeDetail?.destroy(); } catch { /* already gone */ }
  placeDetail = null;
  $("place-card-title").textContent = option.name;
  setCardAction(action);
  const loading = document.createElement("div");
  loading.className = "pc-loading";
  loading.textContent = "Loading…";
  body.replaceChildren(loading);
  if (!dialog.open) { if (typeof dialog.showModal === "function") dialog.showModal(); else dialog.setAttribute("open", ""); }
  const lat = Number(option.latitude), lon = Number(option.longitude);
  const onApple = !!mapkitToken && Number.isFinite(lat) && Number.isFinite(lon) && !(lat === 0 && lon === 0)
    && !String(option.id || "").startsWith("custom|");
  if (!onApple) { body.replaceChildren(basicCard(option)); return; }
  try {
    const mk = await loadMapKit();
    const [applePlace, ready] = await Promise.all([findApplePlace(mk, option), ensurePlaceDetail(mk)]);
    if (seq !== cardSeq || !dialog.open) return;   // closed, or another card opened
    if (!applePlace || !ready) { body.replaceChildren(basicCard(option, applePlace ? "" : "Apple Maps doesn’t have more about this place.")); return; }
    body.replaceChildren();
    placeDetail = showPlaceDetail(mk, body, applePlace, { dark: !isLight() });
  } catch {
    if (seq === cardSeq && dialog.open) body.replaceChildren(basicCard(option));
  }
}

function infoButton(option, action) {
  const b = document.createElement("button");
  b.type = "button";
  b.className = "option-info";
  b.innerHTML = '<svg aria-hidden="true" width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round"><circle cx="12" cy="12" r="9.5"/><path d="M12 11v6"/><circle cx="12" cy="7.6" r="0.6" fill="currentColor"/></svg>';
  b.setAttribute("aria-label", `About ${option.name}`);
  b.addEventListener("click", (e) => { e.stopPropagation(); openPlaceCardFor(option, action()); });
  return b;
}

function closePlaceCard() {
  const dialog = $("place-card");
  if (dialog.open && typeof dialog.close === "function") dialog.close(); else dialog.removeAttribute("open");
}

function wirePlaceCard() {
  const dialog = $("place-card");
  $("apple-card").addEventListener("click", openPlaceCard);
  $("place-card-close").addEventListener("click", closePlaceCard);
  $("place-card-action").addEventListener("click", () => {
    const action = cardAction;
    if (!action) return;
    closePlaceCard();
    action.run();
  });
  // Tap the dimmed area to close.
  dialog.addEventListener("click", (e) => { if (e.target === dialog) closePlaceCard(); });
  dialog.addEventListener("close", () => {
    cardSeq++;
    cardAction = null;
    try { placeDetail?.destroy(); } catch { /* already gone */ }
    placeDetail = null;
    $("place-card-body").replaceChildren();
  });
}

function toDate(ts) {
  if (!ts) return null;
  return ts.toDate ? ts.toDate() : new Date(ts);
}

// ---------------------------------------------------------------------------
// RSVPs ("I'll pick" plans). Same rules as the app: one answer each, guests
// 0–4 when you're in, until the reply-by time. The organizer counts as coming.

const MAX_GUESTS = 4;

function rsvpOpen() {
  if (session.asksRSVP !== true) return false;
  const by = toDate(session.rsvpBy);
  return !by || by.getTime() > Date.now();
}

function headcount() {
  const all = [...rsvps];
  if (session.createdBy && !all.some((r) => r.userID === session.createdBy)) {
    all.push({ userID: session.createdBy, name: session.createdByName || "Organizer", going: true, guests: 0 });
  }
  const byName = (a, b) => String(a.name).localeCompare(String(b.name));
  const going = all.filter((r) => r.going).sort(byName);
  const notGoing = all.filter((r) => !r.going).sort(byName);
  const people = going.length;
  const guests = going.reduce((n, r) => n + (r.guests || 0), 0);
  let summary = `${people + guests} coming`;
  if (guests) summary += ` (${people} + ${guests} guest${guests === 1 ? "" : "s"})`;
  if (notGoing.length) summary += ` · ${notGoing.length} can’t make it`;
  return { going, notGoing, summary };
}

function renderRSVP() {
  const box = $("rsvp");
  if (session.asksRSVP !== true) { box.hidden = true; return; }
  box.hidden = false;
  const count = headcount();
  $("rsvp-count").textContent = count.summary;

  const open = rsvpOpen();
  const by = toDate(session.rsvpBy);
  $("rsvp-deadline").textContent = by ? (open ? `Reply by ${formatTime(by).replace(/^at /, "today at ")}` : "Replies are closed") : "";

  const isOrganizer = uid === session.createdBy;
  const mine = rsvps.find((r) => r.userID === uid);
  $("rsvp-actions").hidden = !open || isOrganizer;
  $("rsvp-in").setAttribute("aria-pressed", mine?.going ? "true" : "false");
  $("rsvp-out").setAttribute("aria-pressed", mine && !mine.going ? "true" : "false");
  $("rsvp-in").disabled = $("rsvp-out").disabled = busy;

  const showGuests = open && !isOrganizer && !!mine?.going;
  $("rsvp-guests").hidden = !showGuests;
  if (showGuests) {
    const g = mine.guests || 0;
    $("rsvp-guests-text").textContent = g ? `Bringing ${g} guest${g === 1 ? "" : "s"}` : "Just me";
    $("guests-minus").disabled = busy || g <= 0;
    $("guests-plus").disabled = busy || g >= MAX_GUESTS;
  }

  const names = $("rsvp-names");
  names.replaceChildren();
  const group = (title, list) => {
    if (!list.length) return;
    const who = document.createElement("div");
    who.className = "who";
    who.textContent = title.toUpperCase();
    const line = document.createElement("div");
    line.textContent = list.join(", ");
    names.append(who, line);
  };
  group("Coming", count.going.map((r) => r.name + (r.guests ? ` +${r.guests}` : "")));
  group("Can’t make it", count.notGoing.map((r) => r.name));

  if (!open && !isOrganizer && mine) {
    $("rsvp-help").textContent = mine.going ? "You said you’re in." : "You said you can’t make it.";
  } else if (!$("rsvp-help").dataset.error) {
    $("rsvp-help").textContent = "";
  }
}

async function answerRSVP(going, guests) {
  if (busy || !rsvpOpen()) return;
  const name = myName();
  if (!name) {
    pendingRSVP = { going, guests };
    render();
    $("name-input").focus();
    return;
  }
  busy = true;
  delete $("rsvp-help").dataset.error;
  renderRSVP();
  try {
    if (!members.some((m) => m.id === uid)) await join(name);
    await setDoc(doc(sessionRef, "rsvps", uid), {
      userID: uid,
      name: String(myName() || name).slice(0, 40),
      going,
      guests: going ? Math.max(0, Math.min(MAX_GUESTS, guests)) : 0,
      answeredAt: serverTimestamp(),
    });
    bumpStat("rsvps");
  } catch {
    $("rsvp-help").dataset.error = "1";
    $("rsvp-help").textContent = navigator.onLine === false
      ? "You’re offline. Check your connection and try again."
      : "That didn’t go through. Replies may have closed. Reload to see the latest.";
  } finally {
    busy = false;
    render();
  }
}

// ---------------------------------------------------------------------------
// "On my way" (1.1): share when you'll get there, never where you are. One
// arrival time from here (browser location + Apple Maps directions); a
// browser can't keep updating it once the page is closed, so it's one-shot
// (the app updates as you drive). Same doc as the app: sessions/{id}/eta/{uid}.

let pendingOMW = null;   // an "On my way" tap waiting on your name
let omwBusy = false;

function omwRelevant(meet) {
  if (!meet) return false;
  const until = meet.getTime() - Date.now();
  return until < 4 * 3600 * 1000 && until > -45 * 60 * 1000;
}

const shortTime = (d) => d.toLocaleTimeString([], { hour: "numeric", minute: "2-digit" });
const firstName = (n) => String(n || "Someone").trim().split(/\s+/)[0];

/** "Sam ~7:05", "Sam arrived", "Sam ~15 min late" (same as GroupETA.short in the app). */
function etaShort(e, isMe) {
  const who = isMe ? "You" : firstName(e.name);
  const at = toDate(e.eta);
  if (e.status === "arrived") return `${who} arrived`;
  if (e.status === "late") {
    if (typeof e.lateMinutes === "number") return `${who} ~${e.lateMinutes} min late`;
    return at ? `${who} late, ~${shortTime(at)}` : `${who} running late`;
  }
  return at ? `${who} ~${shortTime(at)}` : `${who} on the way`;
}

/** "Sam ~7:05 · Alex ~7:12 · Jo hasn't left" (ArrivalBoard in the app), or
 * "Everyone’s here" once all expected people (not RSVP'd no) have arrived. */
function arrivalLine() {
  const declined = new Set(rsvps.filter((r) => r.going === false).map((r) => r.userID));
  const expected = members.filter((m) => !declined.has(m.id));
  const here = new Set(etas.filter((e) => e.status === "arrived").map((e) => e.userID));
  if (expected.length >= 2 && expected.every((m) => here.has(m.id))) return `Everyone’s here (${expected.length}). Enjoy!`;
  const sorted = [...etas].sort((a, b) => {
    if ((a.status === "arrived") !== (b.status === "arrived")) return a.status === "arrived" ? -1 : 1;
    const ta = toDate(a.eta)?.getTime() ?? Infinity, tb = toDate(b.eta)?.getTime() ?? Infinity;
    return ta - tb;
  });
  const parts = sorted.map((e) => etaShort(e, e.userID === uid));
  const shared = new Set(etas.map((e) => e.userID));
  const notYet = expected.filter((m) => !shared.has(m.id)).map((m) => (m.id === uid ? "you" : firstName(m.name)));
  if (notYet.length) {
    parts.push(notYet.length === 1 && notYet[0] === "you" ? "you haven’t left"
      : notYet.length === 1 ? `${notYet[0]} hasn’t left`
      : notYet.length <= 3 ? `${notYet.join(", ")} haven’t left` : `${notYet.length} haven’t left`);
  }
  return parts.join(" · ");
}

function renderOnMyWay(winner) {
  const box = $("omw");
  const meet = toDate(session.meetTime);
  if (!omwRelevant(meet)) { box.hidden = true; return; }
  box.hidden = false;
  const mine = etas.find((e) => e.userID === uid);
  $("omw-line").textContent = etas.length ? arrivalLine() : "Nobody’s left yet";
  $("omw-go").hidden = !!mine;
  $("omw-go").disabled = omwBusy;
  $("omw-going").hidden = !mine || mine.status === "arrived";
  for (const chip of document.querySelectorAll("#omw [data-late]")) {
    const v = chip.dataset.late;
    const on = mine?.status === "late" && (v === "text" ? mine.lateNote === "text" : mine.lateMinutes === Number(v));
    chip.setAttribute("aria-pressed", on ? "true" : "false");
    chip.disabled = omwBusy;
  }
  $("omw-here").disabled = $("omw-stop").disabled = omwBusy;
  if (!$("omw-help").dataset.error) {
    $("omw-help").textContent = mine?.status === "arrived" ? "You’re here. Enjoy!"
      : "Shares when you’ll get there, never where you are. The Tablewhere app keeps it updated as you drive.";
  }
  box.dataset.winner = winner.id;
}

function omwError(text) {
  $("omw-help").dataset.error = "1";
  $("omw-help").textContent = text;
}

/** Your position, once (null if you say no or it times out). */
function hereOnce() {
  return new Promise((resolve) => {
    if (!navigator.geolocation) return resolve(null);
    navigator.geolocation.getCurrentPosition(
      (p) => resolve({ lat: p.coords.latitude, lon: p.coords.longitude }),
      () => resolve(null),
      { enableHighAccuracy: false, timeout: 10000, maximumAge: 60000 });
  });
}

/** Driving time from `from` to `to`, in seconds (null when there's no route). */
async function driveSeconds(from, to) {
  if (!mapkitToken) return null;
  let mk;
  try { mk = await loadMapKit(); } catch { return null; }
  if (typeof mk.Directions !== "function") return null;
  return new Promise((resolve) => {
    try {
      new mk.Directions().route({
        origin: new mk.Coordinate(from.lat, from.lon),
        destination: new mk.Coordinate(to.lat, to.lon),
        transportType: mk.Directions.Transport.Automobile,
      }, (error, data) => resolve(error ? null : (data?.routes?.[0]?.expectedTravelTime ?? null)));
    } catch { resolve(null); }
  });
}

async function writeETA(fields) {
  await ensureJoined();
  const data = {
    userID: uid,
    name: String(myName() || "Someone").slice(0, 40),
    updatedAt: serverTimestamp(),
    ...fields,
  };
  if (data.eta instanceof Date) data.etaLabel = shortTime(data.eta);
  await setDoc(doc(sessionRef, "eta", uid), data);
}

async function omwAction(work) {
  if (omwBusy) return;
  if (!myName()) {
    pendingOMW = () => omwAction(work);
    render();
    $("name-input").focus();
    return;
  }
  omwBusy = true;
  delete $("omw-help").dataset.error;
  render();
  try {
    await work();
  } catch {
    omwError(navigator.onLine === false ? "You’re offline. Check your connection and try again."
      : "That didn’t go through. Reload to see the latest.");
  } finally {
    omwBusy = false;
    render();
  }
}

function wireOnMyWay() {
  $("omw-go").addEventListener("click", () => omwAction(async () => {
    const winner = (session.options || []).find((o) => o.id === session.winnerID);
    if (!winner) return;
    const place = { lat: Number(winner.latitude), lon: Number(winner.longitude) };
    const here = await hereOnce();
    if (here && milesBetween(here, place) * 1609.34 <= 100) {
      await writeETA({ status: "arrived", eta: new Date(), leftAt: new Date() });
      return;
    }
    const secs = here ? await driveSeconds(here, place) : null;
    const eta = typeof secs === "number" ? new Date(Date.now() + secs * 1000) : null;
    await writeETA({ status: "onTheWay", leftAt: new Date(), ...(eta ? { eta } : {}) });
    if (!here) omwError("Location is off, so friends see that you’re on the way, without a time.");
  }));
  for (const chip of document.querySelectorAll("#omw [data-late]")) {
    chip.addEventListener("click", () => omwAction(async () => {
      const meet = toDate(session.meetTime);
      const v = chip.dataset.late;
      const mine = etas.find((e) => e.userID === uid);
      const keep = mine?.leftAt ? { leftAt: toDate(mine.leftAt) } : {};
      if (v === "text") await writeETA({ status: "late", lateNote: "text", ...keep });
      else await writeETA({ status: "late", lateMinutes: Number(v), eta: new Date(meet.getTime() + Number(v) * 60000), ...keep });
    }));
  }
  $("omw-here").addEventListener("click", () => omwAction(() => writeETA({ status: "arrived", eta: new Date() })));
  $("omw-stop").addEventListener("click", () => omwAction(() => deleteDoc(doc(sessionRef, "eta", uid))));
}

// ---------------------------------------------------------------------------
// Add to Calendar: an .ics file, which phones and computers open in their
// calendar app. 90 minutes, like the app's.

function icsDate(date) {
  return date.toISOString().replace(/[-:]/g, "").replace(/\.\d{3}/, "");
}

function icsText(text) {
  return String(text).replace(/\\/g, "\\\\").replace(/\n/g, "\\n").replace(/([,;])/g, "\\$1");
}

// Android and other non-Apple devices: Google Maps first, and Google
// Calendar instead of an .ics file (which often won't open there).
const isApple = /iPhone|iPad|iPod|Macintosh/.test(navigator.userAgent);

function downloadCalendar() {
  const winner = (session.options || []).find((o) => o.id === session.winnerID);
  const start = toDate(session.meetTime);
  if (!winner || !start) return;
  const end = new Date(start.getTime() + 90 * 60 * 1000);
  const note = typeof session.note === "string" && session.note.trim()
    ? `Note from ${session.createdByName || "the organizer"}: ${session.note.trim()}\n` : "";
  if (!isApple) {
    const params = new URLSearchParams({
      action: "TEMPLATE",
      text: `${winner.name} · ${session.title || "Dinner"}`,
      dates: `${icsDate(start)}/${icsDate(end)}`,
      details: `${note}Details: ${location.href}`,
      location: winner.address || winner.name,
    });
    window.open(`https://calendar.google.com/calendar/render?${params}`, "_blank", "noopener");
    return;
  }
  const lines = [
    "BEGIN:VCALENDAR", "VERSION:2.0", "PRODID:-//Tablewhere//Plan//EN", "BEGIN:VEVENT",
    `UID:${sessionId}@forkroad`,
    `DTSTAMP:${icsDate(new Date())}`,
    `DTSTART:${icsDate(start)}`,
    `DTEND:${icsDate(end)}`,
    `SUMMARY:${icsText(`${winner.name} · ${session.title || "Dinner"}`)}`,
    `LOCATION:${icsText(winner.address || winner.name)}`,
    `GEO:${winner.latitude};${winner.longitude}`,
    `DESCRIPTION:${icsText(`${note}Details: ${location.href}`)}`,
    `URL:${location.href}`,
    "END:VEVENT", "END:VCALENDAR",
  ];
  const blob = new Blob([lines.join("\r\n")], { type: "text/calendar" });
  const url = URL.createObjectURL(blob);
  const a = document.createElement("a");
  a.href = url;
  a.download = "tablewhere-plan.ics";
  document.body.append(a);
  a.click();
  a.remove();
  setTimeout(() => URL.revokeObjectURL(url), 10000);
}

// After the vote closes: every place, who voted for it, and who didn't vote.
function renderBreakdown(winnerId) {
  const wrap = $("breakdown-wrap");
  // Nobody votes in a spin or an "I'll pick" plan.
  if (session.mode === "spin" || session.mode === "plan") { wrap.hidden = true; return; }
  const t = tally();
  const options = (session.options || []).map((o, i) => ({ o, i, n: t.counts[o.id] || 0 }));
  options.sort((a, b) =>
    (b.o.id === winnerId) - (a.o.id === winnerId) || b.n - a.n || a.i - b.i);

  const list = $("breakdown");
  list.replaceChildren();
  for (const { o, n } of options) {
    const item = document.createElement("div");
    item.className = "item" + (o.id === winnerId ? " won" : "");
    const tile = document.createElement("div");
    tile.className = "tile";
    tile.dataset.tone = tileTone(o.name);
    tile.textContent = o.name.charAt(0).toUpperCase();
    const text = document.createElement("div");
    const name = document.createElement("div");
    name.className = "name";
    name.textContent = o.name;
    if (o.id === winnerId) {
      const crown = document.createElement("span");
      crown.className = "crown";
      crown.textContent = "★ WINNER";
      name.append(crown);
    }
    const sub = document.createElement("div");
    sub.className = "sub";
    sub.textContent = (t.voters[o.id] || []).join(", ") || "No votes";
    text.append(name, sub);
    const count = document.createElement("div");
    count.className = "count";
    count.textContent = String(n);
    item.append(tile, text, count);
    list.append(item);
  }

  const voted = new Set(votes.map((v) => v.voterID));
  const skipped = members.filter((m) => !voted.has(m.id)).map((m) => m.name);
  if (skipped.length) {
    const item = document.createElement("div");
    item.className = "item sub";
    item.textContent = `Didn’t vote: ${skipped.join(", ")}`;
    list.append(item);
  }
  wrap.hidden = false;
}


// ---------------------------------------------------------------------------
// Suggest a place (friends without the app). Searches Apple Maps with
// MapKit JS around the places already in the vote, and adds the pick the
// same way the app does: one transaction, no duplicates, at most 12 places.

const MAX_OPTIONS = 12;

// The place you added with your one pick, if any.
function myPick() {
  const options = session.options || [];
  const id = (session.picksBy || {})[uid];
  return (id && options.find((o) => o.id === id)) || options.find((o) => o.addedByID === uid) || null;
}
let suggestWired = false;
let searchTimer = null;
let searchSeq = 0;
let adding = false;
let panelOpen = false;
let justAdded = null;     // option id added on this page a moment ago (pops the card once)

// "Your pick is in" card at the top while waiting on the others. It replaces
// the add button; "Change my pick" opens the picker again (swaps in place).
function renderPickConfirm(mine, open) {
  const card = $("pick-confirm");
  const showIt = !!mine && open && !isSurprise();
  card.hidden = !showIt;
  if (!showIt) return;
  const head = $("pick-confirm-head");
  head.replaceChildren(isSpin() ? "Your pick is in: " : "Your place is in the vote: ");
  const b = document.createElement("b");
  b.textContent = mine.name;
  head.append(b, ".");
  $("pick-confirm-sub").textContent = isSpin()
    ? "We’ll show the result here when the wheel spins. Keep this page open to watch it, or get the Tablewhere app and we’ll let you know."
    : "Now tap a place below to vote. The winner shows up right here.";
  const change = $("pick-change");
  change.textContent = isSpin() ? "Change my pick" : "Change my place";
  change.hidden = !mapkitToken || panelOpen;
  if (justAdded === mine.id) {
    justAdded = null;
    card.classList.remove("pop");
    void card.offsetWidth;  // restart the animation
    card.classList.add("pop");
  }
}

function updateSuggest() {
  const open = acceptsChanges();
  const full = (session.options || []).length >= MAX_OPTIONS;
  const mine = myPick();
  renderPickConfirm(mine, open);
  $("suggest").hidden = !mapkitToken || !open || isSurprise() || (!!mine && !panelOpen);
  const button = $("suggest-open");
  button.style.width = "100%";
  button.hidden = panelOpen || !!mine;
  button.className = isSpin() && !full ? "btn primary wide" : "btn ghost wide";
  button.textContent = full
    ? (isSpin() ? "The wheel is full (12 places)" : "This vote is full (12 places)")
    : (isSpin() ? "+ Add your pick" : "+ Suggest a place (one each)");
  button.disabled = full;
  if (full && !mine && panelOpen) closeSuggest();
  if (!suggestWired && mapkitToken) wireSuggest();
}

async function openSuggest() {
  $("suggest-input").placeholder = myPick() ? "Search for a place to swap in" : "Search by name or craving, like “tacos”";
  panelOpen = true;
  updateSuggest();
  $("suggest-panel").hidden = false;
  if (myPick()) $("suggest").scrollIntoView({ behavior: "smooth", block: "start" });
  // Phones: don't pop the keyboard over the map and list; the nearby list needs no typing.
  if (!matchMedia("(pointer: coarse)").matches) $("suggest-input").focus();
  // Usually already found in the background (or cached): show it now.
  prefetchNearby();
  if (!nearby || (!nearby.done && !nearby.places.length)) showSkeleton();
  showNearby();
  let mk;
  try {
    mk = await loadMapKit();
  } catch {
    setStatus("Search isn’t available right now. You can still vote.");
    return;
  }
  if (!panelOpen) return;
  const center = groupCenter();
  if (center) showPickMap(mk, center);
  if (!$("suggest-input").value.trim()) showNearby();
}

function wireSuggest() {
  suggestWired = true;
  $("suggest-open").addEventListener("click", openSuggest);
  $("pick-change").addEventListener("click", openSuggest);
  $("suggest-close").addEventListener("click", closeSuggest);
  $("suggest-input").addEventListener("input", () => {
    clearTimeout(searchTimer);
    searchTimer = setTimeout(runSearch, 350);
  });
  $("suggest-input").addEventListener("keydown", (event) => {
    if (event.key === "Enter") { event.preventDefault(); clearTimeout(searchTimer); runSearch(); }
  });
}

function closeSuggest() {
  panelOpen = false;
  ++searchSeq;
  ++renderSeq;
  $("suggest-panel").hidden = true;
  $("suggest-input").value = "";
  $("suggest-results").replaceChildren();
  $("suggest-list-label").hidden = true;
  setStatus("");
  clearPickMap();
  if (session) updateSuggest();
}

function setStatus(text, isError = false, retry = null) {
  const el = $("suggest-status");
  el.textContent = text;
  if (retry) {
    const button = document.createElement("button");
    button.type = "button";
    button.className = "status-retry";
    button.textContent = "Try again";
    button.addEventListener("click", retry);
    el.append(" ", button);
  }
  el.classList.toggle("error", isError);
  el.hidden = !text;
}

// Why searches fail. MapKit JS has a daily quota shared by every visitor, and
// once it's used up, retrying only fails again, so that case gets its own
// message and no Try again button.
let searchLimitHit = false;
function noteMapKitError(error) {
  const text = `${error?.status ?? ""} ${error?.code ?? ""} ${error?.message ?? ""}`;
  if (/too many|429|quota|limit|throttl/i.test(text)) searchLimitHit = true;
}
/** A MapKit JS search callback's places, or null after an error (noted). */
function placesOrNull(error, data) {
  if (error) { noteMapKitError(error); return null; }
  return data?.places || [];
}
function showSearchError(retry) {
  if (searchLimitHit) {
    setStatus("Search has hit its limit for today. You can still vote on the picks already here.", true);
  } else if (navigator.onLine === false) {
    setStatus("You’re offline. Check your connection, then try again.", true, retry);
  } else {
    setStatus("Couldn’t search right now.", true, retry);
  }
}

let mapkitReady = null;
function loadMapKit() {
  if (mapkitReady) return mapkitReady;
  mapkitReady = new Promise((resolve, reject) => {
    window.__forkroadMapKitLoaded = () => {
      try {
        mapkit.init({ authorizationCallback: (done) => done(mapkitToken) });
        mapkit.addEventListener("error", (event) => {
          noteMapKitError(event);
          if (searchLimitHit) showSearchError();
          else setStatus("Search isn’t available right now. You can still vote.", true);
        });
        resolve(window.mapkit);
      } catch (e) { reject(e); }
    };
    const script = document.createElement("script");
    script.src = "https://cdn.apple-mapkit.com/mk/5.x.x/mapkit.core.js";
    script.crossOrigin = "anonymous";
    script.async = true;
    script.dataset.callback = "__forkroadMapKitLoaded";
    script.dataset.libraries = "map,annotations,services";
    script.onerror = () => { mapkitReady = null; reject(new Error("MapKit JS failed to load")); };
    document.head.append(script);
  });
  return mapkitReady;
}

// Where the group is eating: the area its creator set, else the middle of
// the places already in the vote (older plans have no area).
function groupCenter() {
  const area = session.area;
  if (area && Number.isFinite(area.latitude) && Number.isFinite(area.longitude)) {
    return { lat: area.latitude, lon: area.longitude };
  }
  const opts = (session.options || []).filter((o) => Number.isFinite(o.latitude) && Number.isFinite(o.longitude));
  if (!opts.length) return null;
  const lat = opts.reduce((a, o) => a + o.latitude, 0) / opts.length;
  const lon = opts.reduce((a, o) => a + o.longitude, 0) / opts.length;
  return { lat, lon };
}

function milesBetween(a, b) {
  const r = 3958.8, rad = Math.PI / 180;
  const dLat = (b.lat - a.lat) * rad, dLon = (b.lon - a.lon) * rad;
  const h = Math.sin(dLat / 2) ** 2 + Math.cos(a.lat * rad) * Math.cos(b.lat * rad) * Math.sin(dLon / 2) ** 2;
  return 2 * r * Math.asin(Math.sqrt(h));
}

async function runSearch() {
  const query = $("suggest-input").value.trim();
  const seq = ++searchSeq;
  if (query.length < 2) { showNearby(); return; }
  const center = groupCenter();
  if (!center) { setStatus("Couldn’t tell where this group is eating.", true); return; }

  setStatus("Searching…");
  let mk;
  try { mk = await loadMapKit(); } catch { showSearchError(runSearch); return; }

  // Apple returns only about two dozen places per search, so a word like
  // "burgers" over a big area can skip the ones closest to the group. Search
  // twice at once (about 3 miles around the group, and about 15) and merge.
  const span = (degLat) => new mk.CoordinateSpan(degLat, degLat / Math.max(0.2, Math.cos(center.lat * Math.PI / 180)));
  const regions = [0.09, 0.44].map((d) => new mk.CoordinateRegion(new mk.Coordinate(center.lat, center.lon), span(d)));
  let filter = null;
  try {
    const C = mk.PointOfInterestCategory;
    filter = mk.PointOfInterestFilter.including(
      [C.Restaurant, C.Cafe, C.Bakery, C.Brewery, C.Winery, C.Nightlife].filter(Boolean));
  } catch { /* older MapKit JS: search everything */ }

  const searchOnce = (text, region, useFilter) => new Promise((resolve) => {
    const options = { region, includeAddresses: false, includeQueries: false, includePointsOfInterest: true };
    if (useFilter && filter) options.pointOfInterestFilter = filter;
    try {
      new mk.Search(options).search(text, (error, data) => resolve(placesOrNull(error, data)), { region });
    } catch { resolve(null); }
  });
  const searchIn = (text, region) => withCategoryFallback(() => searchOnce(text, region, true), () => searchOnce(text, region, false), !!filter);
  // Nearest first. When there are matches around the group, ones in another
  // city (a P.F. Chang's 60 miles away) are dropped: the group's eating here.
  const toPlaces = (bs) => {
    const all = mergePlaces(bs.filter(Array.isArray).map((b) => b.map((p) => fromMapKit(p, null)).filter(Boolean)), center);
    const local = all.some((p) => p.miles <= 25) ? all.filter((p) => p.miles <= 40) : all;
    return local;
  };
  const batches = await Promise.all(regions.map((r) => searchIn(query, r)));
  if (seq !== searchSeq) return;  // a newer search took over
  if (batches.every((b) => b === null)) { showSearchError(runSearch); return; }
  // The name you typed first (name-search.js), then nearest first.
  let found = rankByName(toPlaces(batches), query);
  if (needsSpelling(found, query)) {
    // Nothing here is what was typed: try the spelling of a restaurant around
    // here. Apple still has to have it nearby, so a closed place never shows.
    const names = await Promise.race([namesNear(center.lat, center.lon, 16093).catch(() => []),
      new Promise((resolve) => setTimeout(resolve, 2500, []))]);
    if (seq !== searchSeq) return;
    const fix = respell(query, names);
    if (fix) {
      // A place's name needs one search; a food gets the close one too.
      const again = await Promise.all((fix.isName ? regions.slice(1) : regions).map((r) => searchIn(fix.query, r)));
      if (seq !== searchSeq) return;
      const better = rankByName(toPlaces(again)
        .filter((p) => p.miles <= 25 && (!fix.isName || nameMatches(p.name, fix.query))), fix.query);
      const ids = new Set(better.map((p) => toOption(p).id));
      found = [...better, ...found.filter((p) => !ids.has(toOption(p).id))];
    }
  }
  renderResults(found.slice(0, 20), query);
}

// ---------------------------------------------------------------------------
// Nearby: what's around the group area, nearest first, no typing needed.
// Searched like the app (MapKitPlaceSearch): Apple's category lookup plus
// "restaurant" and a few types it leaves out, all at once, merged (same name
// within ~60 m is one place). Started in the background as soon as the page
// shows a plan that takes picks, so the panel opens with the list ready, and
// kept for 10 minutes per group area (like the app's SearchCache), so
// reopening it or "Change my pick" is instant. 5 searches per area.

const NEARBY_RADIUS_M = 3219;   // 2 miles, the group picker's default
const NEARBY_TTL_MS = 10 * 60 * 1000;
// Same as MapKitPlaceSearch.typeQueries, trimmed to the ones that bring back
// the most (MapKit JS has a daily quota). The label becomes the place's type
// when Apple's category is just "restaurant".
const NEARBY_TYPES = [["burgers", "Burgers"], ["pizza", "Pizza"], ["fast food", "Fast food"]];

// { key, center, batches: [places[] | null | undefined], places: [...], done, failed }
let nearby = null;

function nearbyKey(center) {
  const r = (x) => Math.round(x * 2000) / 2000;   // about 50 m, like SearchCache.key
  return `forkroad.nearby.${r(center.lat)}|${r(center.lon)}`;
}

function readNearbyCache(key) {
  try {
    const saved = JSON.parse(sessionStorage.getItem(key) || "null");
    if (!saved || !Array.isArray(saved.places) || Date.now() - saved.savedAt > NEARBY_TTL_MS) return null;
    return saved.places;
  } catch { return null; }
}

function writeNearbyCache(key, places) {
  try { sessionStorage.setItem(key, JSON.stringify({ savedAt: Date.now(), places })); } catch { /* full or blocked */ }
}

/** Starts the Nearby search for this plan's area (once per area, or from the cache). */
// The Try again button: a deliberate tap skips the once-a-minute wait.
function retryNearby() {
  if (nearby) nearby.failedAt = 0;
  setStatus("");
  prefetchNearby();
}

function prefetchNearby() {
  if (!session || !mapkitToken || isSurprise() || !acceptsChanges()) return;
  const center = groupCenter();
  if (!center) return;
  const key = nearbyKey(center);
  // A failed search is retried, but at most once a minute (render() runs on
  // every snapshot, and MapKit JS has a daily quota).
  if (nearby && nearby.key === key && (!nearby.failed || Date.now() - (nearby.failedAt || 0) < 60000)) return;
  const cached = readNearbyCache(key);
  if (cached) {
    nearby = { key, center, batches: [], places: cached, done: true, failed: false };
    onNearbyChange();
    return;
  }
  const mine = { key, center, batches: [], places: [], done: false, failed: false };
  nearby = mine;
  onNearbyChange();
  loadMapKit()
    .then((mk) => runNearby(mk, mine))
    .catch(() => {
      mine.done = true;
      mine.failed = true;
      mine.failedAt = Date.now();
      if (nearby === mine) onNearbyChange();
    });
}

// Once per page, when the browser is idle (the plan shows first).
let prefetchScheduled = false;
function schedulePrefetch() {
  if (prefetchScheduled || !mapkitToken) return;
  if (!session || isSurprise() || !acceptsChanges()) return;
  prefetchScheduled = true;
  const go = () => { prefetchScheduled = false; prefetchNearby(); };
  if ("requestIdleCallback" in window) requestIdleCallback(go, { timeout: 1500 });
  else setTimeout(go, 300);
}

function runNearby(mk, mine) {
  const { center } = mine;
  const coord = new mk.Coordinate(center.lat, center.lon);
  const filter = restaurantFilter(mk);
  const degLat = (NEARBY_RADIUS_M * 2) / 111000;
  const region = new mk.CoordinateRegion(coord,
    new mk.CoordinateSpan(degLat, degLat / Math.max(0.2, Math.cos(center.lat * Math.PI / 180))));

  // Apple's category lookup (places by category, not words).
  const poiOnce = (useFilter) => new Promise((resolve) => {
    if (typeof mk.PointsOfInterestSearch !== "function") return resolve(null);
    try {
      const options = { center: coord, radius: NEARBY_RADIUS_M };
      if (useFilter && filter) options.pointOfInterestFilter = filter;
      new mk.PointsOfInterestSearch(options).search((error, data) => resolve(placesOrNull(error, data)));
    } catch { resolve(null); }
  });
  const textOnce = (query, useFilter) => new Promise((resolve) => {
    try {
      const options = { region, includeAddresses: false, includeQueries: false, includePointsOfInterest: true };
      if (useFilter && filter) options.pointOfInterestFilter = filter;
      new mk.Search(options).search(query, (error, data) => resolve(placesOrNull(error, data)), { region });
    } catch { resolve(null); }
  });
  const poi = () => withCategoryFallback(() => poiOnce(true), () => poiOnce(false), !!filter);
  const text = (query) => withCategoryFallback(() => textOnce(query, true), () => textOnce(query, false), !!filter);

  // Job order (not finish order) decides a place's type, like the app.
  const jobs = [
    { run: () => text("restaurant"), label: null },
    { run: poi, label: null },
    ...NEARBY_TYPES.map(([query, label]) => ({ run: () => text(query), label })),
    // Bars only when the organizer shows them (MapKit JS has a daily quota).
    ...(barsAllowed() ? [{ run: () => text("bar"), label: null }] : []),
  ];
  mine.batches = jobs.map(() => undefined);   // undefined: still searching
  // Foursquare cuisines for places Apple only calls "Restaurant" (fsq-labels.js).
  foursquareNear(center.lat, center.lon, NEARBY_RADIUS_M).then((lookup) => {
    mine.fsq = lookup;
    if (!lookup || !mine.places) return;
    if (applyFoursquare(mine.places, lookup) && nearby === mine) onNearbyChange();
    if (mine.done && !mine.batches.includes(null)) writeNearbyCache(mine.key, mine.places);
  });
  const finished = jobs.map((job, index) => job.run().then((raw) => {
    mine.batches[index] = raw === null ? null
      : raw.map((p) => fromMapKit(p, job.label))
        .filter((p) => p && !isNotARestaurant(p.name))
        .filter((p) => milesBetween(center, { lat: p.latitude, lon: p.longitude }) * 1609.34 <= NEARBY_RADIUS_M);
    mine.places = mergePlaces(mine.batches.filter(Array.isArray), center);
    applyFoursquare(mine.places, mine.fsq);
    if (nearby === mine) onNearbyChange();
  }));
  Promise.all(finished).then(() => {
    mine.done = true;
    mine.failed = mine.batches.every((b) => b === null);
    if (mine.failed) mine.failedAt = Date.now();
    // Don't keep a partial list for 10 minutes (one search failed).
    if (!mine.batches.includes(null)) writeNearbyCache(mine.key, mine.places);
    if (nearby === mine) onNearbyChange();
  });
}

/** A MapKit JS place as a plain object (kept in the cache). */
function fromMapKit(p, label) {
  if (!p || !p.name || !p.coordinate) return null;
  const lat = p.coordinate.latitude, lon = p.coordinate.longitude;
  if (!Number.isFinite(lat) || !Number.isFinite(lon)) return null;
  const place = { name: p.name, latitude: lat, longitude: lon, category: categoryLabel(p, label) };
  if (p.formattedAddress) place.address = p.formattedAddress;
  if (p.telephone) place.phone = p.telephone;
  const url = Array.isArray(p.urls) ? p.urls[0] : p.url;
  if (typeof url === "string" && /^https?:\/\//i.test(url)) place.url = url;
  return place;
}

/** MapKitPlaceSearch.merge: one entry per place, the most specific type, nearest first. */
function mergePlaces(batches, center) {
  const out = [];
  for (const place of batches.flat()) {
    const name = place.name.toLowerCase();
    const match = out.find((o) => o.name.toLowerCase() === name
      && milesBetween({ lat: o.latitude, lon: o.longitude }, { lat: place.latitude, lon: place.longitude }) * 1609.34 < 60);
    if (match) {
      if (match.category === "Restaurant" && place.category !== "Restaurant") match.category = place.category;
    } else {
      out.push({ ...place });
    }
  }
  for (const p of out) p.miles = milesBetween(center, { lat: p.latitude, lon: p.longitude });
  return out.sort((a, b) => a.miles - b.miles);
}

// If Apple's food-category filter comes back empty (or fails), search again
// without it and keep the places that look like food. Apple has changed how
// it tags places before; this keeps search working when it does.
// Apple's food categories (and close variants if Apple renames them).
// Not "FoodMarket" (groceries) or "Nightlife".
const FOOD_CATEGORY = /^(MKPOICategory)?(restaurant|cafe|café|coffee\w*|bakery|brewery|winery|distillery|dessert\w*|icecream\w*|pizza\w*|fastfood\w*|nightlife\w*)$/i;
// A place with no category only counts if its name says food.
const FOOD_NAME = /\b(restaurant|grill|kitchen|cafe|café|coffee|bakery|bistro|diner|eatery|pizza|pizzeria|taco|taqueria|burger|chicken|wings|bbq|barbecue|sushi|ramen|pho|noodle|thai|chinese|mexican|italian|indian|steak|steakhouse|seafood|deli|donut|doughnut|bagel|creamery|tavern|pub|brewery|cantina|kabob|kebab|gyro|hibachi|buffet|smokehouse)\b/i;
function looksLikeFood(place) {
  const category = place?.pointOfInterestCategory;
  if (category) return FOOD_CATEGORY.test(String(category).replace(/[\s_-]/g, ""));
  return FOOD_NAME.test(place?.name || "");
}
let foodFilterBroken = false;   // learned once per page: then skip straight to the open search
async function withCategoryFallback(filtered, open, hasFilter) {
  if (hasFilter && !foodFilterBroken) {
    const first = await filtered();
    if (Array.isArray(first) && first.length) return first;
    const wide = await open();
    if (Array.isArray(wide) && wide.some(looksLikeFood)) foodFilterBroken = true;
    return Array.isArray(wide) ? wide.filter(looksLikeFood) : first;
  }
  if (!hasFilter) return filtered();
  const wide = await open();
  return Array.isArray(wide) ? wide.filter(looksLikeFood) : null;
}

function restaurantFilter(mk) {
  try {
    const C = mk.PointOfInterestCategory;
    // Nightlife: bars, labeled "Bar" and hidden unless the organizer shows bars.
    return mk.PointOfInterestFilter.including([C.Restaurant, C.Cafe, C.Bakery, C.Brewery, C.Winery, C.Nightlife].filter(Boolean));
  } catch { return null; }
}

/** New Nearby results (or done): redraw the list if it's showing. */
function onNearbyChange() {
  if (!panelOpen || $("suggest-input").value.trim().length >= 2) return;
  if (pressingResults) { nearbyWaiting = true; return; }
  showNearby();
}

// Rebuilding the list under a finger moves rows; wait until it lifts.
let pressingResults = false;
let nearbyWaiting = false;
document.addEventListener("pointerdown", (e) => {
  if (e.target.closest && e.target.closest("#suggest-results")) pressingResults = true;
}, true);
const endResultsPress = () => {
  if (!pressingResults) return;
  pressingResults = false;
  if (nearbyWaiting) setTimeout(() => { nearbyWaiting = false; onNearbyChange(); }, 0);
};
document.addEventListener("pointerup", endResultsPress, true);
document.addEventListener("pointercancel", endResultsPress, true);

function showNearby() {
  ++searchSeq;  // a search still in flight shouldn't replace the nearby list
  if (!nearby) {
    if (!groupCenter()) { $("suggest-results").replaceChildren(); setStatus("Search for a place by name or craving."); }
    return;
  }
  if (nearby.done && nearby.failed && !nearby.places.length) {
    $("suggest-results").replaceChildren();
    $("suggest-list-label").hidden = true;
    if (searchLimitHit) showSearchError();
    else setStatus("Couldn’t load places nearby.", true, retryNearby);
    return;
  }
  renderResults(nearby.places, null, !nearby.done);
}

function showSkeleton(rows = 5) {
  const list = $("suggest-results");
  list.replaceChildren();
  for (let i = 0; i < rows; i++) {
    const row = document.createElement("div");
    row.className = "result skeleton";
    row.setAttribute("aria-hidden", "true");
    row.innerHTML = `<div class="tile"></div><div class="lines"><span></span><span></span></div>`;
    list.append(row);
  }
  $("suggest-list-label").textContent = "Nearby";
  $("suggest-list-label").hidden = false;
}

// A small map of the group area with a pin per place in the list. Tap a pin,
// then Add (or Swap) in its bubble: same as tapping the row. Pins are kept
// and only added or removed as the list changes; the map fits them once.
let pickMap = null;
let pins = new Map();          // key → { pin, state }
let fittedFor = null;          // the list the map last fit (once per open / search)
function showPickMap(mk, center) {
  const box = $("suggest-map");
  box.hidden = false;
  const coord = new mk.Coordinate(center.lat, center.lon);
  const region = new mk.CoordinateRegion(coord, new mk.CoordinateSpan(0.045, 0.045));
  if (!pickMap) {
    pickMap = new mk.Map(box, {
      region,
      colorScheme: mapScheme(mk),
      isRotationEnabled: false,
      showsCompass: mk.FeatureVisibility.Hidden,
      showsMapTypeControl: false,
      showsZoomControl: false,
      showsPointsOfInterest: false,
    });
    pickMap.addEventListener("select", (event) => {
      const id = event.annotation?.data?.optionID;
      if (!id) return;
      const row = [...$("suggest-results").children].find((r) => r.dataset.id === id);
      if (row) {
        row.scrollIntoView({ behavior: "smooth", block: "nearest" });
        row.classList.add("flash");
        setTimeout(() => row.classList.remove("flash"), 1200);
      }
    });
  } else if (fittedFor === null) {
    pickMap.region = region;
  }
}

function clearPickMap() {
  if (pickMap) pickMap.removeAnnotations(pickMap.annotations);
  pins = new Map();
  fittedFor = null;
}

async function updatePickMap(rows, listId, final) {
  if (!pickMap) return;
  let mk;
  try { mk = await loadMapKit(); } catch { return; }
  const wanted = new Map();
  for (const { option, out, taken } of rows) {
    if (out) continue;
    wanted.set(option.id, { option, taken, state: taken ? "taken" : myPick() ? "swap" : "add" });
  }
  // The places already in the wheel, as grey checks, so you can see what's taken.
  for (const o of session.options || []) {
    if (!Number.isFinite(o.latitude) || !Number.isFinite(o.longitude) || rows.some((r) => sameOption(r.option, o))) continue;
    wanted.set(`in|${o.id}`, { option: o, taken: true, state: "taken" });
  }
  const remove = [];
  for (const [key, held] of pins) {
    if (wanted.get(key)?.state !== held.state) { remove.push(held.pin); pins.delete(key); }
  }
  if (remove.length) pickMap.removeAnnotations(remove);
  const add = [];
  for (const [key, { option, taken, state }] of wanted) {
    if (pins.has(key)) continue;
    const pin = new mk.MarkerAnnotation(new mk.Coordinate(option.latitude, option.longitude), {
      color: taken ? "#5C5A66" : "#FFB23F",
      glyphText: taken ? "✓" : "🍴",
      title: option.name,
      subtitle: taken ? (isSpin() ? "In the wheel" : "In the vote") : option.category,
      data: taken ? {} : { optionID: option.id },
      // Results always show (MapKit hides lower-priority pins that overlap).
      displayPriority: taken ? 250 : 1000,
    });
    if (!taken) {
      // Our own bubble: Apple's draws light text on a white bubble with the
      // dark map, so the name and details didn't show.
      pin.callout = {
        calloutElementForAnnotation: () => {
          const box = document.createElement("div");
          box.className = "pin-callout";
          const text = document.createElement("div");
          text.className = "pc-text";
          const name = document.createElement("div");
          name.className = "pc-name";
          name.textContent = option.name;
          const sub = document.createElement("div");
          sub.className = "pc-sub";
          const miles = milesBetween(groupCenter() || { lat: option.latitude, lon: option.longitude }, { lat: option.latitude, lon: option.longitude });
          sub.textContent = `${option.category} · ${miles < 0.1 ? "<0.1" : miles < 10 ? miles.toFixed(1) : Math.round(miles)} mi`;
          text.append(name, sub);
          const button = document.createElement("button");
          button.type = "button";
          button.className = "pin-add";
          button.textContent = state === "swap" ? "Swap" : "Add";
          button.setAttribute("aria-label", `${button.textContent} ${option.name}`);
          button.addEventListener("click", (e) => { e.stopPropagation(); addOption(option); });
          box.append(text, button);
          return box;
        },
      };
    }
    pins.set(key, { pin, state });
    add.push(pin);
  }
  if (add.length) pickMap.addAnnotations(add);
  // Fit once per list, when it's complete, so the map doesn't jump as batches land.
  if (final && fittedFor !== listId) {
    fittedFor = listId;
    // The list is nearest first, so fit the nearest results (not whichever pins
    // were added first), and leave out far-off ones (a P.F. Chang's 60 miles
    // away) so the close ones aren't squeezed into a dot.
    const openRows = rows.filter((r) => !r.out && !r.taken);
    const nearest = openRows.length ? openRows[0].miles ?? 0 : 0;
    const reach = Math.max(5, nearest * 3);
    const open = openRows.filter((r, i) => i === 0 || (r.miles ?? 0) <= reach)
      .map((r) => pins.get(r.option.id)?.pin).filter(Boolean).slice(0, 12);
    if (open.length) {
      try { pickMap.showItems(open, { animate: false, padding: new mk.Padding(36, 28, 24, 28) }); } catch { /* keep the area */ }
    }
  }
}

let renderSeq = 0;
/** `loading`: Nearby is still searching (more rows may come). */
async function renderResults(places, query, loading = false) {
  const seq = ++renderSeq;
  const blocked = globalThis.crypto?.subtle ? groupBlocked() : new Set();
  const outIDs = new Set();
  if (blocked.size) {
    for (const p of places) {
      const id = toOption(p).id;
      if (blocked.has(await blockedHash(id))) outIDs.add(id);
    }
  }
  if (seq !== renderSeq) return;   // a newer list took over while hashing
  const isNearby = query === null;
  const rows = places.map((p) => {
    const option = toOption(p);
    const out = outIDs.has(option.id);
    const rule = pickRule(option);
    return { option, miles: p.miles, out, rule, taken: isTaken(option) };
  })
    // Clubs and smoke shops Apple files under nightlife: never. Bars only in a
    // name search, or nearby when the organizer shows them (Bars in the app).
    .filter((r) => !isLeftOutBar(r.option.name))
    .filter((r) => !isNearby || barsAllowed() || r.option.category !== "Bar")
    .filter((r) => !isNearby || (!r.out && !r.taken && !r.rule)).slice(0, isNearby ? 15 : 20);
  const list = $("suggest-results");
  $("suggest-list-label").textContent = isNearby ? "Nearby" : "Results";
  if (isNearby && loading && !rows.length) {
    showSkeleton();
    setStatus("Finding places nearby…");
    return;
  }
  list.replaceChildren();
  $("suggest-list-label").hidden = !rows.length;
  updatePickMap(rows.filter((r) => !r.rule), isNearby ? `nearby|${nearby?.key}` : `q|${query}|${seq}`, !loading);
  if (!rows.length) {
    setStatus(isNearby ? "Couldn’t find restaurants near the group area. Search by name above."
      : `No restaurants found for “${query}”. Try a broader word like “pizza.”`);
    return;
  }
  setStatus(isNearby ? (loading ? "Finding more places…" : "Tap one to add it, or search above.") : "");
  for (const { option, miles, out, rule, taken: inIt } of rows) {
    const taken = inIt || out || !!rule;
    // Tap the place for its card (with Add at the bottom); tap Add to add it.
    const button = document.createElement("div");
    button.className = "result" + (rule ? " not-allowed" : "") + (taken ? " is-taken" : "");
    button.dataset.taken = taken ? "1" : "0";
    button.dataset.id = option.id;
    const main = document.createElement("button");
    main.type = "button";
    main.className = "result-main";
    main.setAttribute("aria-label", `${option.name}: see details`);

    const tile = document.createElement("div");
    tile.className = "tile";
    tile.dataset.tone = tileTone(option.name);
    tile.textContent = option.name.charAt(0).toUpperCase();
    const text = document.createElement("div");
    const name = document.createElement("div");
    name.className = "name";
    name.textContent = option.name;
    const sub = document.createElement("div");
    sub.className = "sub";
    sub.textContent = rule ? `Not allowed in this group (${rule})`
      : `${option.category} · ${miles < 0.1 ? "<0.1" : miles < 10 ? miles.toFixed(1) : Math.round(miles)} mi${option.address ? " · " + option.address : ""}`;
    text.append(name, sub);
    const add = document.createElement("button");
    add.type = "button";
    add.className = "add";
    const mine = myPick();
    add.textContent = rule ? "" : out ? "Ruled out"
      : taken ? (isSpin() ? "In the wheel" : "In the vote")
      : mine ? "Swap" : "Add";
    add.hidden = !!rule;
    add.disabled = taken || adding;
    add.setAttribute("aria-label", `${add.textContent} ${option.name}`);
    add.addEventListener("click", () => addOption(option));
    main.append(tile, text);
    main.addEventListener("click", () => openPlaceCardFor(option,
      rule ? { disabledReason: `Not allowed in this group (${rule})` }
      : out ? { disabledReason: "Someone in the group ruled it out" }
      : inIt ? { disabledReason: isSpin() ? "It’s already in the wheel" : "It’s already in the vote" }
      : { label: mine ? "Swap my pick for this" : isSpin() ? "Add it to the wheel" : "Suggest this place", run: () => addOption(option) }));
    button.append(main, add);
    list.append(button);
  }
  if (isNearby && loading) {
    // More are coming: a couple of skeleton rows at the bottom.
    for (let i = 0; i < 2; i++) {
      const row = document.createElement("div");
      row.className = "result skeleton";
      row.setAttribute("aria-hidden", "true");
      row.innerHTML = `<div class="tile"></div><div class="lines"><span></span><span></span></div>`;
      list.append(row);
    }
  }
}

/** Apple's category, or (when it only says "restaurant") the type search that found it or the name. */
function categoryLabel(place, label = null) {
  switch (place.pointOfInterestCategory) {
    case "Nightlife": return "Bar";
    case "Cafe": return "Café";
    case "Bakery": return "Bakery";
    case "Brewery": return "Brewery";
    case "Winery": return "Winery";
    case "FoodMarket": return "Market";
    default: return label || guessCuisine(place.name || "") || "Restaurant";
  }
}

// Same ID the app makes (Place.makeID in PickerCore): name + coordinates
// rounded to 4 places, written the way Swift prints a Double.
function swiftDouble(x) {
  if (Object.is(x, -0)) return "-0.0";
  return Number.isInteger(x) ? x.toFixed(1) : String(x);
}
function roundAway(x) { return Math.sign(x) * Math.round(Math.abs(x)); }
function makeID(name, lat, lon) {
  const rLat = roundAway(lat * 10000) / 10000;
  const rLon = roundAway(lon * 10000) / 10000;
  return `${name.toLowerCase()}|${swiftDouble(rLat)}|${swiftDouble(rLon)}`;
}

/** A plain place (see fromMapKit) as a vote/wheel option. */
function toOption(place) {
  const lat = place.latitude, lon = place.longitude;
  const option = {
    id: makeID(place.name, lat, lon),
    name: place.name,
    category: place.category || "Restaurant",
    latitude: lat,
    longitude: lon,
    addedBy: myName() || "A friend",
    addedByID: uid,
  };
  // Optional fields are left out when missing, matching the app.
  if (place.address) option.address = place.address;
  if (place.phone) option.phoneNumber = place.phone;
  if (place.url) option.websiteURL = place.url;
  return option;
}

// Apple Maps on the web and on iPhone can disagree by a few meters, so a
// place with the same name within ~150 m also counts as already added.
function sameOption(a, b) {
  if (a.id === b.id) return true;
  return a.name.trim().toLowerCase() === b.name.trim().toLowerCase()
    && milesBetween({ lat: a.latitude, lon: a.longitude }, { lat: b.latitude, lon: b.longitude }) < 0.1;
}
/** Why the group's filters don't allow this place ("no fast food"), or null.
 * Same as GroupFilters.rule in the app (food-filters.js is generated from its lists). */
function groupFilterRule(option, plan = session) {
  const f = plan?.groupFilters;
  if (!f || typeof f !== "object" || plan.mode === "plan" || (plan.mode === "spin" && plan.surprise === true)) return null;
  if (f.noFastFood === true && (isFastFood(option.name) || option.category === "Fast food")) return "no fast food";
  if (f.noCoffeeSweets === true && isCoffeeOrSweets(option.name, option.category || "")) return "no coffee & sweets";
  if (f.localOnly === true && isChain(option.name)) return "local spots only";
  return null;
}

/** Shown in the picker nearby: the organizer turned on Show bars. */
function barsAllowed() {
  return session?.groupFilters?.bars === true;
}

/** Nightlife that isn't somewhere to meet friends (Bars.isLeftOut in the app). */
const LEFT_OUT_BARS = ["gentlemens club", "gentleman s club", "gentlemen s club", "strip club", "cabaret", "adult",
  "smoke shop", "vape", "hookah lounge", "dispensary"];
function isLeftOutBar(name) {
  const n = ` ${normalize(name || "")} `;
  return LEFT_OUT_BARS.some((w) => n.includes(` ${w} `));
}

/** The organizer's "Keep picks within" applies to me: a spin's every pick, a vote's suggestions. */
function limitsDistance(plan = session) {
  const miles = plan?.groupFilters?.maxMiles;
  if (typeof miles !== "number" || !plan?.area) return false;
  if (plan.mode === "spin" && plan.surprise !== true) return true;
  return plan.mode === "vote" && plan.createdBy !== auth.currentUser?.uid;
}

/** Why I can't add this place: the group filters, or "over 5 mi away" (GroupSession.ruleOut). */
function pickRule(option, plan = session) {
  const rule = groupFilterRule(option, plan);
  if (rule || !limitsDistance(plan)) return rule;
  const miles = plan.groupFilters.maxMiles;
  const away = milesBetween({ lat: plan.area.latitude, lon: plan.area.longitude }, { lat: option.latitude, lon: option.longitude });
  return away > miles + 0.05 ? `over ${miles} mi away` : null;
}

/** "No fast food in this group", "Local spots only, no fast food in this group · within 5 mi", or null (GroupFilters.summary). */
function groupFiltersSummary() {
  const f = session?.groupFilters;
  if (!f || isSurprise() || isPlan() || !acceptsChanges()) return null;
  const noes = [f.noFastFood === true && "fast food", f.noCoffeeSweets === true && "coffee & sweets"].filter(Boolean);
  const no = noes.length ? `no ${noes.join(" or ")}` : null;
  let text = f.localOnly === true
    ? (no ? `Local spots only, ${no} in this group` : "Local spots only in this group")
    : (no ? `${no[0].toUpperCase()}${no.slice(1)} in this group` : null);
  if (typeof f.maxMiles === "number") text = text ? `${text} · within ${f.maxMiles} mi` : `Picks within ${f.maxMiles} mi in this group`;
  if (f.bars === true) text = text ? `${text} · bars included` : "Bars included in this group";
  return text;
}

function showFiltersLine() {
  const text = groupFiltersSummary();
  $("filters-line").hidden = !text;
  $("filters-line").textContent = text ? `⛔︎ ${text}` : "";
}

function isTaken(option) {
  return (session.options || []).some((o) => sameOption(o, option));
}

async function addOption(option) {
  if (adding) return;
  adding = true;
  setStatus(myPick() ? `Swapping your pick for ${option.name}…` : `Adding ${option.name}…`);
  $("suggest-results").querySelectorAll("button.add").forEach((b) => { b.disabled = true; });
  try {
    await ensureJoined();
    await runTransaction(db, async (tx) => {
      const snap = await tx.get(sessionRef);
      if (!snap.exists()) throw new Error("ended");
      const data = snap.data();
      const options = data.options || [];
      const closes = data.closesAt?.toDate ? data.closesAt.toDate() : null;
      if (data.status !== "open" || (closes && closes <= Date.now())) throw new Error("closed");
      // The organizer may have turned a filter on after this page loaded.
      const rule = pickRule(option, data);
      if (rule) throw Object.assign(new Error("notAllowed"), { rule });
      const oldPick = (data.picksBy || {})[uid];
      const others = options.filter((o) => !oldPick || o.id !== oldPick);
      if (others.some((o) => sameOption(o, option))) throw new Error("duplicate");
      const index = oldPick ? options.findIndex((o) => o.id === oldPick) : -1;
      if (index >= 0) {
        // Change my pick: swap it in place (the rules check only yours moved).
        const next = options.slice();
        next[index] = option;
        tx.update(sessionRef, { options: next, [`picksBy.${uid}`]: option.id });
        return;
      }
      if (options.length >= MAX_OPTIONS) throw new Error("full");
      // Everyone gets one pick; it's recorded under your ID (the rules check it).
      tx.update(sessionRef, { options: [...options, option], [`picksBy.${uid}`]: option.id });
    });
    bumpStat("webPicks");
    justAdded = option.id;
    closeSuggest();
    $("pick-confirm").scrollIntoView({ behavior: "smooth", block: "center" });
  } catch (error) {
    const messages = {
      duplicate: isSpin() ? "That place is already in the wheel." : "That place is already in the vote.",
      full: "This pick already has 12 places, the most it can hold.",
      closed: "Voting has closed, so places can’t be added.",
      ended: "This group plan has ended.",
      picked: "You’ve already added your pick. Everyone gets one.",
      notAllowed: `That place isn’t allowed in this group (${error?.rule}).`,
    };
    setStatus(messages[error?.message] || "Couldn’t add it. Check your connection and try again.", true);
    // Let them pick something else (places already in the vote stay disabled).
    $("suggest-results").querySelectorAll(".result").forEach((r) => {
      const b = r.querySelector("button.add");
      if (b) b.disabled = r.dataset.taken === "1";
    });
  } finally {
    adding = false;
  }
}

// ---------------------------------------------------------------------------
// Potluck: the host lists the dishes; friends claim one, give it back, or
// bring an extra of their own (when the host allows it). Same rules as the
// app: one person per dish, and only your own claim can be given back.
// Hosts edit the list in the app.

let pendingPotluck = null;          // a claim or extra waiting on your name
let askingPotluckName = false;      // "Not you? Change name" on the potluck
const potluckBusy = new Set();      // item ids (or "extra") being written
let potluckWired = false;

function tsMillis(ts) {
  if (!ts) return Number.MAX_SAFE_INTEGER;
  if (ts.toMillis) return ts.toMillis();
  if (ts.toDate) return ts.toDate().getTime();
  const t = new Date(ts).getTime();
  return Number.isNaN(t) ? Number.MAX_SAFE_INTEGER : t;
}

/** Lowercased, "&" read as "and", letters and digits only (same as the app's PotluckBoard.matchKey). */
function dishKey(name) {
  return String(name || "").toLowerCase().replace(/&/g, " and ").split(/[^\p{L}\p{N}]+/u).filter(Boolean).join(" ");
}

// Categories (1.4): "Desserts × 3" has `spots`; each claimed spot is its own
// item with `spotOf` (named for what that person brings, or the category's
// name with `tbd`). Same as PotluckBoard in the app.
const isCategory = (i) => !i.spotOf && typeof i.spots === "number" && i.spots > 1;
const spotsIn = (category) => items.filter((i) => i.spotOf === category.id && i.status === "needed");
const openSpots = (category) => Math.max(0, category.spots - spotsIn(category).length);
const categoryOf = (spot) => items.find((i) => i.id === spot.spotOf);

/** What a dish shows: "Brownies", or "Desserts, TBD" before they say. */
function dishLabel(item) {
  if (item.spotOf && item.tbd === true) return `${categoryOf(item)?.name || item.name}, TBD`;
  return item.name;
}

function potluckBoard() {
  const sorted = items.slice().sort((a, b) =>
    (tsMillis(a.createdAt) - tsMillis(b.createdAt)) || String(a.name).localeCompare(String(b.name)));
  const needed = sorted.filter((i) => i.status === "needed");
  // A spot counts while its category is on the list.
  const live = (i) => !i.spotOf || categoryOf(i)?.status === "needed";
  const claimed = needed.filter((i) => i.claimedByID && !isCategory(i) && live(i));
  const listed = needed.filter((i) => !i.extra && !i.spotOf);
  let total = 0;
  let claimedCount = 0;
  for (const item of listed) {
    if (isCategory(item)) { total += item.spots; claimedCount += Math.min(item.spots, spotsIn(item).length); }
    else { total += 1; if (item.claimedByID) claimedCount += 1; }
  }
  return {
    stillNeeded: listed.filter((i) => (isCategory(i) ? openSpots(i) > 0 : !i.claimedByID)),
    bringing: [...claimed.filter((i) => !i.extra), ...claimed.filter((i) => i.extra)],
    notNeeded: sorted.filter((i) => i.status === "notNeeded" && !i.spotOf),
    suggested: sorted.filter((i) => i.status === "suggested" && !i.spotOf),
    listed,
    total,
    claimedCount,
  };
}

/** Organizers: the creator and co-organizers. */
function organizerIDs() {
  return new Set([session?.createdBy, ...(Array.isArray(session?.hosts) ? session.hosts : [])].filter(Boolean));
}

/** "Sam" when someone suggested a dish that's on the list now (not an organizer's own, or an extra). */
function suggesterOf(item) {
  if (item.extra || item.spotOf || organizerIDs().has(item.addedByID)) return null;
  return personName(item.addedByID, item.addedBy) || null;
}

/** "dessert" for "Desserts", "side" for "Sides", "berry" for "Berries"; null when unsure. Same as the app. */
function singular(category) {
  const word = String(category || "").trim().toLowerCase();
  if (word.includes(" ") || word.length < 4) return null;
  if (word.endsWith("ies")) return word.slice(0, -3) + "y";
  if (word.endsWith("s") && !word.endsWith("ss")) return word.slice(0, -1);
  return null;
}

/** "That’s a general item. Which dessert are you bringing?" */
function claimPrompt(category) {
  const one = singular(category);
  return one ? `That’s a general item. Which ${one} are you bringing?`
    : `That’s a general item. What are you bringing for ${String(category || "").trim()}?`;
}

function joinNames(names) {
  if (names.length <= 1) return names[0] || "";
  return `${names.slice(0, -1).join(", ")} & ${names[names.length - 1]}`;
}

// The app's PersonDot colors (white text), picked from the name.
const DOT_COLORS = ["#2E7D4F", "#4A5BD9", "#B5521B", "#8A3FA0", "#257070", "#A33A55", "#5C6470"];
function dotColor(name) {
  let h = 0;
  for (const ch of String(name || "")) h = (h * 31 + ch.codePointAt(0)) % 2147483648;
  return DOT_COLORS[h % DOT_COLORS.length];
}

function countdownText(date) {
  const left = Math.floor((date.getTime() - Date.now()) / 1000);
  if (left <= 0) return "Now";
  if (left >= 86400) return `${Math.floor(left / 86400)}d ${Math.floor((left % 86400) / 3600)}h`;
  if (left >= 3600) return `${Math.floor(left / 3600)}h ${Math.floor((left % 3600) / 60)}m`;
  return `${Math.max(1, Math.floor(left / 60))} min`;
}

function renderPotluckFlow() {
  // Tapped Claim (or Add) without a name yet: ask for it first.
  if ((pendingPotluck || askingPotluckName) && !myName()) {
    $("name-title").textContent = session.title || "Potluck";
    $("name-sub").textContent = `Your name, so ${session.createdByName || "the organizer"} knows who’s bringing what.`;
    show("name-step");
    return;
  }
  askingPotluckName = false;
  renderPotluck();
  if (pendingPotluck && myName()) {
    const next = pendingPotluck;
    pendingPotluck = null;
    next();
  }
}

function potluckRow({ name, sub, dot = null, struck = false, action = null, stack = false }) {
  const row = document.createElement("div");
  row.className = "pl-row" + (struck ? " struck" : "") + (stack ? " pl-wrap" : "");
  if (dot) {
    const d = document.createElement("span");
    d.className = "dot";
    d.setAttribute("aria-hidden", "true");
    d.style.background = dotColor(dot);
    d.textContent = (String(dot).trim()[0] || "?").toUpperCase();
    row.append(d);
  }
  const text = document.createElement("div");
  text.className = "grow";
  const n = document.createElement("div");
  n.className = "name";
  n.textContent = name;
  const s = document.createElement("div");
  s.className = "sub";
  s.textContent = sub;
  text.append(n, s);
  row.append(text);
  if (action) row.append(action);
  return row;
}

function actionButton(label, className, data, busy, ariaLabel) {
  const b = document.createElement("button");
  b.type = "button";
  b.className = className;
  b.textContent = busy ? "…" : label;
  b.disabled = busy;
  if (ariaLabel) b.setAttribute("aria-label", ariaLabel);
  for (const [k, v] of Object.entries(data)) b.dataset[k] = v;
  return b;
}

/** Once it starts, guests can't claim, give back, or add (the rules agree). */
let potluckWasStarted = false;
function potluckStarted() {
  const meet = toDate(session?.meetTime);
  return !!meet && meet.getTime() <= Date.now();
}

/** Someone's name as it is now (they may have changed it since), else what was saved. */
function personName(id, saved) {
  return (id && members.find((m) => m.id === id)?.name) || saved || "";
}

function renderPotluck() {
  const locked = potluckStarted();
  potluckWasStarted = locked;
  $("pl-title").textContent = session.title || "Potluck";
  const coHosts = (Array.isArray(session.hosts) ? session.hosts : [])
    .map((id) => members.find((m) => m.id === id)?.name).filter(Boolean);
  const hostName = personName(session.createdBy, session.createdByName) || "the organizer";
  $("pl-hosts").textContent = coHosts.length ? `Organized by ${hostName}, with ${joinNames(coHosts)}` : `Organized by ${hostName}`;
  const name = myName();
  $("pl-you-row").hidden = !name;
  $("pl-you").textContent = name ? `You’re ${name}.` : "";

  // When and where.
  const meet = toDate(session.meetTime);
  $("pl-when-row").hidden = !meet;
  if (meet) {
    $("pl-countdown-label").textContent = meet.getTime() > Date.now() ? "STARTS IN" : "STARTED";
    $("pl-countdown").textContent = countdownText(meet);
    $("pl-date").textContent = meet.toLocaleDateString([], { weekday: "short", month: "short", day: "numeric" });
    $("pl-time").textContent = meet.toLocaleTimeString([], { hour: "numeric", minute: "2-digit" });
  }
  const address = typeof session.address === "string" ? session.address.trim() : "";
  $("pl-address").hidden = !address;
  $("pl-address").textContent = address ? `🏠 ${address}` : "";
  const q = encodeURIComponent(address);
  $("pl-apple-maps").hidden = !address;
  $("pl-google-maps").hidden = !address;
  $("pl-apple-maps").href = `https://maps.apple.com/?daddr=${q}`;
  $("pl-google-maps").href = `https://www.google.com/maps/dir/?api=1&destination=${q}`;
  if (!isApple && address) {
    $("pl-google-maps").after($("pl-apple-maps"));
  }
  $("pl-calendar").hidden = !meet || meet.getTime() < Date.now() - 15 * 60 * 1000;

  const board = potluckBoard();
  // No list at all: everyone just says what they're bringing.
  const open = board.listed.length === 0;
  $("pl-progress").hidden = board.total === 0;
  const people = new Set(board.bringing.map((i) => i.claimedByID).filter(Boolean)).size;
  $("pl-open-line").hidden = !open;
  $("pl-open-line").textContent = people === 0 ? "No list. Everyone brings what they like."
    : people === 1 ? "1 person is bringing something" : `${people} people are bringing something`;
  $("pl-needed-wrap").hidden = open && !locked && session.allowsExtras === true;
  if (board.total) {
    const all = board.claimedCount === board.total;
    const left = board.total - board.claimedCount;
    $("pl-progress-line").textContent = all ? "Everything’s claimed" : `${board.claimedCount} of ${board.total} claimed`;
    $("pl-needed-line").textContent = left > 0 ? `${left} still needed` : "";
    $("pl-bar").style.width = `${Math.round((board.claimedCount / board.total) * 100)}%`;
  }

  // Still needed: one tap to claim.
  const needed = $("pl-needed");
  needed.replaceChildren();
  if (locked) {
    const lock = document.createElement("div");
    lock.className = "pl-empty";
    lock.textContent = "🔒 The potluck has started, so the list is locked.";
    needed.append(lock);
  }
  if (!board.stillNeeded.length && !locked && !editingList) {
    const empty = document.createElement("div");
    empty.className = "pl-empty";
    empty.textContent = board.listed.length ? "Everything’s claimed. Nice." : "The organizer hasn’t added what’s needed yet. Check back soon.";
    needed.append(empty);
  }
  for (const item of board.stillNeeded) {
    if (isCategory(item)) {
      // "Desserts · 1 of 3": claim a spot and (optionally) say what you're bringing.
      const taken = spotsIn(item).length;
      const open = openSpots(item);
      const sub = locked ? `${open} ${open === 1 ? "spot" : "spots"} nobody took`
        : taken ? `${taken} of ${item.spots} · ${open} ${open === 1 ? "spot" : "spots"} open` : `${item.spots} spots open`;
      needed.append(potluckRow({
        name: item.name, sub,
        action: editingList ? hostControls(item)
          : locked || spotFormFor === item.id ? null
          : actionButton("Claim", "pl-claim", { spot: item.id }, potluckBusy.has(item.id), `Claim a spot in ${item.name}`),
      }));
      if (spotFormFor === item.id && !locked) needed.append(spotForm(item));
      continue;
    }
    const suggester = suggesterOf(item);
    needed.append(potluckRow({
      name: item.name,
      sub: (locked ? "Nobody claimed it" : "Up for grabs") + (suggester ? ` · suggested by ${suggester}` : ""),
      action: editingList ? hostControls(item)
        : locked ? null : actionButton("Claim", "pl-claim", { claim: item.id }, potluckBusy.has(item.id), `Claim ${item.name}`),
    }));
  }

  // Who's bringing what.
  const bringing = $("pl-bringing");
  bringing.replaceChildren();
  $("pl-bringing-wrap").hidden = !board.bringing.length;
  for (const item of board.bringing) {
    const mine = item.claimedByID === uid;
    const who = personName(item.claimedByID, item.claimedBy) || "Someone";
    const parts = [mine ? "You" : who];
    if (item.claimedByID === session.createdBy) parts.push("Organizer");
    else if ((session.hosts || []).includes(item.claimedByID)) parts.push("Co-organizer");
    if (item.extra && !open) parts.push("Extra");
    if (item.spotOf) parts.push(categoryOf(item)?.name || "");
    let action = null;
    if (mine && !locked && item.spotOf) {
      // Your spot: say (or change) what you're bringing, or give it back.
      action = document.createElement("span");
      action.className = "pl-two";
      action.append(
        actionButton(item.tbd === true ? "Say what" : "Change", "pl-give", { editSpot: item.id }, false, `Change what you’re bringing for ${dishLabel(item)}`),
        actionButton("Not bringing", "pl-give", { give: item.id }, potluckBusy.has(item.id), `Not bringing ${dishLabel(item)}`),
      );
    } else if (mine && !locked) {
      action = actionButton("Not bringing", "pl-give", { give: item.id }, potluckBusy.has(item.id), `Not bringing ${item.name}`);
    }
    // Editing the list: hosts can take a claimed dish off (not someone's spot or extra).
    if (editingList && !item.spotOf && !item.extra) action = hostControls(item);
    bringing.append(potluckRow({ name: dishLabel(item), sub: parts.filter(Boolean).join(" · "), dot: who, action }));
    if (spotFormFor === item.id && mine && !locked && !spotFormInMine) bringing.append(spotForm(categoryOf(item), item));
  }

  renderMine(board, locked);
  renderSuggestions(board, locked);

  // Add to the potluck: bring something yourself (when extras are on), or
  // suggest something for the organizers to put on the list (guests only).
  const extras = session.allowsExtras === true;
  const canSuggest = !amHost() && !locked;
  $("pl-extra").hidden = locked || (!extras && !canSuggest);
  $("pl-modes").hidden = !(extras && canSuggest);
  if (!extras) $("pl-mode-suggest").checked = true;
  const suggesting = canSuggest && $("pl-mode-suggest").checked;
  $("pl-suggest-note").hidden = !suggesting;
  $("pl-suggest-help").hidden = !suggesting;
  $("pl-extra-add").textContent = suggesting ? "Suggest" : "Add";
  $("pl-extra-input").placeholder = suggesting ? "Like “Bag of ice”" : "Like “Deviled eggs”";
  $("pl-extra-label").textContent = canSuggest && (!open || !extras) ? "Add to the potluck"
    : !open ? "Bring something else"
    : board.bringing.some((i) => i.claimedByID === uid) ? "Bringing something else too?" : "What are you bringing?";
  updateDuplicate();

  // Not needed anymore.
  const off = $("pl-not-needed");
  off.replaceChildren();
  $("pl-not-needed-wrap").hidden = !board.notNeeded.length;
  for (const item of board.notNeeded) {
    const bits = [];
    if (typeof item.reason === "string" && item.reason.trim()) bits.push(`“${item.reason.trim()}”`);
    if (item.claimedBy) bits.push(`${item.claimedByID === uid ? "You were" : `${personName(item.claimedByID, item.claimedBy)} was`} bringing it`);
    off.append(potluckRow({ name: item.name, sub: bits.join(" · ") || "Taken off the list", struck: true }));
  }

  const note = typeof session.note === "string" ? session.note.trim() : "";
  $("pl-note").hidden = !note;
  $("pl-note-text").textContent = note;
  $("pl-note-by").textContent = note ? `— ${personName(session.createdBy, session.createdByName) || "the organizer"}` : "";
  renderHost(board, locked);
  show("potluck-step");
  placeSideExtras();
}

// MARK: Hosting on the web

let editingList = false;
let editingDetails = false;
let endingPotluck = false;

function amHost() {
  return !!session && !!uid && (session.createdBy === uid || (session.hosts || []).includes(uid));
}
function amCreator() { return !!session && session.createdBy === uid; }
function planURL() { return `${location.origin}/v/${sessionId}`; }

/** You're bringing: what you claimed, which spot, and a nudge for anything still TBD. */
function renderMine(board, locked) {
  const mine = uid ? board.bringing.filter((i) => i.claimedByID === uid) : [];
  $("pl-mine-wrap").hidden = !mine.length;
  $("pl-mine-count").textContent = mine.length === 1 ? "1 thing" : `${mine.length} things`;
  const list = $("pl-mine");
  list.replaceChildren();
  for (const item of mine) {
    let sub = item.extra ? "Your own addition" : "From the list";
    let name = item.name;
    if (item.spotOf) {
      const category = categoryOf(item);
      const spots = category ? spotsIn(category) : [];
      const at = spots.findIndex((s) => s.id === item.id) + 1;
      sub = `${category?.name || ""}${at > 0 && category ? ` · spot ${at} of ${category.spots}` : ""}`;
      if (item.tbd === true) name = `${category?.name || item.name} · TBD`;
    }
    const action = item.spotOf && item.tbd === true && !locked
      ? actionButton("Say which", "pl-claim", { editSpot: item.id }, false, `Say what you’re bringing for ${categoryOf(item)?.name || item.name}`)
      : null;
    list.append(potluckRow({ name, sub, action }));
    if (spotFormFor === item.id && !locked && spotFormInMine) list.append(spotForm(categoryOf(item), item));
  }
}

/** Suggestions: organizers add them or say they aren't needed; you see your own until they decide. */
function renderSuggestions(board, locked) {
  const host = amHost();
  const shown = board.suggested.filter((i) => host || i.addedByID === uid);
  $("pl-suggested-wrap").hidden = !shown.length;
  $("pl-suggested-label").textContent = host ? `Suggestions · ${shown.length}` : "Your suggestions";
  const list = $("pl-suggested");
  list.replaceChildren();
  for (const item of shown) {
    const who = personName(item.addedByID, item.addedBy) || "Someone";
    const note = typeof item.reason === "string" && item.reason.trim() ? `“${item.reason.trim()}”` : "";
    let action = null;
    if (host) {
      action = document.createElement("span");
      action.className = "pl-two";
      action.append(
        actionButton("Add to the list", "pl-claim", { accept: item.id }, potluckBusy.has(item.id), `Add ${item.name} to the list`),
        actionButton("Not needed", "pl-give", { decline: item.id }, potluckBusy.has(item.id), `${item.name} isn’t needed`),
      );
    } else if (!locked) {
      action = actionButton("Take back", "pl-give", { decline: item.id }, potluckBusy.has(item.id), `Take back your suggestion of ${item.name}`);
    }
    const sub = host ? [who, note].filter(Boolean).join(": ") : ["Waiting for an organizer", note].filter(Boolean).join(" · ");
    list.append(potluckRow({ name: item.name, sub, dot: host ? who : null, action, stack: host }));
  }
}

async function suggestItem(text, note) {
  const name = cleanDish(text);
  if (!name || amHost() || potluckStarted()) return;
  if (!myName()) { pendingPotluck = () => suggestItem(name, note); render(); return; }
  if (potluckBusy.has("extra")) return;
  potluckBusy.add("extra");
  potluckError("");
  try {
    await ensureJoined();
    const id = newItemId();
    const why = String(note || "").replace(/\s+/g, " ").trim().slice(0, 80);
    await setDoc(doc(sessionRef, "items", id), {
      id, name, addedBy: dishName(), addedByID: uid,
      status: "suggested", extra: false, createdAt: serverTimestamp(),
      ...(why ? { reason: why } : {}),
    });
    $("pl-extra-input").value = "";
    $("pl-suggest-note").value = "";
  } catch {
    potluckError("That didn’t go through. Check your connection and try again.");
  } finally {
    potluckBusy.delete("extra");
    renderPotluck();
  }
}

/** An organizer puts a suggestion on the list. */
async function acceptSuggestion(id) {
  const item = items.find((i) => i.id === id);
  if (!item || item.status !== "suggested" || !amHost() || potluckBusy.has(id)) return;
  potluckBusy.add(id);
  potluckError("");
  renderPotluck();
  try {
    await updateDoc(doc(sessionRef, "items", id), { status: "needed", reason: deleteField(), changedByID: uid });
  } catch {
    potluckError("That didn’t go through. Check your connection and try again.");
  } finally {
    potluckBusy.delete(id);
    renderPotluck();
  }
}

/** An organizer says it isn't needed (the person who suggested it hears), or you take back your own. */
async function declineSuggestion(id) {
  const item = items.find((i) => i.id === id);
  if (!item || item.status !== "suggested" || potluckBusy.has(id)) return;
  if (!amHost() && item.addedByID !== uid) return;
  potluckBusy.add(id);
  potluckError("");
  renderPotluck();
  try {
    const ref = doc(sessionRef, "items", id);
    if (amHost() && item.addedByID !== uid) await updateDoc(ref, { removedByID: uid });
    await deleteDoc(ref);
  } catch {
    potluckError("That didn’t go through. Check your connection and try again.");
  } finally {
    potluckBusy.delete(id);
    renderPotluck();
  }
}

function renderHost(board, locked) {
  const host = amHost();
  $("pl-host").hidden = !host;
  if (!host) { editingList = false; return; }
  document.body.classList.add("is-host");
  $("pl-invite-url").value = planURL();
  $("pl-invite-share").hidden = typeof navigator.share !== "function";
  if (justCreated) {
    $("pl-invite-title").textContent = "Your potluck is ready 🎉";
    $("pl-invite-sub").textContent = "Drop this link in Slack or a group text. To manage it from your phone too, use “On another device?” below.";
  }
  $("pl-list-toggle").setAttribute("aria-pressed", String(editingList));
  $("pl-list-toggle").textContent = editingList ? "Done editing" : "Edit list";
  $("pl-end-open").hidden = !amCreator();
  $("pl-edit").hidden = !editingDetails;
  $("pl-end").hidden = !endingPotluck;
  $("pl-edit-title-row").hidden = !amCreator();
  // Editing: the list always shows, with a row to add to it.
  if (editingList) {
    $("pl-needed-wrap").hidden = false;
    $("pl-needed").append(addToListForm());
    const open = itemMenuFor && document.querySelector(`[data-item-menu="${CSS.escape(itemMenuFor)}"]`);
    const item = open && items.find((i) => i.id === itemMenuFor);
    if (item) open.closest(".pl-row").after(itemActions(item));
  } else {
    itemMenuFor = null;
    itemMode = null;
  }
  // Not needed anymore: hosts can put it back.
  const struck = [...$("pl-not-needed").querySelectorAll(".pl-row")];
  board.notNeeded.forEach((item, i) => {
    if (struck[i] && !locked) struck[i].append(actionButton("Put back", "pl-give", { putBack: item.id }, potluckBusy.has(item.id), `Put ${item.name} back on the list`));
  });
  renderPeople();
}

/** ×N and Remove, for a host editing the list. */
function hostControls(item) {
  const wrap = document.createElement("span");
  wrap.className = "pl-host-row";
  const claimedPlain = !isCategory(item) && !!item.claimedByID;
  if (!claimedPlain) {
    const taken = isCategory(item) ? spotsIn(item).length : 0;
    wrap.append(spotsSelect(isCategory(item) ? item.spots : 1, `How many people bring ${item.name}`, item.id, Math.max(1, taken)));
  }
  const more = actionButton("⋯", "pl-more", { itemMenu: item.id }, potluckBusy.has(item.id), `More for ${item.name}`);
  more.setAttribute("aria-expanded", String(itemMenuFor === item.id));
  wrap.append(more);
  return wrap;
}

// MARK: Host: one item's actions (Rename, Not needed, Remove)

let itemMenuFor = null;      // the item whose actions are open
let itemMode = null;         // null | "rename" | "reason"
let renameDraft = "";
let reasonDraft = "";

function itemActions(item) {
  const box = document.createElement("div");
  box.className = "pl-item-actions";
  if (itemMode === "rename") {
    const form = document.createElement("form");
    form.className = "pl-add-row pl-rename-form";
    form.dataset.item = item.id;
    const input = document.createElement("input");
    input.id = "pl-rename-input";
    input.maxLength = 60;
    input.value = renameDraft;
    input.setAttribute("aria-label", `New name for ${item.name}`);
    input.addEventListener("input", () => { renameDraft = input.value; });
    form.append(input, actionButton("Save", "pl-claim", {}, potluckBusy.has(item.id)), actionButton("Cancel", "linkish", { itemMode: "" }, false));
    form.querySelector(".pl-claim").type = "submit";
    box.append(form);
    return box;
  }
  if (itemMode === "reason") {
    const form = document.createElement("form");
    form.className = "pl-add-row pl-reason-form";
    form.dataset.item = item.id;
    const input = document.createElement("input");
    input.id = "pl-reason-input";
    input.maxLength = 80;
    input.placeholder = "Why? Optional, like “Rob has a cooler”";
    input.value = reasonDraft;
    input.addEventListener("input", () => { reasonDraft = input.value; });
    form.append(input, actionButton("Mark not needed", "pl-claim", {}, potluckBusy.has(item.id)), actionButton("Cancel", "linkish", { itemMode: "" }, false));
    form.querySelector(".pl-claim").type = "submit";
    box.append(form);
    if (item.claimedByID && item.claimedByID !== uid) {
      const note = document.createElement("p");
      note.className = "muted pl-item-note";
      note.textContent = `${personName(item.claimedByID, item.claimedBy)} will hear they don’t need to bring it.`;
      box.append(note);
    }
    return box;
  }
  const row = document.createElement("div");
  row.className = "pl-item-buttons";
  row.append(actionButton("Rename", "pl-pill", { itemMode: "rename" }, false, `Rename ${item.name}`));
  // A category comes off whole (with its spots), so it's Remove only.
  if (!isCategory(item)) row.append(actionButton("Not needed", "pl-pill", { itemMode: "reason" }, false, `${item.name} isn’t needed anymore`));
  row.append(actionButton("Remove", "pl-pill pl-danger", { removeItem: item.id }, potluckBusy.has(item.id), `Remove ${item.name}`));
  box.append(row);
  return box;
}

function openItemMenu(id) {
  itemMenuFor = itemMenuFor === id ? null : id;
  itemMode = null;
  renderPotluck();
}

function setItemMode(mode) {
  const item = items.find((i) => i.id === itemMenuFor);
  if (!item) return;
  itemMode = mode || null;
  if (mode === "rename") renameDraft = item.name;
  if (mode === "reason") reasonDraft = "";
  renderPotluck();
  $(mode === "rename" ? "pl-rename-input" : "pl-reason-input")?.focus();
}

async function renameItem(id) {
  const name = cleanDish(renameDraft);
  const item = items.find((i) => i.id === id);
  if (!item || !name) return;
  itemMenuFor = null; itemMode = null;
  if (name === item.name) { renderPotluck(); return; }
  await hostWork(id, () => updateDoc(doc(sessionRef, "items", id), { name, changedByID: uid }));
}

async function markNotNeeded(id) {
  const reason = String(reasonDraft || "").replace(/\s+/g, " ").trim().slice(0, 80);
  itemMenuFor = null; itemMode = null;
  await hostWork(id, () => updateDoc(doc(sessionRef, "items", id), {
    status: "notNeeded", reason: reason || deleteField(), changedByID: uid,
  }));
}

async function putBack(id) {
  await hostWork(id, () => updateDoc(doc(sessionRef, "items", id), {
    status: "needed", reason: deleteField(), changedByID: uid,
  }));
}

// MARK: Host: who's coming (planners, and one person who joined twice)

let showPeople = false;
let mergingFor = null;       // the member being folded into someone else

function renderPeople() {
  $("pl-people").hidden = !showPeople;
  $("pl-people-open").setAttribute("aria-pressed", String(showPeople));
  if (!showPeople) return;
  const creator = amCreator();
  const planners = Array.isArray(session.hosts) ? session.hosts : [];
  const list = $("pl-people-list");
  list.replaceChildren();
  const order = (m) => (m.id === session.createdBy ? 0 : planners.includes(m.id) ? 1 : 2);
  const people = [...members].sort((a, b) => order(a) - order(b) || String(a.name).localeCompare(String(b.name)));
  $("pl-people-title").textContent = `Who’s coming · ${people.length}`;
  for (const m of people) {
    const isCreator = m.id === session.createdBy;
    const isPlanner = planners.includes(m.id);
    const bringing = items.filter((i) => i.status === "needed" && i.claimedByID === m.id).map(dishLabel);
    const bits = [isCreator ? "Organizer" : isPlanner ? "Co-organizer" : null, bringing.length ? bringing.join(", ") : "Not bringing anything yet"].filter(Boolean);
    const actions = document.createElement("span");
    actions.className = "pl-host-row";
    if (creator && !isCreator) {
      actions.append(isPlanner
        ? actionButton("Remove as co-organizer", "pl-give", { planner: m.id, make: "0" }, potluckBusy.has(`p:${m.id}`))
        : actionButton("Make co-organizer", "pl-give", { planner: m.id, make: "1" }, potluckBusy.has(`p:${m.id}`) || planners.length >= 3));
    }
    if (!isCreator && members.length > 1) {
      actions.append(actionButton("⋯", "pl-more", { mergeOpen: m.id }, false, `Same person as… for ${m.name}`));
    }
    list.append(potluckRow({ name: m.id === uid ? `${m.name} (you)` : m.name, sub: bits.join(" · "), dot: m.name, action: actions }));
    if (mergingFor === m.id) list.append(mergeForm(m));
  }
  $("pl-people-foot").textContent = creator
    ? "Co-organizers can change the list and the details. You can have up to 3. “⋯” is for someone who joined twice, like on their phone and their laptop."
    : "“⋯” is for someone who joined twice, like on their phone and their laptop.";
}

function mergeForm(member) {
  const form = document.createElement("form");
  form.className = "pl-add-row pl-merge-form";
  form.dataset.from = member.id;
  const label = document.createElement("span");
  label.className = "pl-merge-label";
  label.textContent = `${member.name} is the same person as`;
  const select = document.createElement("select");
  select.id = "pl-merge-into";
  select.className = "pl-select";
  for (const other of members.filter((x) => x.id !== member.id)) {
    const o = document.createElement("option");
    o.value = other.id;
    o.textContent = other.name;
    select.append(o);
  }
  const go = actionButton("Merge", "pl-claim", {}, potluckBusy.has("merge"));
  go.type = "submit";
  form.append(label, select, go, actionButton("Cancel", "linkish", { mergeOpen: "" }, false));
  return form;
}

async function setPlanner(memberId, make) {
  const planners = Array.isArray(session.hosts) ? session.hosts : [];
  const next = make ? [...new Set([...planners, memberId])].slice(0, 3) : planners.filter((id) => id !== memberId);
  await hostWork(`p:${memberId}`, () => updateDoc(sessionRef, { hosts: next }));
}

async function mergePeople(from, into) {
  if (!from || !into || from === into) return;
  $("pl-people-error").hidden = true;
  potluckBusy.add("merge");
  renderPotluck();
  try {
    await httpsCallable(functions, "mergeMembers")({ sessionId, from, into });
    mergingFor = null;
  } catch (error) {
    console.error(error);
    $("pl-people-error").textContent = "Couldn’t merge them. Try again in a moment.";
    $("pl-people-error").hidden = false;
  } finally {
    potluckBusy.delete("merge");
    renderPotluck();
  }
}

function spotsSelect(value, label, itemId = null, min = 1) {
  const select = document.createElement("select");
  select.className = "np-spots" + (value > 1 ? " on" : "");
  select.setAttribute("aria-label", label);
  if (itemId) select.dataset.spotsFor = itemId;
  for (let n = 1; n <= 20; n++) {
    const o = document.createElement("option");
    o.value = String(n);
    o.textContent = `×${n}`;
    // A category can't drop below the spots people already took (1 takes it back to a single dish).
    o.disabled = n < min && n !== value;
    if (n === value) o.selected = true;
    select.append(o);
  }
  return select;
}

function addToListForm() {
  const form = document.createElement("form");
  form.className = "pl-add-row";
  form.id = "pl-add-form";
  const input = document.createElement("input");
  input.id = "pl-add-input";
  input.maxLength = 60;
  input.placeholder = "Add a dish, or a category like “Desserts”";
  input.autocomplete = "off";
  input.value = addDraft;
  input.addEventListener("input", () => { addDraft = input.value; });
  const spots = spotsSelect(addSpots, "How many people bring it");
  spots.id = "pl-add-spots";
  spots.addEventListener("change", () => { addSpots = Number(spots.value); spots.classList.toggle("on", addSpots > 1); });
  const add = document.createElement("button");
  add.className = "pl-claim";
  add.type = "submit";
  add.textContent = potluckBusy.has("add") ? "…" : "Add";
  add.disabled = potluckBusy.has("add");
  form.append(input, spots, add);
  return form;
}
let addDraft = "";
let addSpots = 1;

async function hostWork(key, work) {
  potluckBusy.add(key);
  renderPotluck();
  try { await work(); potluckError(""); }
  catch (error) { console.error(error); potluckError("That didn’t save. Check your connection and try again."); }
  finally { potluckBusy.delete(key); renderPotluck(); }
}

async function addToList() {
  const name = cleanDish(addDraft);
  if (!name) return;
  if (items.filter((i) => i.status === "needed" && !i.spotOf).length >= 40) { potluckError("The list is full (40 items)."); return; }
  const spots = addSpots;
  addDraft = "";
  addSpots = 1;
  await hostWork("add", async () => {
    await ensureJoined();
    const id = newItemId();
    const data = { id, name, addedBy: dishName(), addedByID: uid, status: "needed", extra: false, createdAt: new Date(), changedByID: uid };
    if (spots > 1) data.spots = spots;
    await setDoc(doc(sessionRef, "items", id), data);
  });
  $("pl-add-input")?.focus();
}

async function setSpots(itemId, count) {
  const item = items.find((i) => i.id === itemId);
  if (!item) return;
  await hostWork(itemId, () => updateDoc(doc(sessionRef, "items", itemId), {
    spots: count > 1 ? count : deleteField(), changedByID: uid,
  }));
}

async function removeFromList(itemId) {
  const item = items.find((i) => i.id === itemId);
  if (!item) return;
  await hostWork(itemId, async () => {
    // Whoever was bringing it (or had a spot in it) hears it's off the list.
    const gone = isCategory(item) ? [...items.filter((i) => i.spotOf === item.id), item] : [item];
    for (const it of gone) {
      const ref = doc(sessionRef, "items", it.id);
      if (it.claimedByID && it.claimedByID !== uid) await updateDoc(ref, { removedByID: uid });
      await deleteDoc(ref);
    }
  });
}

function openDetails() {
  const meet = toDate(session.meetTime) || new Date();
  $("pl-edit-title").value = session.title || "";
  $("pl-edit-date").value = inputDate(meet);
  $("pl-edit-time").value = inputTime(meet);
  $("pl-edit-address").value = session.address || "";
  $("pl-edit-note").value = session.note || "";
  $("pl-edit-extras").checked = session.allowsExtras === true;
  $("pl-edit-error").hidden = true;
  editingDetails = true;
  endingPotluck = false;
  renderPotluck();
  $("pl-edit-date").focus();
}

async function saveDetails(event) {
  event.preventDefault();
  const when = new Date(`${$("pl-edit-date").value}T${$("pl-edit-time").value}`);
  const fail = (text) => { $("pl-edit-error").textContent = text; $("pl-edit-error").hidden = false; };
  if (Number.isNaN(when.getTime())) return fail("Pick a date and time.");
  const note = $("pl-edit-note").value.trim().slice(0, 200);
  const changes = {
    meetTime: when, meetTimeLabel: meetTimeLabel(when),
    address: $("pl-edit-address").value.replace(/\s+/g, " ").trim().slice(0, 200),
    note: note || deleteField(),
    allowsExtras: $("pl-edit-extras").checked,
  };
  const title = cleanDish($("pl-edit-title").value);
  if (amCreator() && title && title !== session.title) changes.title = title;
  $("pl-edit-save").disabled = true;
  try {
    await updateDoc(sessionRef, changes);
    editingDetails = false;
    renderPotluck();
  } catch (error) {
    console.error(error);
    fail("That didn’t save. Check your connection and try again.");
  } finally { $("pl-edit-save").disabled = false; }
}

let endingNow = false;   // ending: don't join again while everyone's removed
async function endPotluck() {
  endingNow = true;
  $("pl-end-yes").disabled = true;
  $("pl-end-yes").textContent = "Ending…";
  try {
    for (const it of items) await deleteDoc(doc(sessionRef, "items", it.id));
    for (const r of rsvps) await deleteDoc(doc(sessionRef, "rsvps", r.userID)).catch(() => {});
    for (const v of votes) await deleteDoc(doc(sessionRef, "votes", v.voterID)).catch(() => {});
    for (const e of etas) await deleteDoc(doc(sessionRef, "eta", e.userID)).catch(() => {});
    for (const m of members.filter((m) => m.id !== uid)) await deleteDoc(doc(sessionRef, "members", m.id));
    await deleteDoc(doc(sessionRef, "members", uid)).catch(() => {});
    if (session.joinCode) await deleteDoc(doc(db, "joinCodes", session.joinCode)).catch(() => {});
    await deleteDoc(sessionRef);
  } catch (error) {
    console.error(error);
    $("pl-end-yes").disabled = false;
    $("pl-end-yes").textContent = "End for everyone";
    endingNow = false;
    potluckError("Couldn’t end it. Check your connection and try again.");
  }
}

function inviteText() {
  const meet = toDate(session.meetTime);
  const when = meet ? meet.toLocaleString([], { weekday: "short", month: "short", day: "numeric", hour: "numeric", minute: "2-digit" }) : "";
  const where = (session.address || "").trim();
  const head = [`*${session.title || "Potluck"}*`, when, where].filter(Boolean).join(" · ");
  return `${head}\nClaim what you’re bringing (no app needed): ${planURL()}`;
}

async function copyText(text, button, done = "Copied") {
  const label = button.textContent;
  try { await navigator.clipboard.writeText(text); button.textContent = done; }
  catch { window.prompt("Copy this:", text); return; }
  setTimeout(() => { button.textContent = label; }, 2000);
}

function wireHost() {
  $("pl-invite-copy").addEventListener("click", () => copyText(planURL(), $("pl-invite-copy")));
  $("pl-invite-url").addEventListener("focus", () => $("pl-invite-url").select());
  $("pl-invite-slack").addEventListener("click", () => copyText(inviteText(), $("pl-invite-slack"), "Copied. Paste it in Slack"));
  $("pl-invite-share").addEventListener("click", () => {
    navigator.share({ title: session.title || "Potluck", text: "Claim what you’re bringing:", url: planURL() }).catch(() => {});
  });
  $("pl-list-toggle").addEventListener("click", () => { editingList = !editingList; spotFormFor = null; renderPotluck(); if (editingList) $("pl-add-input")?.focus(); });
  $("pl-edit-open").addEventListener("click", () => (editingDetails ? (editingDetails = false, renderPotluck()) : openDetails()));
  $("pl-edit-cancel").addEventListener("click", () => { editingDetails = false; renderPotluck(); });
  $("pl-edit").addEventListener("submit", saveDetails);
  $("pl-end-open").addEventListener("click", () => { endingPotluck = !endingPotluck; editingDetails = false; renderPotluck(); });
  $("pl-end-no").addEventListener("click", () => { endingPotluck = false; renderPotluck(); });
  $("pl-end-yes").addEventListener("click", endPotluck);
  $("pl-people-open").addEventListener("click", () => { showPeople = !showPeople; mergingFor = null; renderPotluck(); });
  $("potluck-step").addEventListener("click", (event) => {
    const menu = event.target.closest("[data-item-menu]");
    if (menu) return openItemMenu(menu.dataset.itemMenu);
    const mode = event.target.closest("[data-item-mode]");
    if (mode) { event.preventDefault(); return setItemMode(mode.dataset.itemMode); }
    const back = event.target.closest("[data-put-back]");
    if (back) return putBack(back.dataset.putBack);
    const planner = event.target.closest("[data-planner]");
    if (planner) return setPlanner(planner.dataset.planner, planner.dataset.make === "1");
    const merge = event.target.closest("[data-merge-open]");
    if (merge) { event.preventDefault(); mergingFor = merge.dataset.mergeOpen && mergingFor !== merge.dataset.mergeOpen ? merge.dataset.mergeOpen : null; return renderPotluck(); }
  });
  $("potluck-step").addEventListener("submit", (event) => {
    const rename = event.target.closest(".pl-rename-form");
    const reason = event.target.closest(".pl-reason-form");
    const merge = event.target.closest(".pl-merge-form");
    if (!rename && !reason && !merge) return;
    event.preventDefault();
    event.stopImmediatePropagation();
    if (rename) renameItem(rename.dataset.item);
    else if (reason) markNotNeeded(reason.dataset.item);
    else mergePeople(merge.dataset.from, $("pl-merge-into").value);
  }, true);
  $("pl-needed").addEventListener("submit", (event) => {
    if (event.target.id !== "pl-add-form") return;
    event.preventDefault();
    event.stopPropagation();
    addToList();
  });
  $("potluck-step").addEventListener("change", (event) => {
    const select = event.target.closest("[data-spots-for]");
    if (select) setSpots(select.dataset.spotsFor, Number(select.value));
  });
}

// Wide screens: the personal link, app card and footer go in the side column.
const wide = window.matchMedia("(min-width: 960px)");
const sideExtras = ["device-link", "link-notice", "get-app", "footer"];
function placeSideExtras() {
  const toSide = wide.matches && isPotluck() && !$("potluck-step").hidden;
  document.body.classList.toggle("potluck-wide", toSide);
  const madeBy = document.querySelector("main > .made-by") || document.querySelector(".made-by");
  for (const id of sideExtras) {
    const node = $(id);
    if (!node) continue;
    if (toSide && node.parentElement !== $("pl-side-extras")) $("pl-side-extras").append(node);
    if (!toSide && node.parentElement === $("pl-side-extras")) madeBy.before(node);
  }
}
wide.addEventListener?.("change", placeSideExtras);

function potluckError(text) {
  $("pl-error").textContent = text;
  $("pl-error").hidden = !text;
}

function cleanDish(text) {
  return String(text || "").replace(/\s+/g, " ").trim().slice(0, 60);
}

function updateDuplicate() {
  const typed = cleanDish($("pl-extra-input").value);
  const key = dishKey(typed);
  const match = key && items.find((i) => i.status === "needed" && !i.spotOf && dishKey(i.name) === key);
  $("pl-dup").hidden = !match;
  if (match) {
    $("pl-dup").textContent = match.claimedBy
      ? `${personName(match.claimedByID, match.claimedBy)} is already bringing ${match.name}. Add it anyway, or pick something else?`
      : `${match.name} is already on the list. You can claim it instead.`;
  }
  $("pl-extra-add").disabled = !typed || potluckBusy.has("extra");
}

/** The name to put on a dish: this group's (Sam 2), kept within the rules' limit. */
function dishName() { return String(myName() || "Someone").slice(0, 30); }

async function claimItem(id) {
  if (potluckStarted()) { renderPotluck(); return; }
  if (!myName()) { pendingPotluck = () => claimItem(id); render(); return; }
  if (potluckBusy.has(id)) return;
  potluckBusy.add(id);
  potluckError("");
  renderPotluck();
  try {
    await ensureJoined();
    const ref = doc(sessionRef, "items", id);
    await runTransaction(db, async (tx) => {
      const snap = await tx.get(ref);
      const d = snap.exists() ? snap.data() : null;
      if (!d || d.status !== "needed") throw Object.assign(new Error("gone"), { kind: "gone" });
      if (d.claimedByID && d.claimedByID !== uid) throw Object.assign(new Error("taken"), { kind: "taken", who: d.claimedBy });
      tx.update(ref, { claimedBy: dishName(), claimedByID: uid, claimedAt: serverTimestamp() });
    });
  } catch (e) {
    potluckError(e.kind === "taken" ? `${e.who || "Someone"} just claimed that. Pick something else?`
      : e.kind === "gone" ? "That isn’t on the list anymore."
      : "That didn’t go through. Check your connection and try again.");
  } finally {
    potluckBusy.delete(id);
    renderPotluck();
  }
}

async function giveBackItem(id) {
  const item = items.find((i) => i.id === id);
  if (!item || item.claimedByID !== uid || potluckBusy.has(id) || potluckStarted()) return;
  potluckBusy.add(id);
  potluckError("");
  renderPotluck();
  try {
    const ref = doc(sessionRef, "items", id);
    if ((item.extra && item.addedByID === uid) || item.spotOf) await deleteDoc(ref);
    else await updateDoc(ref, { claimedBy: deleteField(), claimedByID: deleteField(), claimedAt: deleteField(), changedByID: uid });
  } catch {
    potluckError("That didn’t go through. Check your connection and try again.");
  } finally {
    potluckBusy.delete(id);
    renderPotluck();
  }
}

function newItemId() {
  const bytes = crypto.getRandomValues(new Uint8Array(10));
  return Array.from(bytes, (b) => b.toString(16).padStart(2, "0")).join("");
}

async function addExtra(text) {
  const name = cleanDish(text);
  if (!name || session.allowsExtras !== true || potluckStarted()) return;
  if (!myName()) { pendingPotluck = () => addExtra(name); render(); return; }
  if (potluckBusy.has("extra")) return;
  potluckBusy.add("extra");
  potluckError("");
  updateDuplicate();
  try {
    await ensureJoined();
    const id = newItemId();
    await setDoc(doc(sessionRef, "items", id), {
      id, name, addedBy: dishName(), addedByID: uid,
      claimedBy: dishName(), claimedByID: uid, claimedAt: serverTimestamp(),
      status: "needed", extra: true, createdAt: serverTimestamp(),
    });
    $("pl-extra-input").value = "";
  } catch {
    potluckError("That didn’t go through. The organizer may have turned off extras. Try again in a moment.");
  } finally {
    potluckBusy.delete("extra");
    renderPotluck();
  }
}

// MARK: Spots in a category

let spotFormFor = null;   // the category (or your spot) with "What are you bringing?" open
let spotFormInMine = false; // opened from the You're bringing card (so it shows there, not in the list)

/** "What are you bringing? (optional)" + Claim, under a category (or your spot, to change it). */
function spotForm(category, editing = null) {
  const form = document.createElement("form");
  form.className = "pl-spot-form";
  form.dataset.category = category?.id || "";
  if (editing) form.dataset.editing = editing.id;
  const input = document.createElement("input");
  input.id = "pl-spot-input";
  input.maxLength = 60;
  input.autocomplete = "off";
  input.enterKeyHint = "done";
  input.placeholder = `What are you bringing? (optional)`;
  input.setAttribute("aria-label", `What you’re bringing for ${category?.name || "this"}`);
  // "That’s a general item. Which dessert are you bringing? 1 of 3 claimed."
  const prompt = document.createElement("p");
  prompt.className = "pl-spot-prompt";
  prompt.id = "pl-spot-prompt";
  if (category && !editing) {
    const taken = spotsIn(category).length;
    prompt.textContent = `${claimPrompt(category.name)} ${taken} of ${category.spots} claimed. Not sure yet? Leave it blank and say later.`;
  } else {
    prompt.textContent = category ? `What are you bringing for ${category.name}?` : "What are you bringing?";
  }
  input.setAttribute("aria-describedby", "pl-spot-prompt");
  if (editing && editing.tbd !== true) input.value = editing.name;
  const go = document.createElement("button");
  go.type = "submit";
  go.className = "pl-claim";
  go.textContent = editing ? "Save" : "Claim";
  const cancel = document.createElement("button");
  cancel.type = "button";
  cancel.className = "linkish";
  cancel.dataset.spotCancel = "1";
  cancel.textContent = "Cancel";
  form.append(prompt, input, go, cancel);
  return form;
}

async function claimSpot(categoryId, what) {
  const category = items.find((i) => i.id === categoryId);
  if (!category || potluckStarted()) { spotFormFor = null; renderPotluck(); return; }
  if (!myName()) { pendingPotluck = () => claimSpot(categoryId, what); render(); return; }
  if (potluckBusy.has(categoryId)) return;
  const named = cleanDish(what);
  potluckBusy.add(categoryId);
  potluckError("");
  spotFormFor = null;
  renderPotluck();
  try {
    await ensureJoined();
    const id = newItemId();
    await setDoc(doc(sessionRef, "items", id), {
      id, name: named || category.name, addedBy: dishName(), addedByID: uid,
      claimedBy: dishName(), claimedByID: uid, claimedAt: serverTimestamp(),
      status: "needed", extra: false, createdAt: serverTimestamp(),
      spotOf: categoryId, ...(named ? {} : { tbd: true }),
    });
  } catch {
    potluckError("That didn’t go through. Check your connection and try again.");
  } finally {
    potluckBusy.delete(categoryId);
    renderPotluck();
  }
}

async function editSpot(spotId, what) {
  const spot = items.find((i) => i.id === spotId);
  spotFormFor = null;
  if (!spot || spot.claimedByID !== uid || potluckStarted()) { renderPotluck(); return; }
  const named = cleanDish(what);
  const category = categoryOf(spot);
  potluckError("");
  try {
    await updateDoc(doc(sessionRef, "items", spotId), named
      ? { name: named, tbd: false, changedByID: uid }
      : { name: category?.name || spot.name, tbd: true, changedByID: uid });
  } catch {
    potluckError("That didn’t go through. Check your connection and try again.");
  } finally {
    renderPotluck();
  }
}

function potluckCalendar() {
  const start = toDate(session.meetTime);
  if (!start) return;
  const end = new Date(start.getTime() + 3 * 60 * 60 * 1000);
  const address = typeof session.address === "string" ? session.address.trim() : "";
  const mine = potluckBoard().bringing.filter((i) => i.claimedByID === uid).map(dishLabel);
  const details = (mine.length ? `You’re bringing: ${mine.join(", ")}\n` : "") + `Details: ${location.href}`;
  const title = session.title || "Potluck";
  if (!isApple) {
    const params = new URLSearchParams({
      action: "TEMPLATE", text: title, dates: `${icsDate(start)}/${icsDate(end)}`, details, location: address,
    });
    window.open(`https://calendar.google.com/calendar/render?${params}`, "_blank", "noopener");
    return;
  }
  const lines = [
    "BEGIN:VCALENDAR", "VERSION:2.0", "PRODID:-//Tablewhere//Potluck//EN", "BEGIN:VEVENT",
    `UID:${sessionId}@forkroad`,
    `DTSTAMP:${icsDate(new Date())}`,
    `DTSTART:${icsDate(start)}`,
    `DTEND:${icsDate(end)}`,
    `SUMMARY:${icsText(title)}`,
    `LOCATION:${icsText(address)}`,
    `DESCRIPTION:${icsText(details)}`,
    `URL:${location.href}`,
    "END:VEVENT", "END:VCALENDAR",
  ];
  const blob = new Blob([lines.join("\r\n")], { type: "text/calendar" });
  const url = URL.createObjectURL(blob);
  const a = document.createElement("a");
  a.href = url;
  a.download = "tablewhere-potluck.ics";
  document.body.append(a);
  a.click();
  a.remove();
  setTimeout(() => URL.revokeObjectURL(url), 10000);
}

function wirePotluck() {
  if (potluckWired) return;
  potluckWired = true;
  $("potluck-step").addEventListener("click", (event) => {
    const claim = event.target.closest("[data-claim]");
    if (claim) return claimItem(claim.dataset.claim);
    const give = event.target.closest("[data-give]");
    if (give) return giveBackItem(give.dataset.give);
    const accept = event.target.closest("[data-accept]");
    if (accept) return acceptSuggestion(accept.dataset.accept);
    const decline = event.target.closest("[data-decline]");
    if (decline) return declineSuggestion(decline.dataset.decline);
    const removeItem = event.target.closest("[data-remove-item]");
    if (removeItem) return removeFromList(removeItem.dataset.removeItem);
    const spot = event.target.closest("[data-spot]");
    if (spot) { spotFormFor = spot.dataset.spot; spotFormInMine = false; renderPotluck(); $("pl-spot-input")?.focus(); return; }
    const edit = event.target.closest("[data-edit-spot]");
    if (edit) {
      spotFormFor = edit.dataset.editSpot;
      spotFormInMine = !!edit.closest("#pl-mine");
      renderPotluck();
      $("pl-spot-input")?.focus();
      return;
    }
    if (event.target.closest("[data-spot-cancel]")) { spotFormFor = null; renderPotluck(); }
  });
  $("potluck-step").addEventListener("submit", (event) => {
    const form = event.target.closest(".pl-spot-form");
    if (!form) return;
    event.preventDefault();
    const what = $("pl-spot-input").value;
    if (form.dataset.editing) editSpot(form.dataset.editing, what);
    else claimSpot(form.dataset.category, what);
  });
  $("pl-extra").addEventListener("submit", (event) => {
    event.preventDefault();
    if (!amHost() && $("pl-mode-suggest").checked) suggestItem($("pl-extra-input").value, $("pl-suggest-note").value);
    else addExtra($("pl-extra-input").value);
  });
  $("pl-modes").addEventListener("change", () => renderPotluck());
  $("pl-extra-input").addEventListener("input", updateDuplicate);
  $("pl-calendar").addEventListener("click", potluckCalendar);
  wireHost();
  $("pl-change-name").addEventListener("click", () => {
    store.remove(NAME_KEY);
    store.remove(sessionNameKey());
    $("name-input").value = "";
    askingPotluckName = true;
    render();
    $("name-input").focus();
  });
  // The countdown ("18d 6h") stays current while the page is open.
  setInterval(() => {
    if (!isPotluck() || $("potluck-step").hidden) return;
    const meet = toDate(session.meetTime);
    if (!meet) return;
    // It just started: lock the list.
    if (potluckStarted() !== potluckWasStarted) renderPotluck();
    else $("pl-countdown").textContent = countdownText(meet);
  }, 30 * 1000);
}

// MARK: Order together (1.5)
// The organizer (in the app) picks where from; you add what you want here.
// Only you and the organizer see your order. Once the receipt's in, you see
// what you owe with Venmo / Cash App buttons. Same rules as OrderTogether in the app.

let myOrder = null;
let myOrderLoaded = false;
let orderEditing = false;
let orderBusy = false;
let pendingOrder = null;      // a save waiting on your name
let askingOrderName = false;
let orderWired = false;

const ORDER_MAX_TEXT = OC.MAX_TEXT;
const ORDER_MAX_NOTE = OC.MAX_NOTE;
const parseMoney = OC.parseMoney;
const formatMoney = OC.formatMoney;

function orderInfo() { return (session && typeof session.order === "object" && session.order) || {}; }
function orderStage() { return orderInfo().stage || "collecting"; }
function orderPlace() { return Array.isArray(session?.options) ? session.options[0] : null; }

function takesOrders() {
  if (!isOrder() || session.status !== "open" || orderStage() !== "collecting") return false;
  const closes = toDate(session.closesAt);
  return !closes || closes.getTime() > Date.now();
}

function renderOrderFlow() {
  if ((pendingOrder || askingOrderName) && !myName()) {
    $("name-title").textContent = session.title || "Group order";
    $("name-sub").textContent = `Your name, so ${session.createdByName || "the organizer"} knows whose order it is.`;
    show("name-step");
    return;
  }
  askingOrderName = false;
  renderOrder();
  if (pendingOrder && myName()) {
    const next = pendingOrder;
    pendingOrder = null;
    next();
  }
}

function renderOrder() {
  show("order-step");
  const organizer = personName(session.createdBy, session.createdByName) || "the organizer";
  const isOrganizer = uid === session.createdBy;
  $("od-title").textContent = session.title || "Group order";
  $("od-by").textContent = `Ordered by ${organizer}`;
  const name = myName();
  $("od-you-row").hidden = !name;
  $("od-you").textContent = name ? `You’re ${name}.` : "";

  // Where from.
  const place = orderPlace();
  const delivery = orderInfo().kind === "delivery";
  $("od-place").textContent = place?.name || "The restaurant";
  const covered = orderInfo().covered === true;
  $("od-place-sub").textContent = [place?.category, delivery ? "Delivery" : "Pickup", covered ? "It’s covered" : null].filter(Boolean).join(" · ");
  const links = $("od-links");
  links.replaceChildren();
  const pill = (label, href) => {
    const a = document.createElement("a");
    a.className = "pl-pill";
    a.textContent = label;
    a.href = href;
    a.target = "_blank";
    a.rel = "noopener";
    links.append(a);
  };
  if (place?.websiteURL && /^https?:\/\//i.test(place.websiteURL)) pill("Menu", place.websiteURL);
  if (place?.phoneNumber) pill("Call", `tel:${String(place.phoneNumber).replace(/[^+\d]/g, "")}`);
  links.hidden = links.childElementCount === 0;

  // Where it stands.
  const stage = orderStage();
  const steps = ["od-s1", "od-s2", "od-s3"];
  const at = stage === "collecting" ? 0 : stage === "placed" ? 1 : 2;
  steps.forEach((id, i) => {
    $(id).className = i < at || (stage === "arrived" && i === 2) ? "done" : i === at ? "now" : "";
  });
  $("od-l1").classList.toggle("filled", at >= 1);
  $("od-l2").classList.toggle("filled", at >= 2);
  const count = Object.values(orderInfo().ordered || {}).filter((v) => v === true).length;
  let line;
  if (stage === "collecting") {
    const closes = toDate(session.closesAt);
    line = `${count} order${count === 1 ? "" : "s"} in`;
    if (closes) {
      const mins = Math.round((closes.getTime() - Date.now()) / 60000);
      line += mins <= 0 ? " · orders closed"
        : mins < 60 ? ` · closes in ${mins} min` : ` · closes ${meetTimeLabel(closes)}`;
    }
  } else if (stage === "placed") {
    line = delivery ? "Ordered · on its way" : "Ordered · getting it soon";
  } else {
    const note = typeof orderInfo().arrivedNote === "string" ? orderInfo().arrivedNote.trim() : "";
    line = note ? `Food’s here · ${note}` : "Food’s here!";
  }
  $("od-stage-line").textContent = line;

  // What you owe.
  const share = typeof myOrder?.shareCents === "number" ? myOrder.shareCents : null;
  const showOwe = !covered && !!myOrder && share !== null && typeof orderInfo().totalCents === "number" && !isOrganizer;
  $("od-owe").hidden = !showOwe;
  if (showOwe) {
    const paid = myOrder.paid === true;
    $("od-owe-label").textContent = paid ? "Paid" : `You owe ${organizer}`;
    $("od-owe-amount").textContent = formatMoney(share);
    $("od-owe-amount").className = "od-owe-amount" + (paid ? " paid" : "");
    const pay = $("od-pay");
    pay.replaceChildren();
    if (!paid && share > 0) {
      const note = `${place?.name || session.title || "Group order"} (Tablewhere)`;
      const venmo = OC.cleanHandle(orderInfo().venmo, "@");
      const cash = OC.cleanHandle(orderInfo().cashApp, "$");
      const payLink = (label, href) => {
        const a = document.createElement("a");
        a.className = "btn primary";
        a.textContent = `Pay with ${label}`;
        a.href = href;
        a.target = "_blank";
        a.rel = "noopener";
        pay.append(a);
      };
      if (venmo) payLink("Venmo", OC.venmoLink(venmo, share, note));
      if (cash) payLink("Cash App", OC.cashAppLink(cash, share));
    }
    pay.hidden = pay.childElementCount === 0;
    $("od-paid").hidden = share <= 0;
    $("od-paid").textContent = paid ? "✓ I paid · undo" : "I paid";
    $("od-paid").disabled = orderBusy;
  }

  // Your order: what you added, or the form.
  const open = takesOrders();
  const showMine = !!myOrder && !orderEditing;
  $("od-mine").hidden = !showMine;
  if (showMine) {
    $("od-mine-text").textContent = myOrder.text || "";
    const bits = [];
    if (myOrder.note) bits.push(myOrder.note);
    if (typeof myOrder.priceCents === "number") bits.push(`About ${formatMoney(myOrder.priceCents)}`);
    $("od-mine-sub").textContent = bits.join(" · ");
    const lines = $("od-mine-lines");
    lines.replaceChildren();
    for (const l of Array.isArray(myOrder.lines) ? myOrder.lines : []) {
      const row = document.createElement("div");
      const a = document.createElement("span");
      a.textContent = (l.isModifier ? "+ " : "") + (l.text || "");
      const b = document.createElement("span");
      b.textContent = formatMoney(Number(l.cents) || 0);
      row.append(a, b);
      lines.append(row);
    }
    $("od-edit").hidden = !open;
    $("od-remove").hidden = !open;
    $("od-remove").disabled = orderBusy;
    $("od-mine-closed").hidden = open || stage !== "collecting";
    $("od-mine-closed").textContent = `Orders are closed. ${organizer} is placing it.`;
  }
  const showForm = open && (!myOrder || orderEditing) && myOrderLoaded;
  $("od-form").hidden = !showForm;
  if (showForm) {
    $("od-form-label").textContent = myOrder ? "Change your order" : "What do you want?";
    $("od-save").textContent = orderBusy ? "Saving…" : myOrder ? "Save" : "Add my order";
    $("od-save").disabled = orderBusy;
    $("od-cancel").hidden = !orderEditing;
    $("od-private").textContent = isOrganizer ? "Only you see everyone’s orders."
      : `Only you and ${organizer} see your order.`;
  }
  const closedForYou = !open && !myOrder && myOrderLoaded && !isOrganizer;
  $("od-closed").hidden = !closedForYou;
  $("od-closed-text").textContent = stage === "collecting"
    ? `Orders are closed. Ask ${organizer} if it’s not too late.`
    : "You didn’t add an order this time.";

  const note = typeof session.note === "string" ? session.note.trim() : "";
  $("od-note-card").hidden = !note;
  $("od-note-label").textContent = `Note from ${organizer}`;
  $("od-note-text").textContent = note;
  renderOrganizer(isOrganizer, organizer);
}

// MARK: Order together: the organizer's tools (OrderView.swift's organizer side)

let allOrders = [];          // everyone's orders (the organizer can read them all)
let allOrdersLoaded = false;
let allOrdersListening = false;
let orgPanel = null;         // "place" | "arrived" | "end" | "receipt" | null
let orgBusy = false;
// The receipt being checked: lines, who each is for, the amounts at the bottom.
let rc = null;               // { lines: [{text, cents, quantity, isModifier}], owners: [], tax, fees, tip, discount, total, even }

function listenToAllOrders() {
  if (allOrdersListening) return;
  allOrdersListening = true;
  onSnapshot(collection(sessionRef, "orders"), (snap) => {
    allOrders = snap.docs.map((d) => ({ id: d.id, ...d.data() }))
      .sort((a, b) => String(a.name || "").localeCompare(String(b.name || ""), undefined, { sensitivity: "base" }));
    allOrdersLoaded = true;
    render();
  }, () => { allOrdersLoaded = true; allOrdersListening = false; });
}

function orgError(text) {
  $("od-org-error").textContent = text || "";
  $("od-org-error").hidden = !text;
}

function orderPeople(organizer) {
  const list = allOrders.map((o) => ({ id: o.id, name: o.id === uid ? `${o.name || organizer} (you)` : (o.name || "Someone") }));
  if (!list.some((p) => p.id === uid)) list.push({ id: uid, name: `${myName() || organizer} (you)` });
  return list;
}

function orderListText() {
  const place = orderPlace()?.name || session.title || "Order";
  const lines = [`${place} · ${allOrders.length} order${allOrders.length === 1 ? "" : "s"}`];
  for (const o of allOrders) lines.push(`• ${o.name}: ${o.text}${o.note ? ` (${o.note})` : ""}`);
  return lines.join("\n");
}

function waitingNames() {
  const ordered = new Set(allOrders.map((o) => o.id));
  return members.filter((m) => m.id !== session.createdBy && !ordered.has(m.id)).map((m) => m.name || "Someone");
}

function joinedNames(names) {
  if (names.length <= 1) return names.join("");
  return `${names.slice(0, -1).join(", ")} and ${names.at(-1)}`;
}

function renderOrganizer(isOrganizer, organizer) {
  $("od-org").hidden = !isOrganizer;
  if (!isOrganizer) return;
  listenToAllOrders();
  const stage = orderStage();
  const info = orderInfo();
  const covered = info.covered === true;
  const totals = typeof info.totalCents === "number";

  $("od-invite-url").value = planURL();
  $("od-invite-share").hidden = typeof navigator.share !== "function";
  if (justCreated) {
    $("od-invite-title").textContent = "Your order is ready 🎉";
    $("od-invite-sub").textContent = "Drop this link in Slack or a group text. To run it from your phone too, use “On another device?” below.";
  }
  const open = takesOrders();
  const waiting = waitingNames();
  $("od-nudge").hidden = !open || waiting.length === 0;
  $("od-reopen").hidden = !(stage === "placed" && !totals);
  $("od-covered").textContent = covered ? "Split the cost instead" : "It’s covered (no split)";
  $("od-end").hidden = orgPanel !== "end";

  // Everyone's orders.
  $("od-list-label").textContent = allOrders.length ? `Orders (${allOrders.length})` : "Orders";
  const list = $("od-list");
  list.replaceChildren();
  if (!allOrders.length) {
    const empty = document.createElement("p");
    empty.className = "muted";
    empty.style.margin = "6px 0 0";
    empty.textContent = allOrdersLoaded ? "No orders yet. Send the link so everyone can add theirs." : "Loading…";
    list.append(empty);
  }
  for (const o of allOrders) {
    const row = document.createElement("div");
    const who = document.createElement("div");
    who.className = "od-who";
    const b = document.createElement("b");
    b.textContent = o.id === uid ? `${o.name} (you)` : o.name;
    const text = document.createElement("div");
    text.className = "od-text";
    text.textContent = o.text;
    who.append(b, text);
    if (o.note) { const n = document.createElement("div"); n.className = "muted"; n.style.fontSize = "13px"; n.textContent = o.note; who.append(n); }
    if (totals && !covered && o.id !== session.createdBy) {
      const paid = document.createElement("button");
      paid.type = "button";
      paid.className = "linkish";
      paid.textContent = o.paid ? "✓ Paid · undo" : "Mark paid";
      paid.disabled = orgBusy;
      paid.addEventListener("click", () => orgAct(() => updateDoc(doc(sessionRef, "orders", o.id), {
        paid: !o.paid, paidAt: !o.paid ? serverTimestamp() : deleteField(), paidBy: !o.paid ? uid : deleteField(),
      })));
      who.append(paid);
    }
    const amt = document.createElement("div");
    amt.className = "od-amt";
    if (totals && !covered && typeof o.shareCents === "number") amt.textContent = formatMoney(o.shareCents);
    else if (typeof o.priceCents === "number") { amt.textContent = "~" + formatMoney(o.priceCents); amt.classList.add("muted"); }
    row.append(who, amt);
    list.append(row);
  }
  $("od-waiting").hidden = !open || waiting.length === 0;
  $("od-waiting").textContent = `Still deciding: ${joinedNames(waiting.slice(0, 5))}${waiting.length > 5 ? ` + ${waiting.length - 5}` : ""}`;

  // The receipt, once it's sent.
  $("od-totals").hidden = !(totals && !covered);
  if (totals && !covered) {
    const owed = allOrders.filter((o) => o.id !== session.createdBy);
    const paid = owed.filter((o) => o.paid === true);
    const outstanding = owed.filter((o) => o.paid !== true).reduce((a, o) => a + (o.shareCents || 0), 0);
    $("od-totals-amount").textContent = formatMoney(info.totalCents);
    $("od-totals-sub").textContent = info.splitEvenly ? "Tax, fees & tip split evenly" : "Tax, fees & tip split by order size";
    $("od-totals-paid").textContent = !owed.length ? "Nobody else ordered."
      : paid.length === owed.length ? "Everyone’s paid you back."
      : `${paid.length} of ${owed.length} paid · ${formatMoney(outstanding)} still to come`;
  }

  // What's next.
  const panelOpen = orgPanel === "place" || orgPanel === "arrived" || orgPanel === "receipt";
  $("od-place-open").hidden = stage !== "collecting" || panelOpen;
  $("od-place-open").textContent = allOrders.length ? "I placed the order" : "Place the order anyway";
  const canPrice = !covered && stage !== "collecting" && allOrders.length > 0;
  $("od-receipt-open").hidden = !canPrice || panelOpen;
  $("od-receipt-open").textContent = totals ? "Change the receipt" : stage === "arrived" ? "Add prices from the receipt" : "Add the receipt";
  $("od-change-receipt").hidden = panelOpen;
  $("od-arrived-open").hidden = stage !== "placed" || panelOpen;
  $("od-arrived-open").className = "btn " + (covered || totals ? "primary" : "ghost");
  $("od-place-confirm").hidden = orgPanel !== "place";
  $("od-arrived").hidden = orgPanel !== "arrived";
  $("od-arrived-sub").textContent = covered ? "Everyone who ordered gets a notification."
    : totals ? "Everyone who ordered gets a notification with what they owe."
    : "Everyone who ordered gets a notification. You can add prices from the receipt after, and they’ll see what they owe.";
  for (const id of ["od-place-yes", "od-arrived-yes", "od-end-yes", "od-rc-send"]) $(id).disabled = orgBusy;
  renderReceipt(organizer);
}

async function orgAct(fn, after) {
  orgBusy = true;
  orgError("");
  render();
  try { await fn(); if (after) after(); }
  catch (error) {
    console.error(error);
    orgError("That didn’t go through. Check your connection and try again.");
  } finally { orgBusy = false; render(); }
}

// MARK: The receipt editor

function openReceipt() {
  orgPanel = "receipt";
  rc = null;
  const info = orderInfo();
  // Already sent: open it as it was, to fix a price or who had what.
  if (typeof info.totalCents === "number" && info.receipt) {
    const { receipt, owners } = OC.rebuildReceipt(info.receipt, allOrders.map((o) => ({ id: o.id, lines: o.lines || [] })));
    if (receipt.lines.length) rc = { ...receipt, owners, even: info.splitEvenly === true };
  }
  $("od-rc-status").textContent = "";
  render();
  $("od-receipt").scrollIntoView({ block: "start", behavior: "smooth" });
}

function startReceipt(parsed) {
  rc = { ...parsed, owners: OC.matchLines(parsed.lines, allOrders.map((o) => ({ id: o.id, text: o.text || "" }))), even: false };
  render();
}

const centsField = (v) => (v === null || v === undefined ? "" : OC.plainMoney(v));

function rcReceipt() {
  return OC.receipt({ lines: rc.lines, tax: rc.tax, fees: rc.fees, tip: rc.tip, discount: rc.discount, total: rc.total });
}

function rcProblem() {
  if (!rc.lines.length) return "Add the items first";
  if (rc.lines.some((l) => l.cents === null)) return "Fix the prices in red";
  const unmatched = rc.owners.filter((o) => !o).length;
  if (unmatched) return unmatched === 1 ? "1 item still needs a person" : `${unmatched} items still need a person`;
  const r = rcReceipt();
  if (!OC.addsUp(r)) return `The items add up to ${formatMoney(OC.expectedTotal(r))}, but the receipt says ${formatMoney(r.total)}`;
  if (OC.expectedTotal(r) < 0) return "The total can’t be below zero";
  return null;
}

function renderReceipt(organizer) {
  const showing = orgPanel === "receipt";
  $("od-receipt").hidden = !showing;
  if (!showing) return;
  $("od-rc-choose").hidden = !!rc;
  $("od-rc-review").hidden = !rc;
  if (!rc) return;
  const people = orderPeople(organizer);
  const box = $("od-rc-lines");
  // Rebuilt only when lines come or go, so typing in a field keeps its focus.
  if (box.dataset.count !== String(rc.lines.length) || box.dataset.people !== String(people.length)) {
    box.replaceChildren();
    rc.lines.forEach((l, i) => box.append(rcLineRow(i, people)));
    box.dataset.count = String(rc.lines.length);
    box.dataset.people = String(people.length);
  }
  for (const [id, key] of [["od-rc-tax", "tax"], ["od-rc-fees", "fees"], ["od-rc-tip", "tip"], ["od-rc-discount", "discount"], ["od-rc-total", "total"]]) {
    if (document.activeElement !== $(id)) $(id).value = centsField(rc[key]);
  }
  $("od-rc-even").value = rc.even ? "even" : "size";
  rcRefresh(people);
}

function rcLineRow(i, people) {
  const l = rc.lines[i];
  const row = document.createElement("div");
  row.className = "od-rc-line" + (l.isModifier ? " mod" : "");
  const name = document.createElement("input");
  name.value = (l.isModifier ? "+ " : "") + (l.quantity > 1 ? `${l.quantity}× ` : "") + l.text;
  name.maxLength = 80;
  name.setAttribute("aria-label", "Item");
  name.addEventListener("input", () => {
    const t = name.value.replace(/^\+\s*/, "").replace(/^\d+×\s*/, "").trim();
    rc.lines[i].text = t || "Item";
  });
  const price = document.createElement("input");
  price.inputMode = "decimal";
  price.value = l.cents === null ? "" : OC.plainMoney(l.cents);
  price.setAttribute("aria-label", `Price of ${l.text}`);
  price.addEventListener("input", () => {
    rc.lines[i].cents = OC.parseMoney(price.value);
    price.style.borderColor = rc.lines[i].cents === null ? "var(--danger)" : "";
    rcRefresh();
  });
  const who = document.createElement("select");
  who.setAttribute("aria-label", `Who had ${l.text}`);
  const opt = (value, label) => { const o = document.createElement("option"); o.value = value; o.textContent = label; return o; };
  who.append(opt("", "Who?"), ...people.map((p) => opt(p.id, p.name)), opt(OC.EVERYONE, "Split with everyone"));
  who.value = rc.owners[i] || "";
  who.className = rc.owners[i] ? "" : "who-missing";
  who.addEventListener("change", () => {
    const owner = who.value || null;
    rc.owners[i] = owner;
    // The add-ons right under an item go with it.
    for (let j = i + 1; j < rc.lines.length && rc.lines[j].isModifier; j++) rc.owners[j] = owner;
    $("od-rc-lines").dataset.count = "";
    render();
  });
  const remove = document.createElement("button");
  remove.type = "button";
  remove.className = "np-remove";
  remove.textContent = "×";
  remove.setAttribute("aria-label", `Remove ${l.text}`);
  remove.addEventListener("click", () => {
    rc.lines.splice(i, 1);
    rc.owners.splice(i, 1);
    render();
  });
  row.append(name, price, who, remove);
  return row;
}

/** The shares, the warning and the Send button, without touching the fields. */
function rcRefresh(people) {
  if (!rc) return;
  people = people || orderPeople(personName(session.createdBy, session.createdByName) || "the organizer");
  const r = rcReceipt();
  const ok = !rc.lines.some((l) => l.cents === null);
  const sharesBox = $("od-rc-shares");
  sharesBox.replaceChildren();
  if (ok) {
    const s = OC.shares(OC.itemCents(r.lines, rc.owners, people.map((p) => p.id)), OC.extrasCents(r), rc.even);
    for (const p of people) {
      const row = document.createElement("div");
      const a = document.createElement("span"); a.textContent = p.name;
      const b = document.createElement("span"); b.textContent = formatMoney(s[p.id] || 0);
      row.append(a, b);
      sharesBox.append(row);
    }
  }
  const total = rc.total;
  $("od-rc-warn").hidden = !(ok && typeof total === "number" && !OC.addsUp(r));
  $("od-rc-warn").textContent = ok && typeof total === "number"
    ? `These add up to ${formatMoney(OC.expectedTotal(r))}, but the receipt says ${formatMoney(total)}. Fix a price, or the total.` : "";
  const problem = rcProblem();
  $("od-rc-problem").textContent = problem
    || `${formatMoney(OC.expectedTotal(r))} · everyone who ordered sees their share`;
  $("od-rc-problem").style.color = problem ? "var(--danger)" : "";
  $("od-rc-send").disabled = !!problem || orgBusy;
  $("od-rc-send").textContent = typeof orderInfo().totalCents === "number" ? "Send the new totals" : "Send everyone their share";
}

async function readReceiptPhoto(file) {
  $("od-rc-status").textContent = "Reading the photo… (the first one takes a few seconds)";
  try {
    if (!window.Tesseract) {
      await new Promise((resolve, reject) => {
        const script = document.createElement("script");
        script.src = "https://cdn.jsdelivr.net/npm/tesseract.js@5/dist/tesseract.min.js";
        script.onload = resolve;
        script.onerror = reject;
        document.head.append(script);
      });
    }
    const result = await window.Tesseract.recognize(file, "eng");
    const parsed = OC.parseReceipt(result?.data?.text || "");
    if (!parsed.lines.length) {
      $("od-rc-status").textContent = "Couldn’t find items in that photo. Try a clearer one, paste the text, or type it in.";
      return;
    }
    $("od-rc-status").textContent = "";
    startReceipt(parsed);
  } catch (error) {
    console.error(error);
    $("od-rc-status").textContent = "Couldn’t read that photo here. Paste the text or type it in instead.";
  }
}

async function sendTotals() {
  const problem = rcProblem();
  if (problem) return;
  const organizer = personName(session.createdBy, session.createdByName) || "the organizer";
  const people = orderPeople(organizer).map((p) => p.id);
  const r = rcReceipt();
  const items = OC.itemCents(r.lines, rc.owners, people);
  const shares = OC.shares(items, OC.extrasCents(r), rc.even);
  const held = new Set(allOrders.map((o) => o.id));
  await orgAct(async () => {
    const batch = writeBatch(db);
    for (const id of people.filter((p) => held.has(p))) {
      const lines = r.lines.filter((_, i) => rc.owners[i] === id).slice(0, 40)
        .map((l) => ({ text: String(l.text).slice(0, 80), cents: l.cents, quantity: l.quantity || 1, isModifier: !!l.isModifier }));
      batch.update(doc(sessionRef, "orders", id), { lines, itemsCents: items[id] || 0, shareCents: shares[id] || 0 });
    }
    const saved = OC.savedReceipt(r, rc.owners, held);
    saved.lines = saved.lines.map((l) => ({ text: String(l.text).slice(0, 80), cents: l.cents, quantity: l.quantity || 1, isModifier: !!l.isModifier, owner: l.owner }));
    batch.update(sessionRef, { "order.totalCents": OC.expectedTotal(r), "order.splitEvenly": !!rc.even, "order.receipt": saved });
    await batch.commit();
  }, () => { orgPanel = null; rc = null; });
}

function wireOrganizer() {
  $("od-invite-copy").addEventListener("click", () => copyText(planURL(), $("od-invite-copy")));
  $("od-invite-url").addEventListener("focus", () => $("od-invite-url").select());
  $("od-invite-slack").addEventListener("click", () => {
    const place = orderPlace()?.name || "the restaurant";
    const closes = toDate(session.closesAt);
    const text = `*${session.title || "Lunch order"}* · ${place}${closes ? ` · order by ${meetTimeLabel(closes)}` : ""}\nAdd what you want (no app needed): ${planURL()}`;
    copyText(text, $("od-invite-slack"), "Copied. Paste it in Slack");
  });
  $("od-invite-share").addEventListener("click", () => {
    navigator.share({ title: session.title || "Lunch order", text: "Add what you want:", url: planURL() }).catch(() => {});
  });
  $("od-copy-list").addEventListener("click", () => copyText(orderListText(), $("od-copy-list")));
  $("od-nudge").addEventListener("click", () => {
    const closes = toDate(session.closesAt);
    const text = `${joinedNames(waitingNames())}: add what you want from ${orderPlace()?.name || "the restaurant"}`
      + `${closes ? ` by ${meetTimeLabel(closes)}` : ""}!\n${planURL()}`;
    copyText(text, $("od-nudge"));
  });
  $("od-reopen").addEventListener("click", () => orgAct(() => updateDoc(sessionRef, { "order.stage": "collecting", "order.totalCents": deleteField() })));
  $("od-covered").addEventListener("click", () => orgAct(() => updateDoc(sessionRef, { "order.covered": orderInfo().covered !== true })));
  $("od-end-open").addEventListener("click", () => { orgPanel = orgPanel === "end" ? null : "end"; render(); });
  $("od-end-no").addEventListener("click", () => { orgPanel = null; render(); });
  $("od-end-yes").addEventListener("click", () => orgAct(async () => {
    endingNow = true;
    for (const o of allOrders) await deleteDoc(doc(sessionRef, "orders", o.id));
    for (const m of members.filter((m) => m.id !== uid)) await deleteDoc(doc(sessionRef, "members", m.id));
    await deleteDoc(doc(sessionRef, "members", uid)).catch(() => {});
    if (session.joinCode) await deleteDoc(doc(db, "joinCodes", session.joinCode)).catch(() => {});
    await deleteDoc(sessionRef);
  }));
  $("od-place-open").addEventListener("click", () => { orgPanel = "place"; render(); });
  $("od-place-no").addEventListener("click", () => { orgPanel = null; render(); });
  $("od-place-yes").addEventListener("click", () => orgAct(() => updateDoc(sessionRef, { "order.stage": "placed" }), () => { orgPanel = null; }));
  $("od-arrived-open").addEventListener("click", () => { orgPanel = "arrived"; render(); $("od-arrived-note").focus(); });
  $("od-arrived-no").addEventListener("click", () => { orgPanel = null; render(); });
  $("od-arrived").addEventListener("submit", (event) => {
    event.preventDefault();
    const note = $("od-arrived-note").value.trim().slice(0, 80);
    orgAct(() => updateDoc(sessionRef, { "order.stage": "arrived", "order.arrivedNote": note || deleteField() }),
      () => { orgPanel = null; $("od-arrived-note").value = ""; });
  });
  $("od-receipt-open").addEventListener("click", openReceipt);
  $("od-change-receipt").addEventListener("click", openReceipt);
  $("od-receipt-close").addEventListener("click", () => { orgPanel = null; rc = null; render(); });
  $("od-rc-photo").addEventListener("change", () => {
    const file = $("od-rc-photo").files?.[0];
    $("od-rc-photo").value = "";
    if (file) readReceiptPhoto(file);
  });
  $("od-rc-read").addEventListener("click", () => {
    const parsed = OC.parseReceipt($("od-rc-paste").value);
    if (!parsed.lines.length) { $("od-rc-status").textContent = "Couldn’t find any items with prices in that. Check it, or type it in."; return; }
    startReceipt(parsed);
  });
  $("od-rc-blank").addEventListener("click", () => startReceipt(OC.receipt()));
  $("od-rc-over").addEventListener("click", () => { rc = null; $("od-rc-paste").value = ""; render(); });
  $("od-rc-add").addEventListener("click", () => {
    rc.lines.push(OC.line("Item", 0));
    rc.owners.push(null);
    render();
    const inputs = $("od-rc-lines").querySelectorAll(".od-rc-line input:first-child");
    inputs[inputs.length - 1]?.select();
  });
  for (const [id, key] of [["od-rc-tax", "tax"], ["od-rc-fees", "fees"], ["od-rc-tip", "tip"], ["od-rc-discount", "discount"], ["od-rc-total", "total"]]) {
    $(id).addEventListener("input", () => {
      const v = $(id).value.trim();
      const cents = v ? OC.parseMoney(v) : null;
      if (key === "total") rc.total = cents === null ? null : Math.abs(cents);
      else rc[key] = cents === null ? 0 : Math.abs(cents);
      $(id).style.borderColor = v && cents === null ? "var(--danger)" : "";
      rcRefresh();
    });
  }
  $("od-rc-even").addEventListener("change", () => { rc.even = $("od-rc-even").value === "even"; rcRefresh(); });
  $("od-rc-send").addEventListener("click", sendTotals);
}

function orderError(message) {
  $("od-error").hidden = !message;
  $("od-error").textContent = message || "";
}

function wireOrder() {
  if (orderWired) return;
  orderWired = true;
  wireOrganizer();
  // "Closes in 12 min" keeps counting, and the form goes when time's up.
  setInterval(() => { if (isOrder() && orderStage() === "collecting" && !document.hidden) render(); }, 30000);
  $("od-form").addEventListener("submit", (event) => {
    event.preventDefault();
    const text = $("od-text").value.trim().slice(0, ORDER_MAX_TEXT);
    const priceText = $("od-price").value.trim();
    const note = $("od-note").value.trim().slice(0, ORDER_MAX_NOTE);
    if (!text) return orderError("Say what you’d like first.");
    const price = priceText ? parseMoney(priceText) : null;
    if (priceText && (price === null || price < 0 || price > 100000)) return orderError("Use a price like 12.50");
    orderError("");
    const save = () => saveOrder(text, price, note);
    if (myName()) save();
    else { pendingOrder = save; render(); $("name-input")?.focus(); }
  });
  $("od-cancel").addEventListener("click", () => { orderEditing = false; orderError(""); render(); });
  $("od-edit").addEventListener("click", () => {
    if (!myOrder) return;
    orderEditing = true;
    $("od-text").value = myOrder.text || "";
    $("od-price").value = typeof myOrder.priceCents === "number" ? (myOrder.priceCents / 100).toFixed(2) : "";
    $("od-note").value = myOrder.note || "";
    render();
    $("od-text").focus();
  });
  $("od-remove").addEventListener("click", async () => {
    if (!confirm("Take your order back?")) return;
    orderBusy = true; render();
    try {
      const batch = writeBatch(db);
      batch.delete(doc(sessionRef, "orders", uid));
      batch.update(sessionRef, { [`order.ordered.${uid}`]: deleteField() });
      await batch.commit();
    } catch { alert("Couldn’t take it back. Orders may have closed."); }
    finally { orderBusy = false; render(); }
  });
  $("od-paid").addEventListener("click", async () => {
    if (!myOrder) return;
    const paid = myOrder.paid !== true;
    orderBusy = true; render();
    try {
      await updateDoc(doc(sessionRef, "orders", uid), {
        paid, paidAt: paid ? serverTimestamp() : deleteField(), paidBy: paid ? uid : deleteField(),
      });
    } catch { alert("Couldn’t save that. Check your connection and try again."); }
    finally { orderBusy = false; render(); }
  });
  $("od-change-name").addEventListener("click", () => {
    store.remove(NAME_KEY);
    store.remove(sessionNameKey());
    askingOrderName = true;
    $("name-input").value = "";
    render();
    $("name-input").focus();
  });
}

async function saveOrder(text, price, note) {
  if (!takesOrders()) { orderError("Orders are closed. Ask the organizer if it’s not too late."); return; }
  orderBusy = true;
  render();
  try {
    await ensureJoined();
    const name = (myName() || "Someone").slice(0, 40);
    const ref = doc(sessionRef, "orders", uid);
    const batch = writeBatch(db);
    if (myOrder) {
      batch.update(ref, {
        name, text, updatedAt: serverTimestamp(),
        priceCents: price === null ? deleteField() : price,
        note: note ? note : deleteField(),
      });
    } else {
      const data = { name, text, updatedAt: serverTimestamp() };
      if (price !== null) data.priceCents = price;
      if (note) data.note = note;
      batch.set(ref, data);
    }
    batch.update(sessionRef, { [`order.ordered.${uid}`]: true });
    await batch.commit();
    orderEditing = false;
    $("od-text").value = ""; $("od-price").value = ""; $("od-note").value = "";
  } catch {
    orderError(takesOrders() ? "Couldn’t save your order. Check your connection and try again."
      : "Orders are closed. Ask the organizer if it’s not too late.");
  } finally {
    orderBusy = false;
    render();
  }
}

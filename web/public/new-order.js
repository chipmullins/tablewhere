// Tablewhere: Order together (https://<host>/order). Writes the same Firestore
// data as the app's "Order together" create screen (GroupService.createOrder),
// then opens the order page (/v/<id>) where the organizer runs it.
import { initializeApp } from "https://www.gstatic.com/firebasejs/10.12.2/firebase-app.js";
import { getAuth, signInAnonymously } from "https://www.gstatic.com/firebasejs/10.12.2/firebase-auth.js";
import { getFirestore, doc, getDoc, setDoc, serverTimestamp, increment } from "https://www.gstatic.com/firebasejs/10.12.2/firebase-firestore.js";
import { inputDate, inputTime } from "./meet-label.js?v=1";
import { guessCuisine } from "./food-filters.js?v=48";
import { cleanHandle } from "./order-core.js?v=2";

const $ = (id) => document.getElementById(id);
const CODE_ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789";

const store = {
  get(k) { try { return localStorage.getItem(k); } catch { return null; } },
  set(k, v) { try { localStorage.setItem(k, v); } catch { /* private mode */ } },
};

const clean = (text, max = 60) => String(text || "").replace(/\s+/g, " ").trim().slice(0, max);

function randomId(length = 20) {
  const chars = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789";
  const bytes = crypto.getRandomValues(new Uint8Array(length));
  return [...bytes].map((b) => chars[b % chars.length]).join("");
}
function randomCode() {
  const bytes = crypto.getRandomValues(new Uint8Array(6));
  return [...bytes].map((b) => CODE_ALPHABET[b % CODE_ALPHABET.length]).join("");
}

// Same place ID the app makes (Place.makeID): name + coordinates rounded to 4
// places, written the way Swift prints a Double.
function swiftDouble(x) {
  if (Object.is(x, -0)) return "-0.0";
  return Number.isInteger(x) ? x.toFixed(1) : String(x);
}
const roundAway = (x) => Math.sign(x) * Math.round(Math.abs(x));
function makeID(name, lat, lon) {
  return `${name.toLowerCase()}|${swiftDouble(roundAway(lat * 10000) / 10000)}|${swiftDouble(roundAway(lon * 10000) / 10000)}`;
}

// MARK: Finding the restaurant (MapKit JS, like "Suggest a place")

let chosen = null;        // { name, category, latitude, longitude, address?, phone?, url? }
let mapkitToken = null;
try {
  const tokens = await import("./mapkit-token.js");
  mapkitToken = tokens.mapkitTokens?.[location.origin] ?? tokens.mapkitToken ?? null;
} catch { /* no token: search says so */ }

let mapkitReady = null;
function loadMapKit() {
  if (mapkitReady) return mapkitReady;
  mapkitReady = new Promise((resolve, reject) => {
    if (!mapkitToken) { reject(new Error("No MapKit token")); return; }
    window.__orderMapKitLoaded = () => {
      try {
        mapkit.init({ authorizationCallback: (done) => done(mapkitToken) });
        resolve(window.mapkit);
      } catch (e) { reject(e); }
    };
    const script = document.createElement("script");
    script.src = "https://cdn.apple-mapkit.com/mk/5.x.x/mapkit.core.js";
    script.crossOrigin = "anonymous";
    script.async = true;
    script.dataset.callback = "__orderMapKitLoaded";
    script.dataset.libraries = "services";
    script.onerror = () => { mapkitReady = null; reject(new Error("MapKit JS failed to load")); };
    document.head.append(script);
  });
  return mapkitReady;
}

/** Where you are, if you allow it (searches nearby first). Asked once, only when you search. */
let here;
function whereAmI() {
  if (here !== undefined) return Promise.resolve(here);
  return new Promise((resolve) => {
    if (!navigator.geolocation) { here = null; resolve(null); return; }
    navigator.geolocation.getCurrentPosition(
      (p) => { here = { lat: p.coords.latitude, lon: p.coords.longitude }; resolve(here); },
      () => { here = null; resolve(null); },
      { timeout: 6000, maximumAge: 10 * 60 * 1000 });
  });
}

function status(text) { $("no-search-status").textContent = text || ""; }

function categoryOf(p) {
  switch (p.pointOfInterestCategory) {
    case "Nightlife": return "Bar";
    case "Cafe": return "Café";
    case "Bakery": return "Bakery";
    case "Brewery": return "Brewery";
    case "Winery": return "Winery";
    default: return guessCuisine(p.name || "") || "Restaurant";
  }
}

let searchSeq = 0;
async function search() {
  const query = clean($("no-search").value, 80);
  const seq = ++searchSeq;
  $("no-results").replaceChildren();
  if (query.length < 2) { status("Type the restaurant’s name."); return; }
  status("Searching…");
  let mk;
  try { mk = await loadMapKit(); } catch {
    status(navigator.onLine === false ? "You’re offline. Check your connection." : "Search isn’t available right now. Try again in a minute.");
    return;
  }
  const at = await whereAmI();
  const options = { includeAddresses: false, includeQueries: false, includePointsOfInterest: true };
  let region = null;
  if (at) {
    const span = new mk.CoordinateSpan(0.44, 0.44 / Math.max(0.2, Math.cos(at.lat * Math.PI / 180)));
    region = new mk.CoordinateRegion(new mk.Coordinate(at.lat, at.lon), span);
    options.region = region;
  }
  const places = await new Promise((resolve) => {
    try {
      new mk.Search(options).search(query, (error, data) => resolve(error ? null : (data?.places || [])), region ? { region } : undefined);
    } catch { resolve(null); }
  });
  if (seq !== searchSeq) return;
  if (places === null) { status("Couldn’t search right now. Try again."); return; }
  const found = places.filter((p) => p?.name && p.coordinate && Number.isFinite(p.coordinate.latitude)).slice(0, 6);
  if (!found.length) {
    status(at ? "Nothing by that name nearby. Try adding the city." : "Nothing by that name. Try adding the city, like “Pepper’s Lexington”.");
    return;
  }
  status(found.length === 1 ? "" : "Pick the right one:");
  for (const p of found) {
    const b = document.createElement("button");
    b.type = "button";
    b.className = "no-result";
    const name = document.createElement("span");
    name.textContent = p.name;
    const sub = document.createElement("span");
    sub.className = "muted";
    sub.textContent = [categoryOf(p), p.formattedAddress].filter(Boolean).join(" · ");
    b.append(name, sub);
    b.addEventListener("click", () => choose(p));
    $("no-results").append(b);
  }
}

function choose(p) {
  const place = { name: clean(p.name, 80), category: categoryOf(p), latitude: p.coordinate.latitude, longitude: p.coordinate.longitude };
  if (p.formattedAddress) place.address = String(p.formattedAddress).slice(0, 200);
  if (p.telephone) place.phone = String(p.telephone).slice(0, 40);
  const url = Array.isArray(p.urls) ? p.urls[0] : p.url;
  if (typeof url === "string" && /^https?:\/\//i.test(url)) place.url = url.slice(0, 300);
  chosen = place;
  drawChosen();
}

function drawChosen() {
  $("no-chosen").hidden = !chosen;
  $("no-results").replaceChildren();
  $("no-search").closest(".pl-extra-row").hidden = !!chosen;
  if (chosen) {
    $("no-chosen-name").textContent = chosen.name;
    $("no-chosen-sub").textContent = [chosen.category, chosen.address].filter(Boolean).join(" · ");
    status("");
  }
}

// MARK: The form

let kind = "pickup";
let covered = false;

function pressSeg(attr, value) {
  for (const b of document.querySelectorAll(`[data-${attr}]`)) b.setAttribute("aria-pressed", String(b.dataset[attr] === value));
}
for (const b of document.querySelectorAll("[data-kind]")) b.addEventListener("click", () => { kind = b.dataset.kind; pressSeg("kind", kind); });
for (const b of document.querySelectorAll("[data-covered]")) {
  b.addEventListener("click", () => {
    covered = b.dataset.covered === "true";
    pressSeg("covered", String(covered));
    $("no-handles").hidden = covered;
    $("no-pay-hint").textContent = covered
      ? "Nobody pays anyone back, like when the company’s buying. You can change this later."
      : "Everyone pays back their share once you add the receipt. You can change this later.";
  });
}
$("no-has-by").addEventListener("change", () => { $("no-by-row").hidden = !$("no-has-by").checked; });

function showError(text) {
  $("no-error").textContent = text;
  $("no-error").hidden = !text;
}

// MARK: Creating it

let db = null;
let auth = null;

async function connect() {
  if (db) return;
  const { firebaseConfig } = await import("./firebase-config.js");
  const app = initializeApp(firebaseConfig);
  auth = getAuth(app);
  db = getFirestore(app);
  await auth.authStateReady?.();
  if (!auth.currentUser) await signInAnonymously(auth);
}

async function unusedCode() {
  for (let i = 0; i < 6; i++) {
    const code = randomCode();
    const taken = await getDoc(doc(db, "joinCodes", code));
    if (!taken.exists()) return code;
  }
  throw new Error("No free join code");
}

async function create(event) {
  event.preventDefault();
  showError("");
  const name = clean($("no-name").value, 30);
  const title = clean($("no-title").value) || "Lunch order";
  if (!name) { showError("Add your first name, so people know who’s ordering."); $("no-name").focus(); return; }
  if (!chosen) { showError("Pick the restaurant first."); $("no-search").focus(); return; }
  let closesAt = null;
  if ($("no-has-by").checked) {
    closesAt = new Date(`${$("no-date").value}T${$("no-time").value || "12:00"}`);
    if (Number.isNaN(closesAt.getTime())) { showError("Pick when orders close, or turn that off."); $("no-time").focus(); return; }
    if (closesAt.getTime() < Date.now() + 60 * 1000) { showError("That time has already passed. Pick a later one."); $("no-time").focus(); return; }
  }
  const venmoRaw = $("no-venmo").value.trim(), cashRaw = $("no-cash").value.trim();
  const venmo = covered ? null : cleanHandle(venmoRaw, "@");
  const cashApp = covered ? null : cleanHandle(cashRaw, "$");
  if (!covered && ((venmoRaw && !venmo) || (cashRaw && !cashApp))) {
    showError("Check that username: it has characters Venmo and Cash App don’t allow.");
    (venmoRaw && !venmo ? $("no-venmo") : $("no-cash")).focus();
    return;
  }

  const button = $("no-create");
  button.disabled = true;
  button.textContent = "Starting…";
  try {
    await connect();
    const uid = auth.currentUser.uid;
    const id = randomId();
    const code = await unusedCode();
    const note = String($("no-note").value || "").trim().slice(0, 200);
    const option = {
      id: makeID(chosen.name, chosen.latitude, chosen.longitude), name: chosen.name, category: chosen.category,
      latitude: chosen.latitude, longitude: chosen.longitude, addedBy: name, addedByID: uid,
    };
    if (chosen.address) option.address = chosen.address;
    if (chosen.phone) option.phoneNumber = chosen.phone;
    if (chosen.url) option.websiteURL = chosen.url;
    const order = { stage: "collecting", kind, ordered: {}, splitEvenly: false, covered };
    if (venmo) order.venmo = venmo;
    if (cashApp) order.cashApp = cashApp;
    const session = {
      id, title, joinCode: code, createdBy: uid, createdByName: name, createdAt: new Date(),
      mode: "order", status: "open", options: [option], order,
    };
    if (closesAt) session.closesAt = closesAt;
    if (note) session.note = note;
    await setDoc(doc(db, "sessions", id), session);
    await setDoc(doc(db, "joinCodes", code), { sessionId: id, createdBy: uid });
    await setDoc(doc(db, "sessions", id, "members", uid), { id: uid, name, joinedAt: serverTimestamp() }, { merge: true });
    setDoc(doc(db, "stats", new Date().toISOString().slice(0, 10)), { groupsOrder: increment(1) }, { merge: true }).catch(() => {});
    store.set("forkroad.name", name);
    store.set(`forkroad.name.${id}`, name);
    if (venmoRaw) store.set("tablewhere.orderVenmo", venmoRaw);
    if (cashRaw) store.set("tablewhere.orderCashApp", cashRaw);
    location.href = `/v/${id}?new=1`;
  } catch (error) {
    console.error(error);
    showError("Couldn’t start it. Check your connection and try again.");
    button.disabled = false;
    button.textContent = "Start the order";
  }
}

const soon = new Date(Date.now() + 45 * 60 * 1000);
$("no-date").value = inputDate(soon);
$("no-date").min = inputDate(new Date());
$("no-time").value = inputTime(soon);
$("no-name").value = store.get("forkroad.name") || "";
$("no-venmo").value = store.get("tablewhere.orderVenmo") || "";
$("no-cash").value = store.get("tablewhere.orderCashApp") || "";
$("no-search-go").addEventListener("click", search);
$("no-search").addEventListener("keydown", (event) => {
  if (event.key === "Enter") { event.preventDefault(); search(); }
});
$("no-change").addEventListener("click", () => { chosen = null; drawChosen(); $("no-search").focus(); });
$("no-form").addEventListener("submit", create);
drawChosen();

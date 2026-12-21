// Tablewhere: Plan a potluck (https://<host>/potluck).
// Writes the same Firestore data as the app's "Potluck" create screen, then
// opens the potluck page (/v/<id>) where the host manages it.
import { initializeApp } from "https://www.gstatic.com/firebasejs/10.12.2/firebase-app.js";
import { getAuth, signInAnonymously } from "https://www.gstatic.com/firebasejs/10.12.2/firebase-auth.js";
import { getFirestore, doc, getDoc, setDoc, serverTimestamp, increment } from "https://www.gstatic.com/firebasejs/10.12.2/firebase-firestore.js";
import { meetTimeLabel, inputDate } from "./meet-label.js?v=1";

const $ = (id) => document.getElementById(id);
const MAX_ITEMS = 40;
const MAX_SPOTS = 20;
const CODE_ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789";
const SUGGESTIONS = ["Main dish", "Sides", "Salad", "Desserts", "Drinks", "Bread", "Plates & cups", "Napkins & utensils", "Ice"];

const store = {
  get(k) { try { return localStorage.getItem(k); } catch { return null; } },
  set(k, v) { try { localStorage.setItem(k, v); } catch { /* private mode */ } },
};

/** The list so far: [{ name, spots }]. */
const list = [];

export const clean = (text) => String(text || "").replace(/\s+/g, " ").trim().slice(0, 60);
const key = (name) => clean(name).toLowerCase().replace(/[^a-z0-9]/g, "");

function randomId(length = 20) {
  const chars = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789";
  const bytes = crypto.getRandomValues(new Uint8Array(length));
  return [...bytes].map((b) => chars[b % chars.length]).join("");
}
function randomCode() {
  const bytes = crypto.getRandomValues(new Uint8Array(6));
  return [...bytes].map((b) => CODE_ALPHABET[b % CODE_ALPHABET.length]).join("");
}

// MARK: The form

function drawList() {
  const box = $("np-items");
  box.replaceChildren();
  list.forEach((item, index) => {
    const row = document.createElement("div");
    row.className = "np-item";
    const name = document.createElement("span");
    name.className = "np-item-name";
    name.textContent = item.name;
    const spots = document.createElement("select");
    spots.className = "np-spots" + (item.spots > 1 ? " on" : "");
    spots.setAttribute("aria-label", `How many people bring ${item.name}`);
    for (let n = 1; n <= MAX_SPOTS; n++) {
      const o = document.createElement("option");
      o.value = String(n);
      o.textContent = `×${n}`;
      if (n === item.spots) o.selected = true;
      spots.append(o);
    }
    spots.addEventListener("change", () => { item.spots = Number(spots.value); drawList(); });
    const remove = document.createElement("button");
    remove.type = "button";
    remove.className = "np-remove";
    remove.setAttribute("aria-label", `Remove ${item.name}`);
    remove.textContent = "×";
    remove.addEventListener("click", () => { list.splice(index, 1); drawList(); });
    row.append(name, spots, remove);
    box.append(row);
  });
  // Suggestions not on the list yet.
  const chips = $("np-chips");
  chips.replaceChildren();
  for (const s of SUGGESTIONS.filter((s) => !list.some((i) => key(i.name) === key(s))).slice(0, 6)) {
    const chip = document.createElement("button");
    chip.type = "button";
    chip.className = "chip";
    chip.textContent = `+ ${s}`;
    chip.addEventListener("click", () => addItem(s));
    chips.append(chip);
  }
  // No list: guests always add their own (otherwise nobody could bring anything).
  const open = list.length === 0;
  $("np-extras").disabled = open;
  if (open) $("np-extras").checked = true;
  $("np-extras-sub").textContent = open
    ? "With no list, everyone says what they’re bringing."
    : "Like “I’m bringing deviled eggs”. These show apart from your list.";
}

function addItem(text) {
  const name = clean(text);
  $("np-item").value = "";
  if (!name || list.length >= MAX_ITEMS || list.some((i) => key(i.name) === key(name))) { drawList(); return; }
  list.push({ name, spots: 1 });
  drawList();
}

function showError(text) {
  $("np-error").textContent = text;
  $("np-error").hidden = !text;
}

function defaultDate() {
  const d = new Date();
  d.setDate(d.getDate() + 7);
  return inputDate(d);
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
  addItem($("np-item").value);   // typed but not added yet still counts
  const name = clean($("np-name").value).slice(0, 30);
  const title = clean($("np-title").value);
  const when = new Date(`${$("np-date").value}T${$("np-time").value || "12:00"}`);
  if (!name) { showError("Add your first name, so people know who’s organizing."); $("np-name").focus(); return; }
  if (!title) { showError("Give it a name, like “Team holiday potluck”."); $("np-title").focus(); return; }
  if (Number.isNaN(when.getTime())) { showError("Pick a date and time."); $("np-date").focus(); return; }
  if (when.getTime() < Date.now()) { showError("That time has already passed. Pick a time in the future."); $("np-date").focus(); return; }

  const button = $("np-create");
  button.disabled = true;
  button.textContent = "Creating…";
  try {
    await connect();
    const uid = auth.currentUser.uid;
    const id = randomId();
    const code = await unusedCode();
    const address = clean($("np-address").value).slice(0, 200);
    const note = String($("np-note").value || "").trim().slice(0, 200);
    const session = {
      id, title, joinCode: code, createdBy: uid, createdByName: name, createdAt: new Date(),
      mode: "potluck", status: "open", options: [], meetTime: when, meetTimeLabel: meetTimeLabel(when),
      hosts: [], address, allowsExtras: list.length === 0 || $("np-extras").checked,
    };
    if (note) session.note = note;
    await setDoc(doc(db, "sessions", id), session);
    await setDoc(doc(db, "joinCodes", code), { sessionId: id, createdBy: uid });
    await setDoc(doc(db, "sessions", id, "members", uid), { id: uid, name, joinedAt: serverTimestamp() }, { merge: true });
    const start = Date.now();
    for (const [index, item] of list.entries()) {
      const itemId = randomId();
      const data = {
        id: itemId, name: item.name, addedBy: name, addedByID: uid, status: "needed", extra: false,
        createdAt: new Date(start + index),
      };
      if (item.spots > 1) data.spots = item.spots;
      await setDoc(doc(db, "sessions", id, "items", itemId), data);
    }
    setDoc(doc(db, "stats", new Date().toISOString().slice(0, 10)), { groupsPotluck: increment(1) }, { merge: true }).catch(() => {});
    store.set("forkroad.name", name);
    store.set(`forkroad.name.${id}`, name);
    location.href = `/v/${id}?new=1`;
  } catch (error) {
    console.error(error);
    showError("Couldn’t create it. Check your connection and try again.");
    button.disabled = false;
    button.textContent = "Create potluck";
  }
}

$("np-date").value = defaultDate();
$("np-date").min = inputDate(new Date());
$("np-name").value = store.get("forkroad.name") || "";
$("np-item-add").addEventListener("click", () => { addItem($("np-item").value); $("np-item").focus(); });
$("np-item").addEventListener("keydown", (event) => {
  if (event.key === "Enter") { event.preventDefault(); addItem($("np-item").value); }
});
$("np-form").addEventListener("submit", create);
drawList();

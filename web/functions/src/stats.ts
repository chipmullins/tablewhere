/**
 * Server-side counts for the stats page: the same anonymous daily totals the
 * apps write (stats/{yyyy-mm-dd}, UTC), for things only the server sees.
 * Counted here, they include every app version, with no app update needed.
 */
import { FieldValue, getFirestore } from "firebase-admin/firestore";
import { logger } from "firebase-functions/v2";

export type ServerStat = "countdownsStarted" | "everyoneHere" | "plansWithTime" | "mapsTokens";

export async function bumpStat(field: ServerStat): Promise<void> {
  const day = new Date().toISOString().slice(0, 10);
  try {
    await getFirestore().collection("stats").doc(day).set({ [field]: FieldValue.increment(1) }, { merge: true });
  } catch (err) {
    logger.warn("bumpStat failed", { field, err: String(err) });
  }
}

// MARK: - Group funnel (1.5)

const MODES = ["vote", "spin", "plan", "potluck", "order"] as const;

/** Per mode: started, with friends (2+ people), decided, with a time. */
type Funnel = { started: number; withFriends: number; decided: number; timed: number; people: number };

/**
 * Rolls up the groups started on one UTC day into statsGroups/{day}: how far
 * each kind of plan got, which group filters were on, and how group orders
 * went. Counts only (no titles, places, names or IDs), recomputed from the
 * sessions themselves, so it's right for every app version. Admin-only.
 */
export async function rollUpGroups(day: string): Promise<void> {
  const db = getFirestore();
  const start = new Date(`${day}T00:00:00Z`);
  const end = new Date(start.getTime() + 24 * 60 * 60 * 1000);
  const snap = await db.collection("sessions")
    .where("createdAt", ">=", start)
    .where("createdAt", "<", end)
    .get();
  const funnel: Record<string, Funnel> = {};
  for (const m of MODES) funnel[m] = { started: 0, withFriends: 0, decided: 0, timed: 0, people: 0 };
  const filters = { noFastFood: 0, noCoffeeSweets: 0, localOnly: 0, bars: 0, maxMiles: 0, any: 0 };
  const orders = { groups: 0, orders: 0, placed: 0, receipts: 0, arrived: 0, shares: 0, paid: 0, totalCents: 0 };

  for (const doc of snap.docs) {
    const s = doc.data();
    const mode = MODES.includes(s.mode) ? s.mode as typeof MODES[number] : "vote";
    const f = funnel[mode];
    f.started++;
    const members = (await doc.ref.collection("members").count().get()).data().count;
    f.people += members;
    if (members >= 2) f.withFriends++;
    const order = s.order && typeof s.order === "object" ? s.order : {};
    const decided = mode === "potluck"
      ? (await doc.ref.collection("items").where("claimedByID", "!=", null).limit(1).get()).size > 0
      : mode === "order" ? order.stage === "placed" || order.stage === "arrived"
        : s.status === "decided";
    if (decided) f.decided++;
    if (s.meetTime) f.timed++;

    const g = s.groupFilters && typeof s.groupFilters === "object" ? s.groupFilters : null;
    if (g) {
      let on = false;
      for (const key of ["noFastFood", "noCoffeeSweets", "localOnly", "bars"] as const) {
        if (g[key] === true) { filters[key]++; on = true; }
      }
      if (typeof g.maxMiles === "number") { filters.maxMiles++; on = true; }
      if (on) filters.any++;
    }

    if (mode === "order") {
      orders.groups++;
      const docs = (await doc.ref.collection("orders").get()).docs.map((d) => d.data());
      orders.orders += docs.length;
      if (order.stage === "placed" || order.stage === "arrived") orders.placed++;
      if (order.stage === "arrived") orders.arrived++;
      if (typeof order.totalCents === "number") {
        orders.receipts++;
        orders.totalCents += order.totalCents;
        const owed = docs.filter((o) => typeof o.shareCents === "number" && o.shareCents > 0);
        orders.shares += owed.length;
        orders.paid += owed.filter((o) => o.paid === true).length;
      }
    }
  }
  await db.collection("statsGroups").doc(day).set({ funnel, filters, orders, updatedAt: FieldValue.serverTimestamp() });
}

/** Today and yesterday (UTC), so late joins and decisions land on the day the group started. */
export async function rollUpRecentGroups(): Promise<void> {
  const now = Date.now();
  for (const ms of [now, now - 24 * 60 * 60 * 1000]) {
    const day = new Date(ms).toISOString().slice(0, 10);
    try { await rollUpGroups(day); } catch (err) { logger.warn("rollUpGroups failed", { day, err: String(err) }); }
  }
}

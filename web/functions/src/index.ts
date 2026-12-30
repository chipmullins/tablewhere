/**
 * Tablewhere push notifications for group picks.
 *
 * Firestore layout (see web/firestore.rules and Shared/Group/GroupService.swift):
 *   sessions/{sessionId}                 the session (title, createdBy, status, options, winnerID, meetTime, meetTimeLabel)
 *   sessions/{sessionId}/members/{uid}   { id, name, joinedAt, fcmToken? }
 *   sessions/{sessionId}/votes/{uid}     { voterID, voterName, optionID, votedAt }
 *   sessions/{sessionId}/rsvps/{uid}     { userID, name, going, guests, answeredAt }  ("I'll pick" plans)
 *   sessions/{sessionId}/devices/{uid}   Lock Screen countdown settings + ActivityKit tokens (1.1, private)
 *   sessions/{sessionId}/eta/{uid}       "On my way": { name, eta, etaLabel, status, lateMinutes, lateNote } (1.1)
 *   sessions/{sessionId}/items/{itemId}  Potluck dishes: { name, addedBy(ID), claimedBy(ID), status, reason, extra,
 *                                        spots (a category: "Desserts × 3"), spotOf (someone's spot in one), tbd }
 *   sessions/{sessionId}/orders/{uid}    Order together (1.5, private to them and the organizer):
 *                                        { name, text, priceCents?, note?, lines?, itemsCents?, shareCents?, paid, paidBy? }
 *
 * Every handler catches its own errors: a failed push is logged, never retried or thrown.
 */
import { initializeApp } from "firebase-admin/app";
import { FieldValue, getFirestore, type DocumentData, type DocumentSnapshot } from "firebase-admin/firestore";
import { getMessaging, type MulticastMessage } from "firebase-admin/messaging";
import { logger, setGlobalOptions } from "firebase-functions/v2";
import { onDocumentCreated, onDocumentDeleted, onDocumentUpdated, onDocumentWritten } from "firebase-functions/v2/firestore";
import { bumpStat, rollUpRecentGroups } from "./stats";
export { personalLink, useLink, mergeMembers } from "./identity";
import { onSchedule } from "firebase-functions/v2/scheduler";
import { Timestamp } from "firebase-admin/firestore";
import { APNS_KEY_ID, APNS_KEY_P8 } from "./apns";
export { mapsToken } from "./mapsToken";
import { arrivals, deleteArrivals, endAllNow, endFor, everyoneHere, expectedPeople, liveActivityTick, meetTimeChanged, planDeleted,
  updateAll } from "./liveActivities";

/** Functions that send Live Activity pushes need the APNs key. */
const apnsSecrets = [APNS_KEY_P8, APNS_KEY_ID];

setGlobalOptions({ region: "us-central1", maxInstances: 10 });

initializeApp();
const db = getFirestore();

/** FCM accepts at most 500 tokens per multicast. */
const MULTICAST_LIMIT = 500;
/** Most places a group can hold (GroupSession.maxOptions in the app). */
const MAX_OPTIONS = 12;

/** Error codes meaning the token will never work again. */
const DEAD_TOKEN_CODES = new Set([
  "messaging/registration-token-not-registered",
  "messaging/invalid-registration-token",
  "messaging/invalid-argument",
]);

// MARK: - Data helpers

interface Recipient {
  uid: string;
  token: string;
}

interface SessionOption {
  id?: string;
  name?: string;
  addedBy?: string;
  addedByID?: string;
}

function optionsOf(session: DocumentData): SessionOption[] {
  const options: unknown = session.options;
  return Array.isArray(options) ? (options as SessionOption[]).filter((o) => o && typeof o.id === "string") : [];
}

function str(value: unknown): string | undefined {
  return typeof value === "string" && value.trim() !== "" ? value : undefined;
}

function optionName(session: DocumentData, optionID: unknown): string | undefined {
  if (typeof optionID !== "string") return undefined;
  const options: unknown = session.options;
  if (!Array.isArray(options)) return undefined;
  const match = (options as SessionOption[]).find((o) => o && o.id === optionID);
  return str(match?.name);
}

function sessionTitle(session: DocumentData): string {
  return str(session.title) ?? "Tablewhere";
}

/** Members with a push token, optionally limited to some uids or excluding some. */
async function recipients(
  sessionId: string,
  filter: { only?: string[]; except?: string[] },
): Promise<Recipient[]> {
  const membersRef = db.collection("sessions").doc(sessionId).collection("members");
  let docs: DocumentSnapshot[];
  if (filter.only) {
    if (filter.only.length === 0) return [];
    docs = await Promise.all(filter.only.map((uid) => membersRef.doc(uid).get()));
  } else {
    docs = (await membersRef.get()).docs;
  }
  const except = new Set(filter.except ?? []);
  const seen = new Set<string>();
  const out: Recipient[] = [];
  for (const doc of docs) {
    if (!doc.exists || except.has(doc.id)) continue;
    const token = str(doc.get("fcmToken"));
    if (!token || seen.has(token)) continue;
    seen.add(token);
    out.push({ uid: doc.id, token });
  }
  return out;
}

// MARK: - Sending

interface SendOptions {
  /** Same key = the new push replaces the last one (apns-collapse-id). */
  collapse?: string;
  /** No sound or screen wake (iOS passive interruption level). */
  quiet?: boolean;
}

async function send(
  sessionId: string,
  to: Recipient[],
  title: string,
  body: string,
  opts: SendOptions = {},
): Promise<void> {
  if (to.length === 0) return;
  // Running updates (picks added, RSVPs) replace the previous one on the
  // lock screen instead of piling up, and arrive quietly (no sound or screen
  // wake). Milestones ("Everyone's in", "It's decided!") stay normal.
  const aps: Record<string, unknown> = { "thread-id": `session-${sessionId}` };
  if (opts.quiet) aps["interruption-level"] = "passive";
  else aps.sound = "default";
  for (let i = 0; i < to.length; i += MULTICAST_LIMIT) {
    const chunk = to.slice(i, i + MULTICAST_LIMIT);
    const message: MulticastMessage = {
      tokens: chunk.map((r) => r.token),
      notification: { title, body },
      data: { sessionId },
      apns: {
        ...(opts.collapse ? { headers: { "apns-collapse-id": `${opts.collapse}-${sessionId}`.slice(0, 64) } } : {}),
        payload: { aps },
      },
    };
    try {
      const result = await getMessaging().sendEachForMulticast(message);
      const dead: Recipient[] = [];
      result.responses.forEach((res, idx) => {
        if (res.success) return;
        const code = res.error?.code ?? "unknown";
        if (DEAD_TOKEN_CODES.has(code)) {
          dead.push(chunk[idx]);
        } else {
          logger.warn("Push failed", { sessionId, uid: chunk[idx].uid, code });
        }
      });
      if (dead.length > 0) await removeTokens(sessionId, dead);
      logger.info("Push sent", {
        sessionId,
        success: result.successCount,
        failure: result.failureCount,
        removed: dead.length,
      });
    } catch (err) {
      logger.error("sendEachForMulticast threw", { sessionId, err });
    }
  }
}

/** Deletes `fcmToken` from member docs, but only if it still holds the dead token. */
async function removeTokens(sessionId: string, dead: Recipient[]): Promise<void> {
  const membersRef = db.collection("sessions").doc(sessionId).collection("members");
  await Promise.all(
    dead.map(async ({ uid, token }) => {
      try {
        await db.runTransaction(async (tx) => {
          const ref = membersRef.doc(uid);
          const snap = await tx.get(ref);
          if (snap.exists && snap.get("fcmToken") === token) {
            tx.update(ref, { fcmToken: FieldValue.delete() });
          }
        });
      } catch (err) {
        logger.warn("Could not remove dead token", { sessionId, uid, err });
      }
    }),
  );
}

// MARK: - "Everyone's in" → the session creator

/**
 * Whether everyone (besides the creator) has done their part: voted, or (in a
 * spin) added their pick. `others` is how many people that is. When the
 * creator said how many are eating (`expectedCount`, counting them, or the
 * iMessage chat's size), it waits for that many even if some haven't opened
 * the link yet; more joins than expected count too. This only decides the
 * "everyone's in" push: it never stops the creator from spinning or locking in.
 */
async function everyoneIsIn(sessionId: string, session: DocumentData): Promise<{ ready: boolean; others: number }> {
  const creator = str(session.createdBy);
  const ref = db.collection("sessions").doc(sessionId);
  const members = (await ref.collection("members").get()).docs.map((d) => d.id).filter((id) => id !== creator);
  const expected = typeof session.expectedCount === "number" && Number.isFinite(session.expectedCount)
    ? Math.max(0, Math.floor(session.expectedCount) - 1) : 0;
  const others = Math.max(members.length, expected);
  if (members.length === 0) return { ready: false, others };
  let done: Set<string>;
  // "Surprise us": the wheel is places nearby; nobody adds a pick.
  if (session.surprise === true) return { ready: false, others: members.length };
  if (session.mode === "spin") {
    // A full wheel (12 places) can't take more picks: nobody is left to wait on.
    if (optionsOf(session).length >= MAX_OPTIONS) return { ready: true, others: members.length };
    const picks = session.picksBy && typeof session.picksBy === "object" ? Object.keys(session.picksBy) : [];
    done = new Set([...picks, ...optionsOf(session).map((o) => o.addedByID ?? "")]);
  } else {
    done = new Set((await ref.collection("votes").get()).docs.map((d) => d.id));
  }
  return { ready: members.length >= expected && members.every((id) => done.has(id)), others };
}

/**
 * Claims the "everyone's in" push for this many people, once. If more people
 * join later and they're all in again, it can go out again.
 */
async function claimReady(sessionId: string, others: number): Promise<boolean> {
  const ref = db.collection("sessions").doc(sessionId);
  return db.runTransaction(async (tx) => {
    const snap = await tx.get(ref);
    if (!snap.exists || snap.get("status") !== "open") return false;
    const sentFor = snap.get("readyNotifiedFor");
    if (typeof sentFor === "number" && sentFor >= others) return false;
    tx.update(ref, { readyNotifiedFor: others });
    return true;
  });
}

/** Votes no longer push one by one: the creator hears once, when everyone has voted. */
async function notifyCreatorIfEveryoneVoted(sessionId: string, voterUid: string): Promise<void> {
  const session = (await db.collection("sessions").doc(sessionId).get()).data();
  if (!session || session.status !== "open" || session.mode === "spin") return;
  const creator = str(session.createdBy);
  if (!creator || creator === voterUid) return;

  const { ready, others } = await everyoneIsIn(sessionId, session);
  if (!ready || !(await claimReady(sessionId, others))) return;
  const to = await recipients(sessionId, { only: [creator] });
  const who = others === 1 ? "They've" : `All ${others} have`;
  await send(sessionId, to, "Everyone's voted", `${who} voted on ${sessionTitle(session)}. Tap to lock it in.`);
}

export const onVoteCreated = onDocumentCreated(
  "sessions/{sessionId}/votes/{uid}",
  async (event) => {
    try {
      const vote = event.data?.data();
      if (!vote) return;
      await notifyCreatorIfEveryoneVoted(event.params.sessionId, event.params.uid);
    } catch (err) {
      logger.error("onVoteCreated failed", { params: event.params, err });
    }
  },
);

export const onVoteUpdated = onDocumentUpdated(
  "sessions/{sessionId}/votes/{uid}",
  async (event) => {
    try {
      const before = event.data?.before.data();
      const after = event.data?.after.data();
      if (!before || !after || before.optionID === after.optionID) return;
      await notifyCreatorIfEveryoneVoted(event.params.sessionId, event.params.uid);
    } catch (err) {
      logger.error("onVoteUpdated failed", { params: event.params, err });
    }
  },
);

// MARK: - Places added → the session creator

/**
 * Someone added a place (a Group Spin pick, or a suggestion in a vote), or
 * swapped theirs. Tells the creator, so they know when the wheel's ready.
 * Places the creator added themselves are skipped.
 */
async function notifyCreatorOfNewPlaces(sessionId: string, before: DocumentData, after: DocumentData): Promise<void> {
  const creator = str(after.createdBy);
  if (!creator) return;
  const oldOptions = optionsOf(before);
  const oldIDs = new Set(oldOptions.map((o) => o.id));
  const added = optionsOf(after).filter((o) => !oldIDs.has(o.id) && o.addedByID !== creator);
  if (added.length === 0) return;

  const to = await recipients(sessionId, { only: [creator] });
  if (to.length === 0) return;

  const isSpin = after.mode === "spin";
  const total = optionsOf(after).length;
  let tally = isSpin ? `${total} on the wheel` : `${total} places in the vote`;
  // The last pick of a spin: say it's time, once.
  let title = sessionTitle(after);
  if (isSpin) {
    const { ready, others } = await everyoneIsIn(sessionId, after);
    if (ready && (await claimReady(sessionId, others))) {
      tally = "everyone's in. Time to spin!";
      title = "Everyone's in";
    }
  }
  for (const option of added) {
    const who = str(option.addedBy) ?? "Someone";
    const place = str(option.name) ?? "a place";
    // Their earlier place is gone: they changed their pick.
    const swapped = !!option.addedByID && oldOptions.some((o) =>
      o.addedByID === option.addedByID && !optionsOf(after).some((n) => n.id === o.id));
    const body = swapped
      ? `${who} changed their pick to ${place} · ${tally}`
      : isSpin
        ? `${who} added ${place} to the wheel · ${tally}`
        : `${who} suggested ${place} · ${tally}`;
    const milestone = title === "Everyone's in";
    await send(sessionId, to, title, body, { collapse: "places", quiet: !milestone });
  }
}

// MARK: - Stats: groups that became real plans

/**
 * A decided plan with a meet time counts once ("Plans with a time" on the
 * stats page), however it got there: decided then timed, timed then decided,
 * or an "I'll pick" plan created with both. `planCountedAt` keeps it to once.
 */
async function countPlan(ref: FirebaseFirestore.DocumentReference, data: DocumentData): Promise<void> {
  if (data.status !== "decided" || !(data.meetTime instanceof Timestamp) || data.planCountedAt) return;
  try {
    const claimed = await db.runTransaction(async (tx) => {
      const snap = await tx.get(ref);
      if (!snap.exists || snap.get("planCountedAt")) return false;
      tx.update(ref, { planCountedAt: Timestamp.now() });
      return true;
    });
    if (claimed) await bumpStat("plansWithTime");
  } catch (err) {
    logger.warn("countPlan failed", { sessionId: ref.id, err: String(err) });
  }
}

export const onSessionCreated = onDocumentCreated("sessions/{sessionId}", async (event) => {
  const data = event.data?.data();
  if (data && event.data) await countPlan(event.data.ref, data);
});

// MARK: - Session decided / meeting time → everyone but the creator

export const onSessionUpdated = onDocumentUpdated({ document: "sessions/{sessionId}", secrets: apnsSecrets }, async (event) => {
  try {
    const before = event.data?.before.data();
    const after = event.data?.after.data();
    if (!before || !after) return;
    const sessionId = event.params.sessionId;
    await liveActivityChanges(event.data!.after.ref, before, after);
    await countPlan(event.data!.after.ref, after);
    // A potluck stays open: nothing is voted on or decided.
    if (after.mode === "potluck") {
      await potluckSessionChanges(sessionId, before, after);
      return;
    }
    // An order has its own stages (order.stage), not a vote or a spin.
    if (after.mode === "order") {
      await orderSessionChanges(sessionId, before, after);
      return;
    }
    const creator = str(after.createdBy);
    const except = creator ? [creator] : [];

    // 0. A place was added while it's still open.
    if (before.status === "open" && after.status === "open") {
      await notifyCreatorOfNewPlaces(sessionId, before, after);
      return;
    }

    const winner = optionName(after, after.winnerID) ?? "the winning pick";
    const label = str(after.meetTimeLabel);

    // 1. Just shared: locked in (older apps), or a held result going out
    //    (after the spin's reveal, or when the creator taps Send in iMessage).
    //    `announced === false` means the creator hasn't shared it yet.
    const nowDecided = before.status !== "decided" && after.status === "decided";
    const released = before.status === "decided" && after.status === "decided"
      && before.announced === false && after.announced === true;
    if ((nowDecided && after.announced !== false) || released) {
      const to = await recipients(sessionId, { except });
      const body = `We're going to ${winner}` + (label ? ` · ${label}` : "");
      await send(sessionId, to, "It's decided!", body);
      return;
    }

    // 2. Meeting time changed while decided. The label is what people read, and the
    //    app writes it with meetTime, so notify when the label changes to a new value.
    //    (A bare meetTime write with no label is skipped, so nobody gets a push twice.)
    if (before.status === "decided" && after.status === "decided") {
      // Still held (the creator is setting the time before sending): the
      // group hears it all at once when it's shared.
      if (after.announced === false) return;
      // An "I'll pick" plan moved to a different place.
      if (before.winnerID !== after.winnerID && after.winnerID) {
        const to = await recipients(sessionId, { except });
        const when = label ? ` · ${label}` : "";
        await send(sessionId, to, "Change of plans", `We're going to ${winner} instead${when}`);
        return;
      }
      if (!label || before.meetTimeLabel === after.meetTimeLabel) return;
      const to = await recipients(sessionId, { except });
      await send(sessionId, to, sessionTitle(after), `Meet: ${label} · ${winner}`);
    }
  } catch (err) {
    logger.error("onSessionUpdated failed", { params: event.params, err });
  }
});

/**
 * Lock Screen countdowns follow the plan: reopened or moved to another place
 * → they all go now (and start fresh when it's decided again); a new meet
 * time → the ones already up follow it.
 */
async function liveActivityChanges(ref: FirebaseFirestore.DocumentReference, before: DocumentData, after: DocumentData) {
  try {
    if (before.status !== "decided") return;
    if (after.status !== "decided" || (after.winnerID && before.winnerID !== after.winnerID)) {
      await endAllNow(ref);
      // Old "On my way" times don't carry over to a reopened plan or a new place.
      // (The deletes trigger onETAWritten, which sends nothing: no push for a
      // removed time, and every countdown was just ended.)
      await deleteArrivals(ref);
      // A new place (or decided again later) is a new night: "Everyone's here" can happen again.
      if (after.everyoneHereAt) await ref.update({ everyoneHereAt: FieldValue.delete() });
      return;
    }
    const oldMeet = before.meetTime instanceof Timestamp ? before.meetTime.toMillis() : undefined;
    const newMeet = after.meetTime instanceof Timestamp ? after.meetTime.toMillis() : undefined;
    if (oldMeet !== undefined && newMeet !== undefined && oldMeet !== newMeet) {
      await meetTimeChanged(ref, oldMeet, newMeet);
      if (after.everyoneHereAt) await ref.update({ everyoneHereAt: FieldValue.delete() });
    }
    if (oldMeet !== undefined && newMeet === undefined) await endAllNow(ref);
  } catch (err) {
    logger.error("liveActivityChanges failed", { sessionId: ref.id, err: String(err) });
  }
}

/** The plan was ended: everyone's countdown goes now, and their private device docs too. */
export const onSessionDeleted = onDocumentDeleted(
  { document: "sessions/{sessionId}", secrets: apnsSecrets },
  async (event) => {
    try {
      const ref = db.collection("sessions").doc(event.params.sessionId);
      await planDeleted(ref);
      // Order together: the orders are private, so the app can't list them to
      // clean up. They go with the plan.
      const orders = await ref.collection("orders").get();
      await Promise.all(orders.docs.map((d) => d.ref.delete()));
    } catch (err) {
      logger.error("onSessionDeleted failed", { params: event.params, err: String(err) });
    }
  },
);

/** You left the plan (or it ended): your countdown goes now. */
export const onDeviceDeleted = onDocumentDeleted(
  { document: "sessions/{sessionId}/devices/{uid}", secrets: apnsSecrets },
  async (event) => {
    try {
      const d = event.data?.data();
      if (!d || typeof (d.platform === "android" ? d.fcmToken : d.updateToken) !== "string") return;
      const started = d.laStartedFor ?? (d.activityMeet instanceof Timestamp ? d.activityMeet.toMillis() : undefined);
      if (started === undefined || d.laEndedFor === started) return;
      await endFor(event.params.sessionId, event.data!.ref, d, undefined, Date.now());
    } catch (err) {
      logger.error("onDeviceDeleted failed", { params: event.params, err: String(err) });
    }
  },
);

// MARK: - "On my way" (1.1): arrival times, never locations

const ETA_PUSH_MIN_CHANGE_MS = 3 * 60 * 1000;

function etaText(eta: DocumentData): string | undefined {
  const label = str(eta.etaLabel);
  if (label) return label;
  const at = eta.eta instanceof Timestamp ? eta.eta.toMillis() : undefined;
  if (at === undefined) return undefined;
  const minutes = Math.max(1, Math.round((at - Date.now()) / 60000));
  return `${minutes} min away`;
}

/**
 * Someone tapped "I'm on my way", is running late, arrived, or their ETA
 * moved. Everyone else hears (sound for on the way / late / arrived, quiet
 * for a new ETA, one notification per person), and their Lock Screen
 * countdowns show it. Arriving takes your own countdown down if you chose
 * "When I arrive".
 */
export const onETAWritten = onDocumentWritten(
  { document: "sessions/{sessionId}/eta/{uid}", secrets: apnsSecrets },
  async (event) => {
    try {
      const { sessionId, uid } = event.params;
      const before = event.data?.before.data();
      const after = event.data?.after.data();
      const sessionRef = db.collection("sessions").doc(sessionId);
      const session = (await sessionRef.get()).data();
      if (!session || session.status !== "decided") return;
      const meet = session.meetTime instanceof Timestamp ? session.meetTime.toMillis() : undefined;

      const statusChanged = !before || !after || before.status !== after.status;
      // The last one in: "Everyone's here" replaces "Sam arrived".
      const allHereNow = after?.status === "arrived" && statusChanged && !session.everyoneHereAt
        && await isEveryoneHere(sessionRef);
      if (after && !allHereNow) {
        const who = str(after.name) ?? "Someone";
        const when = etaText(after);
        let body: string | undefined;
        let quiet = false;
        if (after.status === "arrived") {
          if (statusChanged) body = `${who} arrived`;
        } else if (after.status === "late") {
          const lateChanged = statusChanged || before?.lateMinutes !== after.lateMinutes || before?.lateNote !== after.lateNote;
          if (lateChanged) {
            body = after.lateNote === "text" ? `${who} is running late and will text you`
              : typeof after.lateMinutes === "number" ? `${who} is running ~${after.lateMinutes} min late`
              : `${who} is running late`;
          }
        } else if (statusChanged) {
          body = `${who} is on the way` + (when ? ` · about ${when}` : "");
        } else {
          const oldAt = before?.eta instanceof Timestamp ? before.eta.toMillis() : 0;
          const newAt = after.eta instanceof Timestamp ? after.eta.toMillis() : 0;
          if (Math.abs(newAt - oldAt) >= ETA_PUSH_MIN_CHANGE_MS && when) {
            body = `${who} · now about ${when}`;
            quiet = true;
          }
        }
        if (body) {
          const to = await recipients(sessionId, { except: [uid] });
          await send(sessionId, to, sessionTitle(session), body, { collapse: `eta-${uid}`, quiet });
        }
      }

      // Everyone's here (2+ people expected, all arrived): one "Enjoy!" push
      // to everyone, and the countdowns end with "All 4 here ✓". Once per plan.
      if (allHereNow) {
        const claimed = await db.runTransaction(async (tx) => {
          const snap = await tx.get(sessionRef);
          if (!snap.exists || snap.get("everyoneHereAt")) return false;
          tx.update(sessionRef, { everyoneHereAt: Timestamp.now() });
          return true;
        });
        if (claimed) {
          const place = winnerName(session);
          const to = await recipients(sessionId, { except: [] });
          await send(sessionId, to, sessionTitle(session), `Everyone’s here. Enjoy ${place}!`, { collapse: "everyone-here" });
          await bumpStat("everyoneHere");
          if (meet !== undefined) await everyoneHere(sessionRef, meet, await expectedPeople(sessionRef));
          return;
        }
      }

      if (meet !== undefined) {
        await updateAll(sessionRef, meet, { quiet: !statusChanged, except: uid });
        // Arrived, with "Remove from Lock Screen: When I arrive": your own countdown goes.
        if (after?.status === "arrived" && statusChanged) {
          const device = await sessionRef.collection("devices").doc(uid).get();
          const d = device.data();
          if (d && d.removeWhen === "arrive") await endFor(sessionId, device.ref, d, meet, Date.now());
        }
      }
    } catch (err) {
      logger.error("onETAWritten failed", { params: event.params, err: String(err) });
    }
  },
);

async function isEveryoneHere(sessionRef: FirebaseFirestore.DocumentReference): Promise<boolean> {
  const [expected, all] = await Promise.all([expectedPeople(sessionRef), arrivals(sessionRef)]);
  if (expected.length < 2) return false;
  const here = new Set(all.filter((a) => a.status === "arrived").map((a) => a.uid));
  return expected.every((id) => here.has(id));
}

function winnerName(session: DocumentData): string {
  const options: unknown = session.options;
  if (Array.isArray(options)) {
    const match = options.find((o) => o && o.id === session.winnerID);
    if (match && typeof match.name === "string" && match.name.trim()) return match.name.trim();
  }
  return "your table";
}

// MARK: - Timed votes: a last call for whoever hasn't voted

/**
 * About two minutes before a timed vote closes, nudge members who haven't
 * voted (not the creator). Once per vote.
 */
export const voteClosingSoon = onSchedule("every 1 minutes", async () => {
  try {
    const now = Date.now();
    const due = await db.collection("sessions")
      .where("closesAt", ">", Timestamp.fromMillis(now + 60 * 1000))
      .where("closesAt", "<=", Timestamp.fromMillis(now + 3 * 60 * 1000))
      .get();
    for (const doc of due.docs) {
      const session = doc.data();
      if (session.status !== "open" || session.mode === "spin" || session.mode === "order"
        || session.closingNudged === true) continue;
      const claimed = await db.runTransaction(async (tx) => {
        const fresh = await tx.get(doc.ref);
        if (!fresh.exists || fresh.get("closingNudged") === true) return false;
        tx.update(doc.ref, { closingNudged: true });
        return true;
      });
      if (!claimed) continue;
      const voted = (await doc.ref.collection("votes").get()).docs.map((d) => d.id);
      const creator = str(session.createdBy);
      const to = await recipients(doc.id, { except: [...voted, ...(creator ? [creator] : [])] });
      await send(doc.id, to, "Voting closes in 2 minutes", `Pick your spot for ${sessionTitle(session)} before it's locked in.`);
    }
  } catch (err) {
    logger.error("voteClosingSoon failed", { err });
  }
  // Order together runs on the same job (Cloud Scheduler charges per job).
  await orderCutoffs(Date.now());
});

// MARK: - Held results nobody sent

/** How long a creator can sit on a result before it's shared for them. */
const HOLD_LIMIT_MS = 10 * 60 * 1000;

/**
 * Every 5 minutes: Lock Screen countdowns (start / end, see liveActivities.ts),
 * then held results.
 *
 * A result the creator held (iMessage: "Send to the group") but never sent.
 * After 10 minutes, share it: setting `announced` fires the usual
 * "It's decided!" push to everyone (onSessionUpdated), and the creator is
 * told why. The iMessage bubble can only be updated by the creator's tap.
 */
export const releaseHeldResults = onSchedule({ schedule: "every 5 minutes", secrets: apnsSecrets }, async () => {
  // Also runs the Lock Screen countdowns (1.1), so there are still three
  // scheduled jobs (Cloud Scheduler charges per job past three).
  try {
    await liveActivityTick();
  } catch (err) {
    logger.error("liveActivityTick failed", { err: String(err) });
  }
  try {
    const cutoff = Timestamp.fromMillis(Date.now() - HOLD_LIMIT_MS);
    const dayAgo = Timestamp.fromMillis(Date.now() - 24 * 60 * 60 * 1000);
    const due = await db.collection("sessions")
      .where("heldAt", ">", dayAgo)
      .where("heldAt", "<=", cutoff)
      .get();
    for (const doc of due.docs) {
      const released = await db.runTransaction(async (tx) => {
        const fresh = await tx.get(doc.ref);
        if (!fresh.exists || fresh.get("status") !== "decided" || fresh.get("announced") !== false) return false;
        tx.update(doc.ref, { announced: true, heldAt: FieldValue.delete() });
        return true;
      });
      if (!released) continue;
      const session = doc.data();
      const creator = str(session.createdBy);
      if (!creator) continue;
      const to = await recipients(doc.id, { only: [creator] });
      await send(doc.id, to, sessionTitle(session),
        "We shared the result with the group for you. Open the plan in Messages to send it there with a time.");
    }
  } catch (err) {
    logger.error("releaseHeldResults failed", { err });
  }
});

// MARK: - RSVPs ("I'll pick" plans) → the creator

interface Headcount {
  people: number;
  guests: number;
  cant: number;
}

/** The creator counts as coming unless they said otherwise (same as the app). */
async function headcount(sessionId: string, creator: string | undefined): Promise<Headcount> {
  const snap = await db.collection("sessions").doc(sessionId).collection("rsvps").get();
  let people = 0, guests = 0, cant = 0, creatorAnswered = false;
  for (const doc of snap.docs) {
    const r = doc.data();
    if (doc.id === creator) creatorAnswered = true;
    if (r.going === true) {
      people += 1;
      guests += typeof r.guests === "number" ? Math.max(0, Math.min(4, r.guests)) : 0;
    } else {
      cant += 1;
    }
  }
  if (creator && !creatorAnswered) people += 1;
  return { people, guests, cant };
}

function headcountText(c: Headcount): string {
  let text = `${c.people + c.guests} coming`;
  if (c.guests > 0) text += ` (${c.people} + ${c.guests} guest${c.guests === 1 ? "" : "s"})`;
  if (c.cant > 0) text += ` · ${c.cant} can't make it`;
  return text;
}

export const onRSVPWritten = onDocumentWritten(
  "sessions/{sessionId}/rsvps/{uid}",
  async (event) => {
    try {
      const after = event.data?.after.data();
      if (!after) return;  // taken back: no push
      const before = event.data?.before.data();
      // First answer, or in ↔ out. Guest +/- taps don't each send a push.
      if (before && before.going === after.going) return;

      const sessionId = event.params.sessionId;
      const session = (await db.collection("sessions").doc(sessionId).get()).data();
      if (!session) return;
      const creator = str(session.createdBy);
      if (!creator || creator === event.params.uid) return;
      const to = await recipients(sessionId, { only: [creator] });
      if (to.length === 0) return;

      const who = str(after.name) ?? "Someone";
      const guests = typeof after.guests === "number" && after.guests > 0 ? ` (+${after.guests})` : "";
      const what = after.going === true ? `${who}'s in${guests}` : `${who} can't make it`;
      const count = headcountText(await headcount(sessionId, creator));
      await send(sessionId, to, sessionTitle(session), `${what} · ${count}`, { collapse: "rsvp", quiet: true });
    } catch (err) {
      logger.error("onRSVPWritten failed", { params: event.params, err });
    }
  },
);

/**
 * When a plan's reply-by time passes, tell the creator the final headcount
 * (once). Runs every 15 minutes and looks back a day, so a slow run still
 * catches it. A single-field range query, so no extra index is needed.
 */
export const closeRSVPs = onSchedule("every 15 minutes", async () => {
  try {
    const now = Timestamp.now();
    const dayAgo = Timestamp.fromMillis(now.toMillis() - 24 * 60 * 60 * 1000);
    const due = await db.collection("sessions")
      .where("rsvpBy", ">", dayAgo)
      .where("rsvpBy", "<=", now)
      .get();
    for (const doc of due.docs) {
      const session = doc.data();
      if (session.asksRSVP !== true || session.rsvpClosedNotified === true) continue;
      // Mark first, so two runs never both send it.
      const claimed = await db.runTransaction(async (tx) => {
        const fresh = await tx.get(doc.ref);
        if (!fresh.exists || fresh.get("rsvpClosedNotified") === true) return false;
        tx.update(doc.ref, { rsvpClosedNotified: true });
        return true;
      });
      if (!claimed) continue;
      const creator = str(session.createdBy);
      if (!creator) continue;
      const to = await recipients(doc.id, { only: [creator] });
      const count = headcountText(await headcount(doc.id, creator));
      await send(doc.id, to, "RSVPs are closed", `${sessionTitle(session)}: ${count}`);
    }
  } catch (err) {
    logger.error("closeRSVPs failed", { err });
  }
  // The stats page's group funnel, on this job (Cloud Scheduler charges per job).
  await rollUpRecentGroups();
});

// MARK: - Potluck: who's bringing what

/** The creator and co-hosts. */
function hostIDs(session: DocumentData): string[] {
  const creator = str(session.createdBy);
  const coHosts = Array.isArray(session.hosts) ? (session.hosts as unknown[]).filter((h): h is string => typeof h === "string") : [];
  return [...new Set([...(creator ? [creator] : []), ...coHosts])];
}

/** "5 of 8 claimed": the host's list (not extras), leaving out what isn't needed anymore. */
async function potluckProgress(sessionId: string): Promise<string | undefined> {
  const snap = await db.collection("sessions").doc(sessionId).collection("items").get();
  const { total, claimed } = potluckCounts(snap.docs.map((d) => d.data()));
  if (total === 0) return undefined;
  return `${claimed} of ${total} claimed`;
}

/** Spots in a category (1.4): each counts as one place on the list. */
function spotsOf(item: DocumentData): number {
  return typeof item.spots === "number" && item.spots > 1 ? item.spots : 1;
}

/**
 * Places on the host's list and how many are taken: 1 per dish, each spot
 * in a category ("4 of 3" counts as 3). Same as PotluckBoard on iOS.
 */
function potluckCounts(items: DocumentData[]): { total: number; claimed: number; open: number } {
  const listed = items.filter((i) => i.extra !== true && i.status === "needed" && !str(i.spotOf));
  let total = 0;
  let claimed = 0;
  for (const item of listed) {
    const spots = spotsOf(item);
    total += spots;
    if (spots > 1) {
      claimed += Math.min(spots, items.filter((s) => s.spotOf === item.id && s.status === "needed").length);
    } else if (str(item.claimedByID)) {
      claimed += 1;
    }
  }
  return { total, claimed, open: total - claimed };
}

/**
 * The potluck's details changed: a new co-host hears they're one; a new
 * time or address goes to everyone but the hosts (they made the change).
 */
async function potluckSessionChanges(sessionId: string, before: DocumentData, after: DocumentData): Promise<void> {
  const title = sessionTitle(after);
  const hosts = hostIDs(after);
  const oldHosts = new Set(hostIDs(before));
  const added = hosts.filter((h) => !oldHosts.has(h));
  if (added.length > 0) {
    const to = await recipients(sessionId, { only: added });
    const by = str(after.createdByName) ?? "The organizer";
    await send(sessionId, to, title, `${by} made you a co-organizer. You can change the list, the time, and the address.`);
  }
  // New time: the day-before reminder goes out again for the new day.
  const beforeTime = before.meetTime instanceof Timestamp ? before.meetTime.toMillis() : undefined;
  const afterTime = after.meetTime instanceof Timestamp ? after.meetTime.toMillis() : undefined;
  if (beforeTime !== afterTime && (after.potluckReminded === true || after.potluckRemindedSoon === true)) {
    await db.collection("sessions").doc(sessionId).update({
      potluckReminded: FieldValue.delete(),
      potluckRemindedSoon: FieldValue.delete(),
    });
  }
  const label = str(after.meetTimeLabel);
  if (label && label !== str(before.meetTimeLabel)) {
    const to = await recipients(sessionId, { except: hosts });
    await send(sessionId, to, title, `New time: ${label}`, { collapse: "potluck-time" });
  }
  const address = str(after.address);
  if (address && address !== str(before.address)) {
    const to = await recipients(sessionId, { except: hosts });
    await send(sessionId, to, title, `New address: ${address}`, { collapse: "potluck-address" });
  }
}

/**
 * A dish changed. Whoever was bringing something that's not needed anymore
 * hears (unless they made the change); hosts hear, quietly, when someone
 * claims something or gives it back; and when a host adds to the list,
 * everyone else hears, quietly.
 */
export const onPotluckItemWritten = onDocumentWritten(
  "sessions/{sessionId}/items/{itemId}",
  async (event) => {
    try {
      const before = event.data?.before.data();
      const after = event.data?.after.data();
      const sessionId = event.params.sessionId;
      const session = (await db.collection("sessions").doc(sessionId).get()).data();
      if (!session || session.mode !== "potluck") return;
      const title = sessionTitle(session);
      const hosts = hostIDs(session);
      const oldClaimer = str(before?.claimedByID);

      // 0. A host took it off the list while someone was bringing it.
      // (Removals mark removedByID first; ending the potluck or leaving doesn't.)
      if (!after) {
        const remover = str(before?.removedByID);
        // An organizer said a suggestion isn't needed: the person who suggested it hears.
        if (before && before.status === "suggested") {
          const suggester = str(before.addedByID);
          if (!suggester || !remover || remover === suggester) return;
          const to = await recipients(sessionId, { only: [suggester] });
          await send(sessionId, to, title, `Thanks for suggesting ${str(before.name) ?? "that"}. The organizers don't need it this time.`);
          return;
        }
        // Someone gave back their spot in a category: the hosts hear a spot's open.
        if (before && str(before.spotOf) && oldClaimer && !remover) {
          const category = (await db.collection("sessions").doc(sessionId).collection("items")
            .doc(str(before.spotOf)!).get()).data();
          if (!category || category.status !== "needed") return;
          const to = await recipients(sessionId, { only: hosts.filter((h) => h !== oldClaimer) });
          if (to.length === 0) return;
          const who = str(before.claimedBy) ?? "Someone";
          const what = before.tbd === true ? "" : ` ${str(before.name) ?? ""}`.trimEnd();
          await send(sessionId, to, title,
            `${who} isn't bringing${what || " anything"} for ${str(category.name) ?? "the list"} anymore. A spot is open again.`,
            { collapse: "potluck", quiet: true });
          return;
        }
        if (before && before.status === "needed" && oldClaimer && remover && remover !== oldClaimer) {
          const to = await recipients(sessionId, { only: [oldClaimer] });
          const what = str(before.name) ?? "Something you were bringing";
          await send(sessionId, to, title, `The organizer took ${what} off the list. No need to bring it.`);
        }
        return;
      }
      const name = str(after.name) ?? "something";
      const claimer = str(after.claimedByID);
      const changer = str(after.changedByID);
      // Only marks removedByID before a removal: nothing to say yet.
      if (before && str(after.removedByID) && !str(before.removedByID)) return;

      // 0b. Suggestions: someone suggests something the potluck needs, and an organizer adds it.
      if (after.status === "suggested") {
        if (before) return;
        const suggester = str(after.addedByID);
        const to = await recipients(sessionId, { only: hosts.filter((h) => h !== suggester) });
        if (to.length === 0) return;
        const who = str(after.addedBy) ?? "Someone";
        const note = str(after.reason);
        await send(sessionId, to, title,
          `${who} suggests ${name}${note ? ` (“${note}”)` : ""}. Add it to the list?`,
          { collapse: `potluck-suggest-${event.params.itemId}` });
        return;
      }
      if (before && before.status === "suggested" && after.status === "needed") {
        const suggester = str(after.addedByID);
        if (suggester && suggester !== changer) {
          const me = await recipients(sessionId, { only: [suggester] });
          await send(sessionId, me, title, `${name} is on the list now. Thanks for the idea!`);
        }
        const to = await recipients(sessionId, { except: [suggester, changer].filter((x): x is string => !!x) });
        const spots = spotsOf(after);
        await send(sessionId, to, title,
          spots > 1 ? `New on the list: ${name} (${spots} spots). Tap to claim one.` : `New on the list: ${name}. Tap to claim it.`,
          { collapse: "potluck-new", quiet: true });
        return;
      }

      // 1. Not needed anymore.
      if (before && before.status === "needed" && after.status === "notNeeded") {
        if (claimer && claimer !== str(after.changedByID)) {
          const to = await recipients(sessionId, { only: [claimer] });
          const reason = str(after.reason);
          await send(sessionId, to, title,
            `${name} isn't needed anymore${reason ? ` (${reason})` : ""}. No need to bring it.`);
        }
        return;
      }
      if (after.status !== "needed") return;

      // 1a. Put back on the list: whoever was told not to bring it hears they're still on it.
      if (before && before.status === "notNeeded") {
        if (claimer && claimer === oldClaimer && claimer !== changer) {
          const to = await recipients(sessionId, { only: [claimer] });
          await send(sessionId, to, title, `${name} is needed after all. You're still down to bring it.`);
        }
        return;
      }

      // 1b. A host renamed what you're bringing.
      const oldName = str(before?.name);
      if (before && oldName && oldName !== name && claimer && claimer === oldClaimer && changer && changer !== claimer) {
        const to = await recipients(sessionId, { only: [claimer] });
        await send(sessionId, to, title, `${oldName} is now “${name}” on the list. You're still bringing it.`,
          { collapse: `potluck-rename-${event.params.itemId}` });
        return;
      }

      // 2. Someone's bringing it.
      if (claimer && claimer !== oldClaimer) {
        const to = await recipients(sessionId, { only: hosts.filter((h) => h !== claimer) });
        if (to.length === 0) return;
        const who = str(after.claimedBy) ?? "Someone";
        let what = after.extra === true ? `${who} is bringing ${name} (extra)` : `${who} is bringing ${name}`;
        // A spot in a category: "Sam is bringing brownies for Desserts", or "Jo took a spot in Desserts".
        if (str(after.spotOf)) {
          const category = (await db.collection("sessions").doc(sessionId).collection("items")
            .doc(str(after.spotOf)!).get()).data();
          const group = str(category?.name) ?? "the list";
          what = after.tbd === true ? `${who} took a spot in ${group}` : `${who} is bringing ${name} for ${group}`;
        }
        const progress = after.extra === true ? undefined : await potluckProgress(sessionId);
        await send(sessionId, to, title, progress ? `${what} · ${progress}` : what, { collapse: "potluck", quiet: true });
        return;
      }

      // 3. Given back: it's open again.
      if (before && oldClaimer && !claimer) {
        // A host took you off it: tell you, so you don't bring it anyway.
        if (changer && changer !== oldClaimer) {
          const me = await recipients(sessionId, { only: [oldClaimer] });
          await send(sessionId, me, title, `You're off ${name}, so no need to bring it. It's back on the list.`);
        }
        const to = await recipients(sessionId, { only: hosts.filter((h) => h !== oldClaimer && h !== changer) });
        if (to.length === 0) return;
        const who = str(before.claimedBy) ?? "Someone";
        await send(sessionId, to, title, `${who} isn't bringing ${name} anymore. It's back on the list.`,
          { collapse: "potluck", quiet: true });
        return;
      }

      // 4. New on the host's list.
      if (!before && after.extra !== true && !claimer) {
        const adder = str(after.addedByID);
        const to = await recipients(sessionId, { except: adder ? [adder] : [] });
        const spots = spotsOf(after);
        await send(sessionId, to, title,
          spots > 1 ? `New on the list: ${name} (${spots} spots). Tap to claim one.` : `New on the list: ${name}. Tap to claim it.`,
          { collapse: "potluck-new", quiet: true });
      }
    } catch (err) {
      logger.error("onPotluckItemWritten failed", { params: event.params, err });
    }
  },
);

// MARK: - Potluck: reminders

const HOUR = 60 * 60 * 1000;
const MINUTE = 60 * 1000;

/**
 * Each person's reminder choice, on their member doc as `remind`:
 * "both" (the default), "day" (the day before only), "soon" (2 hours
 * before only), or "off".
 */
function remindChoice(member: DocumentData | undefined): "both" | "day" | "soon" | "off" {
  const v = member?.remind;
  return v === "day" || v === "soon" || v === "off" ? v : "both";
}

/**
 * Two reminders per potluck, both from this job (every 15 minutes):
 * - about a day before, to everyone: what they're bringing, or what's still
 *   needed (skipped for a potluck set up less than a day ahead);
 * - about 2 hours before, to everyone bringing something: "Remember, you're
 *   bringing …" (skipped for a potluck set up less than 3 hours ahead).
 * Each sends once per potluck (`potluckReminded`, `potluckRemindedSoon`);
 * a new time sends them again. People choose which they get (`remind`).
 */
export const potluckReminders = onSchedule("every 15 minutes", async () => {
  const now = Date.now();
  await remindWindow("potluckReminded", now + 20 * HOUR, now + 24 * HOUR, 24 * HOUR, "day");
  await remindWindow("potluckRemindedSoon", now + 90 * MINUTE, now + 2 * HOUR, 3 * HOUR, "soon");
});

async function remindWindow(flag: string, from: number, to: number, setUpAhead: number, kind: "day" | "soon"): Promise<void> {
  try {
    const due = await db.collection("sessions")
      .where("meetTime", ">", Timestamp.fromMillis(from))
      .where("meetTime", "<=", Timestamp.fromMillis(to))
      .get();
    for (const doc of due.docs) {
      const session = doc.data();
      if (session.mode !== "potluck" || session.status !== "open" || session[flag] === true) continue;
      const created = session.createdAt instanceof Timestamp ? session.createdAt.toMillis() : 0;
      // Mark first, so two runs never both send it.
      const claimed = await db.runTransaction(async (tx) => {
        const fresh = await tx.get(doc.ref);
        if (!fresh.exists || fresh.get(flag) === true) return false;
        tx.update(doc.ref, { [flag]: true });
        return true;
      });
      if (!claimed) continue;
      // Set up only shortly before: they already know it's soon.
      if (created > (session.meetTime as Timestamp).toMillis() - setUpAhead) continue;
      await remindPotluck(doc.id, session, kind);
    }
  } catch (err) {
    logger.error("potluckReminders failed", { flag, err });
  }
}

/** "dessert" for "Desserts", "side" for "Sides", "berry" for "Berries"; nil when unsure. */
function singular(category: string): string | undefined {
  const word = category.trim().toLowerCase();
  if (word.includes(" ") || word.length < 4) return undefined;
  if (word.endsWith("ies")) return word.slice(0, -3) + "y";
  if (word.endsWith("s") && !word.endsWith("ss")) return word.slice(0, -1);
  return undefined;
}

async function remindPotluck(sessionId: string, session: DocumentData, kind: "day" | "soon"): Promise<void> {
  const title = sessionTitle(session);
  const items = (await db.collection("sessions").doc(sessionId).collection("items").get()).docs
    .map((d) => d.data())
    .filter((i) => i.status === "needed");
  const bringing = new Map<string, string[]>();
  const undecided = new Map<string, string[]>();
  for (const item of items) {
    const who = str(item.claimedByID);
    let name = str(item.name);
    if (!who || !name) continue;
    // A spot with nothing named yet: "a dessert", and a nudge to say which.
    if (str(item.spotOf) && item.tbd === true) {
      const category = items.find((i) => i.id === item.spotOf);
      if (!category) continue;
      const group = str(category.name) ?? "the potluck";
      const one = singular(group);
      name = one ? `a ${one}` : `something for ${group}`;
      undecided.set(who, [...(undecided.get(who) ?? []), one ?? group]);
    }
    bringing.set(who, [...(bringing.get(who) ?? []), name]);
  }
  const open = potluckCounts(items).open;
  const members = new Map((await db.collection("sessions").doc(sessionId).collection("members").get()).docs
    .map((d) => [d.id, d.data()] as const));
  const everyone = (await recipients(sessionId, {})).filter((r) => {
    const choice = remindChoice(members.get(r.uid));
    return choice === "both" || choice === kind;
  });
  const where = str(session.address);
  const hosts = new Set(hostIDs(session));
  for (const person of everyone) {
    const mine = bringing.get(person.uid) ?? [];
    const tbd = undecided.get(person.uid) ?? [];
    const sayWhich = tbd.length === 1 ? ` Which ${tbd[0]}? Tap to say.` : tbd.length > 1 ? " Tap to say what you're bringing." : "";
    let body: string;
    if (kind === "soon") {
      // Only for people bringing something: this one is about not forgetting it.
      if (mine.length === 0) continue;
      body = `Starts in 2 hours. Remember, you're bringing ${listText(mine)}.${sayWhich}`;
    } else if (mine.length > 0) {
      body = `Tomorrow! You're bringing ${listText(mine)}.${sayWhich}`;
    } else if (open > 0) {
      body = hosts.has(person.uid)
        ? `Tomorrow! ${open} ${open === 1 ? "dish still needs" : "dishes still need"} someone.`
        : `Tomorrow! ${open} ${open === 1 ? "dish still needs" : "dishes still need"} someone. Tap to claim one.`;
    } else {
      body = "Tomorrow! Everything's claimed.";
    }
    if (where && kind === "day") body += ` ${where}`;
    await send(sessionId, [person], title, body.slice(0, 240), { collapse: `potluck-remind-${kind}` });
  }
}

function listText(names: string[]): string {
  if (names.length <= 1) return names[0] ?? "";
  if (names.length === 2) return `${names[0]} and ${names[1]}`;
  return `${names.slice(0, -1).join(", ")}, and ${names[names.length - 1]}`;
}

// MARK: - Potluck: changing your name

/**
 * When someone's name changes in a potluck, their name on the dishes they
 * added or claimed follows (the apps also show the current name as they read).
 */
export const onPotluckMemberRenamed = onDocumentUpdated(
  "sessions/{sessionId}/members/{uid}",
  async (event) => {
    try {
      const before = str(event.data?.before.get("name"));
      const after = str(event.data?.after.get("name"));
      if (!after || before === after) return;
      const { sessionId, uid } = event.params;
      const sessionRef = db.collection("sessions").doc(sessionId);
      const session = (await sessionRef.get()).data();
      if (!session || session.mode !== "potluck") return;
      const items = sessionRef.collection("items");
      const [claimed, added] = await Promise.all([
        items.where("claimedByID", "==", uid).get(),
        items.where("addedByID", "==", uid).get(),
      ]);
      const batch = db.batch();
      for (const doc of claimed.docs) batch.update(doc.ref, { claimedBy: after.slice(0, 40) });
      for (const doc of added.docs) batch.update(doc.ref, { addedBy: after.slice(0, 40) });
      if (session.createdBy === uid) batch.update(sessionRef, { createdByName: after.slice(0, 40) });
      await batch.commit();
    } catch (err) {
      logger.error("onPotluckMemberRenamed failed", { params: event.params, err });
    }
  },
);

// MARK: - Order together (1.5)

/** "$16.76" from whole cents. */
function money(cents: number): string {
  const sign = cents < 0 ? "-" : "";
  const abs = Math.abs(Math.round(cents));
  return `${sign}$${Math.floor(abs / 100)}.${String(abs % 100).padStart(2, "0")}`;
}

function orderOf(session: DocumentData): DocumentData {
  return session.order && typeof session.order === "object" ? session.order : {};
}

function orderedIDs(session: DocumentData): string[] {
  const ordered = orderOf(session).ordered;
  if (!ordered || typeof ordered !== "object") return [];
  return Object.entries(ordered).filter(([, v]) => v === true).map(([k]) => k);
}

function orderPlaceName(session: DocumentData): string {
  return str(optionsOf(session)[0]?.name) ?? "the restaurant";
}

/** Everyone's orders (the admin SDK reads past the privacy rule). */
async function ordersOf(sessionId: string): Promise<Map<string, DocumentData>> {
  const snap = await db.collection("sessions").doc(sessionId).collection("orders").get();
  return new Map(snap.docs.map((d) => [d.id, d.data()]));
}

/** "You owe Chip $16.76", or nothing when there's no share (or it's the organizer's own). */
function oweText(order: DocumentData | undefined, organizer: string): string | undefined {
  const share = order?.shareCents;
  if (typeof share !== "number" || share <= 0 || order?.paid === true) return undefined;
  return `You owe ${organizer} ${money(share)}`;
}

/**
 * The order moved on. Placed → everyone who ordered hears it's on its way;
 * totals sent (totalCents set) → each person hears their share; the food's
 * here → each person hears, with the organizer's note and what they owe.
 */
async function orderSessionChanges(sessionId: string, before: DocumentData, after: DocumentData): Promise<void> {
  const creator = str(after.createdBy) ?? "";
  const organizer = str(after.createdByName) ?? "The organizer";
  const place = orderPlaceName(after);
  const title = sessionTitle(after);
  const was = orderOf(before);
  const now = orderOf(after);
  const ordered = orderedIDs(after).filter((id) => id !== creator);

  if (was.stage !== "placed" && was.stage !== "arrived" && now.stage === "placed") {
    const to = await recipients(sessionId, { only: ordered });
    const how = now.kind === "delivery" ? "It's on its way." : "You'll hear when it's here.";
    await send(sessionId, to, title, `${organizer} placed the order at ${place}. ${how}`);
    return;
  }

  const covered = now.covered === true;

  if (now.stage === "arrived" && was.stage !== "arrived") {
    const orders = covered ? new Map<string, DocumentData>() : await ordersOf(sessionId);
    const note = str(now.arrivedNote);
    for (const uid of ordered) {
      const to = await recipients(sessionId, { only: [uid] });
      const owe = covered ? undefined : oweText(orders.get(uid), organizer);
      const body = [note, owe].filter(Boolean).join(" · ") || `Your order from ${place} is here.`;
      await send(sessionId, to, "Food's here!", body, { collapse: "order-arrived" });
    }
    return;
  }

  // Totals sent (before the food came, or after): each person sees their share.
  // Not for a covered order (nobody pays anyone back), or when only the
  // organizer changed something that left everyone's total the same.
  const totalsSent = typeof now.totalCents === "number"
    && (now.totalCents !== was.totalCents || JSON.stringify(now.receipt ?? null) !== JSON.stringify(was.receipt ?? null));
  if (totalsSent && !covered) {
    const orders = await ordersOf(sessionId);
    for (const uid of ordered) {
      const share = orders.get(uid)?.shareCents;
      if (typeof share !== "number" || share <= 0) continue;
      const to = await recipients(sessionId, { only: [uid] });
      await send(sessionId, to, title, `Your share of the ${place} order is ${money(share)}`, { collapse: "order-share" });
    }
  }
}

/**
 * An order came in, changed, or got paid. The organizer hears (quietly) when
 * someone adds their order, and when someone says they paid.
 */
export const onOrderWritten = onDocumentWritten(
  "sessions/{sessionId}/orders/{userId}",
  async (event) => {
    try {
      const before = event.data?.before.data();
      const after = event.data?.after.data();
      const { sessionId, userId } = event.params;
      if (!after) return;
      const session = (await db.collection("sessions").doc(sessionId).get()).data();
      if (!session || session.mode !== "order") return;
      const creator = str(session.createdBy);
      if (!creator || userId === creator) return;
      const to = await recipients(sessionId, { only: [creator] });
      if (to.length === 0) return;
      const who = str(after.name) ?? "Someone";
      if (!before) {
        const count = new Set([...orderedIDs(session), userId]).size;
        await send(sessionId, to, sessionTitle(session), `${who} added their order · ${count} in`,
          { collapse: "orders", quiet: true });
        return;
      }
      // Paid: only when they said so (the organizer ticking it off needs no push).
      if (before.paid !== true && after.paid === true && after.paidBy !== creator) {
        const share = typeof after.shareCents === "number" ? ` ${money(after.shareCents)}` : "";
        await send(sessionId, to, sessionTitle(session), `${who} says they paid you${share}`, { collapse: `paid-${userId}` });
      }
    } catch (err) {
      logger.error("onOrderWritten failed", { params: event.params, err: String(err) });
    }
  },
);

/**
 * Runs every minute (on voteClosingSoon's job). 15 minutes before the
 * order-by time, whoever hasn't ordered gets a nudge; when it passes, the
 * organizer hears it's time to place it. Flags keep each to once.
 */
async function orderCutoffs(now: number): Promise<void> {
  const MIN = 60 * 1000;
  try {
    const soon = await db.collection("sessions")
      .where("closesAt", ">", Timestamp.fromMillis(now + 13 * MIN))
      .where("closesAt", "<=", Timestamp.fromMillis(now + 15 * MIN))
      .get();
    for (const doc of soon.docs) {
      const s = doc.data();
      if (s.mode !== "order" || s.status !== "open" || orderOf(s).stage !== "collecting") continue;
      if (!(await claimFlag(doc.ref, "orderNudged"))) continue;
      const creator = str(s.createdBy);
      const to = await recipients(doc.id, { except: [...orderedIDs(s), ...(creator ? [creator] : [])] });
      await send(doc.id, to, "Orders close in 15 minutes",
        `Add what you want from ${orderPlaceName(s)} before ${str(s.createdByName) ?? "the organizer"} places it.`);
    }
    const due = await db.collection("sessions")
      .where("closesAt", ">", Timestamp.fromMillis(now - 10 * MIN))
      .where("closesAt", "<=", Timestamp.fromMillis(now))
      .get();
    for (const doc of due.docs) {
      const s = doc.data();
      if (s.mode !== "order" || s.status !== "open" || orderOf(s).stage !== "collecting") continue;
      if (!(await claimFlag(doc.ref, "orderCutoffSent"))) continue;
      const creator = str(s.createdBy);
      if (!creator) continue;
      const count = orderedIDs(s).length;
      const to = await recipients(doc.id, { only: [creator] });
      await send(doc.id, to, "Time to order", count > 0
        ? `${count} order${count === 1 ? "" : "s"} in for ${orderPlaceName(s)}. Place it when you're ready.`
        : `Nobody added an order for ${orderPlaceName(s)} yet.`);
    }
  } catch (err) {
    logger.error("orderCutoffs failed", { err });
  }
}

/** Sets a once-only flag; false when it was already set (another run sent it). */
async function claimFlag(ref: FirebaseFirestore.DocumentReference, flag: string): Promise<boolean> {
  return db.runTransaction(async (tx) => {
    const fresh = await tx.get(ref);
    if (!fresh.exists || fresh.get(flag) === true) return false;
    tx.update(ref, { [flag]: true });
    return true;
  });
}

/**
 * Being the same person on every device (1.4).
 *
 * Each phone, browser, and app signs in anonymously, so the same person on a
 * phone and a work laptop shows up twice. Two fixes:
 *
 *  - personalLink / useLink: "Open on another device". You get a private link
 *    (/v/{sessionId}?me={secret}); opening it signs that browser in as you
 *    (a custom token for your user ID), with your name, votes, and dishes.
 *    Secrets live in links/{secret}, which no client can read.
 *
 *  - mergeMembers: a host says two people in a plan are the same person; the
 *    second one's dishes, vote, and answers move to the first, and the
 *    second leaves.
 *
 * Custom tokens need the functions' service account to be allowed to sign
 * them: in Google Cloud IAM, give that account (PROJECT_NUMBER-compute@
 * developer.gserviceaccount.com) the "Service Account Token Creator" role.
 */
import { randomBytes } from "node:crypto";
import { getAuth } from "firebase-admin/auth";
import { FieldValue, getFirestore, type DocumentData } from "firebase-admin/firestore";
import { logger } from "firebase-functions/v2";
import { HttpsError, onCall } from "firebase-functions/v2/https";

// Looked up when called: index.ts initializes the app after this file loads.
const db = () => getFirestore();
const WEB = "https://forkroad-app.web.app";

function text(value: unknown): string | undefined {
  return typeof value === "string" && value.trim() ? value.trim() : undefined;
}

function hostsOf(session: DocumentData): string[] {
  const co = Array.isArray(session.hosts) ? session.hosts.filter((h: unknown) => typeof h === "string") : [];
  return [session.createdBy, ...co].filter((h): h is string => typeof h === "string");
}

/** Your private link for this plan (the same one each time you ask). */
export const personalLink = onCall({ maxInstances: 10 }, async (request) => {
  const uid = request.auth?.uid;
  if (!uid) throw new HttpsError("unauthenticated", "Sign in first.");
  const sessionId = text(request.data?.sessionId);
  if (!sessionId) throw new HttpsError("invalid-argument", "Which plan?");
  const sessionRef = db().collection("sessions").doc(sessionId);
  const member = await sessionRef.collection("members").doc(uid).get();
  if (!member.exists) throw new HttpsError("failed-precondition", "Join the plan first.");

  const existing = await db().collection("links")
    .where("uid", "==", uid).where("sessionId", "==", sessionId).limit(1).get();
  let secret = existing.docs[0]?.id;
  if (!secret) {
    secret = randomBytes(18).toString("base64url");
    await db().collection("links").doc(secret).set({ uid, sessionId, createdAt: FieldValue.serverTimestamp() });
  }
  return { url: `${WEB}/v/${sessionId}?me=${secret}` };
});

/** Opens a private link: a sign-in token for the person it belongs to. */
export const useLink = onCall({ maxInstances: 10 }, async (request) => {
  const secret = text(request.data?.secret);
  if (!secret || secret.length > 64) throw new HttpsError("invalid-argument", "That link isn't right.");
  const link = await db().collection("links").doc(secret).get();
  const uid = text(link.get("uid"));
  const sessionId = text(link.get("sessionId"));
  if (!link.exists || !uid || !sessionId) throw new HttpsError("not-found", "That link doesn't work anymore.");
  // The plan has to still exist; an ended plan's links stop working.
  if (!(await db().collection("sessions").doc(sessionId).get()).exists) {
    throw new HttpsError("not-found", "That plan has ended.");
  }
  try {
    const token = await getAuth().createCustomToken(uid);
    return { token, sessionId };
  } catch (err) {
    logger.error("useLink: couldn't make a sign-in token (see the IAM note at the top of identity.ts)", { err });
    throw new HttpsError("internal", "Couldn't open your link right now.");
  }
});

/**
 * Hosts: "Same person as…". Moves `from`'s dishes, vote, RSVP, and pick to
 * `into` (keeping into's own when both have one), then removes `from`.
 */
export const mergeMembers = onCall({ maxInstances: 10 }, async (request) => {
  const uid = request.auth?.uid;
  if (!uid) throw new HttpsError("unauthenticated", "Sign in first.");
  const sessionId = text(request.data?.sessionId);
  const from = text(request.data?.from);
  const into = text(request.data?.into);
  if (!sessionId || !from || !into || from === into) throw new HttpsError("invalid-argument", "Pick two different people.");

  const sessionRef = db().collection("sessions").doc(sessionId);
  const session = (await sessionRef.get()).data();
  if (!session) throw new HttpsError("not-found", "That plan has ended.");
  if (!hostsOf(session).includes(uid)) throw new HttpsError("permission-denied", "Only organizers can do that.");
  if (from === session.createdBy) throw new HttpsError("failed-precondition", "The organizer can't be merged into someone else.");

  const members = sessionRef.collection("members");
  const [fromMember, intoMember] = await Promise.all([members.doc(from).get(), members.doc(into).get()]);
  if (!fromMember.exists || !intoMember.exists) throw new HttpsError("not-found", "One of them isn't in this plan anymore.");
  const intoName = (text(intoMember.get("name")) ?? "Someone").slice(0, 40);

  const batch = db().batch();
  const items = sessionRef.collection("items");
  const [claimed, added] = await Promise.all([
    items.where("claimedByID", "==", from).get(),
    items.where("addedByID", "==", from).get(),
  ]);
  for (const doc of claimed.docs) batch.update(doc.ref, { claimedByID: into, claimedBy: intoName });
  for (const doc of added.docs) batch.update(doc.ref, { addedByID: into, addedBy: intoName });

  // One vote, RSVP, and arrival time each: keep into's if they have one.
  for (const name of ["votes", "rsvps", "eta"]) {
    const [a, b] = await Promise.all([sessionRef.collection(name).doc(from).get(), sessionRef.collection(name).doc(into).get()]);
    if (!a.exists) continue;
    if (!b.exists) {
      const data = { ...a.data() };
      if ("voterID" in data) { data.voterID = into; data.voterName = intoName; }
      if ("userID" in data) { data.userID = into; data.name = intoName; }
      batch.set(b.ref, data);
    }
    batch.delete(a.ref);
  }

  const update: Record<string, unknown> = {};
  const picks = session.picksBy as Record<string, string> | undefined;
  if (picks && picks[from]) {
    if (!picks[into]) update[`picksBy.${into}`] = picks[from];
    update[`picksBy.${from}`] = FieldValue.delete();
  }
  if (Array.isArray(session.hosts) && session.hosts.includes(from)) {
    update.hosts = [...new Set(session.hosts.map((h: string) => (h === from ? into : h)))];
  }
  if (Object.keys(update).length > 0) batch.update(sessionRef, update);
  batch.delete(members.doc(from));
  await batch.commit();
  logger.info("mergeMembers", { sessionId, from, into, by: uid });
  return { ok: true };
});

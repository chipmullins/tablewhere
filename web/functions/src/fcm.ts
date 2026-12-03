/**
 * Android countdown messages (the Android stand-in for the Live Activity).
 * FCM data-only messages at high priority: the app builds an ongoing
 * notification with a chronometer and +10 / +15 / I'm here actions. Same
 * start / update / end steps as the APNs Live Activity in liveActivities.ts,
 * sent to the device doc's `fcmToken` when `platform == "android"`.
 */
import { getMessaging } from "firebase-admin/messaging";
import { logger } from "firebase-functions/v2";

export interface FcmResult { ok: boolean; dead: boolean; }

const DEAD = new Set([
  "messaging/registration-token-not-registered",
  "messaging/invalid-registration-token",
  "messaging/invalid-argument",
]);

/** A device doc that gets FCM countdowns instead of APNs Live Activities. */
export function isAndroid(device: { platform?: unknown }): boolean {
  return device.platform === "android";
}

/**
 * One countdown message. `data` values must be strings (FCM data payload).
 * Never throws.
 */
export async function sendCountdown(token: string, data: Record<string, string>, opts: { high?: boolean } = {}): Promise<FcmResult> {
  if (typeof token !== "string" || token.length < 20 || token.length > 400) return { ok: false, dead: true };
  try {
    await getMessaging().send({
      token,
      data: { type: "countdown", ...data },
      android: {
        priority: opts.high === false ? "normal" : "high",
        // Only the newest countdown message per plan matters.
        collapseKey: `countdown-${data.sessionId ?? ""}`.slice(0, 64),
        ttl: 30 * 60 * 1000,
      },
    });
    return { ok: true, dead: false };
  } catch (err) {
    const code = (err as { code?: string })?.code ?? "unknown";
    const dead = DEAD.has(code);
    if (!dead) logger.warn("FCM countdown not sent", { code });
    return { ok: false, dead };
  }
}

/** contentState (Swift seconds) → plain FCM strings in UNIX ms, for the Android app. */
export function androidState(state: Record<string, unknown>): Record<string, string> {
  const ms = (swift: unknown) => typeof swift === "number" ? String(Math.round((swift + 978307200) * 1000)) : "";
  const out: Record<string, string> = {
    meetTime: ms(state.meetTime),
    leaveAt: ms(state.leaveAt),
    travelMinutes: String(state.travelMinutes ?? 0),
  };
  if (Array.isArray(state.arrivals)) {
    out.arrivals = JSON.stringify((state.arrivals as Array<Record<string, unknown>>).map((a) => ({
      name: a.name, status: a.status, ...(typeof a.eta === "number" ? { eta: Number(ms(a.eta)) } : {}),
    })));
  }
  if (typeof state.myStatus === "string") out.myStatus = state.myStatus;
  if (typeof state.expected === "number") out.expected = String(state.expected);
  if (state.allHere) out.allHere = "1";
  return out;
}

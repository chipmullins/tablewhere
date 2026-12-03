/**
 * Apple Maps Server API access for the Android app (drive times: "Let's go ·
 * N min drive", leave-by, On my way). The Maps private key stays here as a
 * secret; the app gets a short-lived Server API access token and calls
 * https://maps-api.apple.com/v1/etas itself. MapKit JS (the map and search)
 * keeps using the web token in mapkit-token.js.
 *
 * Secrets (set once):
 *   firebase functions:secrets:set MAPS_KEY_P8 < AuthKey_6GP6SL584A.p8
 *   firebase functions:secrets:set MAPS_KEY_ID          (6GP6SL584A)
 *
 * Calls share the team's 25,000 a day with MapKit JS and the web page; each
 * token mint is counted on the stats page (mapsTokens).
 */
import { createSign } from "node:crypto";
import { defineSecret } from "firebase-functions/params";
import { HttpsError, onCall } from "firebase-functions/v2/https";
import { logger } from "firebase-functions/v2";
import { bumpStat } from "./stats";

export const MAPS_KEY_P8 = defineSecret("MAPS_KEY_P8");
export const MAPS_KEY_ID = defineSecret("MAPS_KEY_ID");
const TEAM_ID = "4XK3F69URN";

const b64url = (input: Buffer | string) => Buffer.from(input).toString("base64url");

/** A 30-minute auth JWT for /v1/token. */
function authJwt(): string {
  const now = Math.floor(Date.now() / 1000);
  const header = b64url(JSON.stringify({ alg: "ES256", kid: MAPS_KEY_ID.value().trim(), typ: "JWT" }));
  const claims = b64url(JSON.stringify({ iss: TEAM_ID, iat: now, exp: now + 30 * 60 }));
  const signer = createSign("SHA256");
  signer.update(`${header}.${claims}`);
  const signature = signer.sign({ key: MAPS_KEY_P8.value(), dsaEncoding: "ieee-p1363" });
  return `${header}.${claims}.${b64url(signature)}`;
}

let cached: { accessToken: string; expiresAt: number } | null = null;

export const mapsToken = onCall({ secrets: [MAPS_KEY_P8, MAPS_KEY_ID], maxInstances: 5 }, async (request) => {
  // Signed-in app users only (the anonymous sign-in group plans use).
  if (!request.auth) throw new HttpsError("unauthenticated", "Sign in first.");
  const now = Date.now();
  // One Apple token serves every phone until a few minutes before it expires.
  if (cached && cached.expiresAt - now > 5 * 60 * 1000) {
    return { accessToken: cached.accessToken, expiresAt: cached.expiresAt };
  }
  const res = await fetch("https://maps-api.apple.com/v1/token", {
    headers: { Authorization: `Bearer ${authJwt()}` },
  });
  if (!res.ok) {
    logger.error("Maps token refused", { status: res.status });
    throw new HttpsError("unavailable", "Apple Maps isn't available right now.");
  }
  const body = await res.json() as { accessToken?: string; expiresInSeconds?: number };
  if (!body.accessToken) throw new HttpsError("unavailable", "Apple Maps isn't available right now.");
  cached = { accessToken: body.accessToken, expiresAt: now + (body.expiresInSeconds ?? 1800) * 1000 };
  await bumpStat("mapsTokens");
  return { accessToken: cached.accessToken, expiresAt: cached.expiresAt };
});

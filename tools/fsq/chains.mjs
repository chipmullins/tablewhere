// Which restaurant names are chains, for the apps' "Local spots only" filter.
//
// A name is a chain when it's at 10 or more places across the area (the whole
// US, monthly) AND most of those places that list a website share one
// (olivegarden.com). Unrelated restaurants that happen to share a name, like
// the many independent "China Garden"s, each have their own website or none,
// so they stay local. Sites that host many restaurants (Facebook, Toast,
// Square…) don't count as a shared website.
//
// Names are compared the way the apps compare them (FastFood.normalize:
// lowercase, "&" read as "and", no apostrophes or other punctuation).
import { normalize } from "../../web/public/food-filters.js";

export const MIN_LOCATIONS = 10;
/** Of the places with a website, at least this share use the chain's own site. */
export const MIN_SHARE = 0.5;
/** And at least this many places do. */
export const MIN_SAME_SITE = 3;

/** Names that pass the rule but aren't one company. Add to this when one turns up. */
export const NOT_CHAINS = new Set([]);

// Ordering, page-building and social sites that many unrelated restaurants use.
const SHARED_HOSTS = new Set([
  "facebook.com", "instagram.com", "twitter.com", "x.com", "tiktok.com", "linktr.ee", "yelp.com", "google.com",
  "business.site", "sites.google.com", "wixsite.com", "wix.com", "squarespace.com", "square.site", "weebly.com",
  "wordpress.com", "godaddysites.com", "toasttab.com", "clover.com", "chownow.com", "menufy.com", "doordash.com",
  "ubereats.com", "grubhub.com", "order.online", "spotapps.co", "bentobox.com", "popmenu.com", "beyondmenu.com",
  "allmenus.com", "menupages.com", "slicelife.com", "seamless.com", "tripadvisor.com", "opentable.com",
  "restaurantji.com", "mobile-webview.gmail.com", "blogspot.com", "carrd.co", "eatstreet.com",
]);

/** "https://locations.olivegarden.com/ky/..." → "olivegarden.com"; null for none or a shared host. */
export function siteOf(url) {
  if (typeof url !== "string" || !url.trim()) return null;
  let host;
  try { host = new URL(/^[a-z]+:\/\//i.test(url.trim()) ? url.trim() : `https://${url.trim()}`).hostname.toLowerCase(); }
  catch { return null; }
  host = host.replace(/^www\./, "");
  if (SHARED_HOSTS.has(host)) return null;
  const parts = host.split(".");
  // Keep two labels (olivegarden.com), or three for two-letter country domains (pizzahut.co.uk).
  const keep = parts.length > 2 && parts[parts.length - 2].length <= 3 && parts[parts.length - 1].length === 2 ? 3 : 2;
  const site = parts.slice(-keep).join(".");
  return SHARED_HOSTS.has(site) ? null : site;
}

/** Collects names and websites one place at a time (the whole US doesn't fit in one array). */
export class ChainCounter {
  constructor() { this.names = new Map(); }

  add(name, website) {
    const key = normalize(name);
    if (key.length < 3) return;
    let entry = this.names.get(key);
    if (!entry) { entry = { count: 0, withSite: 0, sites: null }; this.names.set(key, entry); }
    entry.count++;
    const site = siteOf(website);
    if (!site) return;
    entry.withSite++;
    entry.sites ??= new Map();
    entry.sites.set(site, (entry.sites.get(site) || 0) + 1);
  }

  /** The chain names, sorted. */
  chains({ minLocations = MIN_LOCATIONS, minShare = MIN_SHARE, minSameSite = MIN_SAME_SITE } = {}) {
    const out = [];
    for (const [name, e] of this.names) {
      if (e.count < minLocations || !e.sites || NOT_CHAINS.has(name)) continue;
      const top = Math.max(...e.sites.values());
      if (top >= minSameSite && top / e.withSite >= minShare) out.push(name);
    }
    return out.sort();
  }
}

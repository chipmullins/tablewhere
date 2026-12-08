# Foursquare cuisine data (Phase 2)

Phase 2 gives restaurants real cuisine labels and filters from Foursquare OS
Places (free, Apache 2.0). Before building it into the apps, this folder runs
the **match-rate test** decided on Dec 4: in Lexington, how many of the
restaurants Apple Maps shows can be matched to a Foursquare place? **Ship only
if 80% or more match.**

Place identity stays with Apple. Foursquare only adds a label.

## Run the test (on your Mac, about 15 minutes)

You need: Node (you have it), a free Hugging Face account, and your MapKit key
(`AuthKey_6GP6SL584A.p8`, the same one `web/tools/make-mapkit-token.mjs` uses).

1. **Get Foursquare access (one time).**
   1. Sign in or sign up at huggingface.co.
   2. Open huggingface.co/datasets/foursquare/fsq-os-places and accept the
      terms. It's gated: they ask for your contact info.
   3. Settings > Access Tokens > Create new token > type **Read**. Copy it
      (it starts with `hf_`).
2. **Get the code.**
   ```
   cd "/Volumes/External Storage/Development/tablewhere"
   git checkout redesign
   git pull
   cd tools/fsq
   npm install
   npm test
   ```
3. **Pull Lexington's Foursquare places.** This is the slow step (a few GB
   streamed, several minutes):
   ```
   HF_TOKEN=hf_paste_yours_here node fetch-fsq.mjs
   ```
4. **Pull Apple's restaurants for the same area.** About 300 Apple calls, out
   of the 25,000 a day you share with MapKit JS:
   ```
   node fetch-apple.mjs ~/path/to/AuthKey_6GP6SL584A.p8
   ```
5. **Score it:**
   ```
   node match.mjs
   ```
   It prints PASS or NOT YET and writes `data/lexington-report.md`. Send me
   that report (and `data/lexington-unmatched.csv` if it says NOT YET).

The `data/` folder isn't committed. Foursquare's data is fine to keep.
Apple's terms limit keeping its search results, so delete
`data/lexington-apple.json` when we're done with the test.

## What the report means

- **Matched**: Apple places with a Foursquare place by the same name nearby.
  "By name" matches use the place-card rules (same name or whole-word prefix,
  within 150 m). "By most words" matches share at least two-thirds of their
  meaningful words, within 60 m. Spot-check that table.
- **Plain "Restaurant" today that would get a cuisine**: the real payoff.
  These are places whose names don't say what they serve.
- **Disagreements**: the name rules and Foursquare differ. Say which is
  usually right, and we'll set the order.

## Files

- `match-lib.mjs`: matching and category-to-label rules. Labels map onto the
  app's existing set (`CuisineLabel`), so nothing downstream changes.
- `test.mjs`: checks for those rules (`npm test`).
- `fetch-fsq.mjs`, `fetch-apple.mjs`, `match.mjs`: the three steps above.
- `areas.mjs`: area boxes (`--area lexington`, or `--bbox south,west,north,east`).

## Result (Dec 7): PASS, 87.4%

- 228 of 261 Apple places matched (217 by name, 11 by most words; the fuzzy
  ones all looked right).
- 46 of the 87 places the app shows as plain "Restaurant" today get a real
  cuisine (52.9%).
- **Label order:** Apple's category (Cafe, Bakery), then the name rules, then
  Foursquare (`pickLabel`). The name rules won the disagreements 7 to 4. The
  4 were name-rule bugs, now fixed: "Frank & Dino's" isn't hot dogs, and Steak
  'n Shake and Freddy's Steakburgers are Burgers. A chain's "Fast food" gives
  way to a Foursquare cuisine.

## Build the tiles

The whole US (about an hour for the pull, a few minutes to build):

```
HF_TOKEN=hf_... node fetch-fsq.mjs --area us
node build-tiles.mjs --area us
```

Smaller areas work the same way (`--area kentucky`, `--area lexington`,
or `--bbox south,west,north,east`). List several to combine them:
`--area us,kentucky`. Places are saved as JSON Lines
(`data/<area>-fsq.jsonl`), so a whole country never has to fit in memory.

Deploy the tiles from a `main` checkout so the live site doesn't change:
copy `web/public/fsq` into the real repo's `web/public/`, then run
`firebase deploy --only hosting` from `web/`.

## The build

- **Tiles (built):** `build-tiles.mjs` writes 0.1° tiles of labeled
  Foursquare places only (name, coordinates, label code) to
  `web/public/fsq/v1/`, served by Firebase Hosting. Format in `tiles.mjs`.
  No Apple data is stored.
- **Apps:** after an Apple search, each app loads the tile for the area and
  matches on the device with these same rules. Apple's category comes first;
  then the Foursquare label; then the name rules.
- **Filters:** a cuisine chip takes Foursquare places of that cuisine first,
  then confirms each with Apple. Extra Apple lookups are capped on Android and
  the web because of the shared quota.
- **Credit:** add Foursquare's Apache 2.0 notice to `Licenses/` and the app's
  acknowledgements.
- Ship on iOS, Android and the web together.

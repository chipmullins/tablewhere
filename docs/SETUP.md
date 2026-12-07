# Setup

Everything needed to build and run Tablewhere yourself. For what the project is, see the [README](../README.md).

## Run it

You need a Mac with a current version of Xcode.

1. Install [Homebrew](https://brew.sh), then XcodeGen:
   ```sh
   brew install xcodegen
   ```
2. Generate and open the project:
   ```sh
   cd tablewhere
   xcodegen generate
   open ForkRoad.xcodeproj
   ```
3. Set signing for **all three** targets (ForkRoad, ForkRoadMessages, ForkRoadWidgets): **Signing & Capabilities** → Team.
4. Pick an iPhone simulator or your phone and press **Run**.

The project file, Info.plists, and entitlements are generated from `project.yml`, so edit that instead of changing them in Xcode. Run `xcodegen generate` again after pulling changes.

**Simulator tip:** set a location with **Features → Location**, or the app uses Lexington, KY.

### Apple Developer Program

iCloud sync, the shared sign-in between the app and the iMessage extension, and TestFlight need a paid Apple Developer Program membership on your team. On a free account, the app still runs, but lists stay on the device. If signing complains about iCloud or Keychain Sharing, check that your paid team is selected for both targets.

## Firebase setup (for group voting)

Everything except group picks works without this, and the project builds without it (you'll see a warning). It takes about 10 minutes and is free on Firebase's Spark plan.

1. Go to [console.firebase.google.com](https://console.firebase.google.com) → **Create a project** (e.g. `forkroad-app`). Analytics is optional. The free **Spark plan** is all you need here.
2. **Turn on anonymous sign-in:** left sidebar → **Authentication** (also under **Security**) → **Get started** if shown → **Sign-in method** tab → **Anonymous** → **Enable** → **Save**.
3. **Create the database:** left sidebar → **Databases & Storage → Firestore Database** → **Create database**. Pick the **Standard** edition if asked, a US location (can't be changed later), and **production mode**. Tablewhere's rules replace the defaults when you deploy in step 6.
4. **Add the iPhone app:** **Project Overview → + Add app → Apple (iOS)**. Bundle ID: `com.chipmullins.forkroad`. Download **GoogleService-Info.plist** and put it in `Config/` (it's ignored by Git). Skip the "Add Firebase SDK" and "initialization code" steps; the app already does both.
5. **Add the web app** (for the voting page): **Project Overview → + Add app → Web (`</>`)**. Copy the `firebaseConfig` it shows into `web/public/firebase-config.js` (start from `firebase-config.example.js`). You don't need Firebase Hosting setup from that screen; step 6 handles it.
6. Deploy the web page and security rules:
   ```sh
   npm install -g firebase-tools
   cd web
   firebase login
   firebase use --add          # pick your project
   firebase deploy --only hosting,firestore
   ```
7. In `Shared/Support/AppConfig.swift`, set `webHost` to `<your-project-id>.web.app`.
8. Run `xcodegen generate` again and rebuild.

### Adding places from the web vote page (optional)

Friends without the app can suggest places on the vote page, using Apple Maps search (MapKit JS). It needs a token, made on your Mac from your MapKit JS key:

1. Apple Developer → **Certificates, Identifiers & Profiles** → **Keys** → your MapKit JS key (Key ID `6GP6SL584A`). Keep its `.p8` file on your Mac; never commit or share it.
2. Run `node web/tools/make-mapkit-token.mjs /path/to/AuthKey_6GP6SL584A.p8`. It writes `web/public/mapkit-token.js`, which only works on forkroad-app.web.app and lasts a year.
3. `cd web && firebase deploy --only hosting`.

The token is safe to commit (it's origin-restricted, and MapKit JS tokens are meant to sit in web pages). Without it, the page still works for voting; the Suggest button just doesn't appear.

### Usage stats (private)

Tablewhere counts anonymous daily totals in `stats/{yyyy-mm-dd}` (UTC): active and new devices, spins (and eat-in spins), groups started, places added, RSVPs, On my way and Running late taps, tour finished or skipped, and web visitors, votes and picks. Cloud Functions add three counts only the server sees: Lock Screen countdowns started, plans that got a meet time, and plans where everyone arrived. Nothing about who, where, or which places. Users can turn the app's counts off in Settings.

New count names have to be added in three places: `UsageStat` in `Shared/Group/UsageStats.swift` (or `web/functions/src/stats.ts` for server counts), `statFields()` in `web/firestore.rules` (app and web counts only), and `FIELDS` in `web/public/stats.js`.

See them at **https://forkroad-app.web.app/stats**. One-time setup:

1. Firebase console → **Authentication → Sign-in method → Add new provider → Google** → Enable → Save.
2. Open the stats page and sign in with Google. It shows your user ID.
3. Firebase console → **Firestore** → start a collection **`admins`** → add a document whose **ID is that user ID** (any field, like `name` set to your name). Reload the page.

Downloads, retention, and crashes come from App Store Connect → Analytics.

### Push notifications and Lock Screen countdowns (optional)

"Maya voted" and "It's decided" alerts, the Lock Screen countdowns, and the server-side stats come from Cloud Functions in `web/functions/`.

1. Upgrade the Firebase project to the **Blaze (pay-as-you-go) plan**. Cloud Functions require it, but the free monthly allowance covers light use, so this usually costs nothing. Set a budget alert in Google Cloud if you want peace of mind.
2. In the Apple Developer site, create an **APNs Auth Key** (.p8). In Firebase console → **Project settings → Cloud Messaging → Apple app configuration**, upload it with its Key ID and your Team ID.
3. Lock Screen countdowns are sent to APNs directly, so the functions need the same key as secrets (run in `web/`):
   ```sh
   firebase functions:secrets:set APNS_KEY_P8 < /path/to/AuthKey_XXXXXXXXXX.p8
   firebase functions:secrets:set APNS_KEY_ID      # the 10-character Key ID
   ```
4. Deploy (from `web/`):
   ```sh
   firebase deploy --only functions,firestore,hosting
   ```
   If the predeploy step fails with `Cannot read properties of undefined (reading 'stdin')`, the standalone Firebase CLI's bundled npm is the problem. Install the CLI with `npm install -g firebase-tools` instead.
5. Check delivery with `firebase functions:log`. If a countdown never appears, look for `liveActivityTick` and `Live Activity start` lines first.

Without this step, group picks still work. People just don't get alerts or countdowns.

### How group picks work

- Sessions live in Firestore (`sessions/{id}`, with `votes` and `members` subcollections). Everyone signs in anonymously, so there are no accounts.
- `web/firestore.rules` lets anyone with the link see a session, but nobody can list sessions. Join codes are looked up one at a time through `joinCodes/{code}`. Only you can write your own vote, and only until the timer runs out. Only the creator can lock in the result or set the meeting time. Other people get **one pick each** while it's open (recorded in `picksBy`): in a Spin everyone, creator included, adds one place; in a Vote the creator can add up to 12 and everyone else can suggest one. After changing the rules, deploy them with `firebase deploy --only firestore`.
- Ties and spins are decided by a fair, repeatable pick seeded by the session ID, so every device agrees.

## Android

The Android app lives in `android/`: Kotlin and Jetpack Compose. It uses the same Firebase project, functions, rules and web page as iOS. `android/core` is the pure-Kotlin port of PickerCore.

1. **Open it.** In Android Studio (Otter or newer), choose **File → Open** and pick the `android` folder. Let Gradle sync. If Studio offers to update AGP, Kotlin, the Compose BOM, or Firebase, go ahead. The versions in `android/gradle/libs.versions.toml` may be a little behind. There's no `gradle-wrapper.jar` in the repo. Studio doesn't need it. To build from the command line, run `gradle wrapper` once in `android/`.
2. **Firebase app.** In the Firebase console (`forkroad-app`) → **Project settings → Add app → Android**, use the package name `com.chipmullins.tablewhere`. Add the SHA-1 and SHA-256 of your debug key (`./gradlew signingReport`, or Studio's Gradle panel). Download `google-services.json` into `android/app/`. It's ignored by Git. Without it, the app still builds, but group plans and pushes are off.
3. **Anonymous sign-in** is already on for iOS, so there's nothing to change.
4. **Drive times (Apple Maps Server API).** The Android app gets drive times through the `mapsToken` callable function, so the Maps private key stays on the server. Set the secrets once (in `web/`), using the MapKit key (Key ID `6GP6SL584A`, the same key the MapKit JS token script uses):
   ```sh
   firebase functions:secrets:set MAPS_KEY_P8 < ~/Keys/AuthKey_6GP6SL584A.p8
   firebase functions:secrets:set MAPS_KEY_ID      # 6GP6SL584A
   ```
   Without them, the app uses MapKit JS for drive times while it's open, but On my way can't update in the background.
5. **Deploy** the functions (FCM countdowns, `mapsToken`), rules (`platform` and `fcmToken` on device docs) and hosting (`assetlinks.json`):
   ```sh
   cd web && firebase deploy --only functions,firestore,hosting
   ```
6. **Invite links open the app (App Links).** Put the SHA-256 fingerprints in `web/public/.well-known/assetlinks.json`, replacing the three placeholders:
   - **Play App Signing key:** Play Console → your app → **Test and release → App integrity → App signing**. Copy the "App signing key certificate" SHA-256.
   - **Upload key:** shown on the same page.
   - **Debug key:** from `signingReport`.
   Deploy hosting again. Check with `adb shell pm get-app-links com.chipmullins.tablewhere` (it should say `verified`). Links still open the web page on phones without the app.
7. **Maps.** The map and search are MapKit JS, loaded from `android/app/src/main/assets/mapkit.html` with the web host as its origin, so the existing token in `web/public/mapkit-token.js` works. When you renew that token (yearly), Android picks it up with no app update. Android search draws from the same 25,000-a-day MapKit JS quota as the web page; each `mapsToken` mint is counted on the stats page.
8. **Google Play.** Create the app in the Play Console with the same package name, and turn on Play App Signing (the default). Use an internal testing track for builds before production.

Tests for the Kotlin core: `cd android && ./gradlew :core:test`.

## Run the tests

```sh
(cd Packages/PickerCore && swift test)   # app logic
node web/tests/run.mjs                   # web page, in a headless browser (needs Playwright)
node web/tools/test-food-filters.mjs     # Swift, web and Kotlin filter lists match
(cd android && ./gradlew :core:test)    # Android core logic (JUnit)
```

The fast-food, coffee-and-sweets and not-a-restaurant lists live in Swift (`Packages/PickerCore`). After editing them, run `node web/tools/make-food-filters.mjs` to regenerate the web page's copy and the Android copy (`android/core/.../FoodFilterLists.kt`).

## Known limits

- **MapKit has no cuisine data.** Cuisine chips search for phrases like "Mexican restaurant." Once a place has been labeled by a cuisine search, the app remembers that label (`Shared/Search/LabelMemory.swift`).
- **Hours, photos and reviews come from Apple's place card, which the app can show but not read.** The restaurant screen opens Apple's card (iOS 18+ `mapItemDetailSheet`; MapKit JS `PlaceDetail` on Android and the web vote page), found with one name search near the saved coordinates (`PlaceNameMatch`). iOS 17 keeps Look Around and the website link. Because the app can't read hours, there's no "open now" filter, and Spin keeps its late-night "check hours before you go" note.
- **"No fast food" matches a list of chain names** (`PickerCore/FastFood.swift`). Add names to it as you find gaps, with a test in `FastFoodTests.swift`.
- **iMessage voting needs Tablewhere installed.** Friends without it use the web link, which is sent along with the vote.


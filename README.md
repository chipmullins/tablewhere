<p align="center">
  <img src="docs/images/banner.png" alt="Tablewhere" width="800">
</p>

# Tablewhere

An iOS and Android app for deciding where to eat, alone or as a group, with a web client so people without the app can join in. Solo users spin for a random nearby restaurant. Groups vote or spin on shared picks, then share a meet time and live arrival estimates. The iOS app also has an iMessage extension, widgets, and a Lock Screen Live Activity. The Android app has the same features apart from iMessage, and joins the same group plans.

I designed, built, and maintain it myself. It's [live on the App Store](https://apps.apple.com/us/app/tablewhere-where-to-eat/id6829308313). The current version is 1.2.1.

<p align="center">
  <img src="docs/images/group.png" width="200" alt="Starting a group plan">
  <img src="docs/images/on-the-way.png" width="200" alt="Seeing who's on the way">
  <img src="docs/images/lock-screen.png" width="200" alt="Lock Screen countdown">
  <img src="docs/images/web-join.png" width="200" alt="Joining from a link in the browser">
</p>

<sub>These screenshots are from 1.1. Version 1.2 changed the layout.</sub>

## Features

- **Solo:** browse nearby restaurants on a map with cuisine, diet, distance, and fast-food filters. Spin for a random pick that skips blacklisted and recently picked places, or spin home-cooked meals instead. Lists sync through iCloud.
- **Groups:** four decision modes: vote, spin everyone's picks, random spin, or a fixed pick. Friends join from a link in any browser or from an iMessage thread. No account is required.
- **Plans:** set a meet time and get a leave-by reminder based on live traffic. The Lock Screen countdown is started by the server, and the group shares arrival times without sharing anyone's location.

## Architecture

| Part | Stack |
|---|---|
| iOS app | Swift, SwiftUI (iOS 17+), SwiftData + CloudKit, MapKit, ActivityKit, WidgetKit, App Intents |
| Android app | Kotlin, Jetpack Compose (Android 8+), Room, MapKit JS in a WebView, FCM, a foreground service, Glance widget, App Shortcuts, App Links |
| iMessage extension | Messages framework, sharing code with the app through `Shared/` |
| Core logic | `PickerCore`, a Swift package with no UI or network code (spins, tallies, filters, arrivals), ported to a pure Kotlin module (`android/core`) with the same tests |
| Backend | Firebase: Firestore, anonymous Auth, Cloud Functions (TypeScript), Hosting |
| Web client | Plain JavaScript + MapKit JS, no framework or build step, tested with Playwright |
| Push | FCM for alerts on both platforms. APNs is called directly from Cloud Functions with a signed JWT for Live Activities; Android gets the same countdown as FCM data messages |

XcodeGen generates the Xcode project from `project.yml`, so targets, entitlements, and build settings are reviewable in one text file and the project file never causes merge conflicts.

## Technical decisions

**Deterministic group results without a referee.** Ties and spins use `Tally.stablePick`, which picks from the sorted candidate IDs using an FNV-1a hash seeded with the session ID. Every phone and iMessage extension computes the same winner on its own from the same input, so no server call or locking is needed, and browser participants read the result from the session.

**Access control without accounts.** Every participant gets an anonymous Firebase identity, and Firestore security rules enforce the rest:
- Anyone with a session's link can read it, but nobody can list sessions.
- Users can change only their own vote, and only while voting is open.
- Only the session's creator can lock in a result.
- Device tokens and arrival data are readable only by their owner or by members of the plan.

**Server-started Live Activities.** iOS only lets an app start a Live Activity while the app is in the foreground, which doesn't help for a dinner three hours away. Instead, the app registers a push-to-start token. A scheduled Cloud Function (`liveActivities.ts`) starts each person's countdown at the right time, updates it as people leave or arrive, and ends it when everyone has arrived.

**ETAs instead of location.** "On my way" uses location on the device only, works out drive time with MapKit, and uploads just the estimated arrival time. It writes only when the estimate changes by two minutes or more, which limits battery use and Firestore writes.

**One source of truth for filters.** The cuisine, diet, and fast-food lists are defined in Swift. A Node script generates the matching JavaScript and Kotlin, and a test fails if any copy drifts.

**Same groups on both platforms.** Android reads and writes the same Firestore documents as iOS and the web page, field for field, so an Android phone, an iPhone and a browser can all be in one plan. The deterministic pieces have to agree byte for byte across three languages:
- Place IDs (name plus coordinates rounded the way Swift prints a `Double`).
- The FNV-1a tie-break.
- The SHA-256 blacklist hashes.
The Kotlin tests pin those values.

**Apple Maps on Android.** The Android app uses MapKit JS in a WebView, wrapped as one Compose component with a Kotlin-to-JavaScript bridge, so maps and search use the same Apple data as iOS. The page loads with the web host as its origin, so it uses the same origin-restricted token as the vote page. Search runs through a hidden instance of the same page, with the iOS search strategy, cache and rate budget ported to Kotlin. Drive times use the Apple Maps Server API with a short-lived token from a callable Cloud Function, so the private key never ships in the app and background ETA updates don't need a WebView.

**One server, two countdowns.** The scheduled function that starts, updates and ends iOS Live Activities checks each device's `platform`. Android devices get the same start, update and end steps as high-priority FCM data messages, and the app turns them into an ongoing notification with a chronometer, who's on the way, and +10 / +15 / I'm here actions. On Android 16 it asks to be promoted to a Live Update.

**Search that survives an upstream failure.** In December 2026, Apple's point-of-interest category filter started returning no results for restaurant searches, so search came back empty in both the app and the web client. Now both clients do this:
- Try the filtered search first.
- On an empty result or an error, re-run the search unfiltered and keep only results that pass a local food check: an Apple food category, or a food word in the name when the place has no category.
- Treat throttling (`MKError.loadingThrottled`) separately from "no results": wait, retry once, then show a specific message.

The web client remembers that the filter is broken for the rest of the page session, so it doesn't spend MapKit JS quota on a request it knows will fail.

**Privacy-preserving analytics.** The app sends only anonymous daily totals, such as the number of spins, with no names, places, or device IDs. The totals appear on a private admin page, and users can turn them off in Settings.

## Trade-offs and limitations

- **Links act as access tokens.** Anyone with a session link can view that session. That's the price of no sign-up. Nobody can list sessions, and the creator can delete one.
- **Web and Android search share one quota.** MapKit JS and the Maps Server API allow 25,000 service calls per day per developer team, and every web visitor and Android user draws from it. Android caches nearby results for 10 minutes and debounces searches; if it takes off, Google Places would be the fallback. The iOS app has no daily cap but is throttled per device.
- **Restaurant data comes from Apple Maps.** Search quality, categories, and coverage depend on Apple's data. The food check is a heuristic, so it can occasionally let a non-restaurant through or drop a real one.
- **Legacy naming.** The app was called ForkRoad early on, and the code, bundle IDs, iCloud container, and Firebase project still use that name. Renaming them would break existing installs and synced data, so only the public name changed.

## Repository layout

```
ForkRoad/              iOS app (features, models, services)
android/               Android app (Compose) and android/core, the Kotlin port of PickerCore
MessagesExtension/     iMessage extension
ForkRoadWidgets/       Home Screen widget and Lock Screen Live Activity
Shared/                Code shared by the app, iMessage extension and widgets
Packages/PickerCore/   Platform-independent logic and unit tests
web/                   Hosting site, Firestore rules, Cloud Functions, Playwright tests
Design/                App icon source art
docs/                  Setup guide and redesign checklist
```

## Tests

```sh
(cd Packages/PickerCore && swift test)   # 66 unit tests: spins, tallies, filters, meet times, arrivals
(cd android && ./gradlew :core:test)    # the same tests in Kotlin, plus cross-platform ID and hash checks
node web/tests/run.mjs                   # 25 browser tests against stubbed MapKit JS and Firebase
node web/tools/test-food-filters.mjs     # Swift, web and Kotlin filter lists match
```

## Running it locally

You need a Mac with Xcode and XcodeGen for iOS, or Android Studio for Android, plus your own Firebase project and MapKit JS key. [docs/SETUP.md](docs/SETUP.md) walks through each step.

## Background

I started this because my family could never agree on where to eat, and after deciding, we'd still be texting about when to leave. The scope grew from a random picker into coordinating the whole evening.

---

Chip Mullins

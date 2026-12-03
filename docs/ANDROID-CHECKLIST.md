# Android parity checklist (1.0.0)

Each feature from the iOS app (from `REDESIGN-CHECKLIST.md` and the Android handoff), and where it lives in `android/`. Paths are under `app/src/main/kotlin/com/chipmullins/tablewhere/` unless they say `core/`.

**Status:** everything below is written. It has **not been compiled or run yet**: the build sandbox couldn't reach Google's Maven or download a Kotlin compiler. Expect one round of compile fixes in Android Studio, then a device test pass. Lines marked *differs* say where Android can't do exactly what iOS does.

## Shared logic (`core/`)
- [x] Spin rules (Randomizer), Tally with the FNV-1a stable pick, JoinCode, GroupLinks
- [x] GroupSession: modes, filters, blacklist hashes, RSVPs, ETAs, ArrivalBoard
- [x] MeetTimes (quarter hours, labels, "tomorrow at 7:00 PM")
- [x] Food filters: FastFood, CoffeeAndSweets, NotARestaurant, CuisineLabel. The lists are generated from Swift (`FoodFilterLists.kt`), and `web/tools/test-food-filters.mjs` checks them.
- [x] CuisineFilter, DietFilter, CuisineIcon
- [x] All PickerCore tests ported to JUnit, plus checks that place IDs, hashes and tie-breaks match Swift and the web byte for byte

## App shell
- [x] Floating dark pill tab bar; reopens on the last tab (`ui/Root.kt`)
- [x] Undo toast above the pill
- [x] Deep links (`MainActivity.kt`):
  - Invite links: `https://forkroad-app.web.app/v/<id>` (App Links)
  - In-app links: `tablewhere://group|spin|place|visit|join`
- [x] On foreground: anonymous active-device count, "How was it?"

## Onboarding (`ui/onboarding`)
- [x] Tour pages with mockup cards
- [x] Location explained before the permission ask, or pick a city
- [x] Then notifications, then your name
- [x] Tour finished / skipped stats

## Spin (`ui/spin`)
- [x] Map-first home: hero map, floating location and filter pills, a sheet with "Tonight?" and the count
- [x] Eat out / Eat in
- [x] Sources: Nearby, Custom, Favorites, To try
- [x] Area menu and No fast food chip for saved lists
- [x] Pool rules: blacklist (place + category), past week's repeats, "Not tonight" for 6 h, Leave out of spins, radius only for Nearby
- [x] Full-screen reveal, or the quick reel (Settings → Full-screen spin)
- [x] Custom wheel editor: search, type your own, max 20, needs 2
- [x] Result screen:
  - Saffron header: THE WHEEL PICKED, share, spin again, close
  - Icon actions, "Let's go · N min drive", "Make it a group plan", See details
  - "Not tonight · spin again", with Undo
  - Eat in variant, swipe left for Not tonight
- [x] Late-night note, empty-reel messages, hints

## Discover (`ui/discover`)
- [x] "Find a place": search by name or craving, cuisine chips (up to 4), location / Filters / Map pills
- [x] Filters sheet: radius 0.5–10 mi with presets, diet, No fast food, No coffee & sweets
- [x] Spin for it; Nearby list with Show more; pull to refresh; loading skeleton
- [x] States: location off, can't reach Apple Maps, no places (bigger radius / clear filters)
- [x] Full map: radius circle, tap a pin for Details / Directions, tap to search there, Search this area, My location
- [x] Label memory (`maps/LabelMemory.kt`)

## Place detail (`ui/detail`)
- [x] Call, Favorite, Try later, Blacklist (this place / whole category) or Edit, Share
- [x] Let's go · directions, View menu & hours (Custom Tab), Make it a group plan
- [x] Address (selectable), Leave out of spins, Your note
- [ ] *Differs:* no Look Around on Android, so the hero is an Apple map.

## Lists (`ui/lists`)
- [x] Favorites, To try, Home meals, Blacklist, with counts
- [x] Metro areas within ~25 mi, plus added areas (Trips: add a city, browse it, save spots)
- [x] Your own places, with address lookup
- [x] Recipes with note and link
- [x] Spin my favorites / to try / what to make
- [x] Storage is device-only (Room), as decided for v1

## "How was it?" (`util/VisitFollowUp.kt`, `ui/HowWasIt.kt`)
- [x] A quiet notification about 2.5 h after directions (11 AM next day if it's late)
- [x] The in-app sheet: Loved it / It was fine / Never again / We didn't go

## Group plans (`group/`, `ui/group`)
- [x] Same Firestore documents as iOS and the web page; anonymous sign-in
- [x] Four modes: Vote, Spin our picks, Surprise us, I'll pick
- [x] Group filters, How many are eating, voting timer, date & time, note, RSVPs with reply-by
- [x] Join by link (App Links) or by code
- [x] Start a plan from a spin result or place detail
- [x] Lobby:
  - Live tally, LEADING / RULED OUT, "3 of 4 picks in", waiting names
  - Owner actions: lock it in or spin it (the "It's decided" push waits while the wheel plays), remove a place, reopen, end
  - Members: leave
- [x] Winner card: meet countdown, avatar stack, "2/4 here", Directions, Call, Website
- [x] Send everyone the plan (Sharesheet), Add to calendar (insert intent)
- [x] Pushes: FCM token on member docs (the existing functions already send to it)

## Plans
- [x] Leave-by reminder from live traffic plus 5 min, saved for the server's countdown (`push/LeaveBy.kt`)
- [x] Countdown (`push/Countdown.kt`):
  - Server-started over FCM (`web/functions/src/fcm.ts`)
  - Ongoing notification with a chronometer, who's on the way, "2/4 here", +10 / +15 / I'm here
  - Asks to be a Live Update on Android 16
  - Removed at the time you chose
- [x] On my way (`push/OnMyWay.kt`):
  - A foreground service (type location) shares ETAs only
  - Writes only when the ETA moves 2+ minutes; arrival within 100 m
  - Running late, Stop sharing, Everyone's here

## Elsewhere
- [x] Widget: Tonight's Pick with Spin again (Glance)
- [x] Shortcuts: Pick dinner, Spin, New group plan (`res/xml/shortcuts.xml`)
- [x] Settings:
  - Name, radius, filters, diet, full-screen spin
  - Countdown on/off, lead time 1–8 h, when to remove it
  - Appearance, How was it?, notification settings, anonymous stats
  - Clear spin history, take the tour
- [x] Usage stats: the same fields as iOS; every field is already in `statFields()`

## Not done yet
- [ ] Play Store banner on the web vote page (after the listing exists)
- [ ] Share as image (iOS share card): Android shares text with a map link
- [ ] Real SHA-256 fingerprints in `web/public/.well-known/assetlinks.json`

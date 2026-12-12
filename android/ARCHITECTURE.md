# Echelon for Android: architecture

One Gradle module (`:app`), package root `com.echelon.eve`. Kotlin 2.4 (compiled by AGP 9's built-in Kotlin),
Jetpack Compose with Material 3, manual DI. The app is a client of the Worker (`worker/index.js`): the Worker keeps the
EVE tokens and syncs ESI every 10 minutes; the app holds only per-pilot sessions.

```
com.echelon.eve
├── EchelonApp, MainActivity   process + the one activity (splash, edge-to-edge, sign-in deep link, Custom Tabs)
├── AppContainer               manual DI: every long-lived object, built once
├── core
│   ├── api        EchelonApi (OkHttp + kotlinx.serialization), ApiError / Problem (expired vs outage)
│   ├── auth       Pkce, SessionStore (Keystore AES-GCM + DataStore), AuthManager (the mobile sign-in)
│   ├── cache      ConditionalCache (ETag + body on disk), UniverseCache (universe document per version)
│   ├── data       PilotRepository, WingRepository, MarketRepository, SyncCoordinator, Prefs
│   ├── esi        public ESI: EveNames (names, types, groups), SkillGroups (published skill groups, 7-day disk cache)
│   ├── model      the Worker's JSON: PrivatePilot, PublicPilot, WingPilot, MarketSnapshot, UniverseDoc, LiveStatus …
│   ├── js         PlannerBridge: the web's planners in QuickJS
│   ├── wing       WingChannel (live wing room over WebSocket), protocol models
│   └── push       optional FCM: PushRegistrar, EchelonMessagingService, notifications
├── ui
│   ├── theme      tokens (from styles/tokens.css), Material 3 scheme, fonts, shapes, EchelonTheme
│   ├── components cards, stat tiles, chips, rows, progress, states, countdown, portraits, buttons, wing chip
│   ├── motion     springs, nav transitions, shared elements, animated number, starfield, haptics
│   ├── format     ISK and number formatting (the web's format()), durations, security colours
│   └── catalog    DesignCatalog: every component on one page (and its screenshot test)
├── nav            the shell: Destination, routes, FeatureRegistry, top/bottom bars, hubs, Settings, Welcome
├── fly          wing (calls, shared plans, presence), timers (foreground service), where I am, fit; and the Pilot
│                tab's screens (profile, skills, wallet, orders, contracts, jobs, mail, calendar, contacts, killmails, items)
├── plan         next up, explore, build, mine, trade, sell, haul routes, star map, wing goals (the web's planners via the bridge)
│                market: item search over the Worker's catalog, Jita 4-4 and Thera prices and history from public ESI; a shopping list kept on the device (SharedPreferences "market") with its total at each hub
├── corp         starbases, structures, wallet, members, corp jobs, customs offices, assets (GET /api/corp, /api/assets)
```

Rules: `ui` depends on nothing in the app but itself. `core` never imports `ui` or `nav` (`core.data.Prefs` reads
`ui.theme.ThemeSettings`, a plain data class, and that is the one exception). Feature packages use `core`, `ui` and the
`nav` extension points, and nothing of each other.

## Extension points for feature agents

### Registering screens (no shell edits)

Four tabs, in the bottom bar's order (the `Destination` enum's): **Fly** (what you use while playing: the Cockpit, with
Timers, Wing and Current fit), **Plan** (the web's planners), **Pilot** (the pilot's own reference: Character, Money
and industry, Communication, Combat and reference) and **Corp**. The app starts on Fly, the first tab, also right after
a sign-in. A tab's root is its hub (Plan, Pilot) or its home (Fly's Cockpit, Corp's console; below).

Each feature owns one `Feature` object (`plan/PlanFeature.kt`, `fly/FlyFeature.kt`, `corp/CorpFeature.kt`).
`nav/Features.kt` lists them: that is the only "registration line", and it already names all three. A feature may
register in another tab: `FlyFeature` registers the Pilot tab's screens in `Destination.Pilot` (their files stay in
`fly/`), so the Pilot tab has no feature object of its own.

```kotlin
object FlyFeature : Feature {
    override val destination = Destination.Fly
    override fun install(registry: FeatureRegistry) {
        registry.register(destination, SubScreen(
            key = "timers",                       // stable: it is in saved back stacks and SubRoute
            title = "Timers", summary = "Gas sites, mining cycles, despawn and cyno",
            icon = EchelonIcons.Timer, order = 10,
            visible = { pilot -> true },          // hide an entry, e.g. without a scope
            section = "In flight",                // the hub section the row sits in
            live = { timersLive() },              // optional: a live supporting line and value (RowLive)
        ) { ctx -> TimersScreen(ctx) })
    }
    // Optional: routes of your own (a detail screen with typed arguments).
    override fun graph(builder: NavGraphBuilder, nav: NavController) { builder.composable<TimerDetail> { … } }
}
```

- One top bar per screen (`nav/Bars.kt`), drawn by the screen inside the NavHost (not by the Scaffold), 56 dp under the
  status bar, flat on `bg`, a 1 dp `line` hairline at its foot (on a hub only once the list is scrolled under it; homes,
  sub-screens and Settings always). A tab root (hub or home) has `TopBar`: the tab's title on the left (`tabTitle`, a
  heading; nothing under it repeats it), and on the right the wing badge (48 dp, `WingStatusIndicator(compact = true)`:
  the wingmate's dart and initial with the wing's status dot, the whole state as its description, a tap opens Fly →
  Wing; the two pilots fly together, so every tab root keeps it), the sync dot (48 dp; its whole line, "Synced 09:46",
  is its description and shows on a tap, with Reconnect or Retry when there is a fix; an amber warning sign, not colour
  alone, when a sign-in expired or EVE isn't answering), a `search` slot (48 dp, right before the pilot; null today,
  so nothing is drawn), the pilot chip (the pilot's `Portrait` and name, no box of its own, so the square avatar sits
  level with the wing badge; the avatar alone under `compactBelow`: 360 dp plus 48 per slot in use, so 408 dp with
  the wing; the pilot's title under the name from `TitledExtra` more, tablets and landscape; the title also heads its
  menu) and Settings. A sub-screen has
  `BackBar`: back arrow and its title (`screenTitle`, a heading, flown in from the hub row), then only the screen's
  own `SubScreen.actions` and the pilot chip (avatar alone under 480 dp). Settings has the back bar alone.
- The hub (`nav/Hub.kt`) shows, under its top bar, any sign-in or outage banner, then the destination's entries sorted by `order` and grouped by `section` (`hubBlocks`): each section is a `SectionHeader` over
  one flush card of `NavRow`s (56 dp, hairlines between them), and sections follow their lowest `order`. `live` feeds a
  row while it is on screen: `RowLive(supporting, value, tone, spoken)`, e.g. `RowLive.countdown(endsAt, now)` for the
  next timer. The Pilot tab's rows read only what the app already holds for the flying pilot (snapshot, public
  snapshot, wing summary; `fly/PilotHubLive.kt`) and keep their summary when it is missing. `card` replaces the row with the feature's own card, on its own: keep it for a destination's home in
  miniature, or a tab's own subject (the Pilot tab's `profile` is a card on top: the flying pilot's portrait, name and
  title, `nav.rememberPilotTitle` over `core/data/PilotTitles.kt`, opening the profile; the Plan tab's `nextup` is the
  Next up list on top, whose rows open their own screens). A tap opens `SubRoute(destination, key, arg)`; the row morphs into the screen and its
  title flies into the sub-screen's top bar.
- Homes: `SubScreen(home = true, homeBody = { ctx, rest -> … })` makes a screen its tab's root instead of the hub (at
  most one per destination; the registry fails to build on a second). The shell keeps the hub's banner on top and its
  pull-to-refresh (under the tab's `TopBar`, as on a hub), and draws `homeBody(ctx, rest)`, where `rest` is the tab's other visible entries
  (`registry.entries(d)`, which never lists the home) for the home to offer its own way: Fly's Cockpit puts them in a
  48 dp strip of shortcuts (`CockpitHome`), Corp's console under itself as a "More" section of rows (`HomeRows`).
  Without a `homeBody` the root shows `content`. The home's route and its aliases resolve as `ResolvedRoute.home`:
  opening them goes to the tab's root (`toTabRoot`) instead of pushing the home on itself, and every other screen of the
  tab opens on top of it, so Back leads home.
- `ScreenContext` gives a screen the flying `pilot`, its `arg`, `open(destination, key, arg)` for any other registered
  screen (also across destinations: a screen of another tab opens in that tab), and `back()`.
- Routes (`nav/Routes.kt`): a screen is also reached by a string, `"Destination/key[/arg]"` (`MainActivity.open(context,
  "Pilot/mail/<id>")` from notifications, widgets and picture-in-picture). `Routes.parse`/`Routes.format` are the one
  reader and writer, and `registry.resolve(...)` the one lookup: the screen registered under that key, else the one that
  lists the route in `SubScreen(aliases = listOf("Fly/wallet"))`. An alias may not be a registered screen's route nor
  belong to two screens (the registry fails to build). A route from outside the app opens in its tab, so Back goes to
  that tab's hub or home; a home's own route ("Fly/cockpit") opens the tab at its root. Moving a screen: keep its old
  route as an alias (the Pilot tab's screens list `"Fly/<key>"`), make every producer (pushes, alerts, widgets,
  `ctx.open`) emit the new route, and append the new routes to
  `src/test/resources/routes-v1.txt` (append-only: old lines stay, a posted notification may still hold one).
  `RouteCompatTest` checks every listed route still opens a screen, that every registered screen is listed, and that
  pushes and widgets emit a screen's own route rather than an alias.
- The shell draws your screen's one top bar (back arrow, your title, your `actions` if you pass any, the pilot chip),
  the bottom bar and the insets; never draw your screen's title again at the top of `content`. Your `content` fills the
  rest; make it scrollable yourself (`EchelonPage`, or your feature's `FlyPage`/`PlanPage`/`CorpPage`). The shell's
  Scaffold already pads for the bottom bar and the navigation bar, so never add `navigationBarsPadding()` at a page's
  bottom (only a side navigation bar, in landscape, is the page's to keep clear of).
- The stubs registered today use `Placeholder(title, summary)`; replace each `content` lambda, keep the keys.

### Getting data

- `LocalAppContainer.current` (null in previews/screenshots) gives `AppContainer`: `api`, `sessions`, `pilots`,
  `wing`, `market`, `sync`, `planners`, `wingChannel`, `push`, `prefs`, `selectedPilot`.
- Prefer a ViewModel per screen that takes the pieces it needs as constructor arguments, and a stateless composable
  that takes plain state, so the composable can be screenshot-tested without the container.
- Endpoints the core does not type yet (`/api/corp`, `/api/assets`, `/api/waypoints`, `/api/sell-station`,
  `/api/contract-items`): `api.get<MyModel>(path, token)` / `api.post<MyModel>(path, token, body)` with your own
  `@Serializable` models (in your package). `sessions.token(pilot.id)` gives the bearer token. Errors are `ApiError`;
  `Problem.of(e)` tells an expired sign-in from an outage. A 401 already drops that one token.
- Pull-to-refresh on the hub calls `sync.refresh(force = true)`. To refresh your own data with it (and on resume),
  call `container.sync.addRefresher { … }` once.
- Public ESI: `container.eveNames` (core/esi/EveNames.kt) for names and type lookups, and `container.skillGroups`
  (core/esi/SkillGroups.kt): the published skill groups as `[{name, types}]` for the pilot title, kept 7 days in
  cacheDir like the web's ui/esi.js `loadSkillGroups`; a stale copy serves while ESI is down, a partial list is never
  kept.
- Pilot titles: `container.pilotTitles.of(skills)` (core/data/PilotTitles.kt) gives `Known("Veteran Industrialist", roles)`,
  `Loading` until the skill groups are known (never a provisional rank, as the website) or `None`; memoised per skills.
- Market: `market.state` holds `MarketData` (snapshot + universe merged, `systems`, `regionName`, `metaData`) and the
  raw `universeJson` for the planner bridge.
- Public ESI (core.esi, no token): `container.eveNames` resolves names, plus `categories(types)` (type → category name,
  4 lookups at a time, cached in `files/esi/esi-categories.json`; skill groups are `container.skillGroups`, above);
  `container.esiPrices.refresh()` reads markets/prices at most once an hour (`prices`:
  average else adjusted; `adjusted`).

### JS planner bridge (core.js)

Verdict: **reuse the web planners through QuickJS** (`io.github.dokar3:quickjs-kt`) rather than port them. The seven
planner modules are pure ES modules with good tests; esbuild bundles them into one 71 kB classic script
(`app/src/main/assets/planners.js`, built by `npm run bundle:android` from `android/js/planners.js`), and QuickJS runs it
on Android and, through quickjs-kt's desktop build, in JVM unit tests. `androidx.javascriptengine` was the other option:
it needs WebView, is async-only with string messages, and cannot run in JVM tests.

- Calls are JSON in, JSON out: `planners.call("route.path", buildJsonObject { … })` or the typed helpers
  (`loadUniverse`, `path`, `within`). The universe is loaded once (`loadUniverse(market.state.value.universeJson)`) and
  stays in the engine; an 8,000-system map loads in about 0.45 s on a laptop JVM and a cross-map route takes about 8 ms.
- One engine on one thread; calls are serialised. Evaluation is capped at 20 s and 256 MB.
- To expose a planner function: add an adapter to `api` in `android/js/planners.js` (turn JSON into the module's
  inputs, and its result back into JSON), run `npm run bundle:android`, commit the bundle, and test the call in
  `PlannerBridgeTest` against values the web's function prints under Node. `tests/android-bundle.test.js` and CI fail
  if the bundle is stale. Every module is already in the bundle (`planners.modules()` lists their exports).
- The Logbook's journal rules ride the same bundle: `android/js/journal.js` exposes `journal.*` calls over `model.js`
  (validation, filter, merge) and `ui/syncplan.js` (what to send, folding the server's records, conflict copies). The
  app passes `now` and fresh ids in, so every call is deterministic; `JournalBridgeTest` replays
  `src/test/resources/journal-fixture.json` (written by `node scripts/android-journal-fixture.mjs`, kept current by
  `tests/android-journal-fixture.test.js`).
- `core.logbook` is the Logbook without screens. `JournalCalls` types those calls; `LogbookStore` keeps
  `files/logbook.json` (the website's backup format), `logbook-sync.json` (`{on, noticed, cursor, known}`, on by
  default; `noticed` once the list has shown its one-time line about sync) and `logbook-draft.json`, each written whole by `atomicWrite`, and locks without writing when the journal can't be read
  (`rawText` for a recovery copy); `LogbookSync` is ui/journalsync.js (pull per connected pilot, send in batches of 40,
  conflict copies, hand-over, one run at a time); `LossEntry` is the website's "Add to journal" text for a loss. Tests
  run them against a Worker-shaped fake (`LogbookSyncTest`). A backup file restores by merging (`import`) or by
  replacing everything (`replace`), with `importPreview` giving the counts the site's restore drawer shows.
  `AppContainer.logbook` (Logbooks.kt) makes both once, on first use, and starts them: each saved change syncs 1.5 s
  later, and the app's refresh (`sync.addRefresher`) syncs the Logbook too.

### Wing sharing (core.wing, core.push)

`container.wingChannel` is the live link to the Worker's wing room (`GET /api/wing/socket`, bearer token of the flying
pilot). It connects while held, folds the room's messages into StateFlows, and reconnects with backoff.

- State: `timers` (both pilots', by id; tell the wingmate's apart by `owner`), `presence`, `pings` and `plans` (newest
  first, last 50), `status`, and `incoming` (live messages only, for haptics or an in-app banner).
- Send: `upsertTimer(WingTimer)`, `removeTimer(id, pilot)`, `ping(pilot, WingPing(WingPing.OMW))`,
  `sharePlan(pilot, SharedPlan("haul", title, summary, route))`. Sends while offline are queued and go out once the
  room's snapshot has arrived.
- Lifecycle: the app's foreground holds it automatically (ProcessLifecycleOwner). **The Fly agent's timer foreground
  service** calls `wingChannel.onTimerServiceStarted()` in `onCreate` and `onTimerServiceStopped()` in `onDestroy`, so
  timers keep syncing with the app in the background. With no holds the socket closes.
- UI: `WingChip(name, PilotColors.of(id), "started ‘Gas site’", at, now)` is the "Decxus started … 3 min ago" chip.
- Push (optional): put the Firebase console's `google-services.json` in `android/app/`; the build then applies the
  google-services plugin and FCM delivers the room's data messages to `EchelonMessagingService`, which shows a
  notification on the `wing` channel. Without the file the build is unchanged and Firebase never initialises.
  `PushRegistrar` registers the token (`POST /api/push/register {token}`) for each connected pilot whenever the
  flying pilot or a session changes. Android 13+ needs `POST_NOTIFICATIONS` at run time: the Fly feature asks for it
  when the first timer starts (it needs it for the ongoing timer notification anyway), and the Wing screen offers it.

### Flying together (com.echelon.eve.wing)

The room's coordination types (worker/README.md, "Coordination types") on top of the channel:

- Channel state: `statuses` (each pilot's live status by id), `session` (the running one) and `sessionHistory` (ended,
  with totals), `pending` (outbox size). Send: `publishStatus(pilot, WingStatus?)`, `ack(pilot, ref, WingAck.ONIT)`,
  `startSession(pilot, SessionPlan(activity, goal, where))`, `reportContribution(pilot, isk, units)`, `endSession(pilot)`.
  Answers arrive on each `WingEvent.acks`. `jumpsBetween(systems, a, b)` (core/wing/WingGeo.kt) is a gate BFS over
  `market.state.value.data?.systems`.
- `container.wingServices` (`WingServices`, started from `EchelonApp.onCreate`): `settings` (opt-in live status,
  activity, followed route; SharedPreferences `wing`), `StatusPublisher` (GET /api/live, or the snapshot, once a minute
  while sharing and connected), `SessionReporter` (wallet change and mining-ledger units since the session started on
  this phone), `WingNotifier` (wingmate calls on `wing`, answers / sessions / "in your system" on `wing_updates`, only
  while the app is in the background and something holds the socket; with no socket the room pushes through FCM).
- For other features: `wingServices.follow(route)` shares the route the pilot is about to fly (follow mode; the Wing
  screen does it when "Set my autopilot" is used), `wingServices.startSession(plan)`, `wingServices.jumpsToWingmate()`.
- Top bar: `WingStatusIndicator(compact = true, onClick = { open Fly → wing })` (wing/WingIndicator.kt) reads the
  container itself and draws nothing without one; every tab root's `TopBar` carries it (`WingBadge`, one 48 dp target).
  Without `compact` it is the wider chip with the wingmate's name and jumps; `WingIndicator(WingIndicatorState(...))`
  and `WingBadge(WingIndicatorState(...))` are the stateless forms for screenshots.

### Gas operations (fly.timers, fly.wing, core.wing)

A gas timer (Sleeper or known-space gas) is one operation of the running wing session. `fly/timers/GasOps.kt` is the pure estimate
(rate from `MiningCalc`, ESI unit volumes through `DogmaCache`, Jita best buy else ESI average price, ledger confirmation);
`GasOperations`/`OpSync` keep the pilot's operations in the room (`WingChannel.reportOp`, at most every 30 s and at the end);
`WingChannel.addIsk` adds ISK by hand. The room (`worker/wingroom.js`) owns the sums: `session.ops`, `session.adds`, `contrib.mined/added`,
`totals.value`. The Cockpit hero, the Timers screen, `SessionCard`/`SessionMini` and the Add ISK sheet read them. Details and the verified
type ids are in `android/FLY_TIMERS.md`.

## The Fly feature (fly)

- `FlyFeature` registers `cockpit` as the Fly tab's home (with `Fly/live`, the old "Where I am", as its alias: the
  Cockpit shows all of it), then `timers`, `wing`, `fit` (the home's shortcuts), and the Pilot tab's fourteen screens in
  `Destination.Pilot`, each with its old `Fly/<key>` alias. Each has a stateless screen
  (`fly/<name>/…Screen.kt`, screenshot-tested in `FlySnapshotTest`) and a small route in `FlyFeature.kt` that reads
  the container. `FlyLoader` (`FlyData.kt`) turns core data into screen state.
- `container.fly` (`FlyServices`) holds `EveNames` (public ESI: `universe/names`, and type → group → category to tell
  charges apart, pinned to the web's compatibility date) and `TimerStore`.
- Timers: `TimerStore` keeps this phone's own timers in `files/fly-timers.json` and merges the wing room's. The room
  only stores shared timers (worker/wingroom.js), so a private timer lives on this phone only; turning a timer private
  sends it once more with `shared = false` so the room drops it. `TimerService` (a `specialUse` foreground service)
  starts while anything counts down: an ongoing notification with a countdown chronometer, an alert on the
  `timers_done` channel when each timer ends, and a hold on the wing room. The rules (pause, resume, restart, the
  board's order) are pure functions in `fly/timers/Timers.kt`, tested in `TimersTest`.
- Timers are bound to a system: `TimerStore.start` stamps the flying pilot's current system (`meta.system`,
  `meta.systemName`), and the screen (`TimersRoute`, views in `TimerViews.kt`) shows a Horizon strip (every end on one
  time axis), a Jump radar (systems by jumps from here) and one card per system with ring countdowns, here first.
  Notifications name the system ("Gas site in Tama").
- Cockpit (`fly/cockpit`): the screen to keep open while playing — where you are (security warnings on entering
  low/null), the next timer, the wingmate, and one-tap calls and timers. Flat sections with a hairline under each, no
  panels: the latest change as a strip, the security as a solid block beside the system, the ship's row, the next
  timer's countdown as the main figure (`numHero`), the wingmate's row; the 2-column grid of 64 dp buttons pinned at
  the bottom. Empty states are one quiet line. It is the Fly tab's root (`CockpitHome`: a strip of shortcuts in equal
  cells to Timers with how many run, Wing with a dot while a session runs, and Current fit, over `CockpitRoute`), so
  the app opens on it. There it keeps the screen on only while a timer counts down or a wing session
  runs (`keepAwake`); `CockpitActivity` always does. `CockpitLive` polls `GET /api/live` while the Cockpit is started
  (so on every app start with a connected pilot; the e2e backend serves it). The same screen runs as `CockpitActivity`
  (picture-in-picture / overlay) and the `CockpitWidget` home-screen widget. Both open the app on a screen through
  `MainActivity.open(context, "Destination/key")` (`EXTRA_OPEN`, handled by `EchelonShell(openOnStart)`, which opens
  it in its tab). Timer notifications open `Fly/cockpit`: Fly's root.
- Follow mode: sending or sharing an Explore loop or a haul route calls `wingServices.follow(route)`, so (with status
  sharing on) the wingmate sees this pilot's destination and can set their own autopilot to it.
- Fit and jobs reuse the web's `fit.js` and `jobs.js` through the bridge (`fit.groups`, `fit.eft`, `jobs.wing`). Encode
  ESI records for the bridge with defaults on (`EchelonJson` leaves them out, and jobs.js reads `status`).

## The Star map's data (map.*)

- The screen is `plan/starmap/` (`StarMapRoute`), the Plan hub's `map` row ("Star map", section Navigation, right
  under Haul routes; route `Plan/map[/arg]`, the arg is where it opens). The region view draws on one Canvas:
  `MapCamera` (pure: fit, pinch around the fingers, centre, hit tests, the web's label levels) holds pan and zoom,
  `StarMapModel` reads `map.region` and `map.panel`, and search and the opening place (`r=…&s=…` like the site, or a
  bare system id) are plain functions; `plan/starmap/StarMapLogicTest.kt` covers them. A tap opens the system sheet
  (gates, NPC stations, the safe route from the pilot, the last hour's live facts); a tap on a neighbour's name
  opens that region. The legend is one chip over the map; it opens the options sheet with the full legend, the 15
  overlays in groups and jump range. `MapOverlay.kt` reads `map.overlay` (halos on the web's √ scale, sov's
  per-owner colours) and words the chip; `AppContainer.mapLive` (`MapData.kt`) is the one `MapLive` of the app.
  A Map / List switch sits under the search field: the List view (`MapList.kt`, `StarMapList`) is the region as
  `map.list` sorts it, five columns sized in sp; a header tap sorts (again flips), a row opens its system on the map.
  The switch's third view, 3D (`Region3D.kt`, with the pure camera and projector in `Map3D.kt`), draws the region
  from `map.positions` (loaded once per region) under the same search field, Locate me and Fit, with the same sheet;
  overlays and the legend are left out there, and Back leaves it for the map once the search and selection are clear.
- Its data is in the bridge through
  `android/js/plan/map.js`, which reuses the web's `map.js`, `mapoverlay.js` and `ui/mapstate.js` (spec:
  the project's `specs/star-map.md`). The app hands in the five live ESI feeds (`map.live`: system kills and jumps,
  sovereignty, faction warfare, incursions, plus the names of the ones that failed) and the industry cost indices
  (`map.costIndices`); the gate map and region 0's meta come from `universe.load` and `market.meta` as for Plan, and
  the map works without the meta (security, gates, stations).
- Calls: `map.region` (schematic layout, gates, exits, a route's runs inside the region), `map.overlay` (values, halo
  strengths 0–1, words, legend, failed feed), `map.range`, `map.list`, `map.panel`, `map.frame`, `map.positions` (3D positions for the 3D view), `map.layers.add`
  and `map.layers.remove` (at most four), `map.overlays`, `map.jumpShips`. Tests: `tests/android-map.test.js` pins
  them to the web modules, `core/js/MapBridgeTest.kt` to the Node output.
- `core/map/MapLive` reads the live feeds and cost indices from ESI and loads them into the bridge with the web's
  cache rules: 10 minutes, 1 minute when a feed failed (named in `failed`), cost indices hourly. The map screen asks
  it each minute while open.

## The Plan feature (plan)

- Nine screens on the hub, each a package under `plan/`: Activities (`explore`, `mine`, `build`), Market (`trade`,
  `sell`, `haul`), Navigation (`starmap`, key `map`: the Star map, above) and Wing (`crew`, `goals`). Every screen but
  Wing goals runs the web's own planner through one adapter file in `android/js/plan/` (the web's render function minus
  the HTML: inputs in as JSON, the screen's rows out), so the numbers match the website.
- `PlanEngine.ready()` (`container.plan`) loads into the bridge, once per market update: the gate map
  (`universe.load`), region 0's meta (`market.meta`: traffic, risk, skill ids, ores, starters) and the scanned
  regions' order book (`market.book`). Adapters read them through the `ctx` in `android/js/planners.js`.
- Public data the market does not carry is fetched by the app and handed in: ESI adjusted prices and industry cost
  indices (hourly, `build.esi`, shared with Trade), station owners for standings-based broker fees (a second pass
  when the adapter returns `needOwners`), live zKillboard kills and stargate destinations (Haul), EVE-Scout
  wormholes (Explore), live buy orders per region and type (Sell: 6 at once, 150 per plan, 5-minute cache).
- What the website syncs through the journal syncs here too, through `PrefJournal`: scan marks
  (`explored:<id>`, newest per system) and the Haul plan (`haul:<id>`, newest wins). Wing goals read and write the
  journal's `goal` records directly; a write races the website at the record's rev, and a lost race keeps this
  phone's version as a "(conflict copy)", as the web does.
- `crew.plan` (`android/js/plan/crew.js`) is the Crew map's data ahead of its screen: the web's crewInput, live picks
  (`opportunities.js`), `capabilities` and `groupPlan`, and the Goals summary (`wingWorth`, `milestones`, titles),
  with the site's tabs turned into `{destination, key, arg}`. It takes the skill groups as `pilot.title` does
  (`SkillGroups.json()`, `[{name, types}]`). Without the map, meta, book or cost indices, or when `me` names none of the
  pilots, it scores without live picks.
- The Crew screen is `plan/crew/` (`CrewRoute`), Plan › Wing › Crew, before Wing goals. `CrewLoader` gathers both
  pilots (own snapshot, else the wing summary, else the public sheet), values holdings at ESI's average prices, looks up
  categories (`EveNames`) and skill groups (`SkillGroups.json()`), and calls `crew.plan`; missing prices, goals or
  cost indices only thin the map. `crewTarget` turns its `{destination, key, arg}` into `ctx.open` (Fly's skills and
  items live under Pilot). `plan/crew/CrewLogicTest.kt` covers the logic.
- Next up is the Bridge's to-do list: `nextup.steps` in the bundle (the web's `nextup.js`) turns both pilots' queues,
  jobs, market picks, saved haul and goals into at most five rows, each with `{destination, key, arg}`. `NextUpBoard`
  (`core/nextup`, `container.nextUp`) holds the state so Plan and Fly read the same answer without importing each
  other; `plan/nextup/NextUpLoader` fills it (private data wins over the wing summary; no market yet shows "Pricing
  tonight's options…" rather than a zero). Plan shows it as the hub's first card (`NextUpCard`) and as Plan › Next up;
  the Cockpit shows only the first row, for the flying pilot, under the next timer (`fly/cockpit/NextUpLine.kt`). The
  Plan e2e flows wait for it to settle before tapping an entry under it, since it grows once its answer arrives.
- Tests: every adapter is pinned to what Node prints for the same call on `src/test/resources/plan-fixture.json`
  (the web's e2e market with times pinned; regenerate with `node scripts/android-plan-fixture.mjs`), plus a
  screenshot golden per screen in `PlanSnapshotTest`.

## The Corp feature (corp)

- `CorpRepository` (`container.corp`) reads `GET /api/corp` with the flying pilot's session (else the wingmate's) and
  each pilot's own `GET /api/assets`; pull-to-refresh reloads the snapshot. Assets are valued at ESI's average prices
  (markets/prices, hourly), as the website values them.
- `CorpSection` gives every screen the same frame: no snapshot yet (404), the backend's error, a section the source
  pilot's in-game role can't read ("needs role Director"), one never read, then the content; the snapshot's age and
  source pilot sit on top. Fuel hours and days come computed from the Worker (worker/corp.js withHealth).
- The console (`CorpOverview.kt`, `CorpConsole.kt`): `overview` is the Corp tab's home, so the tab opens on the full
  console with the tab's other screens under it in a "More" section. Flat sections, no panel or card around a list: a
  compact header (corporation logo, name, ticker from ESI `corporations/{id}`, members) over the treasury, the main
  figure on a rolling counter; the systems check (towers, structures) and the fuel bay as 56 dp rows between hairlines,
  each with its state as a shape and a word (`StateMark`: "Reinforced", "Low", "OK"; `Modifier.stateEdge`: an amber or
  red leading edge, reinforced fuel rows pulse red); the fuel as a flat bar (`FuelBar`: 4 dp, a notch at the alert line,
  the fill eases to a new level, still with reduced motion) beside the time left in tabular figures; "Plan a refuel";
  and "Locked sections" as quiet rows (`roleNotes`: which in-game role a section needs and who can fix it).
  `LiquidGauge` (the fill sloshes when its value changes) still draws the Starbases and Structures screens' gauges, and
  `HealthRing` the overview in miniature, `CorpOverviewCard` (unused by the app today).
  One health (`Thresholds`, `Starbase.health()`, `Structure.health()`; `Health.color()`/`tone()`/`cardTone()`) drives the
  overview, the Starbases and Structures screens and the alerts alike: a structure in armor or hull reinforcement or in the
  armor/hull vulnerable window after it counts as reinforced (under attack), low power counts as low. The overview buzzes
  only for something newly under attack (`underAttack()`, remembered for the app's life). Reduced motion and screenshots stand still.
- Refuel planner (`CorpFuel.kt`, `CorpRefuel.kt`): `refuelPlan(snapshot, days)` tops each tower (blocks per hour by size,
  block by race) and structure (online services' burn, an estimate by service name) up to 7/14/30 days from what its bay
  holds, 5 m³ a block; `multibuy(plan)` is the "name quantity" list Copy shopping list puts on the clipboard.
- Local alerts (`CorpAlerts.kt`, `CorpAlertWork.kt`, `CorpAlertSettings.kt`): `CorpFeature.start` enqueues unique hourly
  `CorpAlertWorker` work (network required). It reads `/api/corp` for each connected pilot (one snapshot per corporation)
  and `evaluateAlerts` returns what is new: a tower under 24 h, a structure under 3 days, a reinforced (or armor/hull vulnerable) tower or structure.
  Told keys (`kind:corp:item`, per reinforcement phase) are stored in SharedPreferences `corp_alerts` and forgotten once the
  condition clears, so a refuel re-arms the item; a switched-off type or an unread section keeps its keys. Each type has a
  switch in Settings (`CorpAlertSettingsSection`, one line in `nav/Settings.kt`). A tap opens `MainActivity.open(ctx,
  "Corp/starbases/<id>")`: the deep link's third part is the screen's `ctx.arg`, and the screen scrolls to that item and lights it.
- Tests parse `src/test/resources/corp-fixture.json`, an answer built with the Worker's own corp.js helpers.

## Features that start with the app

`Feature.start(container)` runs from `EchelonApp.onCreate`. Fly uses it so timers saved on the phone come back (and
their service restarts) when the app is opened, before anyone visits the Fly tab.

## Sign-in and sessions (core.auth)

`AuthManager.start(pilot)` makes a PKCE pair, keeps the verifier in the sealed store (it survives the app being killed
while the Custom Tab is open; good for 30 minutes, used once) and returns
`/auth/start?pilot=<id>&client=android&challenge=<C>`. The Worker redirects to `echelon://auth/callback?code=K&pilot=<id>`
(the activity's intent filter); `complete()` redeems K with the verifier at `POST /api/mobile/redeem` and stores the
session, revoking any session it replaced. A callback this phone did not start has no verifier and is refused.

`SessionStore` mirrors `backend.js`: one session per pilot, only the two wing pilots, a dropped token only if it is
still the one that failed, expiry only forward and never beyond 31 days, expired sessions removed on load. The blob is
AES-256-GCM with an Android Keystore key and bound to its purpose; if the key is lost the pilots simply connect again.
Backups are off for it (`data_extraction_rules.xml`).

## Design system API (ui)

The identity is **Formation**: two darts flying in echelon (Fiofka leading in amber, Decxus stepped back in cyan)
inside a plotted arc, with an Ion → Flare beacon. Its motif is the *step*: a 45° cut on the top-end corner of anything
that leads somewhere, and three stepped bars (`EchelonStripes`) in front of headings. The DesignCatalog (and its
`DesignCatalogPagesTest` goldens, a screen at a time) shows all of it.

- `EchelonTheme(settings, pilot)` wraps everything (the shell does it). Read tokens through `Echelon`:
  `Echelon.colors.surface1`, `Echelon.type.num`, `Echelon.pilot.color`, `Echelon.reduceMotion`, `Echelon.backdrop`.
  Spacing, radii, type sizes, durations and easings are `Spacing` (`touch` 48 dp, `maxContent` 720 dp), `Radii`
  (`cut` is the motif), `TypeScale`, `Durations` (`stagger`, `celebrate`), `Easings` (`emphasized` for arrivals).
  Material components get the same palette through the mapped `ColorScheme`.
- Layout tokens (`ui/theme/Tokens.kt`) name what a size means; screens use them rather than raw `Spacing` steps.
  `Layout` is the page rhythm: sections `sectionGap` 24 dp apart, blocks of a section `blockGap` 12, a header
  `headerGap` 8 above its content, `pageTop` 12, `pageBottom` 24, rows padded `rowPaddingH` 12 × `rowPaddingV` 8.
  `Dimens` holds minimum sizes (`rowOneLine` 48, `rowTwoLine` 56, `sectionHeader` 32, `touch` 48, …), always applied
  with `heightIn(min = …)` so they grow with the font scale. `Stagger` and `Press` are the entrance budget and the one
  press scale. `Spacing.xl` (20) is deprecated: it is off the scale.
- Page rhythm (`ui/components/Page.kt`): `EchelonPage` is the scrolling frame (gutter, top and bottom space, no
  bottom inset); `PageSection(title, count, action) { … }` is a header, 8 dp, then blocks 12 dp apart, and enters as
  one piece. `FlyPage`, `PlanPage` and `CorpPage` are `EchelonPage`s with a 12 dp gap until their screens move to
  sections; meanwhile `SectionHeader` brings 12 dp above itself, so sections still read 24 dp apart.
- Colours ("Hull instrument"): a gray hull ground (`bg` `#1D2125`, `surface1..3` `#262B30`/`#2C3237`/`#333A40`);
  colour only for state, always beside a shape or a word (ISA-101 / FAA AC 25-11B). The `accent` steel `#D7DEE3`
  means "selected" (near-neutral, so it never reads as a pilot); `ok`/`warn`/`danger` are normal, caution and warning, `info` is advisory blue `#8DB2E6`. `flare` is
  kept equal to the accent, `brand` is a flat two-stop of it and `glow`/`bgGrid` are transparent, so old callers
  compile but draw nothing pink, no glow and no grid. Pilot colours are identity only (`PilotColors.Fiofka` `#F0BB5C`,
  `PilotColors.Decxus` `#5CD3DE`, `PilotColors.of(id)`); security uses EVE's palette (`secColor`, `secText`,
  `SecurityBadge`). Every text colour is WCAG AA on every surface (`ColorContrastTest`). The default backdrop is plain
  hull (`Backdrop.Plain`); the starfield (`Backdrop.Space`) is an opt-in in Settings.
- Type (one variable font, Archivo, OFL, in `res/font`, licence in `assets/licenses`): `ArchivoDisplay` (width 88)
  for `hero`, `tabTitle`, `screenTitle` and Material's display/headline slots; `Archivo` (width 98) for every
  body/title/label slot, `bodyDense` and `overline` (a sentence-case label, no tracked capitals); `ArchivoFigures`
  (width 85, `tnum`, slashed zero) for `numHero`, `numLarge`, `numStrip`, `num`, `numSmall`. Nothing is smaller than
  12 sp. `Oxanium`/`Saira`/`JetBrainsMono` and `Michroma`/`Barlow`/`MartianMono` remain as deprecated aliases.
- Shapes: 2 dp radii for panels, cards, controls and chips, 4 dp for pop-ups, sheets and dialogs (`Radii`).
  `formationShape(cut, radius)` (top-end corner chamfered, RTL-aware) stays on primary panels, hub cards, the primary
  button and the tab pill as a cue; `cutCornerShape()` is its square-cornered form. Don't add it elsewhere.
- Brand (`ui.components`): `Emblem(size, highlight, animate)` (with `animate` the formation assembles: arc, leader,
  wingman, beacon), `Wordmark`, `EchelonStripes`, `Dart` (the pilot marker in `PilotBadge`/`WingChip`). The launcher
  icon (`ic_launcher_background`/`_foreground`/`_monochrome` for themed icons), `ic_emblem`, the notification
  silhouette `ic_stat_echelon` and the splash (`avd_splash`: the same assembly, then a lift-and-fade hand-off in
  `MainActivity`) share the emblem's geometry, flat in the Hull palette: Fiofka's dart `#F0BB5C`, Decxus's
  `#5CD3DE`, the arc `#9AA5AC`, the beacon `#E4EAEE`, on the hull `#1D2125` with one `#3A4249` hairline ring (no
  glows or gradients). The app shortcut icons are `#4A545C`, since launchers draw them on a light disc.
- Components (`ui.components`): `EchelonCard` (`shape`, `onClickLabel`; sinks under the finger when clickable),
  `PrimaryPanel` (flat, chamfered, tick ruler: one per screen), `SectionHeader` (one line: title, a count or short note
  on the right, an action), `Hairline`, `StatTile`/`StatRow`,
  `Tag`, `ChoiceChip`, `SecurityBadge`, `PilotBadge`, `StatusDot` (`live` breathes), `ListRow` (48/56 dp, one
  supporting line unless `supportingLines = 2`; in a card with `padding = false` its rows and hairlines sit flush),
  `KeyValueRow`,
  `ProgressBar` (flat fill; a sheen when it reaches 100 %), `ProgressRing`, `SkeletonRows`/`Modifier.shimmer()`,
  `LoadingCrossfade(loading) { content }`, `EmptyState`, `ErrorState`, `Countdown` (bursts when it reaches zero;
  `celebrate = false` to opt out)/`RollingText`/`rememberNow`, `Portrait`, `TypeIcon`, `EveImages`,
  `PrimaryButton`/`SecondaryButton`/`LinkButton`, `WingChip`, `GridBackground` (dot grid and a glow of the flying
  pilot's colour), `HeroBackground`, `EchelonRefreshBox` (pull-to-refresh with the Formation indicator),
  `ContentWidth` (caps a column at `Spacing.maxContent`). `Tone` picks neutral/accent/ok/warn/danger/info everywhere.
  `NavRow(title, icon, onClick, supporting, value, valueTone, valueDescription, sharedKey)` is a hub row: 56 dp, the
  icon on a small square tile, one supporting line, a live value and a chevron, one button for TalkBack; `NavRowDividerInset`
  is where the hairline between two rows starts.
- Formatting (`ui.format`): `compactNumber`, `format(value, Kind.Isk|Pct|Hours|Count)` (the web's `format()`), `isk()`
  (two decimals), `duration`, `left`, `clock` (countdowns), `ago`, `parseIsk`, `plural`, `secShown`, `secBand`,
  `secLabel`. `FormatTest` pins them to values printed by the web's own functions.
- Icons: `EchelonIcons`, a 1.6-stroke line set on a 20-unit grid. The destinations have filled twins
  (`PlanSelected`, `FlySelected`, `PilotSelected`, `CorpSelected`) that the tab bar swaps to; also `Wing` (the darts), `Waypoint`,
  `Gauge`, `Target`, `Bell`, `Sparkle`. `material-icons-core` is available for anything else.

### Motion vocabulary (ui.motion)

Motion answers an action or shows something is live; nothing else moves. Every piece honours reduced motion (the
system's Remove animations, or the app's setting): no travel, at most a short fade. Screenshots run in inspection
mode and render end states, so goldens never catch an animation mid-way.

| Moment | API | What it does |
|---|---|---|
| A screen opens | `StaggerRoot(key)` + `Modifier.entrance(index?)` | Cards, panels, headers, page sections, stat tiles, empty and error states rise 16 dp and fade in, 40 ms apart, for the first 0.7 s of a screen; once per visit. List rows never stagger on their own. The shell wraps every hub, sub-screen and Settings. `NoEntrance { }` stops it below a point (a card's content enters with the card). |
| Hub → screen | `sharedContainer(key)`, `sharedText(key)`, `sharedHero(key)` | The hub row becomes the screen (container transform) and its title flies into the back bar. `sharedHero` is for an element that looks the same in both places (a portrait). |
| Push / pop / back gesture | `NavMotion` | Slide a fifth of the width on a spring with a fade; predictive back scrubs the pop. Tabs fade through with a slight zoom. |
| Press, hover | `Modifier.pressScale(interactionSource)` | Sinks to 97 % on a stiff spring, lifts a hair on hover. Built into cards, rows, buttons, chips and the tab bar. |
| Tab change | `BottomBar` | The Formation pill travels like a worm (leading edge first), the icon swaps to its filled twin and pops. |
| Numbers | `AnimatedNumber`, `RollingText`, `Countdown` | Count up once; changed digits roll. |
| Loading → content | `LoadingCrossfade`, `shimmer()` | A diagonal sheen over skeleton rows, then a cross-fade into content that staggers in. |
| Refresh | `EchelonRefreshBox` | The disc drops with the pull, its arc plots to a ring (tick haptic at the threshold), then spins in the brand gradient. |
| Done! | `Modifier.celebrate(fire, key)`, `CelebrationFrame` | A one-shot burst of darts and sparks in both pilots' colours with a ring and a confirm haptic, when `fire` turns true on screen (not when a screen opens already done). `Countdown` does it at zero; a goal reaching 100 % should use it too. |
| Live | `Modifier.pulse(active, color)`, `StatusDot(live = true)` | A halo that breathes. |
| Backdrop | `Starfield`/`HeroBackground` | Three parallax star depths, two wandering nebulae and, twice a minute and a half, a pair of streaks in echelon. One infinite transition; still when reduced. Opt-in in Settings (and behind the catalog); the hubs have no hero. |
| Splash | `avd_splash`, `MainActivity` | The emblem assembles, then lifts and fades into the app. |

Also: `Springs.nav/select/value/press/pop/enter`, `motionSpec(full, reduced)` (snap when reduced),
`rememberHaptics()` (`select`, `tick`, `confirm`, `reject`, `heavy`, `gestureEnd`).


## Adding a screen

1. Write a stateless composable that takes plain state (`TimersScreen(state, onStart, …)`), plus a ViewModel or a
   small holder that reads from `LocalAppContainer` and feeds it.
2. Register it in your `Feature.install` with a `SubScreen` (see above). For a list → detail morph, put
   `Modifier.sharedContainer("timer-$id")` on the row and on the detail's top container.
3. Add a Paparazzi test (below) and record its golden.

## Adding a Paparazzi test

Tests live in `app/src/test/java/…`, goldens in `app/src/test/snapshots/images` (committed).

```kotlin
class TimersSnapshotTest {
    @get:Rule val paparazzi = echelonPaparazzi()           // Pixel 8; echelonPaparazzi(tall = true) for a long page
    @Test fun running() = paparazzi.echelon(pilot = PilotColors.Decxus) { TimersScreen(fixtureState, now = 1_795_000_000_000L) }
}
```

`echelon { }` (in `testing/Snapshots.kt`) renders inside `EchelonTheme` on the grid ground, in inspection mode (still
starfield, numbers at their end values) with a ViewModelStore so a NavHost works. Pass fixed times (`now`, a
`ZoneOffset.UTC` zone) so goldens don't drift. A `tall` page must not scroll itself (render its content without
`verticalScroll`). Then:

```sh
./gradlew :app:recordPaparazziDebug   # writes the goldens
./gradlew :app:verifyPaparazziDebug   # what CI runs
```

Unit tests run one JVM per test class (`forkEvery = 1`): Paparazzi loads layoutlib's Android classes, which would make
OkHttp in a later class pick its Android platform.

## Build notes

- compileSdk/targetSdk 36, minSdk 29, Java 17 bytecode (built with JDK 21). AndroidX, Coil, OkHttp and QuickJS are the
  newest releases that still compile against API 36 (see the note in `gradle/libs.versions.toml`); moving to
  compileSdk 37 unlocks the next ones.
- Paparazzi is 2.0.0-alpha05.1: the last stable (1.3.5) predates AGP 9 and API 36.
- JVM unit tests swap QuickJS's Android artifact for its desktop one (same API, bundled linux/macOS/windows libraries).
- Release signing reads `ANDROID_KEYSTORE_PATH`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS`,
  `ANDROID_KEY_PASSWORD` from the environment (CI sets them from secrets on `v*` tags).

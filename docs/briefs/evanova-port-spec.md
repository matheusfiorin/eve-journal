# Evanova Feature Port — Specification

> Port every feature of the Evanova Android app for EVE Online into the
> Echelon (eve-journal) Android app, adapted to the modern ESI API and
> the app's existing architecture.

## 1. Source analysis

Evanova (Destidom/evanova, Apache-2.0) was a Java/Android companion app
for EVE Online, started in 2011. It used the XML API and CREST; both are
retired. Its 2.0 rewrite on GitHub is partial (the backend is stable, the
UI was being rebuilt), but the full model, layout and string resources
reveal every feature the app tracked.

### 1.1 Evanova feature inventory (from source)

| # | Feature | Source evidence |
|---|---------|----------------|
| 1 | **Multi-account management** | `AccountActivity`, `AccountUseCase`, API key + CREST SSO + EveMon file + text file import |
| 2 | **Character sheet** (summary, info, bloodline, race, gender, security status, corp history, birthday) | `CharacterViewActivity`, `CharacterPresenter`, `EveCharacter` model |
| 3 | **Character attributes** (Intelligence, Perception, Charisma, Willpower, Memory with implant enhancers) | `EveCharacter.Attribute`, `jeeves_view_character_attributes` layout |
| 4 | **Jump clones** (home station, clone jump timer, implant sets per clone) | `CharacterClonesEntities`, `jeeves_view_character_clones` layout |
| 5 | **Skill queue & training** (active skill, queue, end time, planning, add/remove/reorder) | `CharacterTrainingActivity`, `EveTraining` model (TYPE_QUEUE + TYPE_PLAN) |
| 6 | **Skill browser** (full skill database by group, requirements, time-to-level, certificates) | `SkillDatabaseActivity`, `SkillEntity`, `CertificateEntity`, `strings_skills.xml` |
| 7 | **Assets** (by location, search, item counts) | `AssetEntities`, `search_assets_hint` string |
| 8 | **Wallet** (journal entries, market transactions) | `WalletActivity`, `WalletEntities`, `jeeves_row_wallet_journal`, `jeeves_row_wallet_transaction` |
| 9 | **Market orders** | `MarketOrdersActivity` |
| 10 | **Contracts** (all, current, outstanding; details, items, bids; courier, exchange, auction types) | `ContractActivity`, `ContractPager` tabs: All/Current/Outstanding/Details/Items/Bids |
| 11 | **EVE mail** (inbox messages, EVE notifications, killmails in one tabbed view) | `MailActivity`, `MailDatabase`, tabs: Mails/Notif./Kills |
| 12 | **Contacts / People** | `ContactEntity`, `jeeves_row_contact` layout, `button_social` = "People" |
| 13 | **Calendar** | `CharacterCalendarActivity`, `f_character_calendar` layout, `row_calendar` |
| 14 | **Ship fitting viewer/editor** (modules by slot, stats: HP, resistances, capacitor, targeting, firepower, damages, resources; attributes, effects; ship search, module search, import, rename, delete fittings) | `ShipFittingActivity`, `FittingPager`, ship stats layouts (hp, resistances, capacitor, targeting, firepower, damages, resources), `ModuleSearchActivity`, `ShipSearchActivity` |
| 15 | **Item database browser** (categories, groups, market groups, item attributes, requirements) | `ItemDatabaseActivity`, `ItemEntity`, `CategoryEntity`, `MarketGroupEntity` |
| 16 | **Route planner** (point-to-point: fastest, high-sec, low-sec; jump freighter support; DOTLAN data; saved routes) | `RouteActivity`, `RouteDisplayPager` tabs: Fastest/High Sec/Low Sec, `jeeves_route_select_*` |
| 17 | **Industry jobs** (manufacturing, research) | `row_industry_job`, `row_research_job` layouts |
| 18 | **Corporation** (info, starbases with fuel/state, outposts, wallet divisions, member count, hangar divisions) | `CorporationViewActivity`, `EveCorporation` model, starbase status/fuel layouts |
| 19 | **Server status** (online/offline, player count) | `ServerStatusFragment`, `jeeves_server_status_*` strings |
| 20 | **Notifications** (configurable: account status, training queue, mail, notifications, calendar events, contracts) | `strings_preferences.xml` notification settings |
| 21 | **Home screen widgets** (1×1, 4×1, 4×3 character widgets) | `widget_1x1`, `widget_4x1`, `widget_4x3` layouts, `CharacterWidgetConfigure` |
| 22 | **Killmail viewer** (victim, attackers, items destroyed/dropped) | `jeeves_view_killmail_details`, killmail row layouts |
| 23 | **Preferences** (update frequency, mobile network toggle, cache management, API URL overrides, display/background settings) | `PreferencesFragment`, `strings_preferences.xml` |

### 1.2 Echelon Android — current state

The Echelon Android app (Kotlin/Compose, Jetpack Navigation, feature-module
architecture) already has three destinations in the bottom bar: **Plan**,
**Fly**, **Corp**.

| Destination | Sub-screens |
|-------------|-------------|
| **Fly** | Cockpit (PiP, widget, QS tiles), Wing (calls, online), Timers (gas, mining, despawn, cyno), Where I am (live location/ship), Current fit (view + EFT copy), Skill queue, Jobs ready |
| **Plan** | Explore, Build, Mine, Trade, Sell, Haul routes, Wing goals |
| **Corp** | Overview (health/fuel/treasury), Starbases, Structures, Refuel planner, Wallet, Members, Corp jobs, Customs offices, Assets |

It also has: EVE SSO with PKCE, session management, ESI sync via Cloudflare
Worker, push notifications (Firebase), foreground timer service, exact alarms,
boot receiver, PlannerBridge (JS → Kotlin for the web's planners), and a
design system with animations and haptics.

## 2. Gap analysis — features to port

| # | Evanova feature | Echelon equivalent | Gap |
|---|----------------|-------------------|-----|
| 1 | Multi-account (unlimited) | 2-pilot wing model | **Partial** — keep 2-pilot model; not porting unlimited accounts (the wing model is the product's design) |
| 2 | Character sheet (bio/summary) | Fly → Where I am (live data) | **Gap: Pilot Profile screen** — race, bloodline, birthday, sec status, corp history, full portrait |
| 3 | Attributes (5 attrs + implants) | None | **Gap: add to Pilot Profile** |
| 4 | Jump clones | None | **Gap: Clones screen** — implants, home station, clone jump timer |
| 5 | Skill queue | Fly → Skill queue | Exists (view only) |
| 6 | Skill browser + certificates | None | **Gap: Skill Browser screen** — all skills by group, requirements, time-to-level |
| 7 | Assets | Corp → Assets | Exists |
| 8 | Wallet (journal + transactions) | Corp → Wallet (corp wallet) | **Gap: Personal Wallet screen** — ISK balance, journal entries, market transactions |
| 9 | Market orders | None | **Gap: Market Orders screen** — open orders, outbid status, order history |
| 10 | Contracts | None (web has them) | **Gap: Contracts screen** — outstanding/in-progress/completed, items, courier details |
| 11 | EVE Mail | None | **Gap: Mail screen** — inbox, EVE notifications |
| 12 | Contacts | None | **Gap: Contacts screen** — standings, labels |
| 13 | Calendar | None | **Gap: Calendar screen** — upcoming events |
| 14 | Fitting editor/simulator | Fly → Current fit (view only) | **Gap: Fitting Simulator** — build/edit fits, stats calculation (HP, resists, cap, DPS) |
| 15 | Item database | None | **Gap: Item Browser screen** — browse SDE categories/groups/items |
| 16 | Route planner | Plan → Haul routes + Star map (web) | Exists (via web planners) |
| 17 | Industry jobs | Fly → Jobs ready, Corp → Corp jobs | Exists |
| 18 | Corporation | Corp → all screens | Exists (more complete than Evanova) |
| 19 | Server status | None | **Gap: Server Status** — TQ online/offline, player count |
| 20 | Notifications | Partial (timers, wing push) | **Gap: expand** — skill queue alerts, order outbid, contract expiry, mail arrival |
| 21 | Widgets | Cockpit widget only | **Gap: Character widget** — skill training, ISK, ship (Evanova had 3 sizes) |
| 22 | Killmail viewer | None (web has Losses) | **Gap: Killmail screen** — victim, attackers, dropped/destroyed items |
| 23 | Settings/Preferences | Nav → Settings (minimal) | **Gap: expand** — notification toggles, cache, sync frequency |

## 3. Implementation plan — phased delivery

### Phase 1: Pilot Identity (extends Fly destination)

**Goal**: Character sheet and clones — the most-used Evanova screens.

#### 3.1 Pilot Profile sub-screen (`fly/profile`)
- **Source**: ESI `GET /characters/{id}/` + `GET /characters/{id}/attributes/`
- **Data**: Name, portrait, corporation, alliance, security status, race,
  bloodline, birthday, gender, 5 attributes with implant bonuses, total SP,
  unallocated SP, bonus remaps, last remap date.
- **UI**: Portrait hero card → attribute bars → corp/alliance info → employment
  history timeline.
- **Scope**: `esi-skills.read_skills.v1` (already granted for attributes + SP).

#### 3.2 Clones sub-screen (`fly/clones`)
- **Source**: ESI `GET /characters/{id}/clones/` + `GET /characters/{id}/implants/`
- **Data**: Home station, last clone jump, jump clones (location, implants per
  clone).
- **UI**: Active clone (implants list) → jump clones list with location and
  implants → next jump timer countdown.
- **Scope**: `esi-clones.read_clones.v1`, `esi-clones.read_implants.v1`
  (already granted).

### Phase 2: Knowledge Base (new Pilot destination or Fly sub-screens)

#### 3.3 Skill Browser sub-screen (`fly/skillbrowser`)
- **Source**: SDE skills data (from market universe doc) + character skills.
- **Data**: All skills grouped by skill group, each with: current level,
  trained SP, required skills, time-to-level calculation, description.
- **UI**: Expandable group list → skill rows with level dots → detail sheet:
  description, prerequisites tree, training time per level, attributes
  (primary/secondary).
- **Note**: Training-time calculation uses the character's attributes (from
  Profile). Prerequisite tree shows green/red based on current levels.

#### 3.4 Item Browser sub-screen (new, under Plan or separate)
- **Source**: SDE type/category/group/marketGroup data.
- **Data**: Category → Group → Item hierarchy, item attributes, description,
  market group path.
- **UI**: Hierarchical browser with search; item detail: icon, description,
  attributes table, required skills, market group breadcrumb.
- **Note**: The SDE data is already partially loaded for the planners (types,
  groups). Extend it to cover browsing.
- **Implemented** (`fly/itembrowser/`, Fly › Item database): `ItemCatalog` reads
  the public ESI routes (`universe/categories|groups|types`, `markets/groups`,
  `dogma/attributes`) through the shared `EveNames` client and keeps them for the
  process; `ItemBrowser` holds the page stack, search and retry. Search covers what
  has been opened plus EVE's exact-name lookup (`POST universe/ids/`), since ESI has
  no public fuzzy type search. Required skills are marked against the flying
  pilot's trained levels. The route takes a type id as its argument, so other
  screens can open an item directly.

### Phase 3: Personal Ledger (extends Corp or new destination)

#### 3.5 Personal Wallet sub-screen
- **Source**: ESI `GET /characters/{id}/wallet/` +
  `GET /characters/{id}/wallet/journal/` +
  `GET /characters/{id}/wallet/transactions/`
- **Data**: ISK balance, journal entries (paginated, type, amount, description,
  date), market transactions (item, quantity, price, is_buy, location, date).
- **UI**: Balance hero → tabbed: Journal (filterable list) | Transactions
  (grouped by date).
- **Scope**: `esi-wallet.read_character_wallet.v1` (already granted).

#### 3.6 Market Orders sub-screen
- **Source**: ESI `GET /characters/{id}/orders/` +
  `GET /characters/{id}/orders/history/`
- **Data**: Open orders (item, buy/sell, price, volume remaining, location,
  expiry), outbid detection (compare with regional order book), order history
  (filled, expired, cancelled in last 90 days).
- **UI**: Active orders with outbid badges → history tab with status chips.
- **Scope**: `esi-markets.read_character_orders.v1` (already granted).

#### 3.7 Contracts sub-screen
- **Source**: ESI `GET /characters/{id}/contracts/` +
  `GET /characters/{id}/contracts/{id}/items/`
- **Data**: Outstanding / in progress / completed / expired contracts. Types:
  item exchange, courier, auction. Each with: issuer, assignee, status, price,
  reward, collateral, volume, expiry, items.
- **UI**: Status-filtered list → contract detail sheet (parties, terms, items).
- **Scope**: `esi-contracts.read_character_contracts.v1` (already granted).

### Phase 4: Social & Communication

#### 3.8 EVE Mail sub-screen
- **Source**: ESI `GET /characters/{id}/mail/` +
  `GET /characters/{id}/mail/labels/` +
  `GET /characters/{id}/mail/{mail_id}/`
- **Data**: Mail headers (from, subject, date, labels, is_read), mail body
  (HTML-ish), mailing lists.
- **UI**: Inbox list (grouped by label) → mail reader (rendered body).
- **Scope**: needs new scope `esi-mail.read_mail.v1`.
- **Note**: Read-only. Evanova was read-only too. Sending mail via ESI is
  possible but was not in Evanova and is not planned.
- **Implemented** (`fly/mail/`, Fly › EVE Mail): the Worker keeps the newest 50
  headers with the pilot's labels and mailing lists in the private snapshot
  (`mail` extra, `worker/pilotdata.js` `stepMail`; never shared with the
  wingmate) and reads a body only when it is opened (`GET /api/mail?id=`, own
  headers only, not stored). The app groups the inbox by label, then by
  mailing list, and shows a body as text: line breaks, bold, italic and
  underline are kept, web links open in the browser, in-game links are marked
  and open nothing, and every other tag is dropped (no WebView). Pilots
  without the scope see a note to reconnect.

#### 3.9 Contacts sub-screen
- **Source**: ESI `GET /characters/{id}/contacts/` +
  `GET /characters/{id}/contacts/labels/`
- **Data**: Contact name, standing (-10 to +10), label, contact type
  (character, corporation, alliance, faction).
- **UI**: Standing-coloured list (red < 0, blue ≥ 0, dark blue ≥ 5), grouped
  by label; search.
- **Scope**: needs new scope `esi-characters.read_contacts.v1`.
- **Implemented** (`fly/contacts/`, Fly › Contacts): the Worker keeps the
  pilot's contacts (ESI's first page, up to 1024) and contact labels in the
  private snapshot (`contacts` extra, `worker/pilotdata.js` `stepContacts`;
  never shared with the wingmate). The app groups them by label in ESI's order,
  then the contacts with no label (a contact with two labels shows in both),
  best standing first; the standing badge is red below 0, blue from 0 and dark
  blue from +5. The search matches name, kind and label. Characters show a
  portrait, corporations and alliances a logo. Pilots without the scope see a
  note to reconnect.

#### 3.10 Killmail Viewer sub-screen
- **Source**: ESI `GET /characters/{id}/killmails/recent/` +
  `GET /killmails/{id}/{hash}/`
- **Data**: Kill time, solar system, victim (ship, character, corp, alliance,
  damage taken), attackers (sorted by damage, final blow), items
  (destroyed, dropped, in cargo/drone bay/fitted).
- **UI**: Kill list → detail: victim card, attackers list (final blow
  highlighted), items table with dropped/destroyed status.
- **Scope**: `esi-killmails.read_killmails.v1` (already granted).
- **Note**: The web's Losses view only shows the character's own losses. The
  full killmail viewer shows kills the pilot was on (both victim and attacker
  roles), matching Evanova.
- **Implemented** (`fly/killmails/`, Fly › Killmails): the Worker keeps the
  pilot's kills beside the losses (`killmails.value.kills`, summaries only, at
  most 25; `worker/pilotdata.js`). The app lists both with All/Kills/Losses
  filters and reads a killmail's detail from public ESI by id and hash when it is
  opened (kept for the process, since killmails never change): victim card,
  attackers by damage with the final blow and the pilot marked, items by slot
  with destroyed and dropped counts. An item opens in the item database.

### Phase 5: EVE Universe

#### 3.11 Server Status
- **Source**: ESI `GET /status/` (no auth required)
- **Data**: Server status (online/offline), player count, start time, server
  version.
- **UI**: Status badge in the shell's top bar or settings; detail card:
  player count, uptime, version. Colour: green online, red offline, amber VIP.
- **Note**: Lightweight; can be a card on the Fly hub rather than a full
  sub-screen.

#### 3.12 Calendar sub-screen
- **Source**: ESI `GET /characters/{id}/calendar/` +
  `GET /characters/{id}/calendar/{event_id}/`
- **Data**: Upcoming events (title, date, duration, owner, response), event
  details (description, importance, location).
- **UI**: Chronological list of upcoming events → detail sheet.
- **Scope**: needs new scope `esi-calendar.read_calendar_events.v1`.
- **Implemented** (`fly/calendar/`, Fly › Calendar): the Worker keeps the
  pilot's next 50 events with their details (duration, owner, text) in the
  private snapshot (`calendar` extra, `worker/pilotdata.js` `stepCalendar`;
  details read in the sync, ten a run; never shared with the wingmate). The app
  lists the events not yet over, soonest first, grouped by EVE day (UTC, with
  Today and Tomorrow), each with its start, duration, owner and the pilot's
  answer (accepted, tentative, declined, no reply); important events are framed
  in amber. A card over the list counts down to the next event with rolling
  digits. A tap opens the event: start, end, duration, owner (portrait or logo)
  and its text, read from the mail reader's markup whitelist. Answering stays
  in EVE. Pilots without the scope see a note to reconnect.

### Phase 6: Enhanced Notifications & Widgets

#### 3.13 Expanded notification channels
Add to the existing notification framework (`TimerAlerts`, `CorpAlertWork`):
- **Skill queue** — empty or ending within 24h (exists on web/Discord, not on
  Android push).
- **Market orders** — outbid, filled, expired.
- **Contracts** — accepted, completed, expiring within 24h.
- **Mail** — new EVE mail arrived.
- **Calendar** — event starting within 24h.

Each channel gets its own Android notification channel with a toggle in
Settings.
- **Implemented for mail and calendar** (`fly/alerts/`, Settings › Pilot
  alerts): an hourly WorkManager job (`PilotAlertWork.kt`) reads GET
  /api/session with each pilot's own session on the phone, so a pilot's alerts
  never reach the wingmate. Mail tells unread mail newer than the last one it
  looked at (the first look tells nothing; read, sent and mail older than three
  days are skipped) on the "EVE mail" channel. Calendar tells an event once when
  it starts within 24 hours, unless declined or deleted, on the "Calendar
  events" channel; a moved event is a new alert. Each has its own switch, and a
  tap opens that mail or event. Skill queue, orders and contracts still reach
  Discord only.

#### 3.14 Character widgets
Extend the cockpit widget or add new variants:
- **Skill training widget** (1×1 or 2×1): current skill, level, time left.
- **ISK widget** (1×1): wallet balance.
- **Character summary widget** (4×2): portrait, name, skill training, ISK,
  ship, location.
- **Implemented** (`fly/widgets/`): three home-screen widgets for the flying
  pilot, as the cockpit widget follows it. "Skill training" (3×1) shows the
  skill, the time left (a ticking chronometer in its last day) and how long
  the queue runs; "ISK" (2×1, down to 1×1) shows the wallet in short form;
  "Pilot" (4×2) shows the portrait, name, skill line, ISK, ship and location.
  Each reads the pilot's own snapshot first, then the public queue or the wing
  summary, and says when something is not shared. The app redraws them while
  it runs; with the app closed the launcher's 30-minute update reads the
  snapshots again (at most every 10 minutes). Taps open the skill queue, the
  wallet and the profile.

### Phase 7: Fitting Simulator (stretch goal)

#### 3.15 Fitting editor/simulator
- **Source**: SDE dogma data (attributes, effects, stacking penalties).
- **Data**: Ship hull → slot layout → fitted modules → calculated stats (EHP,
  DPS, capacitor stability, speed, targeting range, sensor strength).
- **UI**: Ship picker → slot grid (high, mid, low, rig, subsystem) → module
  picker with filtering → stats panel (bars and numbers, Evanova-style).
- **Note**: This is the most complex feature. Evanova had it but with a
  disclaimer that stats may not be accurate. The dogma engine is non-trivial.
  The `eve-dogma-java` submodule in Evanova handled this. We would need a
  Kotlin port of the dogma calculator, or use a JS-based one through the
  planner bridge.
- **Phasing**: Ship viewer first (show stats of a known fit), then module
  swapping, then full builder.

## 4. Architecture decisions

### 4.1 Feature registration
Each new sub-screen registers with the existing `FeatureRegistry` through
its parent `Feature` object (`FlyFeature`, `PlanFeature`, `CorpFeature`).
New features that don't fit these three destinations may warrant a fourth
destination (**Pilot** for profile/clones/skills/mail) — this is a UI
decision to make during Phase 1.

### 4.2 Data flow
- **ESI data**: fetched through the existing Worker backend
  (`GET /api/wing`, `GET /api/corp`, `GET /api/assets`) or directly from
  ESI through the browser/app (the app already does this for live location).
- **New endpoints**: For mail, contacts, calendar, personal wallet, market
  orders, contracts, and killmails, the preferred approach is:
  - Add Worker endpoints that proxy ESI with caching and token refresh.
  - Fallback: direct ESI calls from the app using the auth token the app
    already holds.
- **SDE data**: Skill, item and dogma data come from the market universe
  document or a new SDE bundle. The planners already load a subset; extend
  that or add a separate SDE cache.

### 4.3 New ESI scopes
Features in Phases 4–5 need scopes not yet granted:
- `esi-mail.read_mail.v1`
- `esi-characters.read_contacts.v1`
- `esi-calendar.read_calendar_events.v1`

These require a **Reconnect** flow (which already exists in the app for
earlier scope additions).
- **Status**: the login asks for all three (`SOCIAL_SCOPES` in `auth.js`,
  `ASK_SOCIAL` on), and they are ticked on the EVE developer application. A
  pilot who signed in before reconnects once to grant them (see
  `worker/README.md`).

### 4.4 Offline / caching
Evanova cached everything locally in SQLite. Echelon uses the Worker as
the cache (syncing every 10 min) and the browser/app as a session-lifetime
cache. For the new screens, follow the same pattern: the Worker fetches and
caches, the app reads from the Worker, and the app keeps an in-memory or
disk cache for the session.

## 5. Deliverables per phase

| Phase | Screens | New files (est.) | ESI endpoints | New scopes |
|-------|---------|-----------------|---------------|------------|
| 1 | Pilot Profile, Clones | ~6 Kt | 3 | 0 |
| 2 | Skill Browser, Item Browser | ~8 Kt | 0 (SDE) | 0 |
| 3 | Personal Wallet, Market Orders, Contracts | ~10 Kt | 6 | 0 |
| 4 | Mail, Contacts, Killmails | ~10 Kt | 6 | 2 |
| 5 | Server Status, Calendar | ~4 Kt | 3 | 1 |
| 6 | Notifications, Widgets | ~6 Kt | 0 | 0 |
| 7 | Fitting Simulator | ~15 Kt | 0 (SDE) | 0 |

## 6. What is NOT ported

- **Unlimited accounts**: Echelon is a 2-pilot wing console by design.
- **API key import / EveMon file import**: The XML API is dead; ESI SSO is the
  only auth path.
- **CREST-specific features**: CREST is dead; ESI replaces it.
- **Fitting export to EVE**: ESI has no endpoint for this.
- **Mail sending**: Not in Evanova, not planned.
- **Item market price lookup** (Eve-Central): The service is dead. The existing
  market pipeline in Echelon replaces it.
- **Sovereignty map**: Echelon's Star map already covers this with live ESI
  overlays.

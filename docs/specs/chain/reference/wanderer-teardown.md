# Reference: Wanderer teardown (1 Dec 2026)

This is reverse-engineered from wanderer.ltd's public pages, its unminified client bundle
(`/assets/app-249dec3e….js`, about 5.7 MB, esbuild, no source maps), its stylesheet and its public OpenAPI specs. We made
GET requests only and did not log in. The bundle was read, never run. Server-side logic (routes, wormhole tables,
tracking, kill ingestion, permissions) cannot be seen. Use this as a behavioural reference only (D-01).

## Stack
- **Server:** Elixir/Phoenix LiveView 1.0.5, the Ash framework, Ueberauth EVE SSO, Caddy.
- **Client:** React 18 inside a LiveView hook (`Mapper`), React Flow v11, PrimeReact, Tailwind 3 and daisyUI 4, and
  Quill.
- **SSO scopes:**
  - esi-location.read_location, read_ship_type, read_online
  - esi-ui.write_waypoint
  - esi-search.search_structures
  Echelon already has the first four.

## Client and server protocol
Everything goes over the LiveView socket.
- **Server to client:** `map_event {type, body}`. The client debounces these by 10 ms and drops them while the tab is
  hidden. Types:
  - map: init, map_updated
  - systems: add_systems, update_systems, remove_systems
  - connections: add_connections, remove_connections, update_connection
  - characters: characters_updated, character_added, character_removed, character_updated, present_characters
  - kills: kills_updated, detailed_kills_updated
  - routes: routes, user_routes, routes_list_by
  - selection: center_system, select_system(s)
  - signatures: link_signature_to_system, signatures_updated
  - comments: system_comment_*
  - tracking: tracking/activity data
  - settings: user_settings_updated
  - pings: ping_added, ping_cancelled
- **Client to server:** `pushEvent` with a reply.
  - systems: update_system_{name, temporary_name, description, labels, locked, status, tag, position(s)},
    delete_systems, manual_add_system, manual_add_connection, manual_paste_systems_and_connections
  - connections: update_connection_{time_status, type, mass_status, ship_size_type, locked, custom_info},
    get_passages, update_passage_mass
  - signatures: get_signatures, update_signatures {system_id, added, updated, removed, deleteTimeout},
    link_signature_to_system, unlink_signature, undo_delete_signatures
  - routes: get_routes {system_id, routes_settings}, get_routes_by {type, securityType}, add/delete_(user_)hub
  - kills: get_system_kills {system_id, since_hours}
  - waypoints: set_autopilot_waypoint {character_eve_ids, add_to_beginning, clear_other_waypoints, destination_id}
  - pings: add_ping {solar_system_id, type 0 alert | 1 rally, message}, cancel_ping
  - comments: addSystemComment
  - export: export_map_data {include_signatures}
- **`init` body:** systems, system_signatures, connections, wormholes (the type table from the server), effects,
  system_static_infos, characters, present_characters, hubs, user_permissions, options, and more.

## Data shapes and enums
- **System:** `{id, name, temporary_name, tag, status, labels:{labels[], customLabel}, locked, linked_sig_eve_id, description, position}`.
- **Connection:** `{type 0 wormhole|1 gate|2 bridge, mass_status 0 normal|1 half|2 verge, time_status 0 reserved|1 1h|2 4h|3 4.5h|4 16h|5 24h|6 48h, ship_size_type 0 S|1 M|2 L|3 freight|4 capital, locked, custom_info}`.
- **Static info:** `{system_class, security, class_title, statics[], effect_name, region_name, is_shattered}`.
  `system_class` values:
  - c1–c6 are 1–6
  - hs 7, ls 8, ns 9
  - thera 12, c13 13
  - drifters 14–18
  - a1–a5 19–23
  - pochven 25, zarzakh 10100
- **Wormhole type (server):** `{name, dest[], src, total_mass, max_mass_per_jump, lifetime, mass_regen, static, respawn}`.
- **Kill heat:** kills in the last hour, up to 5 normal, up to 30 warn, more is danger.

## Scanner paste parser
- Split on `\n`, then on TAB. A row needs exactly 6 columns, and column 0 must match `^[A-Z]{3}-\d{3}$`.
- Kind and group come from EN, RU, FR or DE strings. A missing name becomes "Unknown".
- Duplicates are removed by id. If more rows have an id than parse fully, the pilot sees an "unsupported language"
  warning.
- **Merge rank:** 0 (no group, or Cosmic Signature), 1 (group, no name) or 2 (both). Updates only upgrade.
- **Lazy delete:** 0, 10 or 30 s, with Ctrl+Z to undo. Changed rows glow for 0, 1, 5, 10 or 30 s.
- K162 and C729 destination choices: hs, ls, ns, c1–c6, c13, thera, pochven, c1_c2_c3, c4_c5.

## Bookmark tokens
- `{index}`, `{index_letter}`, `{chain_index}`, `{chain_index_letters}`, `{sig_letters}`, `{sig}`, `{dest_type}`,
  `{dest_class_index}`, `{type}`, `{size}`, `{mass}`, `{time_status}`, `{mass_status}`, `{temporary_name}`,
  `{description}`, `{direction}`, `{spawn_type}`.
- **Size by jump mass:**
  - 5e6 → S
  - 62e6 → M
  - 3e8 or 375e6 → L
  - 1e9 → freight
  - 1.35e9 to 2e9 → capital

## Structures and timers
- **Structure line:** 4 columns, with a type id from: 35825, 35826, 35827, 35832, 35833, 35834, 35835, 35836, 40340, and
  47512–47516. A `J\d{6} - ` prefix is stripped from the name.
- **Timer line:** 3 lines, where the third matches `(\w+)\s+until\s+(YYYY.MM.DD HH:MM)`.

## Mass and routes
- **Approximate mass:** the sum of passages (the ship's mass if no override). It is never deducted from the hole's total.
- **Route settings:** `{path_type: shortest, include_mass_crit, include_eol, include_frig, include_cruise, include_thera, avoid_wormholes, avoid_pochven, avoid_edencom, avoid_triglavian, avoid:[]}`.
- **"Routes by":** blue loot, red loot, Thera, Turnur, security office, trade hubs.
- **Jump planner:** `https://evemaps.dotlan.net/jump/{ship},{skills}/{route}`.

## Visual semantics (community conventions we keep, D-17)
- **Class:** C1 #69bfce, C2 #6991ce, C3 #a8cb70, C4 #e39c68, C5 #de8686, C6 #e76363. High #5dffd2, low #f79400, null #fc3c3c.
- **Edge time (outer stroke):** normal, critical (magenta, CSS `time1`), EOL (purple, CSS `time4`). The CSS class names
  do not map one-to-one onto the `time_status` enum (D-24).
- **Edge mass (inner stroke):** half (yellow), verge (red), frigate (pale blue).
- **Gates:** green. **Bridges:** dashed.
- **Accessible theme:** Okabe-Ito colours with dash patterns:
  - EOL 12/5 and critical 2/5
  - half 14/4 and verge 3/3

## Public API (not used by Echelon, recorded for OPT-11)
- **Specs:** `/api/openapi`, `/api/v1/open_api` and `/api/openapi-complete`.
- **Auth:** Bearer map key, one per map.
- **Legacy routes:** `/api/map/*`. **REST routes:** `/api/maps/{id}/{systems, connections, signatures, structures, …}`.
  **JSON:API routes:** `/api/v1/*`.
- **SSE:** `/api/maps/{id}/events/stream`.
- **Webhooks:** HMAC-SHA256 over `${ts}.${json}`.
- `GET /api/common/system-static-info?id=` answers without a key. Use it only to spot-check by hand (D-05).

## News (latest)
- **v1.105.0 (2026-11-19):** Discord kill notifications and a new Characters page.
- **2026 changes before that:**
  - map export/import (v1.102)
  - "Save mass" lock (v1.101)
  - multi-destination wormholes (v1.100)
  - editable passage mass (v1.99)
  - the Routes By widget (v1.95)

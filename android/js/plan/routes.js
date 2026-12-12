// Where a website link opens in the Android app. The website's rows name a page with `go` ('training', 'mining', …);
// the app opens a screen with {destination, key, arg}: destination is a tab (Destination's enum name), key a
// sub-screen registered on it, by its canonical key (Pilot's skills, not the old Fly alias). Next up reads it; the Crew
// map (crew.js TABS, resolved in Kotlin by crewTarget) can move onto it later so a moved screen changes in one place.
export const ROUTES = {
  training:    {destination:'Pilot', key:'skills'},
  'earn/jobs': {destination:'Pilot', key:'jobs'},
  industry:    {destination:'Plan', key:'industry'},
  mining:      {destination:'Plan', key:'mining'},
  exploration: {destination:'Plan', key:'explore'},
  hauling:     {destination:'Plan', key:'haul'},
  goals:       {destination:'Plan', key:'goals'},
};

/** The app screen for a website `go`, with an optional arg (a system, a type…, as text like the app's routes take it); null when the app has no such screen. */
export const open = (go, arg = null) => ROUTES[go] ? {...ROUTES[go], arg:arg == null ? null : String(arg)} : null;

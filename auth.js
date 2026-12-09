export const SCOPES = ['esi-skills.read_skills.v1', 'esi-skills.read_skillqueue.v1'];
export const OPERATIONS_SCOPES = {
  wallet:'esi-wallet.read_character_wallet.v1',
  location:'esi-location.read_location.v1',
  ship:'esi-location.read_ship_type.v1',
  jobs:'esi-industry.read_character_jobs.v1',
  mining:'esi-industry.read_character_mining.v1',
  waypoints:'esi-ui.write_waypoint.v1',
  journal:'esi-wallet.read_character_wallet.v1',
  transactions:'esi-wallet.read_character_wallet.v1',
  attributes:'esi-skills.read_skills.v1',
  clones:'esi-clones.read_clones.v1',
  implants:'esi-clones.read_implants.v1',
  assets:'esi-assets.read_assets.v1',
  // Optional like the rest: a pilot who has not reconnected keeps working and sees "Needs permission".
  orders:'esi-markets.read_character_orders.v1',
  orderHistory:'esi-markets.read_character_orders.v1',
  contracts:'esi-contracts.read_character_contracts.v1',
  killmails:'esi-killmails.read_killmails.v1',
  // Read now so each pilot reconnects only once; the planner and standings views come later.
  blueprints:'esi-characters.read_blueprints.v1',
  planets:'esi-planets.manage_planets.v1',
  standings:'esi-characters.read_standings.v1',
  // The Android app's live view (GET /api/live): is the pilot online. Location and ship come from the scopes above.
  online:'esi-location.read_online.v1',
  // Corporation data for the Android app's Corp tab (worker/index.js syncCorp). Optional: ESI also needs the pilot to hold the
  // matching in-game role (Director, Station Manager, Accountant, Factory Manager), and a missing role is shown, not fatal.
  starbases:'esi-corporations.read_starbases.v1',
  structures:'esi-corporations.read_structures.v1',
  corpAssets:'esi-assets.read_corporation_assets.v1',
  corpWallets:'esi-wallet.read_corporation_wallets.v1',
  corpMembers:'esi-corporations.read_corporation_membership.v1',
  corpJobs:'esi-industry.read_corporation_jobs.v1',
  customs:'esi-planets.read_customs_offices.v1',
  divisions:'esi-corporations.read_divisions.v1'
};
// The Evanova port's social scopes (mail and contacts now, calendar next). The data paths check them like the ones above, and
// a pilot without them sees "Needs permission". The login asks for them only once ASK_SOCIAL is on: EVE refuses a login that
// asks for a scope the EVE application (developers.eveonline.com) does not have ticked, so they are ticked there first.
export const SOCIAL_SCOPES = {
  mail:'esi-mail.read_mail.v1',
  contacts:'esi-characters.read_contacts.v1',
  calendar:'esi-calendar.read_calendar_events.v1'
};
export const ASK_SOCIAL = false;
export const REQUESTED_SCOPES = [...new Set([...SCOPES, ...Object.values(OPERATIONS_SCOPES), ...(ASK_SOCIAL ? Object.values(SOCIAL_SCOPES) : [])])];
export function base64url(bytes) {
  return btoa(String.fromCharCode(...bytes)).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
}
function decode(value) {
  if (!/^[\w-]+$/.test(value)) throw new Error('Malformed EVE token.');
  return Uint8Array.from(atob(value.replace(/-/g, '+').replace(/_/g, '/')), c => c.charCodeAt(0));
}
export async function challenge(verifier) {
  return base64url(new Uint8Array(await crypto.subtle.digest('SHA-256', new TextEncoder().encode(verifier))));
}
// Trust only keys from the fixed CCP HTTPS endpoint, never a URL from the token.
export async function validateToken(token, clientId, expectedId, keys, now = Date.now()) {
  const parts = token.split('.');
  if (parts.length !== 3) throw new Error('Malformed EVE token.');
  const header = JSON.parse(new TextDecoder().decode(decode(parts[0])));
  if (!['RS256', 'ES256'].includes(header.alg) || header.crit) throw new Error('Unsupported EVE token signature.');
  const jwk = keys.find(k => k.kid === header.kid && (!k.use || k.use === 'sig') && (!k.alg || k.alg === header.alg));
  if (!jwk) throw new Error('EVE signing key not found. Please reconnect.');
  const algorithm = header.alg === 'RS256' ? {name:'RSASSA-PKCS1-v1_5', hash:'SHA-256'} : {name:'ECDSA', namedCurve:'P-256'};
  const key = await crypto.subtle.importKey('jwk', jwk, algorithm, false, ['verify']);
  const verified = await crypto.subtle.verify(header.alg === 'RS256' ? 'RSASSA-PKCS1-v1_5' : {name:'ECDSA', hash:'SHA-256'}, key,
    decode(parts[2]), new TextEncoder().encode(`${parts[0]}.${parts[1]}`));
  if (!verified) throw new Error('EVE token signature could not be verified.');
  const claims = JSON.parse(new TextDecoder().decode(decode(parts[1])));
  if (!['login.eveonline.com','https://login.eveonline.com','https://login.eveonline.com/'].includes(claims.iss) ||
      !Array.isArray(claims.aud) || !claims.aud.includes(clientId) || !claims.aud.includes('EVE Online') ||
      !Number.isFinite(claims.exp) || claims.exp * 1000 <= now ||
      (claims.nbf !== undefined && (!Number.isFinite(claims.nbf) || claims.nbf * 1000 > now)) ||
      (claims.azp !== undefined && claims.azp !== clientId)) throw new Error('EVE token issuer, audience, or expiry is invalid.');
  if (claims.sub !== `CHARACTER:EVE:${expectedId}`) throw new Error('You selected a different EVE character. Connect the configured pilot.');
  const scopes = Array.isArray(claims.scp) ? claims.scp : String(claims.scp || '').split(' ');
  if (!SCOPES.every(s => scopes.includes(s))) throw new Error('EVE did not grant both skills and queue permissions. Reconnect and allow both.');
  return {name:claims.name, expires:claims.exp * 1000, scopes};
}

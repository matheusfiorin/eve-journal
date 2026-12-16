// Shared financial projections. Keep fractional cents exact and accept only a matching NPC market.
export function npcMarketSite({station,source}){
  return station?.kind==='npc-station'&&station.id>=60000000&&station.id<64000000
    &&station.regionId===source.query.regionId?'station-'+station.id:null;
}
export const perUnitFor=units=>amount=>units>0&&amount!==null?{numeratorCents:amount,denominatorUnits:units}:null;

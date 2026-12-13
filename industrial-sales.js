// Private scenario arithmetic against observed buy orders, not a future fill or an installed job.
import {valueIndustrialMarketLot,LOT_MONEY_UNIT} from './industrial-costs.js';
import {quoteIndustrialOrders} from './industrial-market.js';
export const INDUSTRIAL_SALE_VERSION=1;
const MAX=BigInt(Number.MAX_SAFE_INTEGER),KEY_LIMIT=8*1024*1024,RESULT_LIMIT=16*1024*1024;
const plain=value=>value!==null&&typeof value==='object'&&!Array.isArray(value);
const token=value=>typeof value==='string'&&/^[A-Za-z0-9][A-Za-z0-9._-]{0,63}$/.test(value);
const compare=(a,b)=>a<b?-1:a>b?1:0;
export class IndustrialSaleError extends Error{
  constructor(code,path){super('Industrial sale: '+code+' at '+path+'.');this.name='IndustrialSaleError';this.code=code;this.path=path;}
}
const fail=(code,path)=>{throw new IndustrialSaleError(code,path);};
function object(value,keys,path){if(!plain(value)||Object.keys(value).some(key=>!keys.includes(key)))fail('invalid_sale_input',path);}
function site(value,path){if(value!=null&&!token(value))fail('invalid_sale_input',path);return value??null;}
function money(value,path){if(value< -MAX||value>MAX)fail('unsafe_money',path);return Number(value);}
const sum=(values,path)=>values.includes(null)?null:money(values.reduce((n,value)=>n+BigInt(value),0n),path);
const difference=(a,b,path)=>a===null||b===null?null:money(BigInt(a)-BigInt(b),path);
function context(costs){
  // Bind the physical revision/time/sites; material price evidence is independently recomputed on every call.
  const key=JSON.stringify({version:INDUSTRIAL_SALE_VERSION,mode:'immediate-projection',costContextKey:costs.contextKey,
    asOf:costs.asOf,manufacturingSite:costs.manufacturingSite});
  if(key.length>KEY_LIMIT)fail('work_limit','contextKey');return key;
}
export const industrialSaleContext=(snapshot,plan,costInputs)=>context(valueIndustrialMarketLot(snapshot,plan,costInputs));
function parse(value){
  object(value,['version','moneyUnit','mode','id','contextKey','book','scenario','transport'],'sale');
  if(value.version!==INDUSTRIAL_SALE_VERSION)fail('unsupported_version','sale.version');
  if(value.moneyUnit!==LOT_MONEY_UNIT)fail('unsupported_money_unit','sale.moneyUnit');
  if(value.mode!=='immediate-projection')fail('unsupported_sale_mode','sale.mode');
  if(value.contextKey!=null&&(typeof value.contextKey!=='string'||value.contextKey.length>KEY_LIMIT))fail('invalid_sale_input','sale.contextKey');
  if(value.book!=null&&!plain(value.book))fail('invalid_sale_input','sale.book');
  if(value.scenario!=null)object(value.scenario,['station','repackaged','distanceProfile','charges'],'sale.scenario');
  let transport=null;if(value.transport!=null){object(value.transport,['from','to'],'sale.transport');
    transport={from:site(value.transport.from,'sale.transport.from'),to:site(value.transport.to,'sale.transport.to')};}
  return {id:site(value.id,'sale.id'),contextKey:value.contextKey??null,book:value.book??null,scenario:value.scenario??null,transport};
}

export function estimateIndustrialSale(snapshot,plan,costInputs,saleInputs){
  const input=parse(saleInputs),costs=valueIndustrialMarketLot(snapshot,plan,costInputs),contextKey=context(costs),issues=[];
  const issue=(code,path)=>issues.push({code,path});
  const totals={grossRevenueCents:null,saleFeesCents:null,outboundTransportCents:null,netRevenueCents:null,
    productionEconomicCostCents:costs.totals.economicCostCents,totalEconomicCostCents:null,
    productionCashOutlayCents:costs.totals.cashOutlayCents,productionCapitalCommittedCents:costs.totals.capitalCommittedCents,
    economicProfitCents:null,netCashChangeCents:null};
  const result={version:INDUSTRIAL_SALE_VERSION,kind:'industrial-sale-estimate',policy:'observed-buy-orders-net-v1',mode:'immediate-projection',
    moneyUnit:LOT_MONEY_UNIT,unitScale:100,status:'incomplete',outcome:'unknown',contextKey,asOf:costs.asOf,costs,
    sale:{id:input.id,productTypeId:costs.physical.selection.productTypeId,quantity:costs.physical.totals.units,
      from:costs.manufacturingSite,to:null,transport:input.transport,accepted:false,market:null,quoteExpiresByCompletion:null},totals,
    profitMargin:{basis:'economic-profit/gross-revenue',numeratorCents:null,denominatorCents:null},issues};
  const finish=()=>{
    const units=result.sale.quantity,perUnit=amount=>units>0&&amount!==null?{numeratorCents:amount,denominatorUnits:units}:null;
    result.perUnit={grossRevenue:perUnit(totals.grossRevenueCents),saleFees:perUnit(totals.saleFeesCents),
      outboundTransport:perUnit(totals.outboundTransportCents),netRevenue:perUnit(totals.netRevenueCents),
      totalEconomicCost:perUnit(totals.totalEconomicCostCents),economicProfit:perUnit(totals.economicProfitCents),
      netCashChange:perUnit(totals.netCashChangeCents)};
    issues.sort((a,b)=>compare(a.path,b.path)||compare(a.code,b.code));
    if(JSON.stringify(result).length>RESULT_LIMIT)fail('work_limit','result');return result;
  };
  for(const row of costs.issues)issue(row.code,'costs.'+row.path);
  if(input.contextKey!==contextKey){issue('sale_context_mismatch','sale.contextKey');return finish();}
  if(costs.status==='unsupported'){result.status='unsupported';issue('unsupported_production','costs');return finish();}
  if(costInputs.contextKey!==costs.contextKey||costs.physical.status!=='estimated'){
    issue('unresolved_production','costs.physical');return finish();
  }
  if(costs.status!=='estimated')issue('incomplete_production_costs','costs');
  if(costs.evidence.some(row=>row.id===input.id)&&input.id!==null)fail('duplicate_evidence_id','sale.id');
  let valid=true;const bad=(code,path)=>{valid=false;issue(code,path);};
  if(input.id===null)bad('unknown_sale_id','sale.id');
  if(input.book===null)bad('unknown_sale_book','sale.book');if(input.scenario===null)bad('unknown_sale_scenario','sale.scenario');
  if(input.book===null||input.scenario===null)return finish();
  const market=quoteIndustrialOrders(input.book,{version:1,basis:'net-sale',quantity:result.sale.quantity,asOf:costs.asOf,...input.scenario});
  result.sale.market=market;
  for(const row of market.issues)issue(row.code,'sale.market.'+row.path);
  if(market.status==='unsupported'){result.status='unsupported';bad('unsupported_sale_execution','sale.scenario');return finish();}
  const station=market.station,marketSite=station?.kind==='npc-station'&&station.id>=60000000&&station.id<64000000
    &&station.regionId===market.source.query.regionId?'station-'+station.id:null;result.sale.to=marketSite;
  const correctType=market.source.query.typeId===result.sale.productTypeId;
  if(!correctType)bad('sale_product_mismatch','sale.book.query.typeId');
  if(marketSite===null)bad('unknown_sale_site','sale.scenario.station');
  const acceptedOrders=new Set((costs.marketEvidence??[]).filter(row=>costs.evidence.some(e=>e.marketEvidenceId===row.id&&e.accepted))
    .flatMap(row=>row.valuation.fills.map(fill=>fill.orderId)));
  const overlap=market.fills.some(fill=>acceptedOrders.has(fill.orderId));
  if(overlap)bad('overlapping_market_depth','sale.book');
  if(correctType&&!overlap)totals.grossRevenueCents=market.grossCents;
  if(costs.manufacturingSite===null)bad('unknown_sale_origin','sale.transport.from');
  if(!input.transport||input.transport.from===null||input.transport.to===null)bad('unknown_sale_transport','sale.transport');
  else if(input.transport.from!==costs.manufacturingSite||marketSite===null||input.transport.to!==marketSite
    ||input.transport.from===marketSite&&market.charges?.alternativeTransportCents>0)bad('sale_transport_mismatch','sale.transport');
  if(market.status!=='estimated')bad('incomplete_sale_quote','sale.market');
  if(valid){
    result.sale.accepted=true;totals.saleFeesCents=market.charges.feesCents;totals.outboundTransportCents=market.charges.alternativeTransportCents;
    result.sale.quoteExpiresByCompletion=(Date.parse(market.quote.validUntil)-Date.parse(costs.asOf))/1000<=costs.physical.totals.elapsedSeconds;
    totals.netRevenueCents=market.totalCents;
    totals.totalEconomicCostCents=sum([totals.productionEconomicCostCents,totals.saleFeesCents,totals.outboundTransportCents],'totals.totalEconomicCostCents');
    totals.economicProfitCents=difference(totals.netRevenueCents,totals.productionEconomicCostCents,'totals.economicProfitCents');
    totals.netCashChangeCents=difference(totals.netRevenueCents,totals.productionCashOutlayCents,'totals.netCashChangeCents');
  }
  result.profitMargin.numeratorCents=totals.economicProfitCents;
  result.profitMargin.denominatorCents=totals.grossRevenueCents>0?totals.grossRevenueCents:null;
  if(issues.length===0&&costs.status==='estimated'&&Object.values(totals).every(value=>value!==null)){
    result.status='estimated';result.outcome=totals.economicProfitCents>0?'profit':totals.economicProfitCents<0?'loss':'break-even';
  }
  return finish();
}

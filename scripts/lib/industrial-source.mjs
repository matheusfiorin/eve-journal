// Node producer only. Native source validation and explicit normalization precede the shared pure catalog.
import Ajv2020 from 'ajv/dist/2020.js';
export const SOURCE_TABLES={types:'typeID',groups:'groupID',categories:'categoryID',blueprints:'blueprintTypeID',
  typeDogma:'typeID',marketGroups:'marketGroupID',metaGroups:'metaGroupID',dogmaAttributes:'attributeID',dogmaUnits:'unitID'};
const positive=n=>Number.isSafeInteger(n)&&n>0;
const plain=x=>x!==null&&typeof x==='object'&&!Array.isArray(x);
export class SourceError extends Error {constructor(code,message){super(message);this.name='SourceError';this.code=code;}}
export const fail=(code,message)=>{throw new SourceError(code,message);};
export function validRelease(value){
  if(typeof value!=='string'||!/^\d{8}T\d{6}Z$/.test(value))return false;
  const iso=`${value.slice(0,4)}-${value.slice(4,6)}-${value.slice(6,8)}T${value.slice(9,11)}:${value.slice(11,13)}:${value.slice(13,15)}Z`;
  return Number.isFinite(Date.parse(iso))&&new Date(iso).toISOString().replace(/[-:]/g,'').replace('.000','')===value;
}
export function sourceValidator(){
  const ajv=new Ajv2020({strict:true,allErrors:true,coerceTypes:false,useDefaults:false,removeAdditional:false});
  ajv.addKeyword({keyword:'x-sde-key',schemaType:'string',valid:true});
  ajv.addKeyword({keyword:'x-enum-varnames',schemaType:'array',metaSchema:{type:'array',items:{type:'string'}},valid:true});
  ajv.addFormat('int32',{type:'number',validate:n=>Number.isInteger(n)&&n>=-2147483648&&n<=2147483647});
  ajv.addFormat('double',{type:'number',validate:Number.isFinite});
  return (table,schema)=>{
    if(!plain(schema)||schema.$schema!=='https://json-schema.org/draft/2020-12/schema'||schema['x-sde-key']!==SOURCE_TABLES[table])fail('invalid_schema',`Unexpected schema identity for ${table}.`);
    let validate;try{validate=ajv.compile(schema);}catch{fail('invalid_schema',`Unsupported schema for ${table}.`);}
    return row=>{if(!validate(row))fail('invalid_record',`Native ${table} record failed its selected schema.`);};
  };
}

// This contract describes our projection, not CCP's native schema or its future required fields.
export function projectionValidator(){
  const integer={type:'integer',minimum:-2147483648,maximum:2147483647},number={type:'number'},bool={type:'boolean'},string={type:'string'};
  const object=(properties,required=[])=>({type:'object',properties,required,additionalProperties:false});
  const list=items=>({type:'array',items}),name=object({en:string},['en']);
  const amount=object({typeID:integer,quantity:integer},['typeID','quantity']),skill=object({typeID:integer,level:integer},['typeID','level']);
  const job=object({time:integer,products:list(amount),materials:list(amount),skills:list(skill)},['time']);
  const shapes={
    types:object({typeID:integer,groupID:integer,name,published:bool,techLevel:integer,metaGroupID:integer,factionID:integer,marketGroupID:integer},['typeID','groupID','name']),
    groups:object({groupID:integer,categoryID:integer,name,published:bool},['groupID','categoryID','name']),
    categories:object({categoryID:integer,name,published:bool},['categoryID','name']),
    blueprints:object({blueprintTypeID:integer,maxProductionLimit:integer,activities:object({manufacturing:job})},['blueprintTypeID','activities']),
    typeDogma:object({typeID:integer,dogmaAttributes:list(object({attributeID:integer,value:number},['attributeID','value']))},['typeID','dogmaAttributes']),
    marketGroups:object({marketGroupID:integer,parentGroupID:integer,name,hasTypes:bool},['marketGroupID','name']),
    metaGroups:object({metaGroupID:integer,name},['metaGroupID','name']),
    dogmaAttributes:object({attributeID:integer,name:string,dataType:integer,defaultValue:number,unitID:integer,highIsGood:bool,published:bool,stackable:bool},['attributeID']),
    dogmaUnits:object({unitID:integer,name:string},['unitID'])
  };
  const ajv=new Ajv2020({strict:true,coerceTypes:false,useDefaults:false,removeAdditional:false});
  const validators=Object.fromEntries(Object.entries(shapes).map(([table,schema])=>[table,ajv.compile(schema)]));
  return (table,row)=>{if(!validators[table]?.(row))fail('invalid_projection',`Projected ${table} record failed the internal contract.`);};
}

// Retain only fields used by this adapter after validating the entire native row. Raw bytes remain in the cache.
export function projectSource(table,row){
  const fields={types:['typeID','groupID','published','techLevel','metaGroupID','factionID','marketGroupID'],
    groups:['groupID','categoryID','published'],categories:['categoryID','published'],
    blueprints:['blueprintTypeID','activities','maxProductionLimit'],marketGroups:['marketGroupID','parentGroupID','hasTypes'],
    metaGroups:['metaGroupID'],dogmaAttributes:['attributeID','dataType','defaultValue','unitID','highIsGood','published','stackable'],dogmaUnits:['unitID']};
  if(table==='typeDogma')return {typeID:row.typeID,dogmaAttributes:row.dogmaAttributes.filter(a=>[422,1692,1785].includes(a.attributeID))
    .map(a=>({attributeID:a.attributeID,value:a.value}))};
  const value=Object.fromEntries(fields[table].filter(key=>Object.hasOwn(row,key)).map(key=>[key,row[key]]));
  if(Object.hasOwn(row,'name'))value.name=typeof row.name==='string'?row.name:{en:row.name.en};
  if(table==='blueprints'){
    const job=row.activities.manufacturing;value.activities={};
    if(job!==undefined){
      const manufacturing={time:job.time};
      for(const [field,keys] of [['products',['typeID','quantity']],['materials',['typeID','quantity']],['skills',['typeID','level']]]){
        if(Object.hasOwn(job,field))manufacturing[field]=job[field].map(item=>Object.fromEntries(keys.map(key=>[key,item[key]])));
      }
      value.activities.manufacturing=manufacturing;
    }
  }
  return value;
}

export function normalizeIndustrialSource({release,retrievedAt,tables,policy}){
  const iso=/^\d{4}-\d{2}-\d{2}T([01]\d|2[0-3]):[0-5]\d:[0-5]\d(\.\d+)?(Z|[+-]\d{2}:\d{2})$/;
  const day=typeof retrievedAt==='string'?retrievedAt.slice(0,10):'',date=Date.parse(day+'T00:00:00Z');
  if(!validRelease(release)||!iso.test(retrievedAt??'')||!Number.isFinite(Date.parse(retrievedAt))||!Number.isFinite(date)
      ||new Date(date).toISOString().slice(0,10)!==day)fail('invalid_source','A pinned release and ISO calendar retrieval time are required.');
  if(!plain(policy)||policy.version!==1||policy.kind!=='application-policy'||policy.categoryId!==6||!Array.isArray(policy.reviewedGroups)
      ||!plain(policy.source)||!/^[a-f0-9]{64}$/.test(policy.source.groupsVersion))fail('invalid_policy','Expected classification policy v1.');
  const classes=new Map();
  for(const entry of policy.reviewedGroups){
    if(!positive(entry.groupId)||!['capital','subcapital'].includes(entry.shipClass)||classes.has(entry.groupId))fail('invalid_policy','Ambiguous family registry.');
    classes.set(entry.groupId,entry.shipClass);
  }
  const indexes={},diagnostics=[],validate=projectionValidator();
  const issue=(code,table,id,detail=null)=>diagnostics.push({code,table,id,...(detail===null?{}:{detail})});
  for(const [name,key] of Object.entries(SOURCE_TABLES)){
    const table=tables?.[name];
    if(!plain(table)||table.release!==release)fail('mixed_release',`${name} must belong to the selected manifest.`);
    if(!/^[a-f0-9]{64}$/.test(table.version)||!Array.isArray(table.rows))fail('invalid_table',`${name} needs a version and validated rows.`);
    const index=new Map();
    for(const row of table.rows){
      validate(name,row);
      if(!plain(row)||!Number.isSafeInteger(row[key])||index.has(row[key]))fail('duplicate_or_invalid_id',`Ambiguous ${name} identity.`);
      index.set(row[key],row);
      if(!positive(row[key]))issue('nonpositive_source_id',name,row[key]);
    }
    indexes[name]=index;
  }
  const {types,groups,categories,blueprints,typeDogma,marketGroups,metaGroups,dogmaAttributes,dogmaUnits}=indexes;
  const policyMatches=tables.groups.version===policy.source.groupsVersion;
  if(!policyMatches)issue('unreviewed_groups_version','groups',null);
  // Numeric IDs are meaningful only with their reviewed attribute/unit definitions. Defaults are never applied.
  const definitions=[[422,'techLevel'],[1692,'metaGroupID'],[1785,'isCapitalSize']];
  for(const [id,name] of definitions)if(dogmaAttributes.get(id)?.name!==name)fail('invalid_classification_metadata','Missing or changed classification attribute definition.');
  if(dogmaAttributes.get(1785).unitID!==137||dogmaUnits.get(137)?.name!=='Boolean')fail('invalid_classification_metadata','Capital flag unit is unreviewed.');
  const ancestryCache=new Map();
  function ancestry(id){
    if(ancestryCache.has(id))return ancestryCache.get(id);
    const ids=[],seen=new Set();let current=id;
    while(current!==undefined){
      if(!positive(current)||seen.has(current)||ids.length>=128||!marketGroups.has(current))return {ok:false,ids};
      seen.add(current);ids.push(current);current=marketGroups.get(current).parentGroupID;
    }
    const value={ok:ids.at(-1)===4,ids};ancestryCache.set(id,value);return value;
  }
  const normalizedTypes=[],normalizedGroups=[],groupState=new Map();
  for(const group of groups.values())if(positive(group.groupID)){
    const category=categories.get(group.categoryID);
    const shipClass=category?.categoryID===6&&category.published===true&&group.published===true&&policyMatches?classes.get(group.groupID)??null:null;
    const result={id:group.groupID,name:group.name?.en??null,categoryId:group.categoryID,shipClass};
    normalizedGroups.push(result);groupState.set(group.groupID,result);
  }
  // Reviewed positive family/market relationships, never a broad ancestor such as all frigates or all ships.
  const ordinaryMarkets={25:[5],26:[6],27:[7],28:[8],31:[393,394,395,396],419:[469],420:[464],463:[494],941:[2335],1201:[469]};
  const reviewedClass=new Map(normalizedGroups.map(group=>[group.id,group.shipClass]));
  const manufacturingProducts=new Set([...blueprints.values()].flatMap(bp=>(bp.activities.manufacturing?.products??[]).map(p=>p.typeID)));
  for(const type of types.values())if(positive(type.typeID)){
    const group=groups.get(type.groupID),category=categories.get(group?.categoryID);
    const publication=[type.published,group?.published,category?.published];
    const result={id:type.typeID,name:type.name?.en??null,groupId:type.groupID,
      published:publication.includes(false)?false:publication.every(value=>value===true)?true:null};
    if(category?.categoryID===6){
      const dogma=typeDogma.get(type.typeID),attributes=new Map();let bad=false,classBad=false;
      if(!dogma){bad=true;classBad=true;issue('missing_dogma','types',type.typeID);}
      for(const attr of dogma?.dogmaAttributes??[]){
        if(![422,1692,1785].includes(attr.attributeID))continue;
        if(attributes.has(attr.attributeID)){
          bad=true;if(attr.attributeID===1785)classBad=true;issue('duplicate_dogma_attribute','types',type.typeID,attr.attributeID);
          attributes.set(attr.attributeID,null);
        }else attributes.set(attr.attributeID,attr.value);
      }
      const tech=type.techLevel;
      result.techLevel=[1,2,3].includes(tech)?tech:null;
      if(attributes.has(422)&&attributes.get(422)!==tech){bad=true;result.techLevel=null;issue('conflicting_tech_level','types',type.typeID);}
      let meta=type.metaGroupID??attributes.get(1692);
      if(Object.hasOwn(type,'metaGroupID')&&attributes.has(1692)&&type.metaGroupID!==attributes.get(1692)){
        bad=true;meta=null;issue('conflicting_meta_group','types',type.typeID);
      }
      if(meta!==undefined&&(!positive(meta)||!metaGroups.has(meta))){bad=true;issue('unknown_meta_group','types',type.typeID);}
      if([[1,1],[2,2],[14,3]].some(([id,level])=>meta===id&&result.techLevel!==level)){
        bad=true;result.techLevel=null;issue('conflicting_tech_meta_group','types',type.typeID);
      }
      const market=ancestry(type.marketGroupID),state=groupState.get(type.groupID),flag=attributes.get(1785);
      if(!market.ok)issue('unknown_market_ancestry','types',type.typeID);
      if(attributes.has(1785)&&flag!==0&&flag!==1){bad=true;classBad=true;issue('invalid_capital_flag','types',type.typeID);}
      const declared=reviewedClass.get(type.groupID);
      const conflict=(declared==='subcapital'&&(flag===1||market.ids.includes(1381)))||(declared==='capital'&&flag===0);
      if(conflict){bad=true;classBad=true;issue('conflicting_ship_class','types',type.typeID);}
      if(classBad&&state&&result.published!==false&&manufacturingProducts.has(type.typeID))state.shipClass=null;
      result.variant=null;
      if(!bad&&market.ok){
        if(market.ids.includes(1612))result.variant='special';
        else if(meta===4)result.variant='faction';
        else if(result.techLevel===1&&meta===1&&policyMatches&&classes.has(type.groupID)
            &&(classes.get(type.groupID)==='capital'?market.ids.includes(1381):(ordinaryMarkets[type.groupID]??[]).some(id=>market.ids.includes(id)))
            &&!market.ids.some(id=>[1362,1369,1378,1703,3480,1631,2359].includes(id)))result.variant='standard';
      }
      if(result.variant===null)issue('unknown_variant','types',type.typeID);
    }
    normalizedTypes.push(result);
  }
  for(const type of normalizedTypes)if(categories.get(groups.get(type.groupId)?.categoryID)?.categoryID===6&&groupState.get(type.groupId)?.shipClass===null)issue('unknown_ship_class','types',type.id);
  const normalizedBlueprints=[];
  for(const bp of blueprints.values())if(positive(bp.blueprintTypeID)){
    const job=bp.activities?.manufacturing;
    const manufacturing=job===undefined?null:{timeSeconds:job.time};
    if(job!==undefined)for(const [field,keys] of [['products',['typeID','quantity']],['materials',['typeID','quantity']],['skills',['typeID','level']]]){
      if(Object.hasOwn(job,field))manufacturing[field]=job[field].map(item=>Object.fromEntries(keys.map(key=>[key==='typeID'?'typeId':key,item[key]])));
    }
    normalizedBlueprints.push({id:bp.blueprintTypeID,manufacturing});
  }
  const byId=(a,b)=>a.id-b.id;
  const normalized={source:{provider:'ccp-sde',tenant:'tranquility',release,retrievedAt:new Date(retrievedAt).toISOString()},tables:{}};
  const rows={types:normalizedTypes.sort(byId),groups:normalizedGroups.sort(byId),categories:[...categories.values()].filter(c=>positive(c.categoryID))
    .map(c=>({id:c.categoryID,name:c.name?.en??null,kind:({6:'ship',9:'blueprint',4:'material',16:'skill'})[c.categoryID]??'other'})).sort(byId),blueprints:normalizedBlueprints.sort(byId)};
  for(const [name,value] of Object.entries(rows))normalized.tables[name]={release,version:tables[name].version,rows:value};
  diagnostics.sort((a,b)=>a.table.localeCompare(b.table)||(a.id??-1)-(b.id??-1)||a.code.localeCompare(b.code)||String(a.detail??'').localeCompare(String(b.detail??'')));
  return {snapshot:normalized,diagnostics,policyVersion:policy.version,sourceTableVersions:Object.fromEntries(Object.keys(SOURCE_TABLES).map(name=>[name,tables[name].version]))};
}

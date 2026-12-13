// TOKEN_ENCRYPTION_KEY encrypts every stored EVE login (pilots.credentials), the journal, sign-in states and mobile codes.
// It is created once and never replaced: a new key leaves all of that unreadable, and every pilot has to connect again.
// On 2026-12-11 a deploy listed the Worker's secrets right after `wrangler deploy`, did not see the key, and made a new one.
// So the deploy asks the list more than once, and creates a key only while D1 holds nothing that an old key encrypted.
export const KEY_NAME='TOKEN_ENCRYPTION_KEY';
export const ENCRYPTED_ROWS_SQL='SELECT (SELECT COUNT(*) FROM pilots) + (SELECT COUNT(*) FROM journal) + (SELECT COUNT(*) FROM oauth_states) + (SELECT COUNT(*) FROM mobile_codes) AS stored';
export const KEY_LIST_ATTEMPTS=4;
// The D1 query API answers a list of statement results; the count is in the first row of the first one.
export function storedRows(answer){
 const n=Number(answer?.[0]?.results?.[0]?.stored);
 return Number.isSafeInteger(n)&&n>=0?n:null;
}
// listSecrets() returns the Worker's secret list; countStored() the number of encrypted rows in D1 (null when unknown);
// wait(ms) pauses between list attempts. Returns 'present', 'create', or throws when a new key would lock data out.
export async function encryptionKeyPlan({listSecrets,countStored,wait}){
 for(let attempt=0;attempt<KEY_LIST_ATTEMPTS;attempt++){
  if(attempt)await wait(5000);
  if((await listSecrets()).some(item=>item.name===KEY_NAME))return 'present';
 }
 const stored=await countStored();
 if(stored===0)return 'create';
 throw new Error(`${KEY_NAME} is not listed on the Worker, but D1 holds ${stored===null?'data':`${stored} rows`} encrypted with a key. A new key would make every stored EVE login unreadable, so none was created. Check the Worker's secrets in Cloudflare and run the deploy again.`);
}

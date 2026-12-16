export const plain=value=>value!==null&&typeof value==='object'&&!Array.isArray(value);
export const token=value=>typeof value==='string'&&/^[A-Za-z0-9][A-Za-z0-9._-]{0,63}$/.test(value);
export const compare=(a,b)=>a<b?-1:a>b?1:0;

const iso=/^\d{4}-\d{2}-\d{2}T([01]\d|2[0-3]):[0-5]\d:[0-5]\d(\.\d{1,3})?(Z|[+-](0\d|1[0-3]):[0-5]\d|[+-]14:00)$/;
export function validators(fail,inputError){
  function integer(value,min,path){
    if(value!=null&&(!Number.isSafeInteger(value)||value<min))fail(inputError,path);
    return value??null;
  }
  function instant(value,path){
    if(value==null)return null;
    if(typeof value!=='string'||!iso.test(value)||!Number.isFinite(Date.parse(value)))fail('invalid_timestamp',path);
    const day=new Date(value.slice(0,10)+'T00:00:00Z');
    if(!Number.isFinite(day.getTime())||day.toISOString().slice(0,10)!==value.slice(0,10))fail('invalid_timestamp',path);
    const utc=new Date(value).toISOString();if(!/^\d{4}-/.test(utc))fail('invalid_timestamp',path);
    return utc;
  }
  return {integer,instant};
}

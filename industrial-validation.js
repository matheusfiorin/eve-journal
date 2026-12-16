export const plain=value=>value!==null&&typeof value==='object'&&!Array.isArray(value);
export const token=value=>typeof value==='string'&&/^[A-Za-z0-9][A-Za-z0-9._-]{0,63}$/.test(value);
export const compare=(a,b)=>a<b?-1:a>b?1:0;

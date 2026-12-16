import {rename,unlink} from 'node:fs/promises';
import {createHash,randomUUID} from 'node:crypto';

export const sha256=bytes=>createHash('sha256').update(bytes).digest('hex');

// Windows readers may hold the destination open. Recheck ownership and freshness on every attempt.
export async function atomicWrite(path,bytes,write,beforeRename){
  const pending=path+'.'+randomUUID()+'.pending';
  try{
    await write(pending,bytes,{flag:'wx',mode:0o600});
    for(let attempt=0;;attempt++){
      if(beforeRename)await beforeRename();
      try{await rename(pending,path);break;}catch(error){
        if(!['EPERM','EACCES','EBUSY'].includes(error.code)||attempt===5)throw error;
        await new Promise(done=>setTimeout(done,10*2**attempt));
      }
    }
  }finally{await unlink(pending).catch(error=>{if(error.code!=='ENOENT')throw error;});}
}

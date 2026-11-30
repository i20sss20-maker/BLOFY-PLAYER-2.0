import {readFileSync,writeFileSync} from 'node:fs';
const path=new URL('./media-worker.ts',import.meta.url);
const source=readFileSync(path,'utf8');
const old='const server=Bun.serve({port:Number(Bun.env.PORT||3000),';
if(source.split(old).length!==2)throw Error('Smart media bind anchor changed');
writeFileSync(path,source.replace(old,"const server=Bun.serve({hostname:'127.0.0.1',port:Number(Bun.env.PORT||3000),"));

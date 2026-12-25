const http=require('http'),{spawn}=require('child_process'),assert=require('assert');
const delay=ms=>new Promise(r=>setTimeout(r,ms));
async function start(mock,env){const port=22000+Math.floor(Math.random()*800);
 const child=spawn('node',['app/src/main/assets/gateway/gateway.js'],{env:{...process.env,OFFTEC_GATEWAY_PORT:String(port),OFFTEC_LOCAL_TOKEN:'tok',OFFTEC_PROVIDER_KEY:'key',OFFTEC_PROVIDER_BASE_URL:`http://127.0.0.1:${mock.address().port}`,...env},stdio:'ignore'});
 await delay(300);
 const call=(body,path='/v1/messages')=>new Promise((resolve,reject)=>{const q=http.request({host:'127.0.0.1',port,path,method:'POST',headers:{authorization:'Bearer tok','content-type':'application/json'}},r=>{let x='';r.on('data',c=>x+=c);r.on('end',()=>resolve({s:r.statusCode,x}))});q.on('error',reject);q.end(typeof body==='string'?body:JSON.stringify(body))});
 return {child,port,call}}
(async()=>{
 // Gemini: SAFETY/vazio viram erro claro; 400 contexto real avanca slim; texto com assinatura persiste.
 let mode='safety',seen=[];
 const gm=http.createServer((q,r)=>{let raw='';q.on('data',c=>raw+=c);q.on('end',()=>{const b=JSON.parse(raw);seen.push(b);
  if(mode==='safety')return r.end(JSON.stringify({promptFeedback:{blockReason:'SAFETY'}}));
  if(mode==='empty')return r.end(JSON.stringify({candidates:[{content:{parts:[]},finishReason:'STOP'}]}));
  if(mode==='context'&&seen.length===1){r.writeHead(400);return r.end(JSON.stringify({error:{message:'The input token count (200000) exceeds the maximum number of tokens allowed (1048576).'}}))}
  r.end(JSON.stringify({candidates:[{content:{parts:[{text:'ok 🚀'}]},finishReason:'STOP'}],usageMetadata:{promptTokenCount:1,candidatesTokenCount:1}}))})});
 await new Promise(r=>gm.listen(0,'127.0.0.1',r));
 let g=await start(gm,{OFFTEC_PROVIDER_TYPE:'gemini',OFFTEC_PROVIDER_MODEL:'gemini-3.1-flash-lite'});
 try{
  let s=await g.call({messages:[{role:'user',content:'x'}]});assert.equal(s.s,400);assert(s.x.includes('bloqueou'));
  mode='empty';let e=await g.call({messages:[{role:'user',content:'x'}]});assert.equal(e.s,502);assert(e.x.includes('vazia'));
  mode='context';seen=[];let c=await g.call({messages:[{role:'user',content:'x'.repeat(5000)}]});assert.equal(c.s,200,c.x);assert.equal(seen.length,2,'contexto 400 deve tentar slim maior');
  // body null em count_tokens nao derruba; abort no meio do body nao derruba.
  let n=await g.call('null','/v1/messages/count_tokens');assert.equal(n.s,400);
  await new Promise(resolve=>{const q=http.request({host:'127.0.0.1',port:g.port,path:'/v1/messages',method:'POST',headers:{authorization:'Bearer tok','content-type':'application/json','content-length':100000}},()=>{});q.on('error',()=>{});q.write('{"messages":');setTimeout(()=>{q.destroy();resolve()},50)});
  await delay(100);mode='ok';let alive=await g.call({messages:[{role:'user',content:'oi'}]});assert.equal(alive.s,200,'gateway vivo apos abort de body');
  // UTF-8 partido entre chunks chega integro ao upstream.
  seen=[];const payload=Buffer.from(JSON.stringify({messages:[{role:'user',content:'foguete 🚀 ação'}]}),'utf8');
  const cut=payload.indexOf(0xf0)+2;
  await new Promise((resolve,reject)=>{const q=http.request({host:'127.0.0.1',port:g.port,path:'/v1/messages',method:'POST',headers:{authorization:'Bearer tok','content-type':'application/json','content-length':payload.length}},r=>{let x='';r.on('data',c=>x+=c);r.on('end',()=>resolve({s:r.statusCode,x}))});q.on('error',reject);q.write(payload.subarray(0,cut));setTimeout(()=>q.end(payload.subarray(cut)),30)});
  assert(JSON.stringify(seen.at(-1)).includes('🚀'),'UTF-8 integro');
 }finally{g.child.kill();gm.close()}
 // OpenAI-compat: 400 model_decommissioned rotaciona; reset de rede tem retry.
 let hits=[],resetOnce=true;
 const om=http.createServer((q,r)=>{let raw='';q.on('data',c=>raw+=c);q.on('end',()=>{const b=JSON.parse(raw);hits.push(b.model);
  if(b.model==='old-model'){r.writeHead(400);return r.end(JSON.stringify({error:{message:'The model old-model has been decommissioned and is no longer supported'}}))}
  if(resetOnce){resetOnce=false;return r.socket.destroy()}
  r.end(JSON.stringify({id:'c',choices:[{message:{content:'ok'},finish_reason:'stop'}],usage:{prompt_tokens:1,completion_tokens:1}}))})});
 await new Promise(r=>om.listen(0,'127.0.0.1',r));
 let o=await start(om,{OFFTEC_PROVIDER_TYPE:'openai',OFFTEC_PROVIDER_MODEL:'old-model',OFFTEC_PROVIDER_MODELS:'old-model,new-model'});
 try{let r=await o.call({messages:[{role:'user',content:'oi'}]});assert.equal(r.s,200,r.x);assert.deepEqual(hits,['old-model','new-model','new-model'])}
 finally{o.child.kill();om.close()}
 console.log('v220 gateway ok: abort/UTF-8/SAFETY/vazio/contexto-slim/400-decommissioned/rede-retry');
})().catch(e=>{console.error(e);process.exitCode=1});

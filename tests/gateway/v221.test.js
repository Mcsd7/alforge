const http=require('http'),{spawn}=require('child_process'),assert=require('assert');
const delay=ms=>new Promise(r=>setTimeout(r,ms));
async function start(mock,env){const port=23000+Math.floor(Math.random()*800);
 const child=spawn('node',['app/src/main/assets/gateway/gateway.js'],{env:{...process.env,OFFTEC_GATEWAY_PORT:String(port),OFFTEC_LOCAL_TOKEN:'tok',OFFTEC_PROVIDER_KEY:'key',OFFTEC_PROVIDER_BASE_URL:`http://127.0.0.1:${mock.address().port}`,...env},stdio:'ignore'});
 await delay(300);
 const call=body=>new Promise((resolve,reject)=>{const q=http.request({host:'127.0.0.1',port,path:'/v1/messages',method:'POST',headers:{authorization:'Bearer tok','content-type':'application/json'}},r=>{let x='';r.on('data',c=>x+=c);r.on('end',()=>resolve({s:r.statusCode,x}))});q.on('error',reject);q.end(JSON.stringify(body))});
 return {child,call}}
const okOpenai=r=>{r.writeHead(200,{'content-type':'application/json'});r.end(JSON.stringify({id:'c',choices:[{message:{content:'ok'},finish_reason:'stop'}],usage:{prompt_tokens:1,completion_tokens:1}}))};
const okGemini=r=>{r.writeHead(200,{'content-type':'application/json'});r.end(JSON.stringify({candidates:[{content:{parts:[{text:'ok'}]},finishReason:'STOP'}],usageMetadata:{promptTokenCount:1,candidatesTokenCount:1}}))};
(async()=>{
 // 1) Backoff nao pulado: m1 429 + m2 bloqueado (unavailable) => espera antes de martelar m1 de novo.
 let hits=[];
 const m1=http.createServer((q,r)=>{let raw='';q.on('data',c=>raw+=c);q.on('end',()=>{const b=JSON.parse(raw);hits.push({model:b.model,at:Date.now()});
  if(b.model==='m2'){r.writeHead(403,{'content-type':'application/json'});return r.end(JSON.stringify({error:{message:'The model m2 is blocked at the organization level'}}))}
  if(hits.filter(h=>h.model==='m1').length<3){r.writeHead(429,{'retry-after':'0','content-type':'application/json'});return r.end(JSON.stringify({error:{message:'rate limited'}}))}
  okOpenai(r)})});
 await new Promise(r=>m1.listen(0,'127.0.0.1',r));
 let g=await start(m1,{OFFTEC_PROVIDER_TYPE:'openai',OFFTEC_PROVIDER_MODEL:'m1',OFFTEC_PROVIDER_MODELS:'m1,m2'});
 try{let res=await g.call({messages:[{role:'user',content:'oi'}]});assert.equal(res.s,200,res.x);
  assert.deepEqual(hits.map(h=>h.model),['m1','m2','m1','m1']);
  assert(hits[2].at-hits[0].at>=900,'backoff entre rodadas deve executar (gap '+(hits[2].at-hits[0].at)+'ms)');
 }finally{g.child.kill();m1.close()}

 // 2) 403 "API key does not have access to model" rotaciona (nao e chave invalida).
 for(const body of [
   JSON.stringify({error:{message:'This API key does not have access to model m1. Contact your admin.'}}),
   JSON.stringify({detail:'x '.repeat(200)+'the model m1 is blocked for this account'}),
   'Forbidden: model m1 blocked at the organization level']){
  let seen=[];
  const mock=http.createServer((q,r)=>{let raw='';q.on('data',c=>raw+=c);q.on('end',()=>{const b=JSON.parse(raw);seen.push(b.model);
   if(b.model==='m1'){r.writeHead(403,{'content-type':'application/json'});return r.end(body)}okOpenai(r)})});
  await new Promise(r=>mock.listen(0,'127.0.0.1',r));
  let gw=await start(mock,{OFFTEC_PROVIDER_TYPE:'openai',OFFTEC_PROVIDER_MODEL:'m1',OFFTEC_PROVIDER_MODELS:'m1,m2'});
  try{let res=await gw.call({messages:[{role:'user',content:'oi'}]});assert.equal(res.s,200,res.x);assert.deepEqual(seen,['m1','m2'])}
  finally{gw.child.kill();mock.close()}
 }
 // Chave realmente invalida continua imediata, sem rotacao.
 let seenKey=[];
 const km=http.createServer((q,r)=>{let raw='';q.on('data',c=>raw+=c);q.on('end',()=>{seenKey.push(JSON.parse(raw).model);r.writeHead(403,{'content-type':'application/json'});r.end(JSON.stringify({error:{message:'API key not valid. Please pass a valid API key.'}}))})});
 await new Promise(r=>km.listen(0,'127.0.0.1',r));
 let kg=await start(km,{OFFTEC_PROVIDER_TYPE:'openai',OFFTEC_PROVIDER_MODEL:'m1',OFFTEC_PROVIDER_MODELS:'m1,m2'});
 try{let res=await kg.call({messages:[{role:'user',content:'oi'}]});assert.equal(res.s,403);assert(res.x.includes('authentication_error'));assert.deepEqual(seenKey,['m1'])}
 finally{kg.child.kill();km.close()}

 // 3) Gemini tooLarge rotaciona p/ proximo modelo (como OpenAI).
 let gseen=[];
 const gm=http.createServer((q,r)=>{let raw='';q.on('data',c=>raw+=c);q.on('end',()=>{const model=decodeURIComponent(q.url.split('/models/')[1].split(':')[0]);gseen.push(model);
  if(model==='gemini-3.1-flash-lite'){r.writeHead(400,{'content-type':'application/json'});return r.end(JSON.stringify({error:{message:'The input token count exceeds the maximum number of tokens allowed'}}))}
  okGemini(r)})});
 await new Promise(r=>gm.listen(0,'127.0.0.1',r));
 let gg=await start(gm,{OFFTEC_PROVIDER_TYPE:'gemini',OFFTEC_PROVIDER_MODEL:'gemini-3.1-flash-lite'});
 try{let res=await gg.call({messages:[{role:'user',content:'oi'}]});assert.equal(res.s,200,res.x);assert.equal(gseen.at(-1),'gemini-3.5-flash-lite')}
 finally{gg.child.kill();gm.close()}

 // 4) Erro inline em stream 200 (OpenAI): 429 rotaciona; chave invalida vira 401 claro, nao "resposta vazia".
 let sseen=[];
 const sm=http.createServer((q,r)=>{let raw='';q.on('data',c=>raw+=c);q.on('end',()=>{const b=JSON.parse(raw);sseen.push(b.model);
  if(b.model==='m1'){r.writeHead(200,{'content-type':'text/event-stream'});return r.end('data: '+JSON.stringify({error:{message:'Rate limit reached for m1',code:429}})+'\n\ndata: [DONE]\n\n')}
  r.writeHead(200,{'content-type':'text/event-stream'});r.end('data: '+JSON.stringify({id:'c',choices:[{delta:{content:'ok'},finish_reason:'stop'}],usage:{prompt_tokens:1,completion_tokens:1}})+'\n\ndata: [DONE]\n\n')})});
 await new Promise(r=>sm.listen(0,'127.0.0.1',r));
 let sg=await start(sm,{OFFTEC_PROVIDER_TYPE:'openai',OFFTEC_PROVIDER_MODEL:'m1',OFFTEC_PROVIDER_MODELS:'m1,m2'});
 try{let res=await sg.call({stream:true,messages:[{role:'user',content:'oi'}]});assert.equal(res.s,200,res.x);assert.deepEqual(sseen,['m1','m2'])}
 finally{sg.child.kill();sm.close()}

 const im=http.createServer((q,r)=>{let raw='';q.on('data',c=>raw+=c);q.on('end',()=>{r.writeHead(200,{'content-type':'text/event-stream'});r.end('data: '+JSON.stringify({error:{message:'Invalid API key provided',code:401}})+'\n\ndata: [DONE]\n\n')})});
 await new Promise(r=>im.listen(0,'127.0.0.1',r));
 let ig=await start(im,{OFFTEC_PROVIDER_TYPE:'openai',OFFTEC_PROVIDER_MODEL:'m1',OFFTEC_PROVIDER_MODELS:'m1'});
 try{let res=await ig.call({stream:true,messages:[{role:'user',content:'oi'}]});assert.equal(res.s,401,res.x);assert(res.x.includes('authentication_error'));assert(!res.x.includes('vazia'))}
 finally{ig.child.kill();im.close()}

 // 5) Erro inline em stream Gemini (RESOURCE_EXHAUSTED) rotaciona.
 let eseen=[];
 const em=http.createServer((q,r)=>{let raw='';q.on('data',c=>raw+=c);q.on('end',()=>{const model=decodeURIComponent(q.url.split('/models/')[1].split(':')[0]);eseen.push(model);
  if(model==='gemini-3.1-flash-lite'){r.writeHead(200,{'content-type':'text/event-stream'});return r.end('data: '+JSON.stringify({error:{code:429,message:'Quota exceeded',status:'RESOURCE_EXHAUSTED'}})+'\n\n')}
  r.writeHead(200,{'content-type':'text/event-stream'});r.end('data: '+JSON.stringify({candidates:[{content:{parts:[{text:'ok'}]},finishReason:'STOP'}],usageMetadata:{promptTokenCount:1,candidatesTokenCount:1}})+'\n\n')})});
 await new Promise(r=>em.listen(0,'127.0.0.1',r));
 let eg=await start(em,{OFFTEC_PROVIDER_TYPE:'gemini',OFFTEC_PROVIDER_MODEL:'gemini-3.1-flash-lite'});
 try{let res=await eg.call({stream:true,messages:[{role:'user',content:'oi'}]});assert.equal(res.s,200,res.x);assert.deepEqual(eseen,['gemini-3.1-flash-lite','gemini-3.5-flash-lite'])}
 finally{eg.child.kill();em.close()}

 console.log('v221 gateway ok: backoff executado, 403 api-key-access rotaciona, detalhe longo/alternativo, Gemini tooLarge rotaciona, erro inline stream mapeado');
})().catch(e=>{console.error(e);process.exitCode=1});

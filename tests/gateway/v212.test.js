const http=require('http'),{spawn}=require('child_process'),assert=require('assert');
async function startGateway(env){let port=19800+Math.floor(Math.random()*150);
 let child=spawn('node',['app/src/main/assets/gateway/gateway.js'],{env:{...process.env,OFFTEC_GATEWAY_PORT:String(port),OFFTEC_LOCAL_TOKEN:'local-test',OFFTEC_PROVIDER_KEY:'provider-secret',...env},stdio:'ignore'});
 await new Promise(r=>setTimeout(r,300));
 let call=body=>new Promise((resolve,reject)=>{let q=http.request({host:'127.0.0.1',port,path:'/v1/messages',method:'POST',headers:{'content-type':'application/json',authorization:'Bearer local-test'}},r=>{let x='';r.on('data',c=>x+=c);r.on('end',()=>resolve({s:r.statusCode,x}))});q.on('error',reject);q.end(JSON.stringify(body))});
 return {child,call}}
(async()=>{
 // Groq: auxiliar usa o principal; 403 bloqueado rotaciona sem passar pelo gpt-oss-20b.
 let seen=[],mode='ok';
 const mock=http.createServer((q,r)=>{let raw='';q.on('data',x=>raw+=x);q.on('end',()=>{let b=JSON.parse(raw||'{}');seen.push(b.model);
  const err=(code,msg)=>{r.writeHead(code,{'content-type':'application/json'});r.end(JSON.stringify({error:{message:msg}}))};
  if(mode==='key')return err(403,'Invalid API key provided');
  if(mode==='blocked120'&&b.model==='openai/gpt-oss-120b')return err(403,'The model `openai/gpt-oss-120b` is blocked at the organization level. Please have the org admin enable this model in the org settings');
  if(mode==='allblocked')return err(403,'The model `'+b.model+'` is blocked at the organization level');
  r.writeHead(200,{'content-type':'application/json'});r.end(JSON.stringify({id:'c1',choices:[{message:{content:'ok'},finish_reason:'stop'}],usage:{prompt_tokens:1,completion_tokens:1}}))})});
 await new Promise(r=>mock.listen(0,'127.0.0.1',r));
 let g=await startGateway({OFFTEC_PROVIDER_TYPE:'openai',OFFTEC_PROVIDER_MODEL:'openai/gpt-oss-120b',OFFTEC_PROVIDER_MODELS:'openai/gpt-oss-120b,llama-3.3-70b-versatile,qwen/qwen3-32b',OFFTEC_PROVIDER_BASE_URL:`http://127.0.0.1:${mock.address().port}`});
 // base sem /openai/v1: gateway usa BASE+'/chat/completions'; mock aceita qualquer path.
 try{
  let aux=await g.call({model:'claude-haiku-4-5',max_tokens:64,messages:[{role:'user',content:'classifique'}]});
  assert.equal(aux.s,200);assert.equal(seen.at(-1),'openai/gpt-oss-120b','auxiliar deve usar o modelo principal');
  mode='blocked120';seen=[];
  let rot=await g.call({model:'claude-sonnet-4-5',messages:[{role:'user',content:'oi'}]});
  assert.equal(rot.s,200,rot.x);assert.deepEqual(seen,['openai/gpt-oss-120b','llama-3.3-70b-versatile']);
  assert(!seen.includes('openai/gpt-oss-20b'),'20b fora da rotacao automatica');
  mode='key';let before=seen.length;
  let key=await g.call({messages:[{role:'user',content:'oi'}]});
  assert.equal(key.s,403);assert(key.x.includes('authentication_error'));assert.equal(seen.length,before+1,'chave invalida nao rotaciona');
  mode='allblocked';
  let all=await g.call({messages:[{role:'user',content:'oi'}]});
  assert.equal(all.s,403,all.x) // 2.2.1: 403 nao induz retry automatico do Claude Code;assert(all.x.includes('bloqueados ou sem acesso'));assert(!all.x.includes('authentication_error'));
  assert(!all.x.includes('provider-secret'));
 }finally{g.child.kill();mock.close()}

 // Gemini: 403 de modelo bloqueado rotaciona para o proximo modelo.
 let gseen=[],gmode='blocked-first';
 const gmock=http.createServer((q,r)=>{let raw='';q.on('data',x=>raw+=x);q.on('end',()=>{let m=decodeURIComponent(q.url.split('/models/')[1].split(':')[0]);gseen.push(m);
  if(gmode==='blocked-first'&&m==='gemini-3.1-flash-lite'){r.writeHead(403,{'content-type':'application/json'});return r.end(JSON.stringify({error:{message:'model gemini-3.1-flash-lite is blocked for this project'}}))}
  r.writeHead(200,{'content-type':'application/json'});r.end(JSON.stringify({candidates:[{content:{parts:[{text:'ok'}]},finishReason:'STOP'}],usageMetadata:{promptTokenCount:1,candidatesTokenCount:1}}))})});
 await new Promise(r=>gmock.listen(0,'127.0.0.1',r));
 let gg=await startGateway({OFFTEC_PROVIDER_TYPE:'gemini',OFFTEC_PROVIDER_MODEL:'gemini-3.1-flash-lite',OFFTEC_PROVIDER_BASE_URL:`http://127.0.0.1:${gmock.address().port}`});
 try{
  let r=await gg.call({model:'claude-haiku-4-5',messages:[{role:'user',content:'oi'}]});
  assert.equal(r.s,200,r.x);assert.deepEqual(gseen,['gemini-3.1-flash-lite','gemini-3.5-flash-lite']);
 }finally{gg.child.kill();gmock.close()}
 console.log('v212 gateway ok: aux=principal, 403 blocked rotaciona (Groq sem 20b, Gemini), chave invalida imediata');
})().catch(e=>{console.error(e);process.exitCode=1});

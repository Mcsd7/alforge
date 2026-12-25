const http=require('http'),{spawn}=require('child_process'),assert=require('assert');
let portSeq=19800+Math.floor(Math.random()*150);
function startGateway(env){let port=portSeq++;let child=spawn('node',['app/src/main/assets/gateway/gateway.js'],{env:{...process.env,OFFTEC_GATEWAY_PORT:String(port),OFFTEC_LOCAL_TOKEN:'t',...env},stdio:'ignore'});
 const call=(body,raw)=>new Promise((ok,no)=>{let q=http.request({host:'127.0.0.1',port,path:'/v1/messages',method:'POST',headers:{authorization:'Bearer t','content-type':'application/json'}},r=>{let s='';r.on('data',c=>s+=c);r.on('end',()=>ok({status:r.statusCode,headers:r.headers,body:s}))});q.on('error',no);q.end(raw!==undefined?raw:JSON.stringify(body))});
 return {child,call,ready:new Promise(r=>setTimeout(r,220))}}
function mock(handler){let seen=[];const srv=http.createServer((q,r)=>{let raw='';q.on('data',c=>raw+=c);q.on('end',()=>{let b;try{b=JSON.parse(raw)}catch{b={}}seen.push({url:q.url,raw,b});handler(b,r,seen.length)})});return {srv,seen,listen:()=>new Promise(r=>srv.listen(0,'127.0.0.1',r))}}
const okChat=(r,msg,finish='stop')=>{r.writeHead(200,{'content-type':'application/json'});r.end(JSON.stringify({id:'x',choices:[{message:msg,finish_reason:finish}]}))};
const big={system:'rules '+'x'.repeat(6000),tools:[{name:'Write',description:'d'.repeat(2000),input_schema:{type:'object',properties:{content:{type:'string',description:'y'.repeat(2000)}},required:['content']}}],messages:[{role:'user',content:'oi'}],max_tokens:128000};
(async()=>{
 // 1) tooLarge no nivel maximo: sem repetir level 4, tenta outro modelo
 {let m=mock((b,r)=>{r.writeHead(413);r.end('{"error":"request too large"}')});await m.listen();
  let g=startGateway({OFFTEC_PROVIDER_TYPE:'openai',OFFTEC_PROVIDER_KEY:'k',OFFTEC_PROVIDER_MODEL:'m1',OFFTEC_PROVIDER_MODELS:'m1,m2',OFFTEC_PROVIDER_BASE_URL:`http://127.0.0.1:${m.srv.address().port}`,OFFTEC_TOKEN_BUDGET:'300'});await g.ready;
  let res=await g.call(big);assert.equal(m.seen.length,2,'uma tentativa por modelo, sem repetir nivel 4: '+m.seen.length);
  assert(res.body.includes('limite do provedor gratuito'));g.child.kill();m.srv.close()}
 // 2) 429 durante retry slim nao fura rotacao
 {let n=0;let m=mock((b,r)=>{n++;if(b.model==='m1'&&n===1){r.writeHead(413);return r.end('{"error":"request too large"}')}if(b.model==='m1'){r.writeHead(429,{'retry-after':'0.01'});return r.end('{}')}okChat(r,{content:'rotacionou'})});await m.listen();
  let g=startGateway({OFFTEC_PROVIDER_TYPE:'openai',OFFTEC_PROVIDER_KEY:'k',OFFTEC_PROVIDER_MODEL:'m1',OFFTEC_PROVIDER_MODELS:'m1,m2',OFFTEC_PROVIDER_BASE_URL:`http://127.0.0.1:${m.srv.address().port}`,OFFTEC_TOKEN_BUDGET:'100000'});await g.ready;
  let res=await g.call(big);assert.equal(res.status,200);assert(res.body.includes('rotacionou'));assert.equal(m.seen.length,3);g.child.kill();m.srv.close()}
 // 3+4) piso de output e tool truncada: retry com cap maior; persistente vira erro claro
 {let mode='once';let m=mock((b,r)=>{if(mode==='once'&&b.max_tokens<3000||mode==='always')return okChat(r,{tool_calls:[{id:'c1',function:{name:'Write',arguments:'{"content":"'+'z'.repeat(500)}}]},'length');
   okChat(r,{tool_calls:[{function:{name:'Write',arguments:'{"content":"ok"}'}}]},'tool_calls')});await m.listen();
  let g=startGateway({OFFTEC_PROVIDER_TYPE:'openai',OFFTEC_PROVIDER_KEY:'k',OFFTEC_PROVIDER_MODEL:'m1',OFFTEC_PROVIDER_BASE_URL:`http://127.0.0.1:${m.srv.address().port}`});await g.ready;
  let res=await g.call(big);assert.equal(res.status,200);let parsed=JSON.parse(res.body);let tool=parsed.content.find(x=>x.type==='tool_use');
  assert(tool&&tool.input.content==='ok','input nao pode vir vazio');assert(tool.id&&tool.id.startsWith('toolu_'),'fallback de ID');
  assert(m.seen[0].b.max_tokens>=1536,'piso de output: '+m.seen[0].b.max_tokens);assert(m.seen[1].b.max_tokens>m.seen[0].b.max_tokens,'retry com cap maior');
  mode='always';res=await g.call(big);assert(res.status>=400&&res.body.includes('truncada'));g.child.kill();m.srv.close()}
 // 5) slim nivel 4 Gemini: historico comeca em user, tool_result array truncado, imagem placeholder, lastUser com teto
 {let m=mock((b,r)=>{r.writeHead(200,{'content-type':'application/json'});r.end(JSON.stringify({candidates:[{content:{parts:[{text:'ok'}]},finishReason:'STOP'}]}))});await m.listen();
  let g=startGateway({OFFTEC_PROVIDER_TYPE:'gemini',OFFTEC_PROVIDER_KEY:'k',OFFTEC_PROVIDER_MODEL:'gemini-3.1-flash-lite',OFFTEC_PROVIDER_BASE_URL:`http://127.0.0.1:${m.srv.address().port}`,OFFTEC_TOKEN_BUDGET:'800'});await g.ready;
  let msgs=[];for(let i=0;i<5;i++){msgs.push({role:'user',content:'pergunta '+i+' '+'a'.repeat(300)});msgs.push({role:'assistant',content:[{type:'tool_use',id:'t'+i,name:'Bash',input:{command:'ls'}}]});msgs.push({role:'user',content:[{type:'tool_result',tool_use_id:'t'+i,content:[{type:'text',text:'r'.repeat(5000)},{type:'image',source:{type:'base64',data:'AAAA'}}]}]})}
  msgs.push({role:'user',content:'ultima '+'u'.repeat(20000)});
  let res=await g.call({system:'s'.repeat(8000),messages:msgs,max_tokens:128000});assert.equal(res.status,200,res.body);
  let contents=m.seen.at(-1).b.contents;assert.equal(contents[0].role,'user','historico nao comeca em model');
  assert(!contents[0].parts.some(p=>p.functionResponse),'sem tool_result orfao no inicio');
  let all=JSON.stringify(m.seen.at(-1).b);assert(!all.includes('AAAA'),'imagem virou placeholder');
  assert(contents.at(-1).parts[0].text.length<=4100,'lastUser com teto: '+contents.at(-1).parts[0].text.length);
  g.child.kill();m.srv.close()}
 // 6) JSON invalido 400; assistant so-thinking omitido
 {let m=mock((b,r)=>okChat(r,{content:'oi'}));await m.listen();
  let g=startGateway({OFFTEC_PROVIDER_TYPE:'openai',OFFTEC_PROVIDER_KEY:'k',OFFTEC_PROVIDER_MODEL:'m1',OFFTEC_PROVIDER_BASE_URL:`http://127.0.0.1:${m.srv.address().port}`});await g.ready;
  assert.equal((await g.call(null,'{quebrado')).status,400);
  await g.call({messages:[{role:'user',content:'a'},{role:'assistant',content:[{type:'thinking',thinking:'hmm'}]},{role:'user',content:'b'}]});
  assert(!m.seen.at(-1).b.messages.some(x=>x.role==='assistant'&&x.content===null&&!x.tool_calls),'sem assistant null');
  g.child.kill();m.srv.close()}
 // 7) 503 com content-type json
 {let g=startGateway({OFFTEC_PROVIDER_TYPE:'openai',OFFTEC_PROVIDER_KEY:'',OFFTEC_PROVIDER_MODEL:'m1'});await g.ready;
  let res=await g.call({messages:[{role:'user',content:'oi'}]});assert.equal(res.status,503);assert((res.headers['content-type']||'').includes('application/json'));g.child.kill()}
 // 8) todos 404 sem backoff
 {let m=mock((b,r)=>{r.writeHead(404);r.end('{}')});await m.listen();
  let g=startGateway({OFFTEC_PROVIDER_TYPE:'openai',OFFTEC_PROVIDER_KEY:'k',OFFTEC_PROVIDER_MODEL:'m1',OFFTEC_PROVIDER_MODELS:'m1,m2',OFFTEC_PROVIDER_BASE_URL:`http://127.0.0.1:${m.srv.address().port}`});await g.ready;
  let t0=Date.now(),res=await g.call({messages:[{role:'user',content:'oi'}]});assert.equal(res.status,404);assert(Date.now()-t0<2500,'sem backoff em 404 total: '+(Date.now()-t0));g.child.kill();m.srv.close()}
 console.log('v205: tooLarge sem repetir nivel, rotacao apos 429 no slim, piso output, tool truncada, historico Gemini, menores');
process.exit(0)})().catch(e=>{console.error(e);process.exit(1)});

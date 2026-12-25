const http=require('http'),{spawn}=require('child_process'),assert=require('assert');
const FREE='qwen/qwen4-35b-a3b-uncensored',PAID='inferway/qwen3.8-27b-uncensored';
async function startGateway(env){let port=19960+Math.floor(Math.random()*30);
 let child=spawn('node',['app/src/main/assets/gateway/gateway.js'],{env:{...process.env,OFFTEC_GATEWAY_PORT:String(port),OFFTEC_LOCAL_TOKEN:'local-test',OFFTEC_PROVIDER_KEY:'inferway_live_test',OFFTEC_PROVIDER_ID:'inferway',OFFTEC_PROVIDER_TYPE:'openai',...env},stdio:'ignore'});
 await new Promise(r=>setTimeout(r,300));
 let call=body=>new Promise((resolve,reject)=>{let q=http.request({host:'127.0.0.1',port,path:'/v1/messages',method:'POST',headers:{'content-type':'application/json',authorization:'Bearer local-test'}},r=>{let x='';r.on('data',c=>x+=c);r.on('end',()=>resolve({s:r.statusCode,x}))});q.on('error',reject);q.end(JSON.stringify(body))});
 return {child,call}}
(async()=>{
 let seen=[],mode='ok',auth='';
 const mock=http.createServer((q,r)=>{let raw='';q.on('data',x=>raw+=x);q.on('end',()=>{let b=JSON.parse(raw||'{}');seen.push(b.model);auth=q.headers.authorization||'';
  const err=(code,msg)=>{r.writeHead(code,{'content-type':'application/json'});r.end(JSON.stringify({error:{message:msg}}))};
  if(mode==='402')return err(402,'Insufficient balance');
  if(mode==='429free'&&b.model===FREE)return err(429,'Daily free quota exceeded');
  if(mode==='401')return err(401,'Invalid API key');
  if(b.stream){r.writeHead(200,{'content-type':'text/event-stream'});
   if(mode==='tool'){r.end('data: '+JSON.stringify({id:'c1',model:b.model,choices:[{delta:{tool_calls:[{index:0,id:'call_1',function:{name:'Write',arguments:'{"file_path":"/root/workspace/qwen.txt","content":"oi"}'}}]},finish_reason:'tool_calls'}],usage:{prompt_tokens:5,completion_tokens:3}})+'\n\ndata: [DONE]\n\n');return}
   r.end('data: '+JSON.stringify({id:'c1',model:b.model,choices:[{delta:{content:'ola do qwen'},finish_reason:'stop'}],usage:{prompt_tokens:5,completion_tokens:3}})+'\n\ndata: [DONE]\n\n');return}
  r.writeHead(200,{'content-type':'application/json'});r.end(JSON.stringify({id:'c1',model:b.model,choices:[{message:{content:'ola do qwen'},finish_reason:'stop'}],usage:{prompt_tokens:5,completion_tokens:3}}))})});
 await new Promise(r=>mock.listen(0,'127.0.0.1',r));
 const base=`http://127.0.0.1:${mock.address().port}/v1`;
 // Modelo gratis escolhido: streaming ok, tools ok, 429/402 nunca caem no pago.
 let g=await startGateway({OFFTEC_PROVIDER_MODEL:FREE,OFFTEC_PROVIDER_BASE_URL:base});
 try{
  let ok=await g.call({model:'claude-sonnet-4-5',stream:true,messages:[{role:'user',content:'oi'}]});
  assert.equal(ok.s,200,ok.x);assert(ok.x.includes('ola do qwen'));assert.equal(seen.at(-1),FREE);
  assert.equal(auth,'Bearer inferway_live_test');
  mode='tool';seen=[];
  let tool=await g.call({stream:true,messages:[{role:'user',content:'cria arquivo'}],tools:[{name:'Write',description:'w',input_schema:{type:'object',properties:{file_path:{type:'string'},content:{type:'string'}},required:['file_path','content']}}]});
  assert.equal(tool.s,200,tool.x);assert(tool.x.includes('tool_use')&&tool.x.includes('qwen.txt'),tool.x);
  mode='429free';seen=[];
  let quota=await g.call({messages:[{role:'user',content:'oi'}]});
  assert(!seen.includes(PAID),'429 no gratis nunca rotaciona para o pago: '+seen);
  assert(quota.x.includes('429')||quota.x.includes('Limite'),quota.x);
  mode='402';seen=[];
  let saldo=await g.call({messages:[{role:'user',content:'oi'}]});
  assert.equal(saldo.s,402,saldo.x);assert(saldo.x.includes('Sem saldo ou cota'),saldo.x);
  assert(!seen.includes(PAID),'402 nunca rotaciona para o pago');
  mode='401';seen=[];
  let key=await g.call({messages:[{role:'user',content:'oi'}]});
  assert.equal(key.s,401,key.x);assert(key.x.includes('authentication_error'));
 }finally{g.child.kill()}
 // Modelo pago escolhido explicitamente: usa o pago e, em 429, pode cair para o gratis.
 mode='ok';seen=[];
 let g2=await startGateway({OFFTEC_PROVIDER_MODEL:PAID,OFFTEC_PROVIDER_BASE_URL:base});
 try{
  let ok=await g2.call({messages:[{role:'user',content:'oi'}]});
  assert.equal(ok.s,200,ok.x);assert.equal(seen.at(-1),PAID);
 }finally{g2.child.kill();mock.close()}
 console.log('v240 gateway ok: Inferway streaming/tools, 402 saldo claro, rotacao nunca cai no pago, pago explicito funciona');
})().catch(e=>{console.error(e);process.exitCode=1});

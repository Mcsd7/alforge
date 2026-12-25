const http=require('http'),{spawn}=require('child_process'),assert=require('assert');
(async()=>{let seen=[],mode='ok';
const mock=http.createServer((q,r)=>{let raw='';q.on('data',x=>raw+=x);q.on('end',()=>{seen.push(JSON.parse(raw||'{}'));
 if(mode==='403'){r.writeHead(403,{'content-type':'application/json'});return r.end(JSON.stringify({error:{message:'model not enabled for this key'}}))}
 r.writeHead(200,{'content-type':'application/json'});r.end(JSON.stringify({id:'c1',choices:[{message:{content:'ok'},finish_reason:'stop'}],usage:{prompt_tokens:1,completion_tokens:1}}))})});
await new Promise(r=>mock.listen(0,'127.0.0.1',r));
let port=19400+Math.floor(Math.random()*400);
let child=spawn('node',['app/src/main/assets/gateway/gateway.js'],{env:{...process.env,OFFTEC_GATEWAY_PORT:String(port),OFFTEC_LOCAL_TOKEN:'local-test',OFFTEC_PROVIDER_TYPE:'openai',OFFTEC_PROVIDER_KEY:'provider-secret',OFFTEC_PROVIDER_MODEL:'openai/gpt-oss-120b',OFFTEC_PROVIDER_BASE_URL:`http://127.0.0.1:${mock.address().port}`},stdio:'ignore'});
await new Promise(r=>setTimeout(r,250));
let call=body=>new Promise((resolve,reject)=>{let q=http.request({host:'127.0.0.1',port,path:'/v1/messages',method:'POST',headers:{'content-type':'application/json',authorization:'Bearer local-test'}},r=>{let x='';r.on('data',c=>x+=c);r.on('end',()=>resolve({s:r.statusCode,x}))});q.on('error',reject);q.end(JSON.stringify(body))});
try{
 // Chamada auxiliar/classificadora: modelo haiku do Claude vira modelo do provedor.
 let aux=await call({model:'claude-haiku-4-5',max_tokens:64,messages:[{role:'user',content:'classifique: apt-get install'}]});
 assert.equal(aux.s,200);assert.equal(seen.at(-1).model,'openai/gpt-oss-120b');
 // 403 de modelo nao habilitado: rotaciona; sem outro modelo, erro final em portugues sem culpar a chave.
 mode='403';let e=await call({model:'claude-haiku-4-5',messages:[{role:'user',content:'x'}]});
 assert.equal(e.s,403);assert(e.x.includes('bloqueados ou sem acesso'));
 assert(!e.x.includes('provider-secret'));assert(!e.x.includes('authentication_error'));
 console.log('v210 gateway ok: aux model mapped, blocked-model 403 handled');
}finally{child.kill();mock.close()}})().catch(e=>{console.error(e);process.exitCode=1});

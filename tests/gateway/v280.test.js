'use strict';
// Auditoria 2026-12-25 C1/A1/A2/M1: config por stdin (chave fora de
// arquivo/env/argv), porta efemera + handshake HMAC, env sem ALLOW_ENV
// falha fechado, teto de tentativas, Host estranho recusado.
const assert=require('assert'),http=require('http'),crypto=require('crypto');
const {spawn}=require('child_process');
const delay=ms=>new Promise(r=>setTimeout(r,ms));
function mock(){const seen=[];const srv=http.createServer((q,r)=>{let raw='';q.on('data',x=>raw+=x);q.on('end',()=>{seen.push(raw);r.writeHead(429,{'retry-after':'0.01','content-type':'application/json'});r.end('{}')})});return{srv,seen,listen:()=>new Promise(r=>srv.listen(0,'127.0.0.1',r))}}
function call(port,token,host){return new Promise((resolve,reject)=>{const q=http.request({host:'127.0.0.1',port,path:'/v1/messages',method:'POST',headers:{authorization:'Bearer '+token,'content-type':'application/json',...(host?{host}:{})}},r=>{let s='';r.on('data',x=>s+=x);r.on('end',()=>resolve({s:r.statusCode,x:s}))});q.on('error',reject);q.end(JSON.stringify({messages:[{role:'user',content:'oi'}]}))})}
(async()=>{
 const m=mock();await m.listen();
 const nonce='nonce-teste-123',token='token-local-secreto';
 const child=spawn('node',['app/src/main/assets/gateway/gateway.js'],{
  env:{PATH:process.env.PATH,OFFTEC_GATEWAY_STDIN:'1'},stdio:['pipe','pipe','pipe']});
 let err='';child.stderr.on('data',d=>err+=d);
 const handshake=new Promise((resolve,reject)=>{
  let buf='';const t=setTimeout(()=>reject(Error('sem handshake: '+err)),5000);
  child.stdout.on('data',d=>{buf+=d;const i=buf.indexOf('\n');if(i>=0){clearTimeout(t);resolve(JSON.parse(buf.slice(0,i)))}});
  child.on('exit',c=>reject(Error('gateway saiu '+c+': '+err)))});
 // provider2 = custom: loopback permitido (oficial recusado, ver v281)
 child.stdin.write(JSON.stringify({port:0,nonce,token,type:'openai',provider:'provider2',
  key:'chave-secreta-teste',model:'m1',models:'m1,m2,m3',
  base:'http://127.0.0.1:'+m.srv.address().port,maxAttempts:3})+'\n');
 const hs=await handshake;
 assert.equal(hs.alforgeGateway,1);
 assert(hs.port>0&&hs.port!==18765,'porta efemera');
 const proof=crypto.createHmac('sha256',token).update(nonce).digest('hex');
 assert.equal(hs.proof,proof,'handshake HMAC confere');
 // chave/token fora de environ e cmdline do processo
 const environ=require('fs').readFileSync('/proc/'+child.pid+'/environ','utf8');
 const cmdline=require('fs').readFileSync('/proc/'+child.pid+'/cmdline','utf8');
 assert(!environ.includes('chave-secreta-teste')&&!environ.includes(token));
 assert(!cmdline.includes('chave-secreta-teste')&&!cmdline.includes(token));
 // Host estranho recusado; token errado 401
 assert.equal((await call(hs.port,token,'evil.example.com')).s,403);
 assert.equal((await call(hs.port,'errado')).s,401);
 // Teto de tentativas: upstream sempre 429, maxAttempts=3
 const before=m.seen.length;
 const res=await call(hs.port,token);
 assert(res.s===429,'esperava 429, veio '+res.s+' '+res.x);
 assert(m.seen.length-before<=3,'geracoes acima do teto: '+(m.seen.length-before));
 // EOF no stdin (host morreu) encerra o gateway com a chave
 const exited=new Promise(r=>child.on('exit',r));
 child.stdin.end();
 const code=await Promise.race([exited,delay(4000).then(()=>'timeout')]);
 assert.notEqual(code,'timeout','gateway orfao nao saiu no EOF');
 m.srv.close();

 // Env sem ALLOW_ENV: segredo por env e ignorado (falha fechado 503)
 const port2=23000+Math.floor(Math.random()*2000);
 const child2=spawn('node',['app/src/main/assets/gateway/gateway.js'],{
  env:{PATH:process.env.PATH,OFFTEC_GATEWAY_PORT:String(port2),OFFTEC_LOCAL_TOKEN:'t',
   OFFTEC_PROVIDER_TYPE:'openai',OFFTEC_PROVIDER_KEY:'k',OFFTEC_PROVIDER_MODEL:'m1',
   OFFTEC_PROVIDER_BASE_URL:'http://127.0.0.1:9'},stdio:'ignore'});
 await delay(400);
 // porta nem abre (PORT=0 sem nonce) ou responde 503: nunca aceita a chave do env
 let fechado=false;
 try{const r=await call(port2,'t');fechado=r.s===503}catch{fechado=true}
 assert(fechado,'env sem ALLOW_ENV nao pode funcionar');
 child2.kill();
 console.log('v280: stdin+handshake HMAC+porta efemera, segredo fora de environ/cmdline, Host/token, teto tentativas, EOF encerra, env fechado');
 process.exit(0);
})().catch(e=>{console.error(e);process.exit(1)});

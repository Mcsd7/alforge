'use strict';
// Revisao AI Studio 2.8.0: provedor OFICIAL com base loopback e recusado
// (sem bypass localhost) e a chave nunca sai; protocolo fora de http/https
// tambem recusado. Caminho de producao: config por stdin, sem ALLOW_ENV.
const assert=require('assert'),http=require('http');
const {spawn}=require('child_process');
const delay=ms=>new Promise(r=>setTimeout(r,ms));
function run(config){
 return new Promise(resolve=>{
  const child=spawn('node',['app/src/main/assets/gateway/gateway.js'],{
   env:{PATH:process.env.PATH,OFFTEC_GATEWAY_STDIN:'1'},stdio:['pipe','pipe','pipe']});
  let err='';child.stderr.on('data',d=>err+=d);
  const t=setTimeout(()=>{child.kill();resolve({code:'timeout',err})},4000);
  child.on('exit',code=>{clearTimeout(t);resolve({code,err})});
  child.stdin.write(JSON.stringify(config)+'\n');
 });
}
(async()=>{
 const seen=[];
 const mock=http.createServer((q,r)=>{let raw='';q.on('data',x=>raw+=x);
  q.on('end',()=>{seen.push({auth:q.headers.authorization||'',raw});r.end('{}')})});
 await new Promise(r=>mock.listen(0,'127.0.0.1',r));
 const base='http://127.0.0.1:'+mock.address().port+'/v1';
 for(const provider of ['groq','gemini','nvidia','inferway']){
  const r=await run({port:0,nonce:'n',token:'t',type:provider==='gemini'?'gemini':'openai',
   provider,key:'chave-que-nao-pode-sair',model:'m1',base});
  assert.notEqual(r.code,0,provider+' loopback devia recusar: '+r.err);
  assert.notEqual(r.code,'timeout',provider+' loopback nao pode subir');
  assert(r.err.includes('host oficial'),provider+': '+r.err);
 }
 assert.equal(seen.length,0,'chave/pedido vazou p/ loopback: '+JSON.stringify(seen));
 // Protocolo fora da whitelist (custom inclusive)
 const ftp=await run({port:0,nonce:'n',token:'t',type:'openai',provider:'provider2',
  key:'k',model:'m1',base:'ftp://127.0.0.1:21/v1'});
 assert.notEqual(ftp.code,0);assert.notEqual(ftp.code,'timeout');
 assert(ftp.err.includes('protocolo'),ftp.err);
 mock.close();
 console.log('v281: oficial+loopback recusado sem vazar chave, protocolo whitelist');
 process.exit(0);
})().catch(e=>{console.error(e);process.exit(1)});

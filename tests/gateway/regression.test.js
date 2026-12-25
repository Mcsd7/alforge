const http=require('http'),{spawn}=require('child_process'),assert=require('assert');
// Mock Gemini: SSE with empty data + [DONE], thought part in output; captures requests.
(async()=>{
 let seen=[];
 const mock=http.createServer((q,r)=>{let b='';q.on('data',c=>b+=c);q.on('end',()=>{seen.push(JSON.parse(b));
  if(q.url.includes('streamGenerateContent')){r.writeHead(200,{'content-type':'text/event-stream'});
   r.end('data: {"candidates":[{"content":{"parts":[{"text":"pensando","thought":true},{"text":"resposta"}]},"finishReason":"STOP"}],"usageMetadata":{"promptTokenCount":3,"candidatesTokenCount":2}}\n\ndata: \n\ndata: [DONE]\n\n');return}
  r.writeHead(200,{'content-type':'application/json'});
  r.end(JSON.stringify({candidates:[{content:{parts:[{text:'segredo interno',thought:true},{text:'ok'}],role:'model'},finishReason:'STOP'}],usageMetadata:{promptTokenCount:5,candidatesTokenCount:2}}))})});
 await new Promise(r=>mock.listen(0,'127.0.0.1',r));
 const port=19600+Math.floor(Math.random()*300);
 const child=spawn('node',['app/src/main/assets/gateway/gateway.js'],{env:{...process.env,OFFTEC_GATEWAY_PORT:String(port),OFFTEC_LOCAL_TOKEN:'tok',OFFTEC_PROVIDER_TYPE:'gemini',OFFTEC_PROVIDER_KEY:'k',OFFTEC_PROVIDER_MODEL:'m',OFFTEC_PROVIDER_BASE_URL:`http://127.0.0.1:${mock.address().port}`},stdio:'ignore'});
 const call=body=>new Promise((resolve,reject)=>{const q=http.request({host:'127.0.0.1',port,path:'/v1/messages',method:'POST',headers:{'content-type':'application/json',authorization:'Bearer tok'}},r=>{let x='';r.on('data',c=>x+=c);r.on('end',()=>resolve({s:r.statusCode,x}))});q.on('error',reject);q.end(JSON.stringify(body))});
 try{
  await new Promise(r=>setTimeout(r,250));
  // SSE tolerates empty data/[DONE]; thought filtered from output
  let st=await call({stream:true,messages:[{role:'user',content:'oi'}]});
  assert.equal(st.s,200);assert(st.x.includes('resposta'));assert(!st.x.includes('pensando'));
  // Parallel tools: two tool_results + text in one user turn stay one Gemini turn
  let par=await call({messages:[{role:'assistant',content:[{type:'tool_use',id:'t1',name:'a',input:{}},{type:'tool_use',id:'t2',name:'b',input:{}}]},{role:'user',content:[{type:'tool_result',tool_use_id:'t1',content:'r1'},{type:'tool_result',tool_use_id:'t2',content:'r2'},{type:'text',text:'system-reminder'}]}]});
  assert.equal(par.s,200);assert(!par.x.includes('segredo interno'));
  let last=seen.at(-1).contents.at(-1);
  assert.equal(last.role,'user');
  assert.equal(last.parts.filter(p=>p.functionResponse).length,2);
  assert(last.parts.some(p=>p.text==='system-reminder'));
  console.log('regression ok: SSE [DONE]/vazia, thought filtrado, tools paralelas+texto mesmo turno');
 }finally{child.kill();mock.close()}
 // Remote http base URL with key must be blocked at startup
 const bad=spawn('node',['app/src/main/assets/gateway/gateway.js'],{env:{...process.env,OFFTEC_GATEWAY_PORT:'19999',OFFTEC_LOCAL_TOKEN:'tok',OFFTEC_PROVIDER_TYPE:'openai',OFFTEC_PROVIDER_KEY:'k',OFFTEC_PROVIDER_MODEL:'m',OFFTEC_PROVIDER_BASE_URL:'http://example.com/v1'},stdio:'ignore'});
 const code=await new Promise(r=>bad.on('exit',r));
 assert.notEqual(code,0);
 console.log('regression ok: base URL http remota bloqueada');
})().catch(e=>{console.error(e);process.exitCode=1});

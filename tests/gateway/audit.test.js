const http=require('http'),{spawn}=require('child_process'),assert=require('assert');
// Fixture no tamanho real capturado do Claude Code 2.1.357 (~50KB: system 7,4k, tools 31k, messages 10k)
function fixture(){const tools=Array.from({length:12},(_,i)=>({name:i===11?'Write':'Tool'+i,description:'descricao longa da ferramenta '.repeat(50),cache_control:{type:'ephemeral'},input_schema:{type:'object',properties:{file_path:{type:'string',description:'caminho '.repeat(40)},content:{type:'string',description:'conteudo '.repeat(40)}},required:['file_path']}}));
 return {model:'claude-opus-5-6',max_tokens:128000,stream:false,thinking:{type:'adaptive',display:'omitted'},context_management:{edits:[]},output_config:{effort:'high'},metadata:{user_id:'x'},
 system:[{type:'text',text:'regras do agente '.repeat(430),cache_control:{type:'ephemeral'}}],tools,
 messages:[{role:'user',content:[{type:'text',text:'<system-reminder>'+('contexto '.repeat(1000))+'</system-reminder>'},{type:'text',text:'oi responda funcionando'}]}]}}
async function runProvider(kind,port){
 let seen=[],step=0;
 const mock=http.createServer((q,r)=>{let raw='';q.on('data',c=>raw+=c);q.on('end',()=>{seen.push({raw,b:JSON.parse(raw||'{}')});
  if(raw.length>24000){r.writeHead(413,{'content-type':'application/json'});return r.end(JSON.stringify({error:{message:'Request too large: tokens per minute exceeded'}}))}
  r.writeHead(200,{'content-type':'application/json'});
  if(kind==='gemini'){const hasResult=JSON.stringify(seen.at(-1).b).includes('functionResponse');
   if(hasResult){assert(JSON.stringify(seen.at(-1).b).includes('audit-sig'),'thought_signature preservada');
    return r.end(JSON.stringify({candidates:[{content:{role:'model',parts:[{text:'feito'}]},finishReason:'STOP'}],usageMetadata:{promptTokenCount:9,candidatesTokenCount:2}}))}
   return r.end(JSON.stringify({candidates:[{content:{role:'model',parts:[{functionCall:{name:'Write',args:{file_path:'/root/workspace/a.txt',content:'ok'}},thoughtSignature:'audit-sig'}]},finishReason:'STOP'}],usageMetadata:{promptTokenCount:9,candidatesTokenCount:2}}))}
  const hasTool=seen.at(-1).b.messages?.some(m=>m.role==='tool');
  r.end(JSON.stringify({id:'a1',choices:[{message:hasTool?{content:'feito'}:{tool_calls:[{id:'c1',type:'function',function:{name:'Write',arguments:'{"file_path":"/root/workspace/a.txt","content":"ok"}'}}]},finish_reason:hasTool?'stop':'tool_calls'}],usage:{prompt_tokens:9,completion_tokens:2}}))})});
 await new Promise(r=>mock.listen(0,'127.0.0.1',r));
 const env={...process.env,OFFTEC_GATEWAY_PORT:String(port),OFFTEC_LOCAL_TOKEN:'t',OFFTEC_PROVIDER_KEY:'k',
  OFFTEC_PROVIDER_TYPE:kind==='gemini'?'gemini':'openai',OFFTEC_PROVIDER_MODEL:kind==='groq'?'openai/gpt-oss-120b':kind==='nvidia'?'meta/llama-3.3-70b-instruct':'gemini-3.1-flash-lite',
  OFFTEC_PROVIDER_BASE_URL:`http://127.0.0.1:${mock.address().port}`,OFFTEC_TOKEN_BUDGET:'6000'};
 const child=spawn('node',['app/src/main/assets/gateway/gateway.js'],{env,stdio:'ignore'});
 await new Promise(r=>setTimeout(r,250));
 const call=(path,body)=>new Promise((ok,no)=>{let q=http.request({host:'127.0.0.1',port,path,method:'POST',headers:{authorization:'Bearer t','content-type':'application/json'}},r=>{let s='';r.on('data',c=>s+=c);r.on('end',()=>ok({status:r.statusCode,body:JSON.parse(s)}))});q.on('error',no);q.end(JSON.stringify(body))});
 try{
  const fx=fixture();assert(JSON.stringify(fx).length>45000,'fixture tamanho real');
  const ct=await call('/v1/messages/count_tokens',fx);assert(ct.body.input_tokens>10000,'count_tokens inclui system+tools: '+ct.body.input_tokens);
  const first=await call('/v1/messages',fx);assert.equal(first.status,200,kind+' primeiro turno '+JSON.stringify(first.body));
  const up=seen.at(-1);assert(up.raw.length<=24000,kind+' enxuto <=24KB, foi '+up.raw.length);
  for(const bad of ['cache_control','context_management','output_config','"thinking"','128000'])assert(!up.raw.includes(bad),kind+' sem vazar '+bad);
  if(kind!=='gemini')assert(up.b.max_tokens>=1536&&up.b.max_tokens<=2048,'max_tokens piso/teto: '+up.b.max_tokens);
  const tool=first.body.content.find(b=>b.type==='tool_use');assert(tool&&tool.name==='Write',kind+' tool_use');
  const second=await call('/v1/messages',{...fx,messages:[...fx.messages,{role:'assistant',content:[tool]},{role:'user',content:[{type:'tool_result',tool_use_id:tool.id,content:'arquivo criado'}]}]});
  assert.equal(second.status,200,kind+' segundo turno');
  assert.equal(second.body.content[0].text,'feito');
  console.log(`audit ${kind}: fixture ~50KB -> upstream ${up.raw.length}B, ferramenta ok, sem campos Anthropic`);
 }finally{child.kill();mock.close()}
}
(async()=>{await runProvider('groq',19811);await runProvider('nvidia',19812);await runProvider('gemini',19813);
 console.log('audit real-size ok: Groq/NVIDIA/Gemini enxutam e executam ferramenta')})().catch(e=>{console.error(e);process.exitCode=1});

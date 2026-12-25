const http=require('http'),{spawn}=require('child_process'),assert=require('assert');
(async()=>{
 let calls=0,mode='empty',seenToolChoice=null;
 const mock=http.createServer((q,r)=>{let b='';q.on('data',x=>b+=x);q.on('end',()=>{calls++;let j=JSON.parse(b);seenToolChoice=j.tool_choice;
  r.writeHead(200,{'content-type':'application/json'});
  if(mode==='empty'&&j.model==='m1')return r.end(JSON.stringify({choices:[{message:{content:null},finish_reason:'stop'}]}));
  if(mode==='leak')return r.end(JSON.stringify({error:{message:'Incorrect API key provided: SECRETKEY123',code:400}}));
  r.end(JSON.stringify({choices:[{message:{content:'ok-'+j.model},finish_reason:'stop'}],usage:{prompt_tokens:1,completion_tokens:1}}))})});
 await new Promise(r=>mock.listen(0,'127.0.0.1',r));
 const mp=mock.address().port,port=19000+Math.floor(Math.random()*800);
 const child=spawn('node',['app/src/main/assets/gateway/gateway.js'],{cwd:process.cwd(),env:{...process.env,OFFTEC_GATEWAY_PORT:String(port),OFFTEC_LOCAL_TOKEN:'tok264',OFFTEC_PROVIDER_TYPE:'openai',OFFTEC_PROVIDER_KEY:'SECRETKEY123',OFFTEC_PROVIDER_MODEL:'m1',OFFTEC_PROVIDER_MODELS:'m1,m2',OFFTEC_PROVIDER_BASE_URL:`http://127.0.0.1:${mp}/v1`},stdio:['ignore','pipe','pipe']});
 const call=body=>new Promise((resolve,reject)=>{let q=http.request({host:'127.0.0.1',port,path:'/v1/messages',method:'POST',headers:{'content-type':'application/json',authorization:'Bearer tok264'}},r=>{let x='';r.on('data',c=>x+=c);r.on('end',()=>resolve({s:r.statusCode,x}))});q.on('error',reject);q.end(JSON.stringify(body))});
 try{
  for(let i=0;i<50;i++){try{let r=await call({messages:[{role:'user',content:'hi'}],tool_choice:{type:'none'},tools:[{name:'t',input_schema:{type:'object'}}]});if(r.s===200){assert(r.x.includes('ok-m2'),'vazio no m1 rotaciona p/ m2: '+r.x);break}await new Promise(r=>setTimeout(r,100))}catch{await new Promise(r=>setTimeout(r,100))}}
  assert.equal(seenToolChoice,'none','tool_choice none encaminhado');
  mode='leak';let leak=await call({messages:[{role:'user',content:'hi'}]});
  assert(!leak.x.includes('SECRETKEY123'),'chave redigida do detalhe: '+leak.x);
  console.log('v264 gateway ok: vazio rotaciona, tool_choice none, chave redigida');
 }finally{child.kill();mock.close()}
})().catch(e=>{console.error(e);process.exitCode=1});

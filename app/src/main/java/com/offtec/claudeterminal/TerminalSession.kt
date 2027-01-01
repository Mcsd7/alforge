package com.offtec.claudeterminal

import android.content.Context
import android.util.Base64
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import java.util.ArrayDeque
import com.offtec.claudeterminal.core.OutputHistory
import com.offtec.claudeterminal.core.ProviderCore
import com.offtec.claudeterminal.core.PermissionModes
import com.offtec.claudeterminal.core.ConfinedFs
import com.offtec.claudeterminal.core.MaintenanceLock
import com.offtec.claudeterminal.core.Utf8StreamDecoder
import com.offtec.claudeterminal.core.Utf8Chunks
import com.offtec.claudeterminal.core.AgentKind

class TerminalSession(context: Context, emit: (String)->Unit, val manual:Boolean=false) {
    private val ctx=context.applicationContext
    @Volatile private var output: (String)->Unit = emit; @Volatile var onExit:(()->Unit)?=null
    /** Epoca da sessao: start e stop incrementam; callbacks/flush/escrita de
     *  epoca morta nunca vazam p/ sessao nova (revisao AI Studio 2.8.2). */
    private val generation=java.util.concurrent.atomic.AtomicInteger(0)
    private val writeQueue=java.util.concurrent.LinkedBlockingQueue<Pair<Int,ByteArray>>()
    private val writerGen=java.util.concurrent.atomic.AtomicInteger(0)
    @Volatile private var writerStarted=false; @Volatile private var readerGen=-1
    @Volatile private var fd = -1
    @Volatile private var gateway:Process?=null
    @Volatile private var pid = -1
    private val alive = AtomicBoolean(false)
    @Volatile private var readerThread:Thread?=null
    private val starting = AtomicBoolean(false)
    /** "nova" ate o 1o start: status nao pisca ENCERRADA e write() bufferiza. */
    @Volatile var state:String="nova"; private set
    private val pendingInput=StringBuilder()
    /** Mensagem do host no mesmo canal Base64 da saida do PTY (texto puro quebrava o atob e sumia). */
    fun emitText(msg:String){output(Base64.encodeToString(msg.toByteArray(Charsets.UTF_8),Base64.NO_WRAP))}
    private val history=OutputHistory(if((ctx.getSystemService(Context.ACTIVITY_SERVICE) as? android.app.ActivityManager)?.isLowRamDevice==true)128*1024 else 512*1024)
    private val tail=StringBuilder()
    /** Lock unico saida: history.append + coalesce + replay sob o mesmo
     *  synchronized(coalesce) — replay nunca duplica chunk ainda nao flushado
     *  nem perde chunk que chega durante o snapshot (revisao AI Studio 2.11.0). */
    private val coalesce=StringBuilder(); private var lastFlush=0L; private var flushScheduled=false; private var coalesceGen=-1
    private fun flushLocked(gen:Int){if(gen!=generation.get()||coalesceGen!=gen){if(coalesceGen==gen)coalesce.setLength(0);return};if(coalesce.isNotEmpty()){output(Base64.encodeToString(coalesce.toString().toByteArray(Charsets.UTF_8),Base64.NO_WRAP));coalesce.setLength(0);lastFlush=System.currentTimeMillis()}}
    private fun scheduleFlush(gen:Int){synchronized(coalesce){if(flushScheduled)return;flushScheduled=true};runCatching{flushExecutor.schedule({synchronized(coalesce){flushScheduled=false;flushLocked(gen)}},30,java.util.concurrent.TimeUnit.MILLISECONDS)}}
    companion object { /** Flush compartilhado agente+Manual: 1 thread p/ sempre, sem vazar por sessao. */ val flushExecutor=java.util.concurrent.Executors.newSingleThreadScheduledExecutor{r->Thread(r,"offtec-flush").apply{isDaemon=true}}; @Volatile var current: TerminalSession? = null; @Volatile var manualSession: TerminalSession? = null; @Volatile var rows:Int=24; @Volatile var cols:Int=80; init { System.loadLibrary("pty") }; fun rememberSize(rows:Int,cols:Int){if(rows>=8&&cols>=20){TerminalSession.rows=rows.coerceAtMost(100);TerminalSession.cols=cols.coerceAtMost(240)}} }
    private external fun nativeStart(argv:Array<String>, env:Array<String>, cwd:String, rows:Int, cols:Int):Long
    private external fun nativeRead(fd:Int, buffer:ByteArray):Int
    private external fun nativeWrite(fd:Int, data:ByteArray):Int
    private external fun nativeResize(fd:Int, rows:Int, cols:Int)
    private external fun nativeClose(fd:Int)
    private external fun nativeKill(pid:Int, sig:Int)
    private external fun nativeAlive(pid:Int):Boolean

    /**
     * C1+A1: gateway lancado pelo HOST (proot direto, sem shell): config com
     * chave/token vai por pipe stdin (nunca arquivo/env/argv acessivel ao
     * guest), porta efemera, prontidao so com handshake HMAC(token,nonce)
     * no stdout. Falha fechado: sem prova, claude nao inicia.
     */
    private fun launchGateway(base:File,root:File,work:String,envList:MutableList<String>,config:org.json.JSONObject,token:String,nonce:String,gen:Int):Int{
        // Nova instancia nunca convive com gateway anterior (chave em RAM).
        stopGateway(gen)
        try{
        ProotRuntime.installGateway(ctx,root)
        val pb=ProcessBuilder(*ProotRuntime.argvDirect(ctx,base,root,work,false,"/usr/local/bin/node","/usr/local/lib/offtec-gateway/gateway.js"))
            .directory(ctx.filesDir)
        val env=pb.environment();env.clear()
        for(e in ProotRuntime.env(ctx,base))env[e.substringBefore("=")]=e.substringAfter("=")
        env["OFFTEC_GATEWAY_STDIN"]="1"
        val proc=pb.start();gateway=proc
        val errTail=StringBuilder()
        Thread{runCatching{proc.errorStream.bufferedReader().useLines{lines->lines.forEach{synchronized(errTail){errTail.append(it).append('\n');if(errTail.length>2000)errTail.delete(0,errTail.length-2000)}}}}}.apply{isDaemon=true;name="offtec-gateway-err";start()}
        proc.outputStream.write((config.toString()+"\n").toByteArray(Charsets.UTF_8));proc.outputStream.flush()
        // Sentinela no finally: EOF/morte do gateway acorda o handshake na
        // hora (sem deadlock de 20s) e o erro sai com o errTail.
        val eof="\u0000EOF"
        val queue=java.util.concurrent.LinkedBlockingQueue<String>()
        Thread{try{queue.offer(proc.inputStream.bufferedReader().readLine()?:eof)}catch(_:Throwable){queue.offer(eof)}}.apply{isDaemon=true;name="offtec-gateway-handshake";start()}
        val line=queue.poll(20,java.util.concurrent.TimeUnit.SECONDS)
            ?:error("Gateway nao respondeu ao handshake. "+synchronized(errTail){errTail.toString()}.take(300))
        if(line==eof){Thread.sleep(150);error("Gateway encerrou antes do handshake. "+synchronized(errTail){errTail.toString()}.take(300))}
        val hs=org.json.JSONObject(line)
        val port=hs.optInt("port",0);val proof=hs.optString("proof","")
        val mac=javax.crypto.Mac.getInstance("HmacSHA256")
        mac.init(javax.crypto.spec.SecretKeySpec(token.toByteArray(Charsets.UTF_8),"HmacSHA256"))
        val expected=mac.doFinal(nonce.toByteArray(Charsets.UTF_8)).joinToString(""){"%02x".format(it)}
        check(hs.optInt("alforgeGateway",0)==1&&port in 1..65535&&
            java.security.MessageDigest.isEqual(proof.toByteArray(Charsets.UTF_8),expected.toByteArray(Charsets.UTF_8)))
            {"Gateway nao comprovou identidade (handshake invalido); sessao recusada."}
        // Drena stdout restante p/ nunca bloquear o gateway.
        Thread{runCatching{proc.inputStream.bufferedReader().useLines{}}}.apply{isDaemon=true;name="offtec-gateway-out";start()}
        return port
        }catch(e:Throwable){
            // Todo caminho de falha mata o gateway: orfao com chave/token em
            // RAM e inaceitavel (revisao AI Studio 2.8.0).
            stopGateway(gen);throw e
        }
    }
    /** forGen: geracao antiga nao mata gateway nem apaga gateway.env da nova. */
    private fun stopGateway(forGen:Int){
        if(forGen!=generation.get())return
        val g=gateway;gateway=null
        if(g!=null){runCatching{g.outputStream.close()};runCatching{g.destroy()}}
        val root=File(ctx.filesDir,"rootfs")
        if(!manual&&root.isDirectory) ConfinedFs.delete(root,"/root/.alforge/gateway.env")
    }
    fun start() { if(starting.get())return; if (alive.get() && running()) return
        val released=MaintenanceLock.forceReleaseStale(Long.MAX_VALUE)
        if(released!=null)emitText("\r\n[ALFORGE] Manutencao travada liberada automaticamente ($released; thread encerrada).\r\n")
        val holder=MaintenanceLock.holder()
        if(holder!=null){state="manutencao";emitText("\r\n[ALFORGE] Manutencao em execucao ($holder). O terminal abre sozinho quando terminar.\r\n");return}
        if(!starting.compareAndSet(false,true))return
        try{startInner()}finally{starting.set(false)} }
    // Sem @Synchronized no start inteiro: stop() durante o handshake do
    // gateway nao pode travar a UI; ele incrementa generation e o start
    // aborta no proximo checkpoint (gen != generation).
    private fun startupHint(message:String?):String{val m=message.orEmpty();return when{m.contains("handshake",true)||m.contains("gateway",true)->"O assistente nao conseguiu iniciar. Confira a rede e a chave em Chaves de API, depois tente novamente.";m.contains("setup.done",true)->"O ambiente precisa de reparo. Abra Setup e toque em Instalar / continuar.";else->"O terminal nao conseguiu iniciar. Feche outras sessoes e tente novamente."}}
    private fun startInner() { if (alive.get() && running()) return
        val gen=generation.incrementAndGet()
        state="iniciando"
        synchronized(this){val oldFd=fd;val oldPid=pid;fd=-1;pid=-1;if(oldPid>0)runCatching{nativeKill(oldPid,15)};if(oldFd>=0)closeAfterReader(oldFd,oldPid)}
        stopGateway(gen);if(!manual)runCatching{ConfinedFs.delete(File(ctx.filesDir,"rootfs"),"/root/.alforge/gateway.env")};alive.set(false);readerGen=-1;if(manual)manualSession=this else current=this;synchronized(tail){tail.setLength(0)};writeQueue.clear()
        if(history.byteSize()>0){val separator="\r\n[ALFORGE] ─── Nova sessao: processo reiniciado; historico anterior preservado (botao Historico) ───\r\n";synchronized(coalesce){history.append(separator);emitText(separator)}}
        try{startLocked(gen)}catch(e:Throwable){stopGateway(gen);if(gen==generation.get()){state="encerrada";emitText("\r\n[ALFORGE] ${startupHint(e.message)}\r\n")}}}
    private fun startLocked(gen:Int) {
        val base=ProotRuntime.unpack(ctx)
        val root=File(ctx.filesDir,"rootfs"); val ready=File(ctx.filesDir,"setup.done")
        val baseEnv=ProotRuntime.env(ctx,base)
        val configured=root.isDirectory&&(ready.exists()||com.offtec.claudeterminal.core.GuestFs.functional(root))
        val requested=ctx.getSharedPreferences("app",Context.MODE_PRIVATE).getString("workdir","/root/workspace") ?: "/root/workspace";val work=if(requested.startsWith("/")&&requested.none{it.isISOControl()}&&!requested.split("/").contains(".."))requested else "/root/workspace"
        if(configured){runCatching{com.offtec.claudeterminal.core.GuestFs.repairStructure(root)};ProotRuntime.prepareWritable(ctx,root,work)}
        val prefs=ctx.getSharedPreferences("app",Context.MODE_PRIVATE)
        val agentKind=AgentKind.valid(prefs.getString("agent_kind","claude"))
        // Auto-reparo na abertura/Nova sessao: setup.done sozinho nao prova
        // o binario; placeholder sem nativo morria com "native binary not
        // found" e Nova sessao repetia o erro (A07 28/12).
        if(!manual&&configured&&agentKind=="claude"&&!com.offtec.claudeterminal.core.GuestFs.claudeValid(root)){
            emitText("\r\n[ALFORGE] Reparando Claude Code...\r\n")
            val repaired=try{SetupManager(ctx,{msg->emitText(msg.replace("\n","\r\n"))},{name,n,total->if(total>0)emitText("\r[ALFORGE] $name ${n/1_000_000}/${total/1_000_000} MB")}).repairClaude()}catch(e:Throwable){emitText("\r\n[ALFORGE] Reparo do Claude Code falhou: ${e.message}. Confira a internet e toque em Nova sessao.\r\n");false}
            if(gen!=generation.get())return
            if(!repaired){state="encerrada";return}
            emitText("\r\n[ALFORGE] Claude Code reparado. Abrindo...\r\n")
        }
        val vault=ProviderVault(ctx)
        val pp=ctx.getSharedPreferences("providers",Context.MODE_PRIVATE)
        val selected=pp.getString("active_provider","").orEmpty()
        val providerId=ProviderCore.resolve(selected,vault.get(selected).isNotBlank())
        val gemini=providerId=="gemini"
        val providerKey=if(providerId.isNotBlank())vault.get(providerId) else ""
        val envList=baseEnv.toMutableList();val permissionMode=PermissionModes.valid(prefs.getString("permission_mode","bypassPermissions"));envList.add("ALFORGE_PERMISSION_MODE=$permissionMode")
        if(!manual&&configured&&agentKind=="claude") { envList.add("CLAUDE_CODE_DISABLE_ALTERNATE_SCREEN=1");envList.add("CLAUDE_CODE_NO_FLICKER=0") }
        val permArgs=PermissionModes.claudeArgs(permissionMode);var command=if(manual)"exec /bin/zsh -i 2>/dev/null || exec /bin/bash -i" else "exec /usr/local/bin/claude $permArgs"
        if(!manual&&configured&&agentKind=="codex") {
            envList.add("CODEX_HOME=/root/.codex")
            command=if(File(root,"usr/local/lib/codex/bin/codex").length()>1_000_000) AgentKind.codexCommand(prefs.getString("permission_mode","bypassPermissions")) else "echo 'Toque na pilula Codex para instalar o Codex.'; exec /bin/bash -i"
        }
        if(!manual&&configured&&providerKey.isNotBlank()) {
            val token=ByteArray(32).also{java.security.SecureRandom().nextBytes(it)}.joinToString(""){"%02x".format(it)}
            val model=pp.getString("$providerId.model","")?.trim().orEmpty().ifBlank{if(gemini)"gemini-3.1-flash-lite" else ""}
            val defaultBase=ProviderCore.presetBase(providerId)
            val providerBase=defaultBase
            val type=if(gemini)"gemini" else "openai"
            if(model.isBlank()||providerBase.isBlank()) {
                if(agentKind=="codex") emitText("\r\n[ALFORGE] Aviso: provedor sem modelo/URL base; Codex vai abrir sem gateway.\r\n") else
                command="echo 'Provedor sem modelo ou URL base. Abra Chaves de API, preencha modelo/URL, salve e toque Usar ativo.'; exec /bin/bash -i"
            } else {
            // Residuo de versoes antigas (config/pid no guest): apagar confinado.
            ConfinedFs.delete(root,"/root/.offtec-gateway.json");ConfinedFs.delete(root,"/root/.offtec-gateway.pid")
            val nonce=ByteArray(24).also{java.security.SecureRandom().nextBytes(it)}.joinToString(""){"%02x".format(it)}
            val config=org.json.JSONObject().put("key",providerKey).put("token",token).put("nonce",nonce)
                .put("model",model).put("type",type).put("provider",providerId).put("base",providerBase)
                .put("port",0).put("signatureFile","/root/.offtec-signatures.json")
            val port=try{launchGateway(base,root,work,envList,config,token,nonce,gen)}catch(e:Throwable){
                if(agentKind!="codex") throw e
                emitText("\r\n[ALFORGE] Aviso: gateway indisponivel para o provedor; Codex vai abrir sem API. ${e.message}\r\n")
                0
            }
            if(gen!=generation.get()){stopGateway(gen);return}
            if(port>0){
                val gatewayEnv="export ANTHROPIC_BASE_URL='http://127.0.0.1:$port'\nexport ANTHROPIC_AUTH_TOKEN='$token'\n"
                runCatching{check(ConfinedFs.writeTextAtomic(root,"/root/.alforge/gateway.env",gatewayEnv));val f=com.offtec.claudeterminal.core.GuestFs.guestFile(root,"/root/.alforge/gateway.env")?:error("gateway.env ausente");android.system.Os.chmod(f.absolutePath,0x180)}.onFailure{emitText("\r\n[ALFORGE] Aviso: nao foi possivel gravar gateway.env; ponte pro Claude pode falhar.\r\n")}
                envList.add("IS_SANDBOX=1");envList.add("ANTHROPIC_BASE_URL=http://127.0.0.1:$port");envList.add("ANTHROPIC_AUTH_TOKEN=$token")
            }
            if(agentKind=="claude") command="exec /usr/local/bin/claude $permArgs"
            }
        } else if(!manual&&configured&&agentKind=="claude") {
            command="echo 'Nenhuma chave de provedor configurada. Abra Chaves de API e cole uma chave gratuita Gemini ou compativel.'; exec /bin/bash -i"
        }
        val env=envList.toTypedArray()
        val argv=if(configured) ProotRuntime.argv(ctx,base,root,work,command,false) else arrayOf("/system/bin/sh","-i")
        val pair=try{nativeStart(argv,env,if(configured)File(root,work.trimStart('/')).absolutePath else ctx.filesDir.absolutePath,TerminalSession.rows.coerceIn(8,100),TerminalSession.cols.coerceIn(20,240))}catch(e:Throwable){stopGateway(gen);if(gen==generation.get()){state="encerrada";emitText("\r\n[ALFORGE] O terminal nao conseguiu iniciar. Feche outras sessoes e tente novamente.\r\n")};return}
        val newFd=pair.toInt();val newPid=(pair ushr 32).toInt()
        // stop() durante o nativeStart: nao ressuscita sessao morta.
        val stale=synchronized(this){if(gen!=generation.get())true else{fd=newFd;pid=newPid;false}}
        if(stale){if(newPid>0)runCatching{nativeKill(newPid,15)};if(newFd>=0)runCatching{nativeClose(newFd)};stopGateway(gen);return}
        if(fd<0||pid<=0){synchronized(this){if(fd>=0)runCatching{nativeClose(fd)};fd=-1;pid=-1};stopGateway(gen);state="encerrada";emitText("\r\n[ALFORGE] O terminal nao conseguiu iniciar. Feche outras sessoes e tente novamente.\r\n");return}
        state="pronta"
        synchronized(pendingInput){if(pendingInput.isNotEmpty()){val p=pendingInput.toString();pendingInput.setLength(0);write(p)}}
        if(!configured&&fd>=0) write("echo '[ALFORGE] Ambiente nao instalado: abra a aba Setup e toque Instalar.'\n")
    }
    private fun closeAfterReader(oldFd:Int,oldPid:Int=-1){val reader=readerThread;if(reader==null||reader===Thread.currentThread()||!reader.isAlive)runCatching{nativeClose(oldFd)}else Thread{runCatching{reader.join(3000)};if(reader.isAlive&&oldPid>0)runCatching{nativeKill(oldPid,9)};runCatching{nativeClose(oldFd)}}.apply{isDaemon=true;name="offtec-pty-close";start()}}
    fun setOutput(listener:(String)->Unit){output=listener}
    fun clearCallbacks(){output={};onExit=null}
    fun replayHistory(beforeReplay:(()->Unit)?=null){val gen=generation.get();synchronized(coalesce){if(gen!=generation.get())return;beforeReplay?.invoke();if(gen!=generation.get())return;coalesce.setLength(0);val saved=history.snapshot();if(saved.isNotEmpty()){val bytes=saved.toByteArray(Charsets.UTF_8);var at=0;while(at<bytes.size&&gen==generation.get()){val end=Utf8Chunks.chunkEnd(bytes,at,12*1024);output(Base64.encodeToString(bytes,at,end-at,Base64.NO_WRAP));at=end}}}}
    fun historyText():String=com.offtec.claudeterminal.core.SetupDownloads.stripAnsi(history.snapshot())
    fun attachReadThread(replay:Boolean=true,beforeReplay:(()->Unit)?=null) { if(fd<0)return;val gen=generation.get();synchronized(this){if(alive.get()&&readerGen==gen)return;alive.set(true);readerGen=gen}
        if(replay)replayHistory(beforeReplay)
        // Flush so emite se a epoca continua viva (flushLocked/scheduleFlush
        // de sessao, sob synchronized(coalesce)); deadline 30ms: saida sem
        // \n (prompt, progresso) nunca fica retida.
        Thread { val readFd=fd;val b=ByteArray(8192);val decoder=Utf8StreamDecoder()
        while(alive.get()&&gen==generation.get()){val n=nativeRead(readFd,b);if(n<=0)break;if(gen!=generation.get())break;val raw=decoder.decode(b,n);if(raw.isEmpty())continue;synchronized(tail){tail.append(raw);if(tail.length>4096)tail.delete(0,tail.length-4096)}
        synchronized(coalesce){if(gen==generation.get()){history.append(raw);if(coalesceGen!=gen){coalesce.setLength(0);coalesceGen=gen};coalesce.append(raw);if(coalesce.length>16384||System.currentTimeMillis()-lastFlush>16||raw.endsWith("\n")||raw.contains("\u276f"))flushLocked(gen) else scheduleFlush(gen)}}}
        if(gen==generation.get()){synchronized(coalesce){flushLocked(gen)};alive.set(false);state="encerrada";val ended="\r\n[ALFORGE] Sessao encerrada; historico preservado. Toque em Nova sessao para recomecar.\r\n";synchronized(coalesce){history.append(ended);emitText(ended)};stopGateway(gen);runCatching{TerminalService.stopIfIdle(ctx)};onExit?.invoke()} }.apply{name=if(manual)"offtec-pty-manual" else "offtec-pty-reader";isDaemon=true;readerThread=this;start()} }
    fun write(text:String) {
        if(fd<0){
            // nova/iniciando/manutencao: bufferiza (nunca descarta digitacao);
            // encerrada: descarta p/ nao vazar p/ proxima sessao.
            if(state=="nova"||state=="iniciando"||state=="manutencao"){
                synchronized(pendingInput){ if(pendingInput.length<8192)pendingInput.append(text) }
            }
            return
        }
        synchronized(this){
            if(fd<0){if(state=="nova"||state=="iniciando"||state=="manutencao")synchronized(pendingInput){if(pendingInput.length<8192)pendingInput.append(text)};return}
            if(writeQueue.size>512)return
            writeQueue.offer(generation.get() to text.toByteArray(Charsets.UTF_8))
            if(!writerStarted){
                writerStarted=true
                val wgen=writerGen.incrementAndGet()
                Thread{
                    while(wgen==writerGen.get()){
                        val item=writeQueue.poll(500,java.util.concurrent.TimeUnit.MILLISECONDS)?:continue
                        if(item.second.isEmpty())break
                        if(item.first!=generation.get())continue
                        val f=fd; if(f>=0)runCatching{nativeWrite(f,item.second)}
                    }
                    synchronized(this@TerminalSession){if(wgen==writerGen.get())writerStarted=false}
                }.apply{name="offtec-pty-writer";isDaemon=true;start()}
            }
        }
    }
    fun resize(rows:Int,cols:Int) { val oldR=TerminalSession.rows;val oldC=TerminalSession.cols;rememberSize(rows,cols);if(fd>=0&&(oldR!=TerminalSession.rows||oldC!=TerminalSession.cols)) nativeResize(fd,TerminalSession.rows,TerminalSession.cols) }
    fun stop() {
        val announce=state!="encerrada"||fd>=0;generation.incrementAndGet();writerGen.incrementAndGet();state="encerrada";alive.set(false);val stopGen=generation.get();stopGateway(stopGen)
        if(announce){val ended="\r\n[ALFORGE] Sessao encerrada; historico preservado. Toque em Nova sessao para recomecar.\r\n";synchronized(coalesce){history.append(ended);emitText(ended)}}
        synchronized(pendingInput){pendingInput.setLength(0)}
        val oldFd:Int;val oldPid:Int
        synchronized(this){writerStarted=false;writeQueue.clear();writeQueue.offer(-1 to ByteArray(0));oldFd=fd;oldPid=pid;fd=-1;pid=-1}
        if(oldPid>0)runCatching{nativeKill(oldPid,15)};if(oldFd>=0)closeAfterReader(oldFd,oldPid)
        runCatching{TerminalService.stopIfIdle(ctx)}
    }
    fun running()=fd>=0 && pid>0 && nativeAlive(pid)
    fun outputTail():String=synchronized(tail){tail.toString()}
}

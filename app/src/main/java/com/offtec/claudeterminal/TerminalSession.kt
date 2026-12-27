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
    private val starting = AtomicBoolean(false)
    /** "nova" ate o 1o start: status nao pisca ENCERRADA e write() bufferiza. */
    @Volatile var state:String="nova"; private set
    private val pendingInput=StringBuilder()
    /** Mensagem do host no mesmo canal Base64 da saida do PTY (texto puro quebrava o atob e sumia). */
    fun emitText(msg:String){output(Base64.encodeToString(msg.toByteArray(Charsets.UTF_8),Base64.NO_WRAP))}
    private val history=OutputHistory()
    private val tail=StringBuilder()
    companion object { @Volatile var current: TerminalSession? = null; @Volatile var manualSession: TerminalSession? = null; @Volatile var rows:Int=24; @Volatile var cols:Int=80; init { System.loadLibrary("pty") }; fun rememberSize(rows:Int,cols:Int){if(rows>=8&&cols>=20){TerminalSession.rows=rows.coerceAtMost(100);TerminalSession.cols=cols.coerceAtMost(240)}} }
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
    private fun launchGateway(base:File,root:File,work:String,envList:MutableList<String>,config:org.json.JSONObject,token:String,nonce:String):Int{
        // Nova instancia nunca convive com gateway anterior (chave em RAM).
        stopGateway()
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
            stopGateway();throw e
        }
    }
    private fun stopGateway(){
        val g=gateway;gateway=null
        if(g!=null){runCatching{g.outputStream.close()};runCatching{g.destroy()}}
    }
    fun start() { if(starting.get())return; if (alive.get() && running()) return
        val holder=MaintenanceLock.holder()
        if(holder!=null){state="manutencao";emitText("\r\n[ALFORGE] Manutencao em execucao ($holder). O terminal abre sozinho quando terminar.\r\n");return}
        if(!starting.compareAndSet(false,true))return
        try{startInner()}finally{starting.set(false)} }
    // Sem @Synchronized no start inteiro: stop() durante o handshake do
    // gateway nao pode travar a UI; ele incrementa generation e o start
    // aborta no proximo checkpoint (gen != generation).
    private fun startInner() { if (alive.get() && running()) return
        val gen=generation.incrementAndGet()
        state="iniciando"
        synchronized(this){val oldFd=fd;val oldPid=pid;fd=-1;pid=-1;if(oldPid>0)runCatching{nativeKill(oldPid,15)};if(oldFd>=0)runCatching{nativeClose(oldFd)}}
        stopGateway();alive.set(false);readerGen=-1;if(manual)manualSession=this else current=this;synchronized(tail){tail.setLength(0)};history.clear();writeQueue.clear()
        try{startLocked(gen)}catch(e:Throwable){stopGateway();if(gen==generation.get()){state="encerrada";emitText("\r\n[ALFORGE] Falha ao iniciar sessao: ${e.message}\r\n")}}}
    private fun startLocked(gen:Int) {
        val base=ProotRuntime.unpack(ctx)
        val root=File(ctx.filesDir,"rootfs"); val ready=File(ctx.filesDir,"setup.done")
        val baseEnv=ProotRuntime.env(ctx,base)
        val configured=root.isDirectory&&(ready.exists()||com.offtec.claudeterminal.core.GuestFs.functional(root))
        val requested=ctx.getSharedPreferences("app",Context.MODE_PRIVATE).getString("workdir","/root/workspace") ?: "/root/workspace";val work=if(requested.startsWith("/")&&requested.none{it.isISOControl()}&&!requested.split("/").contains(".."))requested else "/root/workspace"
        if(configured){runCatching{com.offtec.claudeterminal.core.GuestFs.repairStructure(root)};ProotRuntime.prepareWritable(ctx,root,work)}
        val prefs=ctx.getSharedPreferences("app",Context.MODE_PRIVATE)
        val vault=ProviderVault(ctx)
        val pp=ctx.getSharedPreferences("providers",Context.MODE_PRIVATE)
        val selected=pp.getString("active_provider","").orEmpty()
        val candidates=listOf(selected,"gemini","groq","nvidia","inferway","provider1","provider2","provider0").filter{it.isNotBlank()}.distinct()
        val active=candidates.firstOrNull{vault.get(it).isNotBlank()}
        val providerId=active?:""
        val gemini=providerId=="provider1"||providerId=="gemini"
        val providerKey=if(providerId.isNotBlank())vault.get(providerId) else ""
        val envList=baseEnv.toMutableList()
        val permArgs=PermissionModes.claudeArgs(prefs.getString("permission_mode","bypassPermissions"));var command=if(manual)"exec /bin/zsh -i 2>/dev/null || exec /bin/bash -i" else "exec /usr/local/bin/claude $permArgs"
        if(!manual&&configured&&providerKey.isNotBlank()) {
            val token=ByteArray(32).also{java.security.SecureRandom().nextBytes(it)}.joinToString(""){"%02x".format(it)}
            val model=pp.getString("$providerId.model","")?.trim().orEmpty().ifBlank{if(gemini)"gemini-3.1-flash-lite" else ""}
            val defaultBase=ProviderCore.presetBase(providerId).ifBlank{if(gemini)"https://generativelanguage.googleapis.com/v1beta" else if(providerId=="provider0")"https://api.openai.com/v1" else ""}
            val providerBase=pp.getString("$providerId.base",defaultBase)?.trim().orEmpty().ifBlank{defaultBase}
            val type=if(gemini)"gemini" else "openai"
            if(model.isBlank()||providerBase.isBlank()) {
                command="echo 'Provedor sem modelo ou URL base. Abra API Providers, preencha modelo/URL, salve e toque Usar ativo.'; exec /bin/bash -i"
            } else {
            // Residuo de versoes antigas (config/pid no guest): apagar confinado.
            ConfinedFs.delete(root,"/root/.offtec-gateway.json");ConfinedFs.delete(root,"/root/.offtec-gateway.pid")
            val nonce=ByteArray(24).also{java.security.SecureRandom().nextBytes(it)}.joinToString(""){"%02x".format(it)}
            val config=org.json.JSONObject().put("key",providerKey).put("token",token).put("nonce",nonce)
                .put("model",model).put("type",type).put("provider",providerId).put("base",providerBase)
                .put("port",0).put("signatureFile","/root/.offtec-signatures.json")
            val port=launchGateway(base,root,work,envList,config,token,nonce)
            if(gen!=generation.get()){stopGateway();return}
            envList.add("IS_SANDBOX=1")
            envList.add("ANTHROPIC_BASE_URL=http://127.0.0.1:$port");envList.add("ANTHROPIC_AUTH_TOKEN=$token")
            command="exec /usr/local/bin/claude $permArgs"
            }
        } else if(!manual&&configured) {
            command="echo 'Nenhuma chave de provedor configurada. Abra API Providers e cole uma chave gratuita Gemini ou compativel.'; exec /bin/bash -i"
        }
        val env=envList.toTypedArray()
        val argv=if(configured) ProotRuntime.argv(ctx,base,root,work,command,false) else arrayOf("/system/bin/sh","-i")
        val pair=try{nativeStart(argv,env,if(configured)File(root,work.trimStart('/')).absolutePath else ctx.filesDir.absolutePath,TerminalSession.rows.coerceIn(8,100),TerminalSession.cols.coerceIn(20,240))}catch(e:Throwable){stopGateway();if(gen==generation.get()){state="encerrada";emitText("\r\n[ALFORGE] Falha nativeStart: ${e.javaClass.simpleName}\r\n")};return}
        val newFd=pair.toInt();val newPid=(pair ushr 32).toInt()
        // stop() durante o nativeStart: nao ressuscita sessao morta.
        val stale=synchronized(this){if(gen!=generation.get())true else{fd=newFd;pid=newPid;false}}
        if(stale){if(newPid>0)runCatching{nativeKill(newPid,15)};if(newFd>=0)runCatching{nativeClose(newFd)};stopGateway();return}
        if(fd<0||pid<=0){synchronized(this){if(fd>=0)runCatching{nativeClose(fd)};fd=-1;pid=-1};stopGateway();state="encerrada";emitText("\r\n[ALFORGE] Falha ao iniciar processo nativo (nativeStart).\r\n");return}
        state="pronta"
        synchronized(pendingInput){if(pendingInput.isNotEmpty()){val p=pendingInput.toString();pendingInput.setLength(0);write(p)}}
        if(!configured&&fd>=0) write("echo '[ALFORGE] Ambiente nao instalado: abra a aba Setup e toque Instalar.'\n")
    }
    fun setOutput(listener:(String)->Unit){output=listener}
    fun clearCallbacks(){output={};onExit=null}
    fun attachReadThread(replay:Boolean=true) { if(fd<0)return;val gen=generation.get();synchronized(this){if(alive.get()&&readerGen==gen)return;alive.set(true);readerGen=gen}
        val saved=if(replay)history.snapshot() else "";if(saved.isNotEmpty()&&gen==generation.get())output(Base64.encodeToString(saved.toByteArray(Charsets.UTF_8),Base64.NO_WRAP))
        val coalesce=StringBuilder();var lastFlush=0L;var flushScheduled=false
        // Flush so emite se a epoca continua viva: erro/saida de sessao morta
        // nunca vaza na WebView nova (revisao AI Studio 2.8.2).
        fun flushLocked(){if(gen!=generation.get()){coalesce.setLength(0);return};if(coalesce.isNotEmpty()){output(Base64.encodeToString(coalesce.toString().toByteArray(Charsets.UTF_8),Base64.NO_WRAP));coalesce.setLength(0);lastFlush=System.currentTimeMillis()}}
        // Deadline de flush: saida sem \n (prompt, progresso) nunca fica retida.
        fun scheduleFlush(){synchronized(coalesce){if(flushScheduled)return;flushScheduled=true};Thread{Thread.sleep(30);synchronized(coalesce){flushScheduled=false;if(gen==generation.get())flushLocked() else coalesce.setLength(0)}}.apply{isDaemon=true;name="offtec-flush";start()}}
        Thread { val readFd=fd;val b=ByteArray(8192);val decoder=Utf8StreamDecoder()
        while(alive.get()&&gen==generation.get()){val n=nativeRead(readFd,b);if(n<=0)break;if(gen!=generation.get())break;val raw=decoder.decode(b,n);if(raw.isEmpty())continue;synchronized(tail){tail.append(raw);if(tail.length>4096)tail.delete(0,tail.length-4096)};history.append(raw)
        synchronized(coalesce){coalesce.append(raw);if(coalesce.length>16384||System.currentTimeMillis()-lastFlush>16||raw.endsWith("\n")||raw.contains("\u276f"))flushLocked() else scheduleFlush()}}
        if(gen==generation.get()){synchronized(coalesce){flushLocked()};alive.set(false);state="encerrada";emitText("\r\n[ALFORGE] Sessao encerrada. Toque em Nova sessao para recomecar.\r\n");if(manual){if(manualSession===this)manualSession=null}else if(current===this)current=null;stopGateway();onExit?.invoke()} }.apply{name=if(manual)"offtec-pty-manual" else "offtec-pty-reader";isDaemon=true;start()} }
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
    fun resize(rows:Int,cols:Int) { rememberSize(rows,cols);if(fd>=0) nativeResize(fd,TerminalSession.rows,TerminalSession.cols) }
    fun stop() {
        generation.incrementAndGet();writerGen.incrementAndGet();state="encerrada";alive.set(false);stopGateway()
        synchronized(pendingInput){pendingInput.setLength(0)}
        val oldFd:Int;val oldPid:Int
        synchronized(this){writerStarted=false;writeQueue.clear();writeQueue.offer(-1 to ByteArray(0));oldFd=fd;oldPid=pid;fd=-1;pid=-1}
        if(oldPid>0)runCatching{nativeKill(oldPid,15)};if(oldFd>=0)runCatching{nativeClose(oldFd)}
        if(manual){if(manualSession===this)manualSession=null}else if(current===this)current=null
    }
    fun running()=fd>=0 && pid>0 && nativeAlive(pid)
    fun outputTail():String=synchronized(tail){tail.toString()}
}

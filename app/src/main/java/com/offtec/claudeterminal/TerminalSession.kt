package com.offtec.claudeterminal

import android.content.Context
import android.util.Base64
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import java.util.ArrayDeque
import com.offtec.claudeterminal.core.OutputHistory
import com.offtec.claudeterminal.core.ProviderCore
import com.offtec.claudeterminal.core.PermissionModes

class TerminalSession(context: Context, emit: (String)->Unit, val manual:Boolean=false) {
    private val ctx=context.applicationContext
    @Volatile private var output: (String)->Unit = emit; @Volatile var onExit:(()->Unit)?=null; private val generation=java.util.concurrent.atomic.AtomicInteger(0); private val writeQueue=java.util.concurrent.LinkedBlockingQueue<ByteArray>(); @Volatile private var writerStarted=false; @Volatile private var readerGen=-1
    @Volatile private var fd = -1
    @Volatile private var pid = -1
    private val alive = AtomicBoolean(false)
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
    @Synchronized fun start() { if (alive.get() && running()) return
        if(fd>=0||pid>0)stop();fd=-1;pid=-1;alive.set(false);if(manual)manualSession=this else current=this;synchronized(tail){tail.setLength(0)};history.clear();writeQueue.clear()
        try{startLocked()}catch(e:Throwable){output("\r\n[ALFORGE] Falha ao iniciar sessao: ${e.message}\r\n")}}
    private fun startLocked() {
        val base=ProotRuntime.unpack(ctx)
        val root=File(ctx.filesDir,"rootfs"); val ready=File(ctx.filesDir,"setup.done")
        val baseEnv=ProotRuntime.env(ctx,base)
        val configured=root.isDirectory&&(ready.exists()||com.offtec.claudeterminal.core.GuestFs.functional(root))
        val requested=ctx.getSharedPreferences("app",Context.MODE_PRIVATE).getString("workdir","/root/workspace") ?: "/root/workspace";val work=if(requested.startsWith("/")&&requested.none{it.isISOControl()}&&!requested.split("/").contains(".."))requested else "/root/workspace"
        if(configured){val dir=File(root,work.trimStart('/'));if(!dir.exists())dir.mkdirs()}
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
        val permArgs=PermissionModes.claudeArgs(prefs.getString("permission_mode","bypassPermissions"));var command=if(manual)"exec /bin/zsh -i 2>/dev/null || exec /bin/bash -i" else "exec claude $permArgs"
        if(!manual&&configured&&providerKey.isNotBlank()) {
            ProotRuntime.installGateway(ctx,root)
            val token=ByteArray(32).also{java.security.SecureRandom().nextBytes(it)}.joinToString(""){"%02x".format(it)}
            val model=pp.getString("$providerId.model","")?.trim().orEmpty().ifBlank{if(gemini)"gemini-3.1-flash-lite" else ""}
            val defaultBase=ProviderCore.presetBase(providerId).ifBlank{if(gemini)"https://generativelanguage.googleapis.com/v1beta" else if(providerId=="provider0")"https://api.openai.com/v1" else ""}
            val base=pp.getString("$providerId.base",defaultBase)?.trim().orEmpty().ifBlank{defaultBase}
            val type=if(gemini)"gemini" else "openai"
            if(model.isBlank()||base.isBlank()) {
                command="echo 'Provedor sem modelo ou URL base. Abra API Providers, preencha modelo/URL, salve e toque Usar ativo.'; exec /bin/bash -i"
            } else {
            val cfg=File(root,"root/.offtec-gateway.json");cfg.parentFile?.mkdirs();cfg.delete();cfg.createNewFile();cfg.setReadable(false,false);cfg.setWritable(false,false);cfg.setExecutable(false,false);cfg.setReadable(true,true);cfg.setWritable(true,true);cfg.writeText(org.json.JSONObject().put("key",providerKey).put("token",token).put("model",model).put("type",type).put("provider",providerId).put("base",base).put("port",18765).put("signatureFile","/root/.offtec-signatures.json").toString());cfg.setReadable(false,false);cfg.setWritable(false,false);cfg.setExecutable(false,false);cfg.setReadable(true,true);cfg.setWritable(true,true)
            envList.add("IS_SANDBOX=1")
            envList.add("ANTHROPIC_BASE_URL=http://127.0.0.1:18765");envList.add("ANTHROPIC_AUTH_TOKEN=$token")
            envList.add("OFFTEC_GATEWAY_CONFIG=/root/.offtec-gateway.json")
            envList.add("OFFTEC_SIGNATURE_FILE=/root/.offtec-signatures.json")
            command="p=/root/.offtec-gateway.pid; if [ -s \"\$p\" ] && grep -q gateway.js /proc/\$(cat \"\$p\")/cmdline 2>/dev/null; then kill \$(cat \"\$p\") 2>/dev/null || true; for i in {1..30}; do kill -0 \$(cat \"\$p\") 2>/dev/null || break; sleep 0.1; done; kill -9 \$(cat \"\$p\") 2>/dev/null || true; fi; /usr/local/bin/node /usr/local/lib/offtec-gateway/gateway.js </dev/null >/dev/null 2>&1 & g=\$!; echo \$g > \"\$p\"; for i in {1..50}; do if kill -0 \$g 2>/dev/null && (echo >/dev/tcp/127.0.0.1/18765) >/dev/null 2>&1; then rm -f /root/.offtec-gateway.json; exec claude $permArgs; fi; kill -0 \$g 2>/dev/null || break; sleep 0.1; done; rm -f /root/.offtec-gateway.json; echo '[ALFORGE] Gateway nao iniciou na porta 18765; confira provedor/URL.'; exit 1"
            }
        } else if(!manual&&configured) {
            command="echo 'Nenhuma chave de provedor configurada. Abra API Providers e cole uma chave gratuita Gemini ou compativel.'; exec /bin/bash -i"
        }
        val env=envList.toTypedArray()
        val argv=if(configured) ProotRuntime.argv(ctx,base,root,work,command) else arrayOf("/system/bin/sh","-i")
        val pair=try{nativeStart(argv,env,ctx.filesDir.absolutePath,TerminalSession.rows.coerceIn(8,100),TerminalSession.cols.coerceIn(20,240))}catch(e:Throwable){output("\r\n[ALFORGE] Falha nativeStart: ${e.javaClass.simpleName}\r\n");return}; fd=pair.toInt(); pid=(pair ushr 32).toInt()
        if(fd<0){output("\r\n[ALFORGE] Falha ao iniciar processo nativo (nativeStart).\r\n");return}
        if(!configured&&fd>=0) write("echo '[ALFORGE] Ambiente nao instalado: abra a aba Setup e toque Instalar.'\n")
    }
    fun setOutput(listener:(String)->Unit){output=listener}
    fun clearCallbacks(){output={};onExit=null}
    fun attachReadThread(replay:Boolean=true) { if(fd<0)return;val saved=if(replay)history.snapshot() else "";if(saved.isNotEmpty())output(Base64.encodeToString(saved.toByteArray(Charsets.UTF_8),Base64.NO_WRAP));val gen=generation.get();synchronized(this){if(alive.get()&&readerGen==gen)return;alive.set(true);readerGen=gen};Thread { val readFd=fd;val b=ByteArray(8192);val decoder=Charsets.UTF_8.newDecoder();var pending=java.nio.ByteBuffer.allocate(0);var lastFlush=0L;val coalesce=StringBuilder();fun flush(){if(coalesce.isNotEmpty()){output(Base64.encodeToString(coalesce.toString().toByteArray(Charsets.UTF_8),Base64.NO_WRAP));coalesce.setLength(0);lastFlush=System.currentTimeMillis()}};while(alive.get()&&gen==generation.get()){val n=nativeRead(readFd,b);if(n<=0)break;if(gen!=generation.get())break;val buf=java.nio.ByteBuffer.allocate(pending.remaining()+n);buf.put(pending);buf.put(b,0,n);buf.flip();val cb=java.nio.CharBuffer.allocate(buf.remaining()+16);decoder.decode(buf,cb,false);pending=buf;cb.flip();val raw=cb.toString();synchronized(tail){tail.append(raw);if(tail.length>4096)tail.delete(0,tail.length-4096)};history.append(raw);coalesce.append(raw);if(coalesce.length>16384||System.currentTimeMillis()-lastFlush>16||raw.endsWith("\n")||raw.contains("❯"))flush()};if(gen==generation.get()){flush();alive.set(false);if(manual){if(manualSession===this)manualSession=null}else if(current===this)current=null;onExit?.invoke()} }.apply{name=if(manual)"offtec-pty-manual" else "offtec-pty-reader";isDaemon=true;start()} }
    fun write(text:String) { if(fd<0)return;if(writeQueue.size>512)return;writeQueue.offer(text.toByteArray(Charsets.UTF_8));synchronized(this){if(!writerStarted){writerStarted=true;Thread{while(true){val data=writeQueue.poll(500,java.util.concurrent.TimeUnit.MILLISECONDS);if(data==null){if(!writerStarted)break;continue};if(data.isEmpty()&&!writerStarted)break;val f=fd;if(f>=0)runCatching{nativeWrite(f,data)}}}.apply{name="offtec-pty-writer";isDaemon=true;start()}}} }
    fun resize(rows:Int,cols:Int) { rememberSize(rows,cols);if(fd>=0) nativeResize(fd,TerminalSession.rows,TerminalSession.cols) }
    @Synchronized fun stop() { generation.incrementAndGet();alive.set(false);writerStarted=false;writeQueue.offer(ByteArray(0));writeQueue.clear();val oldFd=fd;val oldPid=pid;fd=-1;pid=-1;if(oldPid>0)runCatching{nativeKill(oldPid,15)};if(oldFd>=0)runCatching{nativeClose(oldFd)};if(manual){if(manualSession===this)manualSession=null}else if(current===this)current=null }
    fun running()=fd>=0 && pid>0 && nativeAlive(pid)
    fun outputTail():String=synchronized(tail){tail.toString()}
}

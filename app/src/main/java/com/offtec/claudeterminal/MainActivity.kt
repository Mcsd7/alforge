package com.offtec.claudeterminal
import android.app.*
import android.os.*
import android.content.*
import android.graphics.Color
import android.view.*
import android.webkit.*
import android.util.Base64
import android.widget.*
import java.io.File
import java.util.regex.Pattern
import java.net.HttpURLConnection
import java.net.URL
import com.offtec.claudeterminal.core.ProviderCore
import com.offtec.claudeterminal.core.Shortcuts
import com.offtec.claudeterminal.core.FilesCore
import com.offtec.claudeterminal.core.PermissionModes
import com.offtec.claudeterminal.core.ToolStore
import com.offtec.claudeterminal.core.ToolBusy
import com.offtec.claudeterminal.core.SessionEpoch
import com.offtec.claudeterminal.core.TerminalCtrl
import com.offtec.claudeterminal.core.UiNav
import com.offtec.claudeterminal.core.ApkBuild
import com.offtec.claudeterminal.core.ConfinedFs
import com.offtec.claudeterminal.core.MaintenanceLock
import com.offtec.claudeterminal.core.AgentKind
import com.offtec.claudeterminal.core.PasteGuard
import com.offtec.claudeterminal.core.TerminalPrompt
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
class MainActivity:Activity(){ lateinit var web:WebView; var webAgent:WebView?=null; var webManual:WebView?=null; var termKind="agent"; lateinit var status:TextView; val ctrl=TerminalCtrl(); val storeBusy=ToolBusy(); val sessionEpoch=SessionEpoch(); private var envUsedCache=-1L; private var envUsedAt=0L; private var downloadUsedCache=-1L; private var downloadUsedAt=0L; private var pendingAgent:String?=null; private var pendingManual:String?=null; private val pageLoaded=mutableMapOf<String,Boolean>(); private var ctrlButton:Button?=null; private val storeViews=mutableMapOf<String,Triple<Button,ProgressBar,TextView>>(); private var screen="setup"; private var sessionSetupReady=false; private var filesGuest="/root/workspace"
 private val storeHandler=Handler(Looper.getMainLooper()); private var storePoll:Runnable?=null; private val bridgeHandler=Handler(Looper.getMainLooper()); private var bridgeObserver:android.os.FileObserver?=null; private var bridgeFallback=false; private data class JsOut(var busy:Boolean=false,var queued:StringBuilder=StringBuilder(),var timer:Runnable?=null); private val jsOut=mutableMapOf<String,JsOut>(); private var pendingExport:Pair<String,File>?=null; private var exportBusy=false; private var manualDialogPending=false
 private val bridgePoll=object:Runnable{override fun run(){if(isDestroyed||isFinishing||!bridgeFallback)return;if(TerminalSession.current?.running()!=true&&TerminalSession.manualSession?.running()!=true)return;pollBridgeRequests();bridgeHandler.postDelayed(this,2000)}}
 private fun stopBridgeWatch(){bridgeObserver?.stopWatching();bridgeObserver=null;bridgeHandler.removeCallbacks(bridgePoll);bridgeFallback=false}
 private fun startBridgeWatch(){stopBridgeWatch();if(screen=="setup"||isDestroyed||isFinishing||!setupReady())return;val root=File(filesDir,"rootfs");val dir=File(root,"root/.alforge-bridge");if(!dir.isDirectory)runCatching{ConfinedFs.ensureDir(root,"/root/.alforge-bridge")};if(dir.exists()&&dir.isDirectory){try{bridgeObserver=object:android.os.FileObserver(dir.absolutePath,android.os.FileObserver.MOVED_TO or android.os.FileObserver.CLOSE_WRITE or android.os.FileObserver.CREATE or android.os.FileObserver.DELETE_SELF or android.os.FileObserver.MOVE_SELF){override fun onEvent(event:Int,path:String?){bridgeHandler.post{if(isDestroyed||isFinishing)return@post;if(event and (android.os.FileObserver.DELETE_SELF or android.os.FileObserver.MOVE_SELF)!=0)startBridgeWatch() else pollBridgeRequests()}}}.also{it.startWatching()};pollBridgeRequests();return}catch(_:Throwable){bridgeObserver=null}};bridgeFallback=true;if(TerminalSession.current?.running()==true||TerminalSession.manualSession?.running()==true)bridgeHandler.post(bridgePoll)}

 private fun dp(v:Int)=(v*resources.displayMetrics.density).toInt()
 private fun agentKind()=AgentKind.valid(getSharedPreferences("app",0).getString("agent_kind","claude"))
 private fun surface(color:Int,stroke:Int=0,radius:Int=12)=GradientDrawable().apply{shape=GradientDrawable.RECTANGLE;cornerRadius=dp(radius).toFloat();setColor(color);if(stroke!=0)setStroke(dp(1).coerceAtLeast(1),stroke)}
 private fun btnBg(normal:Int,border:Int,pressed:Int,radius:Int=12):StateListDrawable{val d=StateListDrawable();d.addState(intArrayOf(-android.R.attr.state_enabled),surface(Color.rgb(28,28,30),Color.rgb(48,48,50),radius));d.addState(intArrayOf(android.R.attr.state_pressed),surface(pressed,Color.rgb(255,122,0),radius));d.addState(intArrayOf(),surface(normal,border,radius));return d}
 private fun btnText(normal:Int):android.content.res.ColorStateList=android.content.res.ColorStateList(arrayOf(intArrayOf(-android.R.attr.state_enabled),intArrayOf()),intArrayOf(Color.rgb(120,120,124),normal))
 private fun styleTree(v:View){
  when{
   v is Button->{
    val key=v.text.toString() in setOf("ESC","TAB","CTRL","^C","^D","↑","↓","←","→","HOME","END","PgUp","PgDn")
    v.isAllCaps=false;v.minHeight=dp(48);v.minimumHeight=dp(48)
    when{
     v.tag=="primary"->{v.background=btnBg(Color.rgb(255,122,0),Color.rgb(255,122,0),Color.rgb(204,94,0));v.setTextColor(btnText(Color.rgb(24,12,0)));v.typeface=android.graphics.Typeface.DEFAULT_BOLD;v.textSize=14f;v.setPadding(dp(16),dp(10),dp(16),dp(10))}
     v.tag=="danger"->{v.background=btnBg(Color.rgb(34,20,20),Color.rgb(140,52,48),Color.rgb(74,28,26));v.setTextColor(btnText(Color.rgb(255,138,128)));v.textSize=13f;v.setPadding(dp(14),dp(10),dp(14),dp(10))}
     v.tag=="navActive"->{v.background=btnBg(Color.rgb(255,122,0),Color.rgb(255,122,0),Color.rgb(204,94,0),20);v.setTextColor(btnText(Color.rgb(24,12,0)));v.typeface=android.graphics.Typeface.DEFAULT_BOLD;v.textSize=12.5f;v.setPadding(dp(14),dp(8),dp(14),dp(8))}
     v.tag=="nav"->{v.background=btnBg(Color.rgb(26,26,28),Color.rgb(58,58,62),Color.rgb(52,34,20),20);v.setTextColor(btnText(Color.rgb(225,225,228)));v.textSize=12.5f;v.setPadding(dp(14),dp(8),dp(14),dp(8))}
     v.tag=="tabActive"->{v.background=btnBg(Color.rgb(255,122,0),Color.rgb(255,122,0),Color.rgb(204,94,0));v.setTextColor(btnText(Color.rgb(24,12,0)));v.typeface=android.graphics.Typeface.DEFAULT_BOLD;v.textSize=14f;v.setPadding(dp(12),dp(10),dp(12),dp(10))}
     v.tag=="tab"->{v.background=btnBg(Color.rgb(24,24,26),Color.rgb(52,52,56),Color.rgb(52,34,20));v.setTextColor(btnText(Color.rgb(190,190,195)));v.textSize=14f;v.setPadding(dp(12),dp(10),dp(12),dp(10))}
     v.tag=="agent-pill"->{/* estilo de cada agente aplicado no construtor */}
     v.tag=="shortcut"->{v.background=btnBg(Color.rgb(30,26,22),Color.rgb(96,64,38),Color.rgb(84,48,16),20);v.setTextColor(btnText(Color.rgb(255,196,150)));v.textSize=12.5f;v.minWidth=dp(64);v.setPadding(dp(14),dp(8),dp(14),dp(8))}
     v.tag=="icon"->{v.background=btnBg(Color.rgb(30,30,32),Color.rgb(58,58,62),Color.rgb(52,34,20));v.setTextColor(btnText(Color.rgb(240,240,242)));v.textSize=15f;v.minWidth=dp(48);v.setPadding(dp(8),dp(8),dp(8),dp(8))}
     key->{v.background=btnBg(Color.rgb(28,29,31),Color.rgb(66,66,70),Color.rgb(84,48,16),10);v.setTextColor(btnText(Color.rgb(238,238,240)));v.textSize=12f;v.minWidth=dp(52);v.setPadding(dp(10),dp(8),dp(10),dp(8))}
     else->{v.background=btnBg(Color.rgb(34,34,37),Color.rgb(72,72,78),Color.rgb(64,40,20));v.setTextColor(btnText(Color.rgb(240,240,242)));v.textSize=13.5f;v.minWidth=dp(72);v.setPadding(dp(14),dp(10),dp(14),dp(10))}
    }
   }
   v is EditText->{v.setTextColor(Color.rgb(242,242,244));v.setHintTextColor(Color.rgb(138,138,144));v.background=surface(Color.rgb(22,22,24),Color.rgb(72,72,78));v.setPadding(dp(14),dp(12),dp(14),dp(12));v.minHeight=dp(52);v.textSize=15f}
   v is Spinner->{v.background=surface(Color.rgb(22,22,24),Color.rgb(72,72,78));v.setPadding(dp(12),dp(6),dp(12),dp(6));v.minimumHeight=dp(52)}
   v is ProgressBar->{v.progressTintList=android.content.res.ColorStateList.valueOf(Color.rgb(255,122,0));v.progressBackgroundTintList=android.content.res.ColorStateList.valueOf(Color.rgb(44,44,48))}
   v is ViewGroup->{v.setClipToPadding(false);for(i in 0 until v.childCount)styleTree(v.getChildAt(i))}
  }
 }
 override fun setContentView(view:View?){if(screen!="store"){storePoll?.let{storeHandler.removeCallbacks(it)};storePoll=null;storeViews.clear()};if(view!=null)styleTree(view);super.setContentView(view)}
 override fun onBackPressed(){
  if(screen=="files"&&filesGuest!="/root/workspace"&&filesGuest!="/root"){showFiles(com.offtec.claudeterminal.core.FilesCore.parent(filesGuest));return}
  when(UiNav.backTarget(screen,setupReady(),activeProvider().isNotBlank())){
   "terminal"->showTerminal(); "manual"->showTerminal("manual"); "setup"->showSetup(); "providers"->showProviders()
   else->super.onBackPressed()
  }
 }
 private fun label(text:String):TextView=TextView(this).apply{this.text=text;setTextColor(Color.rgb(160,160,166));textSize=12f;typeface=android.graphics.Typeface.DEFAULT_BOLD;setPadding(dp(2),dp(10),0,dp(4))}
 private fun card():LinearLayout=LinearLayout(this).apply{orientation=1;setPadding(dp(16),dp(14),dp(16),dp(14));background=surface(Color.rgb(18,18,20),Color.rgb(52,52,56),16)}
 private fun cardLp():LinearLayout.LayoutParams=LinearLayout.LayoutParams(-1,-2).apply{setMargins(0,0,0,dp(12))}

 private fun writeHostMarker(file:File,text:String){runCatching{file.parentFile?.mkdirs();if(java.nio.file.Files.isSymbolicLink(file.toPath()))java.nio.file.Files.delete(file.toPath());val tmp=File.createTempFile(".marker-",".tmp",file.parentFile);try{tmp.writeText(text);try{java.nio.file.Files.move(tmp.toPath(),file.toPath(),java.nio.file.StandardCopyOption.ATOMIC_MOVE,java.nio.file.StandardCopyOption.REPLACE_EXISTING)}catch(_:java.nio.file.AtomicMoveNotSupportedException){java.nio.file.Files.move(tmp.toPath(),file.toPath(),java.nio.file.StandardCopyOption.REPLACE_EXISTING)}}finally{tmp.delete()}}}
 private fun stopSessions(){TerminalSession.current?.stop();TerminalSession.manualSession?.stop()}
 private fun humanError(raw:String?):String{val e=raw.orEmpty();return when{e.contains("setup.done",true)->"O marcador de instalação está inconsistente. Toque em Instalar / continuar para reparar.";e.contains("handshake",true)->"O gateway não iniciou corretamente. Confira a rede e tente abrir o terminal de novo.";e.contains("nativeStart",true)->"O terminal não conseguiu iniciar. Feche outras sessões e tente novamente.";e.contains("gateway",true)->"O gateway não iniciou. Confira a chave em Chaves de API e tente novamente.";else->"Falha na instalação: ${e.ifBlank{"erro desconhecido"}}"}}
 private fun setupReady():Boolean {
  // Uma vez pronto nesta sessao, pronto: trocar de aba nunca reavalia
  // estrutura nem expulsa do terminal (A07 24/12 Loja -> Terminal -> Setup).
  if(sessionSetupReady)return true
  val root=File(filesDir,"rootfs");val g=com.offtec.claudeterminal.core.GuestFs;val d=com.offtec.claudeterminal.core.SetupDecision
  val done=File(filesDir,"setup.done").isFile;val structure=g.structureValid(root);val claude=g.claudeValid(root);val essential=g.essentialToolsValid(root);val functional=g.functional(root)
  // Abertura com instalacao valida vai direto ao terminal (2.6.2): marcador
  // ausente/extractor/ferramenta cosmetica auto-curam aqui, sem download e
  // sem passar pelo Setup. Antes a abertura exigia 8 condicoes e o Setup
  // concluia com 1: fechar e abrir caia no Setup como primeira vez.
  if(functional&&(done||essential||structure&&claude))runCatching{ g.repairStructure(root)
   g.healMarkers(File(filesDir,"setup"),root,mapOf("rootfs.ok" to SetupManager.ROOT_SHA,"node.ok" to SetupManager.NODE_SHA,"atomic.ok" to SetupManager.ATOMIC_SHA,"claude.ok" to "ok","tools.ok" to "ok\nneofetch + micro + utilidades"))
   if(!File(filesDir,"setup/extractor.v3").isFile)writeHostMarker(File(filesDir,"setup/extractor.v3"),"TarReader 1.0.3\n")
   if(d.healSetupDone(done,structure,claude,essential))writeHostMarker(File(filesDir,"setup.done"),"ALFORGE setup complete\n")
  }
  // Funcional (terminal ja abriu) nunca bloqueia por item cosmetico/
  // marcador/permissao: abre direto, auto-reparo cuida do resto (2.6.3).
  val disk=functional&&(done||essential||structure&&claude)
  if(disk)sessionSetupReady=true
  return d.canOpenTerminal(sessionSetupReady,disk)
 }
 private fun coreReady():Boolean=com.offtec.claudeterminal.core.GuestFs.functional(File(filesDir,"rootfs"))
 override fun onCreate(b:Bundle?){super.onCreate(b);val busyRef=storeBusy;TerminalService.storeBusyCheck={ !busyRef.isEmpty() };if(android.os.Build.VERSION.SDK_INT>=33&&checkSelfPermission("android.permission.POST_NOTIFICATIONS")!=0)runCatching{requestPermissions(arrayOf("android.permission.POST_NOTIFICATIONS"),7)};window.statusBarColor=Color.rgb(5,5,5);window.navigationBarColor=Color.rgb(5,5,5);migrateProviders();if(!setupReady()){showSetup();return};Thread{if(MaintenanceLock.tryAcquire("assets")){try{if(TerminalSession.current?.running()!=true&&TerminalSession.manualSession?.running()!=true)runCatching{SetupManager(this@MainActivity,{},{_,_,_->}).writeApkBuildAssetsLocked()}}finally{MaintenanceLock.release("assets")}}}.apply{isDaemon=true;name="offtec-assets";start()};TerminalSession.current?.let{if(!it.running()){it.stop()}};TerminalSession.manualSession?.let{if(!it.running()){it.stop()}};showTerminal();startBridgeWatch() }
 private fun migrateProviders(){val p=getSharedPreferences("providers",0);val v=ProviderVault(this);val e=p.edit();for(old in listOf("provider0","provider1","provider2")){val base=p.getString("$old.base","").orEmpty();val id=ProviderCore.migrateProvider(old,base);if(id.isBlank())continue;val secret=v.get(old);if(secret.isNotBlank()&&v.get(id).isBlank())v.put(id,secret);val m=p.getString("$old.model","").orEmpty();if(m.isNotBlank()&&p.getString("$id.model","").isNullOrBlank())e.putString("$id.model",m);e.putString("$id.base",ProviderCore.presetBase(id));if(p.getString("active_provider","")==old)e.putString("active_provider",id);v.remove(old);e.remove("$old.model");e.remove("$old.base")};e.commit()}
 fun page(title:String,active:String="",subtitle:String=""):LinearLayout {
  val root=LinearLayout(this).apply{orientation=1;setPadding(dp(16),dp(14),dp(16),dp(12));setBackgroundColor(Color.rgb(5,5,5))}
  val head=LinearLayout(this).apply{gravity=Gravity.CENTER_VERTICAL}
  head.addView(View(this).apply{background=surface(Color.rgb(255,122,0),0,3)},LinearLayout.LayoutParams(dp(5),dp(30)).apply{setMargins(0,0,dp(10),0)})
  val titles=LinearLayout(this).apply{orientation=1}
  titles.addView(TextView(this).apply{text=title;setTextColor(Color.WHITE);textSize=21f;typeface=android.graphics.Typeface.DEFAULT_BOLD})
  if(subtitle.isNotBlank())titles.addView(TextView(this).apply{text=subtitle;setTextColor(Color.rgb(160,160,166));textSize=12.5f})
  head.addView(titles,LinearLayout.LayoutParams(0,-2,1f));root.addView(head)
  val nav=LinearLayout(this).apply{setPadding(0,dp(12),0,dp(12))}
  for((n,icon) in listOf("Terminal" to "⌨","Arquivos" to "📁","Loja" to "🛒","Chaves" to "🔑","Config" to "⚙","Setup" to "⬇")){
   nav.addView(Button(this).apply{tag=if(n==active)"navActive" else "nav";text="$icon $n";contentDescription=n;setOnClickListener{val dest=when(n){"Terminal"->"terminal";"Arquivos"->"files";"Loja"->"store";"Setup"->"setup";"Chaves"->"providers";else->"config"};if(dest==screen)return@setOnClickListener;when(n){"Terminal"->if(setupReady())showTerminal() else showSetup();"Arquivos"->showFiles();"Loja"->showStore();"Setup"->showSetup();"Chaves"->showProviders();else->showConfig()}}},
    LinearLayout.LayoutParams(-2,-2).apply{setMargins(0,0,dp(8),0)})
  }
  root.addView(HorizontalScrollView(this).apply{isHorizontalScrollBarEnabled=false;addView(nav)})
  return root
 }
 fun showSetup(){stopBridgeWatch();screen="setup";val root=LinearLayout(this).apply{orientation=1;setPadding(dp(20),dp(20),dp(20),dp(16));setBackgroundColor(Color.rgb(5,5,5))};root.addView(TextView(this).apply{text="ALFORGE";setTextColor(Color.WHITE);textSize=22f;typeface=android.graphics.Typeface.DEFAULT_BOLD});val nav=LinearLayout(this);listOf("🔑 Chaves de API","⚙ Configurações").forEach{n->nav.addView(Button(this).apply{tag="nav";text=n;textSize=11f;setPadding(6,4,6,4);setOnClickListener{if(n.startsWith("🔑"))showProviders()else showConfig()}})};root.addView(HorizontalScrollView(this).apply{isHorizontalScrollBarEnabled=false;addView(nav)});root.addView(TextView(this).apply{text="IA grátis pra programar no celular. Configure o ambiente Linux e o Claude Code. Para usar, salve uma chave gratuita Gemini ou de um provedor OpenAI-compativel em Chaves de API. A cota gratuita varia por provedor e modelo.";setTextColor(Color.LTGRAY);textSize=15f;setPadding(0,20,0,20)});val steps=card();for((num,txt) in listOf("1" to "Instale o ambiente Linux (uma vez só)","2" to "Cole uma chave gratuita de API","3" to "Abra o terminal e peça ao agente")){val row=LinearLayout(this).apply{gravity=Gravity.CENTER_VERTICAL;setPadding(0,dp(4),0,dp(4))};row.addView(TextView(this).apply{text=num;setTextColor(Color.rgb(24,12,0));textSize=13f;typeface=android.graphics.Typeface.DEFAULT_BOLD;gravity=Gravity.CENTER;background=GradientDrawable().apply{shape=GradientDrawable.OVAL;setColor(Color.rgb(255,122,0))}},LinearLayout.LayoutParams(dp(26),dp(26)).apply{setMargins(0,0,dp(10),0)});row.addView(TextView(this).apply{text=txt;setTextColor(Color.rgb(232,232,235));textSize=14f});steps.addView(row)};root.addView(steps,cardLp())
 val phase=TextView(this).apply{text="Pronto para configurar";setTextColor(Color.WHITE);textSize=15f;typeface=android.graphics.Typeface.DEFAULT_BOLD;setPadding(0,dp(4),0,dp(6))};root.addView(phase);var began=0L;var lastProgressUi=0L;val bar=ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);bar.max=1000;root.addView(bar,LinearLayout.LayoutParams(-1,dp(14)));val log=TextView(this).apply{setTextColor(Color.rgb(170,170,176));textSize=11f;typeface=android.graphics.Typeface.MONOSPACE;text=runCatching{val diag=com.offtec.claudeterminal.core.GuestFs.diagnose(File(filesDir,"rootfs"));if(diag.isEmpty())"Diagnostico: estrutura essencial OK\n" else "Diagnostico: ${diag.joinToString("; ")}\n"}.getOrDefault("")};val sc=ScrollView(this);sc.addView(log);root.addView(sc,LinearLayout.LayoutParams(-1,0,1f));lateinit var start:Button;lateinit var restart:Button;start=Button(this).apply{tag="primary";text="⬇  Instalar / continuar";setOnClickListener{began=System.currentTimeMillis();isEnabled=false;restart.isEnabled=false;stopSessions();TerminalService.start(this@MainActivity);Thread{try{SetupManager(this@MainActivity,{s->runOnUiThread{if(isDestroyed)return@runOnUiThread;if(log.text.length>60000)log.text=log.text.takeLast(40000);log.append(s);sc.post{sc.fullScroll(View.FOCUS_DOWN)}}},{name,n,total->val now=System.currentTimeMillis();if(now-lastProgressUi>=150||total>0&&n>=total){lastProgressUi=now;runOnUiThread{if(isDestroyed)return@runOnUiThread;val shown=com.offtec.claudeterminal.core.SetupDecision.displayProgress(n,total);val mb=shown/1_000_000;val sec=(System.currentTimeMillis()-began)/1000;phase.text=if(total>0)"$name — $mb / ${total/1_000_000} MB • ${sec}s" else "$name — $mb MB • ${sec}s";if(total>0)bar.progress=((shown*990)/total).toInt()}}}).run();runOnUiThread{stopTerminalService();if(!isDestroyed){sessionSetupReady=true;envUsedAt=0;downloadUsedAt=0;showTerminal()}}}catch(e:Throwable){runOnUiThread{stopTerminalService()};runOnUiThread{if(isDestroyed)return@runOnUiThread;phase.text=humanError(e.message);start.isEnabled=true;restart.isEnabled=true;start.alpha=1f;start.text="Tentar novamente"}}}.start()}};root.addView(start);restart=Button(this).apply{tag="danger";text="Reiniciar ambiente";setOnClickListener{AlertDialog.Builder(this@MainActivity).setMessage("Apagar rootfs, downloads, ferramentas e TODOS os projetos em /root/workspace? So as chaves de API ficam.").setNegativeButton("Cancelar",null).setPositiveButton("Apagar"){_,_->phase.text="Removendo ambiente...";start.isEnabled=false;restart.isEnabled=false;TerminalSession.current?.stop();TerminalSession.manualSession?.stop();stopTerminalService();Thread{Thread.sleep(600);val ok=SetupManager(this@MainActivity,{}, {_,_,_->}).restart();runOnUiThread{if(isDestroyed)return@runOnUiThread;if(ok){envUsedAt=0;downloadUsedAt=0;sessionSetupReady=false;phase.text="Ambiente removido. Toque em instalar para iniciar de novo.";start.isEnabled=true;start.text="Instalar novamente"}else phase.text="Falha ao remover ambiente; ainda existem arquivos.";restart.isEnabled=true}}.start()}.show()}};root.addView(restart);if(coreReady())root.addView(Button(this).apply{text="⌨  Abrir terminal mesmo assim";setOnClickListener{sessionSetupReady=true;envUsedAt=0;downloadUsedAt=0;showTerminal()}});root.addView(TextView(this).apply{text="Node.js v26.15.1 • Claude Code 2.1.357 • Python 3 + Git + zsh + micro/neofetch";setTextColor(Color.GRAY);textSize=12f});setContentView(root)}
 fun activeProvider():String {val p=getSharedPreferences("providers",0);val v=ProviderVault(this);val id=ProviderCore.resolve(p.getString("active_provider","").orEmpty(),v.get(p.getString("active_provider","").orEmpty()).isNotBlank());if(id.isBlank())return "";val model=p.getString("$id.model","").orEmpty().ifBlank{ProviderCore.presetModels(id).firstOrNull().orEmpty()};return " • ${id.uppercase()} $model"}
 private fun pollBridgeRequests(){
  //ALFORGE-TEST-ONLY-BEGIN
  if(SelfTest.suppressBridgeDialogs)return
  //ALFORGE-TEST-ONLY-END
  if(isDestroyed||isFinishing||screen=="setup")return; val root=File(filesDir,"rootfs"); if(!root.isDirectory)return
  val dir=File(root,"root/.alforge-bridge"); val names=dir.list()?.toList().orEmpty()
  // Um pedido por vez, em ordem; pedido novo nunca e apagado sem consumo.
  fun take(prefix:String):String?{val name=com.offtec.claudeterminal.core.BridgeCore.reqNames(names,prefix).firstOrNull()?:return null
   val path="/root/.alforge-bridge/$name";val value=ConfinedFs.readText(root,path,8192)?:return null
   if(!ConfinedFs.delete(root,path))return null;return value}
  if(!manualDialogPending) take("manual")?.let{raw->
   val command=com.offtec.claudeterminal.core.BridgeCore.manualCommand(raw)
   if(command==null)Toast.makeText(this,"Comando do agente recusado (vazio, longo ou com quebra de linha)",Toast.LENGTH_LONG).show()
   else if(!isDestroyed&&!isFinishing){manualDialogPending=true
    AlertDialog.Builder(this).setTitle("Executar na aba Manual?").setMessage(command)
     .setPositiveButton("Executar"){_,_->manualDialogPending=false;sendToManual(command)}
     .setNegativeButton("Cancelar"){_,_->manualDialogPending=false}
     .setOnCancelListener{manualDialogPending=false}.show()}}
  if(!exportBusy) take("export")?.let{raw->
   val guest=com.offtec.claudeterminal.core.BridgeCore.exportPath(raw.trim())
   val file=guest?.let{validatedExportFile(it)}
   if(guest==null||file==null)Toast.makeText(this,"Arquivo inválido ou maior que 500 MB",Toast.LENGTH_LONG).show()
   else confirmExport(guest,file)}
 }
 /** Revalida na hora de copiar: caminho confinado, nao-symlink, tamanho. */
 private fun validatedExportFile(guest:String):File?{
  val root=File(filesDir,"rootfs");val g=com.offtec.claudeterminal.core.BridgeCore.exportPath(guest)?:return null
  val lexical=File(root,g.trimStart('/'))
  var part=File(root,"root");if(java.nio.file.Files.isSymbolicLink(part.toPath()))return null;for(name in g.removePrefix("/root").split('/').filter{it.isNotEmpty()}){part=File(part,name);if(java.nio.file.Files.isSymbolicLink(part.toPath()))return null}
  val f=com.offtec.claudeterminal.core.GuestFs.guestFile(root,g)?:return null
  val canonRoot=File(root,"root").canonicalFile;val canon=f.canonicalFile
  if(!canon.path.startsWith(canonRoot.path+File.separator)||canon.path.split(File.separator).any{FilesCore.isSensitive(it)}||com.offtec.claudeterminal.core.BridgeCore.exportResolvedPath(canon.path.removePrefix(root.canonicalPath).replace(File.separatorChar,'/'))==null)return null
  return f.takeIf{it.isFile&&it.length()<=com.offtec.claudeterminal.core.BridgeCore.MAX_EXPORT_BYTES}
 }
 private fun confirmExport(guest:String,file:File){
  if(isDestroyed||isFinishing||exportBusy)return;exportBusy=true
  AlertDialog.Builder(this).setMessage("Mandar ${file.name} pra pasta Downloads?")
   .setPositiveButton("Mandar"){_,_->exportToDownloads(guest)}
   .setNegativeButton("Agora não"){_,_->exportBusy=false}
   .setOnCancelListener{exportBusy=false}.show()}
 private fun exportToDownloads(guest:String){
  val file=validatedExportFile(guest)
  if(file==null){exportBusy=false;Toast.makeText(this,"Arquivo mudou ou ficou inválido; exportação cancelada",Toast.LENGTH_LONG).show();return}
  if(android.os.Build.VERSION.SDK_INT<29){launchExportSaf(guest,file);return}
  Thread{var uri:android.net.Uri?=null;var failure:Throwable?=null
   try{val src=validatedExportFile(guest)?:error("Arquivo invalido")
    val values=android.content.ContentValues().apply{put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME,src.name);put(android.provider.MediaStore.MediaColumns.MIME_TYPE,com.offtec.claudeterminal.core.BridgeCore.mime(src.name));put(android.provider.MediaStore.MediaColumns.RELATIVE_PATH,android.os.Environment.DIRECTORY_DOWNLOADS);put(android.provider.MediaStore.MediaColumns.IS_PENDING,1)}
    val resolver=contentResolver;uri=resolver.insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI,values)?:error("Nao foi possivel criar arquivo em Downloads")
    resolver.openOutputStream(uri!!,"w")!!.use{out->src.inputStream().use{it.copyTo(out)}}
    values.clear();values.put(android.provider.MediaStore.MediaColumns.IS_PENDING,0);resolver.update(uri!!,values,null,null)
   }catch(e:Throwable){failure=e;uri?.let{runCatching{contentResolver.delete(it,null,null)}}}
   runOnUiThread{if(isDestroyed||isFinishing){exportBusy=false;return@runOnUiThread}
    if(failure==null){exportBusy=false;Toast.makeText(this,"Arquivo enviado pra Downloads",Toast.LENGTH_LONG).show()}
    else validatedExportFile(guest)?.let{launchExportSaf(guest,it)}?:run{exportBusy=false;Toast.makeText(this,"Falha ao exportar: ${failure?.message}",Toast.LENGTH_LONG).show()}}
  }.apply{isDaemon=true;name="alforge-export";start()}
 }
 private fun launchExportSaf(guest:String,file:File){pendingExport=guest to file
  val i=Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(com.offtec.claudeterminal.core.BridgeCore.mime(file.name)).putExtra(Intent.EXTRA_TITLE,file.name)
  try{startActivityForResult(i,8401)}catch(e:Exception){pendingExport=null;exportBusy=false;Toast.makeText(this,"Falha ao abrir salvamento: ${e.message}",Toast.LENGTH_LONG).show()}}
 override fun onActivityResult(requestCode:Int,resultCode:Int,data:Intent?){super.onActivityResult(requestCode,resultCode,data);if(requestCode!=8401)return
  val pending=pendingExport;pendingExport=null
  if(resultCode!=RESULT_OK||data?.data==null||pending==null){exportBusy=false;return}
  val uri=data.data!!;val guest=pending.first
  Thread{val result=runCatching{val src=validatedExportFile(guest)?:error("Arquivo mudou ou ficou invalido");contentResolver.openOutputStream(uri,"w")!!.use{out->src.inputStream().use{it.copyTo(out)}}}
   runOnUiThread{exportBusy=false;if(!isDestroyed)Toast.makeText(this,if(result.isSuccess)"Arquivo salvo" else "Falha ao salvar: ${result.exceptionOrNull()?.message}",Toast.LENGTH_LONG).show()}}.start()}
 fun sessionFor(kind:String):TerminalSession=synchronized(TerminalSession::class.java){
   if(kind=="manual"){var s=TerminalSession.manualSession;if(s==null){s=TerminalSession(applicationContext,{},true);TerminalSession.manualSession=s};s}
   else{var s=TerminalSession.current;if(s==null){s=TerminalSession(applicationContext,{});TerminalSession.current=s};s}
 }
 fun peekSession(kind:String)=if(kind=="manual")TerminalSession.manualSession else TerminalSession.current
 fun webFor(kind:String):WebView{
   val existing=if(kind=="manual")webManual else webAgent
   if(existing!=null)return existing
   val w=WebView(this);w.setBackgroundColor(Color.rgb(5,5,5));w.settings.javaScriptEnabled=true;w.settings.allowFileAccess=false;w.settings.allowContentAccess=false;w.settings.allowFileAccessFromFileURLs=false;w.settings.allowUniversalAccessFromFileURLs=false;w.settings.mixedContentMode=android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW;w.settings.domStorageEnabled=false
   w.addJavascriptInterface(object{
     @JavascriptInterface fun write(s:String){peekSession(kind)?.write(ctrl.consume(kind,s));runOnUiThread{if(!isDestroyed)refreshCtrlButton()}}
     @JavascriptInterface fun resize(r:Int,c:Int){peekSession(kind)?.resize(r,c)?:TerminalSession.rememberSize(r,c)}
     @JavascriptInterface fun copyText(t:String,full:Boolean=false){runOnUiThread{val cm=getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager;cm.setPrimaryClip(android.content.ClipData.newPlainText("ALFORGE",t));Toast.makeText(this@MainActivity,if(full)"Tela inteira copiada" else "Copiado ✓",Toast.LENGTH_SHORT).show()}}
     @JavascriptInterface fun toast(message:String){runOnUiThread{if(!isDestroyed)Toast.makeText(this@MainActivity,message,Toast.LENGTH_SHORT).show()}}
     @JavascriptInterface fun history(){runOnUiThread{showTerminalHistory(kind)}}
     @JavascriptInterface fun openLink(url:String){runOnUiThread{if(isDestroyed||isFinishing)return@runOnUiThread;try{val uri=android.net.Uri.parse(url);if((uri.scheme!="http"&&uri.scheme!="https")||uri.host.isNullOrBlank())return@runOnUiThread;startActivity(Intent(Intent.ACTION_VIEW,uri))}catch(e:Exception){if(!isDestroyed)Toast.makeText(this@MainActivity,"Nenhum navegador disponível",Toast.LENGTH_SHORT).show()}}}
   },"Host")
   w.isFocusable=true;w.isFocusableInTouchMode=true
   w.webViewClient=object:WebViewClient(){override fun onRenderProcessGone(v:WebView?,d:android.webkit.RenderProcessGoneDetail?):Boolean{pageLoaded[kind]=false;cancelJsOut(kind);if(v!=null){(v.parent as? android.view.ViewGroup)?.removeView(v);v.destroy()};if(kind=="manual")webManual=null else webAgent=null;if(screen=="terminal"&&termKind==kind)showTerminal(kind);return true}override fun shouldOverrideUrlLoading(v:WebView?,r:android.webkit.WebResourceRequest?):Boolean{val u=r?.url?.toString().orEmpty();return !(u.startsWith("file:///android_asset/"))}override fun onPageFinished(v:WebView?,url:String?){if(pageLoaded[kind]==true)return;pageLoaded[kind]=true;w.evaluateJavascript("(()=>{window.fitNow();return [term.rows,term.cols]})()",ValueCallback{value->runCatching{val a=org.json.JSONArray(value);sessionFor(kind).resize(a.getInt(0),a.getInt(1))};attach(kind,true);if(termKind==kind)w.evaluateJavascript("if(window.term){term.focus();}",null)})}}
   w.loadUrl("file:///android_asset/terminal.html")
   if(kind=="manual")webManual=w else webAgent=w
   return w
 }
 fun setTermStatus(ended:Boolean=false){if(!::status.isInitialized)return;val st=peekSession(termKind)?.state;status.text=when{ended||st=="encerrada"->"● ENCERRADA";st=="iniciando"||st=="nova"||st==null->"● INICIANDO…";st=="manutencao"->"● MANUTENÇÃO";termKind=="agent"&&agentKind()=="codex"->"● CODEX";else->UiNav.statusLabel(termKind,activeProvider(),false)};status.setTextColor(if(ended||st=="encerrada")Color.rgb(255,138,128) else if(st=="iniciando"||st=="nova"||st==null||st=="manutencao")Color.rgb(255,196,150) else Color.rgb(145,212,157))}
 private fun showTerminalHistory(kind:String){val content=TextView(this).apply{text=peekSession(kind)?.historyText().orEmpty().let{if(it.length>120000)"[mostrando os ultimos 120 mil caracteres]\n"+it.takeLast(120000) else it}.ifBlank{"Ainda nao ha saida nesta sessao."};setTextIsSelectable(true);setTextColor(Color.rgb(232,232,235));textSize=12f;typeface=android.graphics.Typeface.MONOSPACE;setPadding(dp(14),dp(12),dp(14),dp(12))};val sc=ScrollView(this).apply{addView(content)};AlertDialog.Builder(this).setTitle("Histórico do terminal").setView(sc).setNeutralButton("Copiar"){_,_->val cm=getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager;cm.setPrimaryClip(android.content.ClipData.newPlainText("ALFORGE histórico",content.text));Toast.makeText(this,"Histórico copiado",Toast.LENGTH_SHORT).show()}.setPositiveButton("Fechar",null).show()}
 private fun switchAgent(next:String){
  if(next=="codex"&&!SetupManager(this,{},{_,_,_->}).codexInstalled()){
   AlertDialog.Builder(this).setMessage("Baixar Codex (~166 MB; ~436 MB instalado). Depois, entre na sua conta ChatGPT pelo terminal?").setNegativeButton("Cancelar",null).setPositiveButton("Instalar"){_,_->
    stopSessions();TerminalService.start(this)
    val box=LinearLayout(this).apply{orientation=1;setPadding(dp(20),dp(12),dp(20),dp(12))};val label=TextView(this).apply{text="Preparando Codex…"};val bar=ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal).apply{max=1000};box.addView(label);box.addView(bar)
    val dialog=AlertDialog.Builder(this).setTitle("Instalando Codex").setView(box).setCancelable(false).create();dialog.show()
    Thread{try{SetupManager(this@MainActivity,{},{name,n,total->runOnUiThread{if(isDestroyed||isFinishing)return@runOnUiThread;val mb=n/1_000_000;label.text=if(total>0)"$name — $mb / ${total/1_000_000} MB (${(n*100/total).coerceIn(0,100)}%)" else "$name — $mb MB";if(total>0)bar.progress=((n*1000)/total).toInt().coerceIn(0,1000)}}).installCodex();getSharedPreferences("app",0).edit().putString("agent_kind","codex").apply();TerminalSession.current?.stop();runOnUiThread{stopTerminalService();if(isDestroyed||isFinishing)return@runOnUiThread;dialog.dismiss();downloadUsedAt=0;envUsedAt=0;showTerminal("agent")}}catch(e:Throwable){runOnUiThread{stopTerminalService();if(isDestroyed||isFinishing)return@runOnUiThread;dialog.dismiss();AlertDialog.Builder(this@MainActivity).setTitle("Falha ao instalar Codex").setMessage(e.message?:"Erro desconhecido").setPositiveButton("Tentar de novo"){_,_->switchAgent("codex")}.setNegativeButton("Fechar",null).show()}}}.start()
   }.show();return
  }
  if(next==agentKind()){showTerminal("agent");return} // voltar do Manual nao mata a sessao
  getSharedPreferences("app",0).edit().putString("agent_kind",next).apply();TerminalSession.current?.stop();showTerminal("agent")
 }
 fun showTerminal(kind:String=termKind){
   termKind=kind;screen="terminal";startBridgeWatch()
   if(kind=="agent"&&agentKind()=="claude"&&activeProvider().isBlank()){showProviders();return}
   val root=LinearLayout(this).apply{orientation=1;setPadding(dp(8),dp(6),dp(8),dp(8));setBackgroundColor(Color.rgb(7,7,8))}
   val head=LinearLayout(this).apply{gravity=Gravity.CENTER_VERTICAL;setPadding(dp(12),dp(6),dp(6),dp(6));background=surface(Color.rgb(18,18,20),Color.rgb(48,48,52),14)}
   head.addView(TextView(this).apply{text="ALFORGE";setTextColor(Color.rgb(255,122,0));textSize=17f;typeface=android.graphics.Typeface.DEFAULT_BOLD;setSingleLine(true);setPadding(0,0,dp(10),0)})
   status=TextView(this).apply{text="● INICIANDO…";setTextColor(Color.rgb(255,196,150));setSingleLine(true);ellipsize=android.text.TextUtils.TruncateAt.END;textSize=12f;typeface=android.graphics.Typeface.DEFAULT_BOLD;background=surface(Color.rgb(20,34,24),Color.rgb(42,84,54),20);setPadding(dp(10),dp(6),dp(10),dp(6))}
   head.addView(status,LinearLayout.LayoutParams(0,-2,1f).apply{setMargins(0,0,dp(6),0)})
   head.addView(Button(this).apply{tag="icon";text="🔑";contentDescription="Chaves de API";setOnClickListener{showProviders()}})
   head.addView(Button(this).apply{tag="icon";text="📁";contentDescription="Arquivos";setOnClickListener{showFiles()}})
   head.addView(Button(this).apply{tag="icon";text="🛒";contentDescription="Loja de ferramentas";setOnClickListener{showStore()}})
   head.addView(Button(this).apply{tag="icon";text="⚙";contentDescription="Configurações";setOnClickListener{showConfig()}})
   root.addView(head)
   val tabs=LinearLayout(this).apply{gravity=Gravity.CENTER_VERTICAL}
   val pill=LinearLayout(this).apply{orientation=0;gravity=Gravity.CENTER;setPadding(dp(3),dp(3),dp(3),dp(3));background=surface(Color.rgb(16,16,18),Color.rgb(44,44,48),16)}
   fun agentButton(k:String,label:String):Button{val active=kind=="agent"&&agentKind()==k;return Button(this).apply{tag="agent-pill";text=label;contentDescription="Agente $label";isAllCaps=false;minHeight=dp(42);minimumHeight=dp(42);setPadding(dp(4),0,dp(4),0);background=if(active)surface(if(k=="claude")Color.rgb(255,122,0) else Color.rgb(245,245,247),0,13)else surface(Color.TRANSPARENT,0,13);setTextColor(if(active)if(k=="claude")Color.rgb(24,12,0) else Color.rgb(17,17,17) else Color.rgb(185,185,191));if(active)typeface=android.graphics.Typeface.DEFAULT_BOLD;textSize=13f;setOnClickListener{if(kind!="agent"||agentKind()!=k)switchAgent(k)}}}
   pill.addView(agentButton("claude","✳ Claude"),LinearLayout.LayoutParams(0,-2,1f));pill.addView(agentButton("codex","⬢ Codex"),LinearLayout.LayoutParams(0,-2,1f));tabs.addView(pill,LinearLayout.LayoutParams(0,-2,1.7f).apply{setMargins(0,0,dp(6),0)})
   tabs.addView(Button(this).apply{text="⌨ Manual";tag=if(kind=="manual")"tabActive" else "tab";setOnClickListener{if(kind!="manual")showTerminal("manual")}},LinearLayout.LayoutParams(0,-2,1f))
   root.addView(tabs,LinearLayout.LayoutParams(-1,-2).apply{setMargins(0,dp(6),0,dp(6))})
   val existed=(if(kind=="manual")webManual else webAgent)!=null
   web=webFor(kind)
   (web.parent as? android.view.ViewGroup)?.removeView(web)
   root.addView(web,LinearLayout.LayoutParams(-1,0,1f))
   val keyScroll=HorizontalScrollView(this).apply{isHorizontalScrollBarEnabled=false;setBackground(surface(Color.rgb(17,18,19),Color.rgb(48,48,48)))}
   val keys=LinearLayout(this)
   for(k in listOf("ESC","TAB","CTRL","^C","^D","↑","↓","←","→","HOME","END","PgUp","PgDn","⧉ Copiar","📋 Colar","⬇ Fim","Histórico")){
     keys.addView(Button(this).apply{text=k;isFocusable=false;if(k=="CTRL")ctrlButton=this;setOnClickListener{if(k=="Histórico"){showTerminalHistory(kind);return@setOnClickListener};if(k=="⧉ Copiar"){web.evaluateJavascript("window.copySelection&&window.copySelection()",null);return@setOnClickListener};if(k=="📋 Colar"){val cm=getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager;val t=cm.primaryClip?.getItemAt(0)?.coerceToText(this@MainActivity)?.toString().orEmpty();if(t.isEmpty())Toast.makeText(this@MainActivity,"Nada copiado ainda",Toast.LENGTH_SHORT).show() else if(PasteGuard.needsConfirm(t))AlertDialog.Builder(this@MainActivity).setTitle("Colar texto grande?").setMessage("${PasteGuard.lineCount(t)} linhas • ${t.length} caracteres\n\n${PasteGuard.preview(t)}…\n\nQuebras de linha internas podem enviar Enter em programas sem bracketed paste. Confira antes de enviar: colar nao deve executar sozinho.").setNegativeButton("Cancelar",null).setPositiveButton("Colar"){_,_->web.evaluateJavascript("window.pasteText("+org.json.JSONObject.quote(PasteGuard.sanitize(t))+")",null)}.show() else web.evaluateJavascript("window.pasteText("+org.json.JSONObject.quote(PasteGuard.sanitize(t))+")",null);return@setOnClickListener};if(k=="⬇ Fim"){web.evaluateJavascript("window.scrollBottom&&window.scrollBottom()",null);return@setOnClickListener};val s=when(k){"ESC"->"\u001b";"TAB"->"\t";"CTRL"->{ctrl.toggle(kind);refreshCtrlButton();""};"^C"->"\u0003";"^D"->"\u0004";"↑"->"\u001b[A";"↓"->"\u001b[B";"←"->"\u001b[D";"→"->"\u001b[C";"HOME"->"\u001b[H";"END"->"\u001b[F";"PgUp"->"\u001b[5~";else->"\u001b[6~"};sessionFor(kind).write(s)}},LinearLayout.LayoutParams(-2,-2).apply{setMargins(dp(2),dp(4),dp(2),dp(4))})
   }
   keyScroll.addView(keys);root.addView(keyScroll)
   val shortcutScroll=HorizontalScrollView(this).apply{isHorizontalScrollBarEnabled=false;setBackground(surface(Color.rgb(14,14,15),Color.rgb(48,48,48)))}
   val shortcutBar=LinearLayout(this)
   val shortcuts=if(kind=="manual")listOf("neofetch" to "neofetch","IDE micro" to "micro","💾 ^S" to "\u0013","Sair ^Q" to "\u0011","ls" to "ls -la","tree" to "tree -L 2","Python" to "python3 --version","Git status" to "git status","Limpar" to "clear","Workspace" to "cd /root/workspace","Ajuda" to "ajuda")
     else Shortcuts.all(getSharedPreferences("app",0).getString("shortcuts_custom",""))
   for((label,cmd) in shortcuts){
     shortcutBar.addView(Button(this).apply{tag="shortcut";text=label;isFocusable=false;contentDescription="Atalho: $label";setOnClickListener{if(cmd.length==1&&cmd[0].isISOControl())sessionFor(kind).write(cmd) else sessionFor(kind).write(cmd+"\r");web.evaluateJavascript("if(window.term)term.scrollToBottom()",null)}},LinearLayout.LayoutParams(-2,-2).apply{setMargins(dp(2),dp(4),dp(2),dp(4))})
   }
   shortcutScroll.addView(shortcutBar);root.addView(shortcutScroll)
   val controls=LinearLayout(this)
   controls.addView(Button(this).apply{tag="danger";text="■ Encerrar";setOnClickListener{sessionEpoch.next(kind);sessionFor(kind).stop();stopServiceIfIdle();setTermStatus(true)}},LinearLayout.LayoutParams(0,-2,1f).apply{setMargins(0,dp(6),dp(4),0)})
   controls.addView(Button(this).apply{tag="primary";text="↻ Nova sessão";setOnClickListener{sessionFor(kind).stop();TerminalService.start(this@MainActivity);attach(kind,false);setTermStatus(false)}},LinearLayout.LayoutParams(0,-2,1f).apply{setMargins(dp(4),dp(6),0,0)})
   root.addView(controls);setContentView(root);refreshCtrlButton();setTermStatus()
   // Consentimento com a UI ja visivel atras (sem janela preta).
   if(kind=="agent"){
     val prefs=getSharedPreferences("app",0)
     if(PermissionModes.valid(prefs.getString("permission_mode","bypassPermissions"))=="bypassPermissions"&&!prefs.getBoolean("bypass_consent",false)){
       AlertDialog.Builder(this).setTitle("O agente executa sem pedir")
         .setMessage("No modo padrao, o agente cria arquivos e roda comandos no Linux do app SEM pedir confirmacao a cada acao.\n\nImportante: esse Linux NAO e uma sandbox isolada. Codigo executado pelo agente (ou de um projeto que voce abrir) roda com as permissoes do ALFORGE e pode alterar arquivos do ambiente e gastar sua cota de API. Use so projetos em que voce confia.\n\nSua chave fica criptografada no Android e e enviada somente ao provedor que voce escolheu.")
         .setPositiveButton("Entendi, executar sem pedir"){_,_->prefs.edit().putBoolean("bypass_consent",true).commit();showTerminal("agent")}
         .setNeutralButton("Perguntar tudo"){_,_->prefs.edit().putString("permission_mode","manual").putBoolean("bypass_consent",true).commit();TerminalSession.current?.stop();showTerminal("agent")}
         .setNegativeButton("Agora nao"){_,_->showProviders()}
         .setCancelable(false).show()
       return
     }
   }
   TerminalService.start(this)
   if(existed&&pageLoaded[kind]==true){attach(kind,false);web.post{web.requestFocus();web.evaluateJavascript("if(window.term){window.fitNow();term.refresh(0,term.rows-1);term.focus();}",null);val imm=getSystemService(android.content.Context.INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager;imm.showSoftInput(web,0)}}
   val pollKind=kind;fun poll(n:Int){if(isDestroyed||screen!="terminal"||termKind!=pollKind||n<=0)return;setTermStatus();Handler(Looper.getMainLooper()).postDelayed({poll(n-1)},700)};poll(40)
 }
 /** Feedback visual do CTRL armado da aba atual. */
 fun refreshCtrlButton(){val b=ctrlButton?:return;val armed=ctrl.isArmed(termKind);b.text=if(armed)"CTRL●" else "CTRL";b.setTextColor(if(armed)Color.rgb(255,122,0) else Color.rgb(238,238,240));b.background=btnBg(if(armed)Color.rgb(84,48,16) else Color.rgb(28,29,31),if(armed)Color.rgb(255,122,0) else Color.rgb(66,66,70),Color.rgb(84,48,16),10)}
 fun stopTerminalService(){if(TerminalService.isRunning)runCatching{startService(Intent(this,TerminalService::class.java).setAction(TerminalService.ACTION_STOP))}}
 fun stopServiceIfIdle(){if(TerminalSession.current?.running()!=true&&TerminalSession.manualSession?.running()!=true&&storeBusy.isEmpty())stopTerminalService()}
 private fun cancelJsOut(kind:String){jsOut.remove(kind)?.let{it.timer?.let{t->bridgeHandler.removeCallbacks(t)};it.queued.clear();it.busy=false}}
 private fun queueTerminalOutput(kind:String,w:WebView,data:String){
  val state=jsOut.getOrPut(kind){JsOut()};state.queued.append(data)
  if(state.busy||state.timer!=null)return
  val timer=Runnable{state.timer=null;flushTerminalOutput(kind,w,state)};state.timer=timer;bridgeHandler.postDelayed(timer,20)
 }
 private fun flushTerminalOutput(kind:String,w:WebView,state:JsOut){
  if(jsOut[kind]!==state||(if(kind=="manual")webManual else webAgent)!==w){state.queued.clear();state.busy=false;return}
  if(state.busy||state.queued.isEmpty()||isDestroyed)return
  var cut=state.queued.lastIndexOf(");",32768);if(cut<0)cut=state.queued.indexOf(");")+2 else cut+=2;val batch=state.queued.substring(0,cut);state.queued.delete(0,cut);state.busy=true
  w.evaluateJavascript(batch){state.busy=false;if(state.queued.isNotEmpty()&&jsOut[kind]===state&&(if(kind=="manual")webManual else webAgent)===w)flushTerminalOutput(kind,w,state)}
 }
 fun attach(kind:String=termKind,replay:Boolean=true){
   if(kind=="agent"){val p=getSharedPreferences("app",0);if(PermissionModes.valid(p.getString("permission_mode","bypassPermissions"))=="bypassPermissions"&&!p.getBoolean("bypass_consent",false))return}
   val s=sessionFor(kind);val w=webFor(kind);val epoch=sessionEpoch.next(kind)
   s.onExit={runOnUiThread{if(!isDestroyed&&sessionEpoch.isCurrent(kind,epoch)){envUsedAt=0;downloadUsedAt=0;stopServiceIfIdle();if(termKind==kind)setTermStatus(true)}}}
   s.setOutput{data->runOnUiThread{if(!isDestroyed&&(if(kind=="manual")webManual else webAgent)===w)queueTerminalOutput(kind,w,"window.output(\'$data\');")}}
   Thread{var lockWait=0;while(!s.running()&&!com.offtec.claudeterminal.core.MaintenanceLock.isFree()&&lockWait<50&&!isDestroyed&&sessionEpoch.isCurrent(kind,epoch)){Thread.sleep(100);lockWait++};if(isDestroyed||!sessionEpoch.isCurrent(kind,epoch))return@Thread;if(replay)s.replayHistory{runOnUiThread{if(!isDestroyed&&(if(kind=="manual")webManual else webAgent)===w){cancelJsOut(kind);w.evaluateJavascript("if(window.term){term.reset();window.fitNow();}",null)}}};s.start();s.attachReadThread(false);runOnUiThread{if(bridgeFallback&&!isDestroyed){bridgeHandler.removeCallbacks(bridgePoll);bridgeHandler.post(bridgePoll)}};if(s.state=="manutencao"){var waited=0;while(!com.offtec.claudeterminal.core.MaintenanceLock.isFree()&&waited<600){val released=com.offtec.claudeterminal.core.MaintenanceLock.forceReleaseStale(Long.MAX_VALUE);if(released!=null)s.emitText("\r\n[ALFORGE] Manutencao travada liberada ($released; thread encerrada).\r\n");if(com.offtec.claudeterminal.core.MaintenanceLock.isFree())break;Thread.sleep(1000);waited++}
     // Apos a espera: nao ressuscita sessao morta/trocada nem toca UI destruida.
     if(!isDestroyed&&sessionEpoch.isCurrent(kind,epoch)&&peekSession(kind)===s&&com.offtec.claudeterminal.core.MaintenanceLock.isFree()&&!s.running()){s.start();s.attachReadThread(false);runOnUiThread{if(!isDestroyed&&screen=="terminal"&&termKind==kind)setTermStatus()}}}}.apply{name="offtec-session-start";isDaemon=true;start()}
 }

 fun showStore(){storePoll?.let{storeHandler.removeCallbacks(it)};storeViews.clear();screen="store"
   val root=page("Loja de ferramentas","Loja","Grátis • download oficial verificado • só baixa o que você quiser")
   
   val search=EditText(this).apply{hint="🔎  Buscar ferramenta…";setTextColor(Color.WHITE);setHintTextColor(Color.GRAY)}
   lateinit var searchDebounce:Runnable
   root.addView(search)
   val sc=ScrollView(this);val box=LinearLayout(this).apply{orientation=1};sc.addView(box);root.addView(sc,LinearLayout.LayoutParams(-1,0,1f))
   fun render(){
     storeViews.clear();box.removeAllViews()
     val mgr=SetupManager(this@MainActivity,{},{_,_,_->})
     for(cat in ToolStore.categories){
       val items=ToolStore.visible(search.text.toString()).filter{it.category==cat}
       if(items.isEmpty())continue
       box.addView(TextView(this).apply{text="$cat  •  ${items.size}";setTextColor(Color.rgb(255,154,54));textSize=15f;typeface=android.graphics.Typeface.DEFAULT_BOLD;setPadding(dp(2),dp(16),0,dp(8))})
       for(t in items){
         val card=card()
         val titleRow=LinearLayout(this).apply{gravity=Gravity.CENTER_VERTICAL}
         titleRow.addView(TextView(this).apply{text=t.name;setTextColor(Color.WHITE);textSize=16f;typeface=android.graphics.Typeface.DEFAULT_BOLD},LinearLayout.LayoutParams(0,-2,1f))
         titleRow.addView(TextView(this).apply{text=ToolStore.sizeLabel(t);setTextColor(Color.rgb(255,196,150));textSize=11.5f;background=surface(Color.rgb(36,26,18),Color.rgb(96,64,38),20);setPadding(dp(10),dp(4),dp(10),dp(4))})
         card.addView(titleRow)
         card.addView(TextView(this).apply{text=t.desc+ToolStore.dependencyNote(t);setTextColor(Color.rgb(190,190,196));textSize=13f;setPadding(0,dp(6),0,dp(10))})
         val installed=mgr.toolInstalled(t.id)
         val busy=storeBusy.state(t.id)
         val progress=ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal).apply{max=1000;visibility=if(busy!=null)View.VISIBLE else View.GONE;if(busy!=null&&busy.fraction>=0)progress=busy.fraction}
         val info=TextView(this).apply{setTextColor(Color.GRAY);textSize=12f;text=busy?.info.orEmpty()}
         card.addView(TextView(this).apply{text=when{busy!=null->"⏳ Instalando…";installed->"✓ Instalado";t.core->"⚠ Precisa reparo";else->"Não instalado"};setTextColor(if(installed||t.core)Color.rgb(145,212,157) else Color.rgb(150,150,156));textSize=12f;typeface=android.graphics.Typeface.DEFAULT_BOLD;setPadding(0,0,0,dp(8))})
         val action=Button(this).apply{
           tag=if(installed&&!t.core)"danger" else "primary"
           text=when{busy!=null->busy.label;t.core&&installed->"✓ Já vem no app";t.core->"🔧 Reparar no Setup";installed->"Remover";else->"⬇  Instalar (${t.downloadMb} MB)"}
           isEnabled=busy==null&&!(t.core&&installed)
           setOnClickListener{
             if(storeBusy.state(t.id)!=null)return@setOnClickListener
             if(t.core){showSetup();return@setOnClickListener}
             if(mgr.toolInstalled(t.id)){
               val dependents=ToolStore.dependents(t.id).filter{mgr.toolInstalled(it.id)};if(dependents.isNotEmpty()){info.text="Remova ${dependents.joinToString("/") {it.name}} antes de ${t.name} (dependem dele).";return@setOnClickListener}
               AlertDialog.Builder(this@MainActivity).setMessage("Remover ${t.name}? Seus arquivos e projetos não são apagados.")
                 .setNegativeButton("Cancelar",null)
                 .setPositiveButton("Remover"){_,_->if(!storeBusy.tryStart(t.id,"Removendo…"))return@setPositiveButton;isEnabled=false;text="Removendo…";info.text="Removendo…";Thread{val owner="loja-remover-${t.id}";val ok=if(!MaintenanceLock.acquireWait(owner,300_000))false else try{runOnUiThread{stopSessions()};Thread.sleep(300);runCatching{SetupManager(this@MainActivity,{},{_,_,_->}).removeOptionalHeld(t.id)}.getOrDefault(false)}finally{MaintenanceLock.release(owner)};if(ok){envUsedAt=0;downloadUsedAt=0};storeBusy.finish(t.id);runOnUiThread{if(isDestroyed)return@runOnUiThread;Toast.makeText(this@MainActivity,if(ok)"${t.name} removido" else "Falha ao remover ${t.name}",Toast.LENGTH_LONG).show();if(screen=="store")render()}}.start()}
                 .show()
               return@setOnClickListener
             }
             if(t.needs.isNotEmpty()&&!mgr.toolInstalled(t.needs)){info.text=ToolStore.dependencyMessage(t);return@setOnClickListener}
             AlertDialog.Builder(this@MainActivity).setTitle("Instalar ${t.name}?").setMessage("A instalacao encerra as sessoes do Agente e do Manual (a conversa atual se perde). Seus arquivos e projetos ficam.").setNegativeButton("Cancelar",null).setPositiveButton("Instalar"){_,_->installTool(t,this@apply,progress,info,{render()})}.show();return@setOnClickListener
           }
         }
         card.addView(action);card.addView(progress);card.addView(info);if(busy!=null)storeViews[t.id]=Triple(action,progress,info) else storeViews.remove(t.id)
         box.addView(card,cardLp())
       }
     }
     if(box.childCount==0)box.addView(TextView(this).apply{text="🔎  Nenhuma ferramenta encontrada.\nTente outro nome, ex.: Java, Go, apk.";setTextColor(Color.rgb(170,170,176));textSize=14f;setPadding(dp(4),dp(24),0,0)})
     styleTree(box)
   }
   searchDebounce=Runnable{render()}
   search.addTextChangedListener(object:android.text.TextWatcher{
     override fun afterTextChanged(s:android.text.Editable?){search.removeCallbacks(searchDebounce);search.postDelayed(searchDebounce,250)}
     override fun beforeTextChanged(s:CharSequence?,a:Int,b:Int,c:Int){}
     override fun onTextChanged(s:CharSequence?,a:Int,b:Int,c:Int){}
   })
   render()
   setContentView(root)
   val poll=object:Runnable{override fun run(){if(isDestroyed||screen!="store")return;for((id,views) in storeViews.toMap()){val st=storeBusy.state(id);if(st!=null){views.first.isEnabled=false;views.first.text=st.label;views.second.visibility=View.VISIBLE;if(st.fraction>=0)views.second.progress=st.fraction;views.third.text=st.info}};storeHandler.postDelayed(this,700)}};storePoll=poll;storeHandler.post(poll)
 }
 fun installTool(t:com.offtec.claudeterminal.core.ToolStore.Tool,action:Button,progress:ProgressBar,info:TextView,render:()->Unit){
   if(!storeBusy.tryStart(t.id,"Instalando…"))return
   // Estado visual IMEDIATO (antes de esperar lock): botao/progresso vivos
   // mesmo se outra manutencao estiver segurando a fila.
   action.isEnabled=false;action.text="Instalando…";progress.visibility=View.VISIBLE;progress.progress=0;info.text="Aguardando manutencao livre…";storeBusy.update(t.id,"Aguardando manutencao livre…",0)
   Thread{
     if(!MaintenanceLock.acquireWait("loja-${t.id}",300_000)){storeBusy.finish(t.id);runOnUiThread{if(!isDestroyed&&screen=="store"){Toast.makeText(this@MainActivity,"Manutencao ocupada; tente novamente.",Toast.LENGTH_LONG).show();render()}};return@Thread}
     try{
       // Lock ja nosso ANTES de matar sessoes: sem janela p/ terminal subir.
       runOnUiThread{if(!isDestroyed){stopSessions();info.text="Baixando…";storeBusy.update(t.id,"Baixando…",0);TerminalService.start(this@MainActivity)}}
       Thread.sleep(300)
       var lastUi=0L;SetupManager(this@MainActivity,{msg->storeBusy.update(t.id,msg.trim(),storeBusy.state(t.id)?.fraction?:-1);val now=System.currentTimeMillis();if(now-lastUi>200){lastUi=now;runOnUiThread{if(!isDestroyed&&screen=="store")info.text=msg.trim()}}},{name,n,total->val frac=if(total>0)((n.coerceAtMost(total)*1000)/total).toInt() else -1;val label=if(total>0)"$name — ${n/1_000_000} / ${total/1_000_000} MB" else "$name — ${n/1_000_000} MB";storeBusy.update(t.id,label,frac);val now2=System.currentTimeMillis();if(now2-lastUi>200||frac>=1000){lastUi=now2;runOnUiThread{if(!isDestroyed&&screen=="store"){info.text=label;if(frac>=0)progress.progress=frac}}}}).installOptionalHeld(t.id);envUsedAt=0;downloadUsedAt=0
       storeBusy.finish(t.id);runOnUiThread{if(isDestroyed)return@runOnUiThread;stopServiceIfIdle();Toast.makeText(this@MainActivity,"${t.name} instalado ✓ — o agente reinicia ao abrir o terminal",Toast.LENGTH_LONG).show();if(screen=="store")render()}
     }catch(e:Throwable){
       storeBusy.finish(t.id);runOnUiThread{if(isDestroyed)return@runOnUiThread;stopServiceIfIdle();action.isEnabled=true;action.text="Tentar novamente";progress.visibility=View.GONE;info.text="Falha ao baixar/instalar ${t.name}: ${e.message}";if(screen=="store")AlertDialog.Builder(this@MainActivity).setTitle("Falha na Loja: ${t.name}").setMessage(e.message?:"Erro desconhecido").setNegativeButton("Fechar"){_,_->render()}.setPositiveButton("Tentar novamente"){_,_->installTool(t,action,progress,info,render)}.show()}
     }finally{MaintenanceLock.release("loja-${t.id}")}
   }.start()
 }
 fun showProviders(){
  screen="providers"
  val root=page("Chaves de API","Chaves","Cole a chave, escolha o modelo, toque em Salvar e usar")
  val prefs=getSharedPreferences("providers",0);val vault=ProviderVault(this)
  val activeId=prefs.getString("active_provider","").orEmpty()
  val banner=card()
  if(activeProvider().isBlank()){
   banner.background=surface(Color.rgb(34,24,14),Color.rgb(255,122,0),16)
   banner.addView(TextView(this).apply{text="🔑  Falta só a chave gratuita";setTextColor(Color.rgb(255,196,150));textSize=15f;typeface=android.graphics.Typeface.DEFAULT_BOLD})
   banner.addView(TextView(this).apply{text="Crie uma chave grátis no site de um provedor abaixo, cole no campo e toque em Salvar e usar. Ela fica criptografada no Android e é enviada somente ao provedor escolhido, para gerar as respostas. Os limites gratuitos variam por provedor e modelo.";setTextColor(Color.rgb(220,220,224));textSize=13f;setPadding(0,dp(6),0,0)})
  }else{
   banner.background=surface(Color.rgb(18,32,22),Color.rgb(42,84,54),16)
   banner.addView(TextView(this).apply{text="✓  Ativo:${activeProvider()}";setTextColor(Color.rgb(145,212,157));textSize=15f;typeface=android.graphics.Typeface.DEFAULT_BOLD})
   banner.addView(TextView(this).apply{text="O agente já usa este provedor. Troque abaixo quando quiser.";setTextColor(Color.rgb(200,200,205));textSize=13f;setPadding(0,dp(6),0,0)})
  }
  root.addView(banner,cardLp())
  val sc=ScrollView(this);val box=LinearLayout(this).apply{orientation=1};sc.addView(box);root.addView(sc,LinearLayout.LayoutParams(-1,0,1f))
  for(id in listOf("gemini","groq","nvidia","inferway")){
   val label=when(id){"gemini"->"Google Gemini";"groq"->"Groq";"inferway"->"Inferway (Qwen sem censura)";else->"NVIDIA NIM"}
   val c=card()
   val head=LinearLayout(this).apply{gravity=Gravity.CENTER_VERTICAL}
   head.addView(TextView(this).apply{text=label;setTextColor(Color.WHITE);textSize=17f;typeface=android.graphics.Typeface.DEFAULT_BOLD},LinearLayout.LayoutParams(0,-2,1f))
   if(id==activeId&&vault.get(id).isNotBlank())head.addView(TextView(this).apply{text="● ATIVO";setTextColor(Color.rgb(145,212,157));textSize=11f;typeface=android.graphics.Typeface.DEFAULT_BOLD;background=surface(Color.rgb(20,34,24),Color.rgb(42,84,54),20);setPadding(dp(10),dp(4),dp(10),dp(4))})
   c.addView(head)
   val guide=ProviderCore.providerGuide(id);if(guide.isNotBlank())c.addView(TextView(this).apply{text=guide;setTextColor(Color.rgb(200,200,205));textSize=13f;setPadding(0,dp(6),0,dp(2))});c.addView(Button(this).apply{text="Abrir site para criar chave grátis";setOnClickListener{runCatching{startActivity(Intent(Intent.ACTION_VIEW,android.net.Uri.parse(ProviderCore.providerUrl(id))))}}})
   c.addView(label("CHAVE DE API"))
   val key=EditText(this).apply{hint="Cole a chave (${ProviderCore.mask(vault.get(id))})";inputType=android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD}
   c.addView(key)
   c.addView(label("MODELO"))
   val model=Spinner(this);val models=ProviderCore.presetModels(id)
   model.adapter=ArrayAdapter(this,android.R.layout.simple_spinner_dropdown_item,models.map{ProviderCore.modelLabel(id,it)})
   model.setSelection(models.indexOf(prefs.getString("$id.model","")).coerceAtLeast(0));c.addView(model)
   val info=TextView(this).apply{setTextColor(Color.rgb(255,196,150));textSize=13f;setPadding(0,dp(8),0,dp(8))};c.addView(info)
   fun paidNote(){info.text=if(ProviderCore.isPaidModel(id,models.getOrElse(model.selectedItemPosition){""}))"⚠ Modelo PAGO, sem cota grátis: só use se tiver saldo no Inferway. A rotação automática nunca cai nele sozinha." else ""}
   model.onItemSelectedListener=object:android.widget.AdapterView.OnItemSelectedListener{override fun onItemSelected(p:android.widget.AdapterView<*>?,v:android.view.View?,pos:Int,mid:Long){paidNote()}override fun onNothingSelected(p:android.widget.AdapterView<*>?){}};paidNote()
   c.addView(Button(this).apply{tag="primary";text="Salvar e usar";setOnClickListener{
    val secret=key.text.toString().trim().ifBlank{vault.get(id)}
    if(secret.isBlank()){info.text="Cole uma chave de API para continuar.";return@setOnClickListener}
    val selected=models[model.selectedItemPosition];isEnabled=false;info.text="Testando chave…"
    Thread{val result=try{val base=ProviderCore.presetBase(id);if(id=="inferway"){val conn=URL("$base/models").openConnection() as HttpURLConnection;try{conn.connectTimeout=15000;conn.readTimeout=15000;conn.requestMethod="GET";conn.instanceFollowRedirects=false;conn.setRequestProperty("User-Agent","Alforge/2.9.5-teste");conn.setRequestProperty("Authorization","Bearer $secret");val code=conn.responseCode;if(code !in 200..299)ProviderCore.httpError(code,label,selected)else{val listed=runCatching{val buf=ByteArray(262144);var total=0;conn.inputStream.use{inp->while(total<buf.size){val n=inp.read(buf,total,buf.size-total);if(n<0)break;total+=n}};ProviderCore.openAiModels(String(buf,0,total,Charsets.UTF_8))}.getOrDefault(emptyList());if(listed.isNotEmpty()&&selected !in listed)"Modelo não listado para esta chave no Inferway. Confira o console." else "OK"}}finally{conn.disconnect()}}else{val endpoint=if(id=="gemini")"$base/models/${selected}:generateContent" else "$base/chat/completions";val conn=URL(endpoint).openConnection() as HttpURLConnection;try{conn.connectTimeout=15000;conn.readTimeout=15000;conn.requestMethod="POST";conn.doOutput=true;conn.instanceFollowRedirects=false;conn.setRequestProperty("User-Agent","Alforge/2.9.5-teste");conn.setRequestProperty("Content-Type","application/json");if(id=="gemini")conn.setRequestProperty("x-goog-api-key",secret)else conn.setRequestProperty("Authorization","Bearer $secret");val body=if(id=="gemini")"{\"contents\":[{\"parts\":[{\"text\":\"ok\"}]}],\"generationConfig\":{\"maxOutputTokens\":1}}" else "{\"model\":\"$selected\",\"messages\":[{\"role\":\"user\",\"content\":\"ok\"}],\"max_tokens\":1}";conn.outputStream.use{it.write(body.toByteArray())};val code=conn.responseCode;if(code !in 200..299)ProviderCore.httpError(code,label,selected)else "OK"}finally{conn.disconnect()}}}catch(_:Exception){"Falha de rede. Verifique a conexão e tente novamente."}
     runOnUiThread{if(isDestroyed||isFinishing)return@runOnUiThread;if(result=="OK"){vault.put(id,secret);prefs.edit().putString("$id.model",selected).putString("$id.base",ProviderCore.presetBase(id)).putString("active_provider",id).apply();TerminalSession.current?.stop();Toast.makeText(this@MainActivity,"✓ $label ativo. Toque em Abrir terminal.",Toast.LENGTH_LONG).show();showProviders()}else{isEnabled=true;info.text=result;if(result.contains("429")||result.contains("rede",true)||result.contains("conexão",true))AlertDialog.Builder(this@MainActivity).setTitle("Não foi possível testar a chave").setMessage("${result}\n\nDeseja salvar mesmo assim? A chave pode funcionar quando a rede ou a cota normalizar.").setNegativeButton("Tentar de novo",null).setPositiveButton("Salvar mesmo assim"){_,_->vault.put(id,secret);prefs.edit().putString("$id.model",selected).putString("$id.base",ProviderCore.presetBase(id)).putString("active_provider",id).apply();TerminalSession.current?.stop();Toast.makeText(this@MainActivity,"Chave salva. Você pode testar novamente depois.",Toast.LENGTH_LONG).show();showProviders()}.show()}}}.start()
   }})
   if(vault.get(id).isNotBlank())c.addView(Button(this).apply{tag="danger";text="Excluir chave salva";setOnClickListener{
     AlertDialog.Builder(this@MainActivity).setTitle("Excluir chave do $label?")
       .setMessage("A chave salva neste aparelho sera apagada. Voce pode colar outra depois.")
       .setNegativeButton("Cancelar",null)
       .setPositiveButton("Excluir"){_,_->vault.remove(id);if(prefs.getString("active_provider","")==id)prefs.edit().remove("active_provider").commit();TerminalSession.current?.stop();Toast.makeText(this@MainActivity,"Chave do $label excluida.",Toast.LENGTH_LONG).show();showProviders()}
       .show()
   }})
   box.addView(c,cardLp())
  }
  box.addView(TextView(this).apply{text="Modelos prontos e pré-configurados — nada para digitar além da chave.";setTextColor(Color.rgb(150,150,156));textSize=12f;setPadding(dp(2),0,0,dp(12))})
  root.addView(Button(this).apply{tag=if(activeProvider().isNotBlank())"primary" else null;text="⌨  Abrir terminal";setOnClickListener{if(activeProvider().isBlank())Toast.makeText(this@MainActivity,"Salve e valide uma chave primeiro.",Toast.LENGTH_LONG).show()else if(setupReady())showTerminal()else showSetup()}})
  setContentView(root)
 }
 fun showConfig(){
  screen="config";val root=page("Configurações","Config","Provedor, permissões, atalhos e ambiente");val sc=ScrollView(this);val box=LinearLayout(this).apply{orientation=1};sc.addView(box);root.addView(sc,LinearLayout.LayoutParams(-1,0,1f))
  val prefs=getSharedPreferences("app",0);val setup=File(filesDir,"setup.done").exists();val rootfs=File(filesDir,"rootfs");val downloads=File(filesDir,"setup")
  MaintenanceLock.holderInfo()?.let{h->if(h.ageMs>120_000){box.addView(Button(this).apply{tag="danger";text="🔓  Liberar manutenção travada";setOnClickListener{AlertDialog.Builder(this@MainActivity).setTitle("Liberar manutenção travada?").setMessage("${h.owner} está ocupando o lock há ${h.ageMs/60_000} min. Se a operação ainda estiver ativa, liberá-la pode interromper uma instalação.").setNegativeButton("Cancelar",null).setPositiveButton("Liberar"){_,_->val released=MaintenanceLock.forceReleaseStale(120_000);Toast.makeText(this@MainActivity,if(released!=null)"Manutenção $released liberada." else "O lock já foi liberado ou mudou.",Toast.LENGTH_LONG).show();if(screen=="config")showConfig()}.show()}})}}
  section(box,"Provedor e modelo");note(box,"Ativo:${activeProvider().ifBlank{" nenhum — salve uma chave em Chaves de API"}}")
  box.addView(Button(this).apply{text="Verificar atualização";setOnClickListener{val b=this;b.isEnabled=false;Thread{val result=runCatching{val c=(URL("https://api.github.com/repos/Mcsd7/alforge/releases/latest").openConnection() as HttpURLConnection).apply{connectTimeout=8000;readTimeout=8000;setRequestProperty("Accept","application/vnd.github+json");setRequestProperty("User-Agent","ALFORGE")};try{check(c.responseCode in 200..299){"GitHub respondeu HTTP ${c.responseCode}"};val body=c.inputStream.bufferedReader().use{it.readText().take(200000)};val json=org.json.JSONObject(body);val tag=json.optString("tag_name");val current=packageManager.getPackageInfo(packageName,0).versionName.orEmpty();val url=json.optString("html_url");Triple(tag,current,url)}finally{c.disconnect()}};runOnUiThread{b.isEnabled=true;if(isDestroyed)return@runOnUiThread;if(result.isFailure)AlertDialog.Builder(this@MainActivity).setTitle("Verificação indisponível").setMessage("Não foi possível consultar as versões do GitHub. Confira a internet e tente novamente.\n${result.exceptionOrNull()?.message.orEmpty()}").setPositiveButton("OK",null).show()else{val(tag,current,url)=result.getOrThrow();if(tag.isBlank())Toast.makeText(this@MainActivity,"GitHub não informou uma versão.",Toast.LENGTH_LONG).show()else if(com.offtec.claudeterminal.core.SetupDownloads.compareVersions(tag,current)>0)AlertDialog.Builder(this@MainActivity).setTitle("Atualização disponível: $tag").setMessage("Versão instalada: $current. A atualização não será baixada automaticamente.").setNegativeButton("Depois",null).setPositiveButton("Abrir release"){_,_->runCatching{startActivity(Intent(Intent.ACTION_VIEW,android.net.Uri.parse(url)))}}.show()else AlertDialog.Builder(this@MainActivity).setMessage("Você está usando $current. Última versão publicada: $tag.").setPositiveButton("OK",null).show()}}}.start()}})
  box.addView(Button(this).apply{text="Copiar diagnóstico";setOnClickListener{val info=packageManager.getPackageInfo(packageName,0);val pp=getSharedPreferences("providers",0);val provider=pp.getString("active_provider","").orEmpty().ifBlank{"nenhum"};val model=if(provider=="nenhum")"—" else pp.getString("$provider.model","").orEmpty().ifBlank{"não definido"};val agent=agentKind();val sess=peekSession("agent")?.state?:"sem sessão";val err=runCatching{File(filesDir,"last-error.txt").takeIf{it.isFile}?.readText()?.trim().orEmpty()}.getOrDefault("");val diagnostic=com.offtec.claudeterminal.core.SetupDownloads.diagnostic(info.versionName?:"?",if(android.os.Build.VERSION.SDK_INT>=28)info.longVersionCode.toInt() else info.versionCode,android.os.Build.VERSION.RELEASE.orEmpty(),"${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}",provider,model,agent,setup,err,FilesCore.formatSize(android.os.StatFs(filesDir.path).availableBytes),sess);val cm=getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager;cm.setPrimaryClip(android.content.ClipData.newPlainText("ALFORGE diagnóstico",diagnostic));Toast.makeText(this@MainActivity,"Diagnóstico copiado (sem chave)",Toast.LENGTH_SHORT).show()}})
  box.addView(Button(this).apply{text="🔑  Abrir chaves de API";setOnClickListener{showProviders()}})
  section(box,"Permissões do agente")
  note(box,"Sem classificador: no modo \"Executar sem pedir\", o agente roda comandos e edita arquivos sem confirmacao e sem gastar cota com verificacoes. O Linux do app NAO e uma sandbox isolada: codigo executado roda com as permissoes do ALFORGE. Use so projetos confiaveis, ou escolha \"Perguntar tudo\" para aprovar cada acao.")
  val permSpinner=Spinner(this);permSpinner.adapter=ArrayAdapter(this,android.R.layout.simple_spinner_dropdown_item,PermissionModes.options.map{it.second})
  permSpinner.setSelection(PermissionModes.options.indexOfFirst{it.first==PermissionModes.valid(prefs.getString("permission_mode","bypassPermissions"))}.coerceAtLeast(0));box.addView(permSpinner)
  box.addView(Button(this).apply{tag="primary";text="Salvar permissões";setOnClickListener{val chosen=PermissionModes.options[permSpinner.selectedItemPosition].first;prefs.edit().putString("permission_mode",chosen).putBoolean("bypass_consent",chosen!="bypassPermissions"||prefs.getBoolean("bypass_consent",false)).commit();TerminalSession.current?.stop();Toast.makeText(this@MainActivity,"Permissões salvas; vale na próxima sessão.",Toast.LENGTH_LONG).show()}})
  section(box,"Atalhos rápidos")
  note(box,"Atalhos padrão já vêm na barra do terminal. Adicione os seus:")
  val custom=Shortcuts.decode(prefs.getString("shortcuts_custom","")).toMutableList()
  val labelInput=EditText(this).apply{hint="Nome do atalho (ex.: Rodar jogo)"};box.addView(labelInput)
  val cmdInput=EditText(this).apply{hint="Comando para o agente (ex.: execute o jogo e corrija erros)"};box.addView(cmdInput)
  val customBox=LinearLayout(this).apply{orientation=1}
  fun refreshCustom(){customBox.removeAllViews();for(item in custom){val line=LinearLayout(this@MainActivity);line.addView(TextView(this@MainActivity).apply{text="• ${item.first}";setTextColor(Color.LTGRAY);textSize=13f},LinearLayout.LayoutParams(0,-2,1f));line.addView(Button(this@MainActivity).apply{text="Remover";setOnClickListener{custom.remove(item);prefs.edit().putString("shortcuts_custom",Shortcuts.encode(custom)).apply();refreshCustom()}});customBox.addView(line)};styleTree(customBox)}
  box.addView(Button(this).apply{tag="primary";text="＋  Adicionar atalho";setOnClickListener{val l=labelInput.text.toString().trim();val c=cmdInput.text.toString().trim();if(l.isBlank()||c.isBlank()){Toast.makeText(this@MainActivity,"Preencha nome e comando.",Toast.LENGTH_SHORT).show()}else{custom.add(l to c);prefs.edit().putString("shortcuts_custom",Shortcuts.encode(custom)).apply();labelInput.setText("");cmdInput.setText("");Toast.makeText(this@MainActivity,"Atalho adicionado.",Toast.LENGTH_SHORT).show();refreshCustom()}}})
  box.addView(customBox);refreshCustom()
  section(box,"Ambiente")
  if(SetupManager(this,{}, {_,_,_->}).codexInstalled())box.addView(Button(this).apply{tag="danger";text="Remover Codex (libera ~436 MB)";setOnClickListener{val removeBtn=this;AlertDialog.Builder(this@MainActivity).setTitle("Remover Codex?").setMessage("Remove apenas os arquivos do Codex. Seus projetos, chaves e login em /root/.codex ficam no aparelho. As sessões serão encerradas.").setNegativeButton("Cancelar",null).setPositiveButton("Remover"){_,_->removeBtn.isEnabled=false;if(agentKind()=="codex")prefs.edit().putString("agent_kind","claude").apply();TerminalSession.current?.stop();stopSessions();Thread{Thread.sleep(250);val ok=SetupManager(this@MainActivity,{}, {_,_,_->}).removeCodex();if(ok){envUsedAt=0;downloadUsedAt=0};runOnUiThread{if(isDestroyed)return@runOnUiThread;Toast.makeText(this@MainActivity,if(ok)"Codex removido. Toque na pílula Codex para baixar de novo." else "Não foi possível remover o Codex.",Toast.LENGTH_LONG).show();if(screen=="config")showConfig()}}.start()}.show()}})
  val tools=File(downloads,"tools.ok").takeIf{it.isFile}?.readText()?.trim()?.replace("\n"," • ")?:if(File(rootfs,"usr/local/bin/python3").exists())"Ferramentas presentes" else "Ferramentas: serão instaladas no Setup"

  val diagnostics=TextView(this).apply{text="ALFORGE ${packageManager.getPackageInfo(packageName,0).versionName}\n${File(filesDir,"versions.txt").takeIf{it.exists()}?.readText()?: "Claude Code/Node: ainda nao registrados"}$tools\nAmbiente: ${if(setup)"pronto" else "nao configurado"}\nArmazenamento: calculando em segundo plano...\nLivre: ${FilesCore.formatSize(android.os.StatFs(filesDir.path).availableBytes)}\nDiagnostico: arch=${System.getProperty("os.arch")}; proot=${File(filesDir,"bin/proot").canExecute()}; rootfs=${rootfs.exists()}; marcador de instalação=$setup";setTextColor(Color.rgb(200,200,205));textSize=12.5f;typeface=android.graphics.Typeface.MONOSPACE;background=surface(Color.rgb(18,18,20),Color.rgb(52,52,56),14);setPadding(dp(14),dp(12),dp(14),dp(12))};box.addView(diagnostics)





  Thread{val r=if(envUsedCache>=0&&System.currentTimeMillis()-envUsedAt<600000)envUsedCache else rootfs.walkTopDown().onEnter{!java.nio.file.Files.isSymbolicLink(it.toPath())}.filter{it.isFile&&!java.nio.file.Files.isSymbolicLink(it.toPath())}.sumOf{it.length()}.also{envUsedCache=it;envUsedAt=System.currentTimeMillis()};val d=if(downloadUsedCache>=0&&System.currentTimeMillis()-downloadUsedAt<600000)downloadUsedCache else downloads.walkTopDown().filter{it.isFile}.sumOf{it.length()}.also{downloadUsedCache=it;downloadUsedAt=System.currentTimeMillis()};runOnUiThread{if(!isDestroyed)diagnostics.append("\nArmazenamento: ambiente ${FilesCore.formatSize(r)}; downloads ${FilesCore.formatSize(d)}")}}.start()

  val work=EditText(this).apply{hint="Diretorio de trabalho";setText(prefs.getString("workdir","/root/workspace"))};box.addView(work)
  box.addView(Button(this).apply{text="Salvar diretorio";setOnClickListener{val s=work.text.toString();val norm=FilesCore.normalize(s);if(norm!=null){prefs.edit().putString("workdir",norm).apply();Toast.makeText(this@MainActivity,"Salvo",Toast.LENGTH_SHORT).show()}else work.error="Use um caminho dentro de /root, ex.: /root/workspace"}})
  box.addView(Button(this).apply{text="📁  Abrir Arquivos";setOnClickListener{showFiles()}})
  //ALFORGE-TEST-ONLY-BEGIN
  section(box,"Testes completos (build de teste)")
  note(box,"1 toque testa TUDO de verdade no aparelho: Manual/Debian, Claude e Codex reais (prompts curtos), ponte entre as IAs, Loja, compilar APK e exportar pra Downloads. Progresso ao vivo e relatorio PASS/FAIL pra copiar. Nao apaga nada seu.")
  box.addView(Button(this).apply{tag="primary";text="🧪  Rodar testes completos";setOnClickListener{
   if(SelfTest.running.get()){Toast.makeText(this@MainActivity,"Autoteste ja esta rodando.",Toast.LENGTH_SHORT).show();return@setOnClickListener}
   val button=this
   AlertDialog.Builder(this@MainActivity).setTitle("Rodar autoteste completo?")
    .setMessage("Testa tudo de verdade no aparelho e conversa com Claude e Codex usando prompts curtos (cota minima das suas APIs/conta). Pode levar alguns minutos. Nao apaga nada seu.")
    .setNegativeButton("Cancelar",null)
    .setPositiveButton("Rodar"){_,_->
   if(SelfTest.running.get()){Toast.makeText(this@MainActivity,"Autoteste ja esta rodando.",Toast.LENGTH_SHORT).show();return@setPositiveButton}
   button.isEnabled=false;button.text="Testando… (pode levar minutos)"
   val logView=TextView(this@MainActivity).apply{setTextColor(Color.rgb(220,220,224));textSize=11.5f;typeface=android.graphics.Typeface.MONOSPACE;setPadding(dp(16),dp(12),dp(16),dp(12))}
   val sc=ScrollView(this@MainActivity);sc.addView(logView)
   var finalReport=""
   val dlg=AlertDialog.Builder(this@MainActivity).setTitle("Autoteste completo ALFORGE").setView(sc)
    .setNegativeButton("Fechar",null)
    .setNeutralButton("Copiar relatorio",null)
    .setPositiveButton("Enviar relatorio",null).create()
   dlg.setOnShowListener{
    dlg.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled=false
    dlg.getButton(AlertDialog.BUTTON_NEUTRAL).isEnabled=false
    dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener{if(finalReport.isNotBlank())SelfTest.share(this@MainActivity,finalReport)}
    dlg.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener{if(finalReport.isNotBlank()){val cm=getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager;cm.setPrimaryClip(android.content.ClipData.newPlainText("ALFORGE autoteste",finalReport));Toast.makeText(this@MainActivity,"Relatorio copiado.",Toast.LENGTH_SHORT).show()}}
   }
   dlg.show()
   TerminalService.start(this@MainActivity)
   var progressCount=0
   SelfTest.run(this@MainActivity,{line->runOnUiThread{if(isDestroyed||isFinishing||!dlg.isShowing)return@runOnUiThread;progressCount++;dlg.setTitle("Autoteste ALFORGE • $progressCount passos\n${line.take(72)}");logView.append(line+"\n");sc.post{sc.fullScroll(View.FOCUS_DOWN)}}},{_,report->runOnUiThread{stopServiceIfIdle();if(isDestroyed||isFinishing)return@runOnUiThread;finalReport=report;button.isEnabled=true;button.text="🧪  Rodar testes completos";if(!dlg.isShowing)return@runOnUiThread;dlg.setTitle("Autoteste ALFORGE • concluido");dlg.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled=true;dlg.getButton(AlertDialog.BUTTON_NEUTRAL).isEnabled=true;logView.append("\nRelatorio salvo em Arquivos: alforge-autoteste-relatorio.txt\n");sc.post{sc.fullScroll(View.FOCUS_DOWN)}}})
    }.show()}})
  //ALFORGE-TEST-ONLY-END
  section(box,"Manutenção")
  box.addView(Button(this).apply{text="Atualizar Claude Code";setOnClickListener{isEnabled=false;val button=this;TerminalSession.current?.stop();TerminalSession.manualSession?.stop();TerminalService.start(this@MainActivity);Thread{val out=try{SetupManager(this@MainActivity,{},{_,_,_->},forceClaude=true).run();"Claude Code 2.1.357 instalado e verificado."}catch(e:Exception){"Falha: ${e.message}"};runOnUiThread{stopServiceIfIdle();if(isDestroyed)return@runOnUiThread;button.isEnabled=true;AlertDialog.Builder(this@MainActivity).setTitle("Atualizacao Claude").setMessage(out).setPositiveButton("OK",null).show()}}.start()}})
  box.addView(Button(this).apply{text="Instalar / reparar ambiente";setOnClickListener{showSetup()}})
  box.addView(Button(this).apply{tag="danger";text="⚠  Reiniciar ambiente (apaga projetos)";setOnClickListener{AlertDialog.Builder(this@MainActivity).setMessage("Apagar rootfs, setup, downloads, ferramentas e TODOS os projetos em /root/workspace? So as chaves de API ficam.").setNegativeButton("Cancelar",null).setPositiveButton("Apagar"){_,_->TerminalSession.current?.stop();TerminalSession.manualSession?.stop();stopTerminalService();Toast.makeText(this@MainActivity,"Removendo ambiente...",Toast.LENGTH_SHORT).show();Thread{Thread.sleep(600);val ok=SetupManager(this@MainActivity,{}, {_,_,_->}).restart();runOnUiThread{if(isDestroyed)return@runOnUiThread;if(ok){envUsedAt=0;downloadUsedAt=0;sessionSetupReady=false;showSetup()} else Toast.makeText(this@MainActivity,"Falha ao remover ambiente; tente novamente.",Toast.LENGTH_LONG).show()}}.start()}.show()}})
  box.addView(Button(this).apply{text="Licenças";setOnClickListener{val names=assets.list("licenses")?.joinToString("\n")?:"";AlertDialog.Builder(this@MainActivity).setMessage(names).setPositiveButton("OK",null).show()}})
  section(box,"Sobre")
  note(box,"ALFORGE — IA grátis pra programar no celular. Um produto do canal Offensive Technology. Claude Code e proprietario. O gateway local com modelos gratuitos (Gemini, Groq, NVIDIA NIM, Inferway) nao e suportado oficialmente pela Anthropic; cotas gratuitas variam e a qualidade depende do modelo escolhido.")
  setContentView(root)
 }
 private fun section(parent:LinearLayout,title:String){parent.addView(View(this).apply{background=surface(Color.rgb(52,52,56),0,2)},LinearLayout.LayoutParams(-1,dp(1)).apply{setMargins(0,dp(20),0,0)});parent.addView(TextView(this).apply{text=title.uppercase();setTextColor(Color.rgb(255,154,54));textSize=13f;typeface=android.graphics.Typeface.DEFAULT_BOLD;letterSpacing=0.08f;setPadding(dp(2),dp(12),0,dp(8))})}
 private fun note(parent:LinearLayout,text:String){parent.addView(TextView(this).apply{this.text=text;setTextColor(Color.rgb(185,185,191));textSize=13f;setLineSpacing(0f,1.15f);setPadding(dp(2),dp(2),dp(2),dp(8))})}
 private fun openFolderInTerminal(guest:String){val dir=FilesCore.normalize(guest)?:return;getSharedPreferences("app",0).edit().putString("workdir",dir).apply();TerminalSession.current?.stop();TerminalSession.manualSession?.stop();Toast.makeText(this,"Terminal aberto em $dir",Toast.LENGTH_SHORT).show();if(setupReady())showTerminal()else showSetup()}
 private fun sendToAgent(text:String){if(!setupReady()){showSetup();return};pendingAgent=text;showTerminal("agent");flushPendingAgent(0,TerminalSession.current)}
 private fun sendToManual(text:String){if(!setupReady()){showSetup();return};pendingManual=text;showTerminal("manual");flushPendingManual(0,TerminalSession.manualSession)}
 private fun flushPendingManual(tries:Int,target:TerminalSession?){val text=pendingManual?:return;if(isDestroyed){pendingManual=null;return};val s=TerminalSession.manualSession;if(s!==target){pendingManual=null;Toast.makeText(this,"Sessao trocou; envio cancelado.",Toast.LENGTH_LONG).show();return};val ready=s!=null&&s.running()&&TerminalPrompt.manualReady(s.outputTail());if(ready){pendingManual=null;Handler(Looper.getMainLooper()).postDelayed({if(TerminalSession.manualSession===target)target?.write(text+"\r")},400)}else if(tries<120){Handler(Looper.getMainLooper()).postDelayed({flushPendingManual(tries+1,target)},250)}else{pendingManual=null;Toast.makeText(this,"Terminal manual nao ficou pronto; tente de novo.",Toast.LENGTH_LONG).show()}}
 private fun flushPendingAgent(tries:Int,target:TerminalSession?){val text=pendingAgent?:return;if(isDestroyed){pendingAgent=null;return};val s=TerminalSession.current;if(s!==target){pendingAgent=null;Toast.makeText(this,"Sessao trocou; envio cancelado.",Toast.LENGTH_LONG).show();return};val ready=s!=null&&s.running()&&TerminalPrompt.agentReady(s.outputTail());if(ready){pendingAgent=null;Handler(Looper.getMainLooper()).postDelayed({if(TerminalSession.current===target)target?.write(text+"\r")},400)}else if(tries<120){Handler(Looper.getMainLooper()).postDelayed({flushPendingAgent(tries+1,target)},250)}else{pendingAgent=null;Toast.makeText(this,"Sessao nao ficou pronta; tente de novo.",Toast.LENGTH_LONG).show()}}
 fun showFiles(path:String=FilesCore.START,query:String="",sort:FilesCore.Sort=FilesCore.Sort.NOME,grid:Boolean=false){
  val rootfs=File(filesDir,"rootfs");val guest=FilesCore.normalize(path)?:FilesCore.HOME
  screen="files";filesGuest=guest;val root=page("Arquivos","Arquivos","Pastas do Linux do app • toque abre, toque longo mostra ações")
  // Breadcrumb tocavel
  val crumbs=LinearLayout(this);for((label,p) in FilesCore.breadcrumbs(guest)){crumbs.addView(Button(this).apply{tag=if(p==guest)"navActive" else "nav";text=if(p==FilesCore.HOME)"⌂ $label" else label;setOnClickListener{showFiles(p,"",sort,grid)}});crumbs.addView(TextView(this).apply{text=" › ";setTextColor(Color.rgb(130,130,136));textSize=14f;setPadding(dp(2),dp(12),dp(2),0)})}
  root.addView(HorizontalScrollView(this).apply{isHorizontalScrollBarEnabled=false;addView(crumbs)})
  // Busca + ordenacao + lista/grade + atualizar
  lateinit var search:EditText;search=EditText(this).apply{hint="🔎  Buscar nesta pasta";setText(query);setSingleLine(true);imeOptions=android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH;setOnEditorActionListener{_,_,_->showFiles(guest,search.text.toString(),sort,grid);true}}
  root.addView(search)
  val tools=LinearLayout(this).apply{setPadding(0,dp(8),0,dp(4))}
  tools.addView(Button(this).apply{tag="shortcut";text="⇅ Ordenar: "+when(sort){FilesCore.Sort.NOME->"Nome";FilesCore.Sort.DATA->"Data";FilesCore.Sort.TAMANHO->"Tamanho"};contentDescription="Ordenar arquivos";setOnClickListener{val next=when(sort){FilesCore.Sort.NOME->FilesCore.Sort.DATA;FilesCore.Sort.DATA->FilesCore.Sort.TAMANHO;FilesCore.Sort.TAMANHO->FilesCore.Sort.NOME};showFiles(guest,search.text.toString(),next,grid)}},LinearLayout.LayoutParams(0,-2,1f).apply{setMargins(0,0,dp(6),0)})
  tools.addView(Button(this).apply{tag="shortcut";text=if(grid)"☰ Lista" else "▦ Grade";contentDescription=if(grid)"Ver como lista" else "Ver como grade";setOnClickListener{showFiles(guest,search.text.toString(),sort,!grid)}},LinearLayout.LayoutParams(0,-2,1f).apply{setMargins(0,0,dp(6),0)})
  tools.addView(Button(this).apply{tag="icon";text="↻";contentDescription="Atualizar";setOnClickListener{showFiles(guest,search.text.toString(),sort,grid)}})
  root.addView(tools)
  // Barra de espaco do ambiente
  val space=TextView(this).apply{text="Espaço do ambiente: calculando...";setTextColor(Color.GRAY);textSize=12f};root.addView(space)
  val spaceBar=ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);spaceBar.max=1000;root.addView(spaceBar,LinearLayout.LayoutParams(-1,dp(10)))
  val showSpace={used:Long->val free=android.os.StatFs(filesDir.path).availableBytes;space.text="Ambiente Linux: ${FilesCore.formatSize(used)} usados • ${FilesCore.formatSize(free)} livres no aparelho";spaceBar.progress=if(used+free>0)((used*1000)/(used+free)).toInt() else 0};if(envUsedCache>=0&&System.currentTimeMillis()-envUsedAt<600000)showSpace(envUsedCache)else Thread{val used=runCatching{rootfs.walkTopDown().onEnter{!java.nio.file.Files.isSymbolicLink(it.toPath())}.filter{it.isFile&&!java.nio.file.Files.isSymbolicLink(it.toPath())}.sumOf{it.length()}}.getOrDefault(0L);envUsedCache=used;envUsedAt=System.currentTimeMillis();runOnUiThread{if(!isDestroyed&&screen=="files")showSpace(used)}}.start()
  val compileSlot=LinearLayout(this).apply{orientation=1};root.addView(compileSlot)
  if(guest!=FilesCore.HOME)root.addView(Button(this).apply{text="⬆  Pasta acima";setOnClickListener{showFiles(FilesCore.parent(guest),"",sort,grid)}})
  val dateFmt=SimpleDateFormat("dd/MM/yyyy HH:mm",Locale("pt","BR"))
  val sc=ScrollView(this);val box=LinearLayout(this).apply{orientation=1};sc.addView(box);root.addView(sc,LinearLayout.LayoutParams(-1,0,1f))
  note(box,"Carregando arquivos...")
  fun entryView(e:FilesCore.Entry):View{
   val childGuest=if(guest=="/")"/${e.name}" else "$guest/${e.name}"
   val kind=FilesCore.kind(e.name,e.isDir)
   val row=LinearLayout(this).apply{gravity=Gravity.CENTER_VERTICAL;setPadding(dp(14),dp(12),dp(14),dp(12));background=surface(Color.rgb(18,18,20),Color.rgb(52,52,56),14);isClickable=true;isFocusable=true;contentDescription="${if(e.isDir)"Pasta" else "Arquivo"} ${e.name}"}
   row.addView(TextView(this).apply{text=FilesCore.icon(kind);textSize=22f;setPadding(0,0,dp(12),0)})
   val texts=LinearLayout(this).apply{orientation=1}
   texts.addView(TextView(this).apply{text=e.name;setTextColor(Color.WHITE);textSize=15f;typeface=android.graphics.Typeface.DEFAULT_BOLD;setSingleLine(true);ellipsize=android.text.TextUtils.TruncateAt.END})
   texts.addView(TextView(this).apply{text=if(e.isDir)"Pasta • ${dateFmt.format(Date(e.modified))}" else "${FilesCore.formatSize(e.size)} • ${dateFmt.format(Date(e.modified))}";setTextColor(Color.rgb(150,150,156));textSize=12f;setPadding(0,dp(2),0,0)})
   row.addView(texts,LinearLayout.LayoutParams(0,-2,1f))
   if(e.isDir)row.addView(TextView(this).apply{text="›";setTextColor(Color.rgb(255,154,54));textSize=22f})
   row.setOnClickListener{if(e.isDir)showFiles(childGuest,"",sort,grid) else previewFile(childGuest)}
   row.setOnLongClickListener{fileActions(childGuest,e.isDir,guest,sort,grid);true}
   return row
  }
  note(root,"Toque longo num item: editar no micro, abrir no terminal, analisar com o agente, copiar caminho, renomear ou apagar.")
  setContentView(root)
  // listFiles/isProject fora da UI: pasta grande nao trava a abertura.
  Thread{val host=FilesCore.hostFile(rootfs,guest);val children=host?.listFiles()?.map{FilesCore.Entry(it.name,it.isDirectory,if(it.isDirectory)0L else it.length(),it.lastModified())}?:emptyList();val entries=FilesCore.visible(children,query,sort);val project=ApkBuild.isProject(children.map{it.name})
   runOnUiThread{if(isDestroyed||screen!="files"||filesGuest!=guest)return@runOnUiThread;box.removeAllViews();if(project)compileSlot.addView(Button(this@MainActivity).apply{tag="primary";text="⚒  Compilar APK deste projeto";setOnClickListener{compileApk(guest)}});if(entries.isEmpty())note(box,if(query.isBlank())"Pasta vazia. Arquivos criados pelo agente aparecem aqui." else "Nada encontrado para \"$query\".")
   if(grid){var i=0;while(i<entries.size){val line=LinearLayout(this@MainActivity);line.addView(entryView(entries[i]),LinearLayout.LayoutParams(0,-2,1f).apply{setMargins(0,0,dp(4),dp(8))});if(i+1<entries.size)line.addView(entryView(entries[i+1]),LinearLayout.LayoutParams(0,-2,1f).apply{setMargins(dp(4),0,0,dp(8))}) else line.addView(View(this@MainActivity),LinearLayout.LayoutParams(0,-2,1f));box.addView(line);i+=2}}
   else for(e in entries)box.addView(entryView(e),LinearLayout.LayoutParams(-1,-2).apply{setMargins(0,0,0,dp(8))})}}.apply{isDaemon=true;name="offtec-files";start()}
 }
 private fun previewFile(guest:String){
  val host=FilesCore.hostFile(File(filesDir,"rootfs"),guest)
  if(host==null||!host.isFile){Toast.makeText(this,"Arquivo nao acessivel.",Toast.LENGTH_SHORT).show();return}
  val kind=FilesCore.kind(host.name,false)
  val text=if(kind in setOf("codigo","texto")||host.length()<=65536){
   runCatching{String(FilesCore.readPreview(host),Charsets.UTF_8)}.getOrDefault("(nao foi possivel ler)")
  } else "(arquivo ${FilesCore.formatSize(host.length())} — visualizacao de texto indisponivel para este tipo)"
  val tv=TextView(this).apply{this.text=text;setTextColor(Color.rgb(230,230,230));textSize=12f;typeface=android.graphics.Typeface.MONOSPACE;setPadding(16,12,16,12);setTextIsSelectable(true)}
  val sc=ScrollView(this);sc.addView(tv)
  val dlg=AlertDialog.Builder(this@MainActivity).setTitle(host.name).setView(sc)
  if(ApkBuild.isApk(host.name)){
   dlg.setPositiveButton("📲 Instalar APK"){_,_->installApk(guest)}
   dlg.setNeutralButton("Analisar com agente"){_,_->FilesCore.analyzeCommand(guest)?.let{sendToAgent(it)}}
  }else{
   dlg.setPositiveButton("Analisar com agente"){_,_->FilesCore.analyzeCommand(guest)?.let{sendToAgent(it)}}
   dlg.setNeutralButton("Editar no micro"){_,_->FilesCore.editCommand(guest)?.let{sendToManual(it)}}
  }
  dlg.setNegativeButton("Fechar",null).show()
 }
 private fun fileActions(guest:String,isDir:Boolean,current:String,sort:FilesCore.Sort,grid:Boolean){
   Thread{val project=isDir&&ApkBuild.isProject(childrenNames(guest));runOnUiThread{if(!isDestroyed&&!isFinishing)fileActionsUi(guest,isDir,current,sort,grid,project)}}.apply{isDaemon=true;name="offtec-files-actions";start()}
 }
 private fun fileActionsUi(guest:String,isDir:Boolean,current:String,sort:FilesCore.Sort,grid:Boolean,project:Boolean){
  val host=FilesCore.hostFile(File(filesDir,"rootfs"),guest)?:return
  val options=if(project)arrayOf("⚒ Compilar APK","Abrir no terminal","Analisar com agente","Copiar caminho","Renomear","Apagar") else if(isDir)arrayOf("Abrir no terminal","Analisar com agente","Copiar caminho","Renomear","Apagar") else arrayOf("Editar no micro (IDE)","Abrir no terminal","Analisar com agente","Copiar caminho","Renomear","Apagar")
  AlertDialog.Builder(this).setTitle(host.name).setItems(options,DialogInterface.OnClickListener{_,which->when(if(project)which+10 else if(isDir)which+20 else which){
   10->compileApk(guest)
   20->openFolderInTerminal(guest)
   21->FilesCore.analyzeCommand(guest)?.let{sendToAgent(it)}
   22->{val cm=getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager;cm.setPrimaryClip(ClipData.newPlainText("caminho",guest));Toast.makeText(this@MainActivity,"Caminho copiado: $guest",Toast.LENGTH_SHORT).show()}
   23->{val input=EditText(this@MainActivity).apply{setText(host.name)};AlertDialog.Builder(this@MainActivity).setTitle("Renomear").setView(input).setPositiveButton("Renomear"){_,_->val novo=input.text.toString().trim();if(novo.isNotBlank()&&!novo.contains("/")&&File(host.parentFile,novo).let{!it.exists()}&&host.renameTo(File(host.parentFile,novo)))showFiles(current,"",sort,grid)}.setNegativeButton("Cancelar",null).show()}
   24->{AlertDialog.Builder(this@MainActivity).setTitle("Apagar ${host.name}?").setNegativeButton("Cancelar",null).setPositiveButton("Apagar"){_,_->FilesCore.deleteEntry(host);showFiles(current,"",sort,grid)}.show()}
   0->FilesCore.editCommand(guest)?.let{sendToManual(it)}
   1,11->openFolderInTerminal(if(isDir)guest else FilesCore.parent(guest))
   2,12->FilesCore.analyzeCommand(guest)?.let{sendToAgent(it)}
   3,13->{val cm=getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager;cm.setPrimaryClip(ClipData.newPlainText("caminho",guest));Toast.makeText(this@MainActivity,"Caminho copiado: $guest",Toast.LENGTH_SHORT).show()}
   4,14->{val input=EditText(this@MainActivity).apply{setText(host.name)};AlertDialog.Builder(this@MainActivity).setTitle("Renomear").setView(input).setNegativeButton("Cancelar",null).setPositiveButton("Renomear"){_,_->val novo=input.text.toString().trim();if(novo.isBlank()||novo.length>200||novo.contains("/")||novo.any{it.isISOControl()}||novo=="."||novo==".."||FilesCore.isSensitive(novo)){Toast.makeText(this@MainActivity,"Nome invalido.",Toast.LENGTH_SHORT).show()}else{val parent=host.parentFile;val homeCanon=File(filesDir,"rootfs/root").canonicalFile;val parentCanon=parent?.canonicalFile;val dest=if(parent!=null)File(parent,novo) else null;if(dest==null||parentCanon==null||!(parentCanon==homeCanon||parentCanon.path.startsWith(homeCanon.path+File.separator)))Toast.makeText(this@MainActivity,"Destino fora da pasta do usuario.",Toast.LENGTH_SHORT).show() else if(java.nio.file.Files.exists(dest.toPath(),java.nio.file.LinkOption.NOFOLLOW_LINKS))Toast.makeText(this@MainActivity,"Ja existe um item com esse nome.",Toast.LENGTH_SHORT).show() else if(host.renameTo(dest)){Toast.makeText(this@MainActivity,"Renomeado.",Toast.LENGTH_SHORT).show();showFiles(current,"",sort,grid)}else Toast.makeText(this@MainActivity,"Nao foi possivel renomear.",Toast.LENGTH_SHORT).show()}}.show()}
   5,15->AlertDialog.Builder(this@MainActivity).setTitle("Apagar ${host.name}?").setMessage(if(isDir)"A pasta e tudo dentro dela serao apagados do ambiente Linux." else "O arquivo sera apagado do ambiente Linux.").setNegativeButton("Cancelar",null).setPositiveButton("Apagar"){_,_->Toast.makeText(this@MainActivity,"Apagando...",Toast.LENGTH_SHORT).show();Thread{val ok=FilesCore.deleteEntry(host);runOnUiThread{if(isDestroyed)return@runOnUiThread;Toast.makeText(this@MainActivity,if(ok)"Apagado." else "Nao foi possivel apagar.",Toast.LENGTH_SHORT).show();if(ok)showFiles(current,"",sort,grid)}}.start()}.show()
  }}).show()
 }

 private fun childrenNames(guest:String):List<String> =
  FilesCore.hostFile(File(filesDir,"rootfs"),guest)?.list()?.toList()?:emptyList()
 /** Botão Compilar: roda alforge-build no proot com log ao vivo em português. */
 private fun compileApk(projectGuest:String){
  if(TerminalSession.current?.running()==true||TerminalSession.manualSession?.running()==true){
   AlertDialog.Builder(this).setTitle("Compilar APK")
    .setMessage("Para nao compilar arquivos mudando no meio, as sessoes do terminal serao encerradas antes de compilar. Continuar?")
    .setNegativeButton("Cancelar",null)
    .setPositiveButton("Encerrar e compilar"){_,_->stopSessions();startCompile(projectGuest)}.show();return
  }
  startCompile(projectGuest)
 }
 private fun startCompile(projectGuest:String){
  if(!MaintenanceLock.tryAcquire("compilar")){Toast.makeText(this,"Outra manutencao em execucao (${MaintenanceLock.holder()}); aguarde terminar.",Toast.LENGTH_LONG).show();return}
  try{startCompileLocked(projectGuest)}catch(e:Throwable){MaintenanceLock.release("compilar");throw e}
 }
 private fun startCompileLocked(projectGuest:String){
  val mgr=SetupManager(this,{},{_,_,_->})
  if(!mgr.toolInstalled("apkbuild")||!mgr.toolInstalled("jdk")){
   AlertDialog.Builder(this).setTitle("Compilador APK")
    .setMessage("Para compilar APKs no celular, instale na LOJA: JDK 21 (Java) e depois Compilador APK (73 MB). Depois volte aqui e toque em Compilar.")
    .setNegativeButton("Agora não",null)
    .setPositiveButton("Abrir a Loja"){_,_->showStore()}.show();MaintenanceLock.release("compilar");return
  }
  val log=TextView(this).apply{text="Compilando $projectGuest ...\n";setTextColor(Color.rgb(220,220,224));textSize=12f;typeface=android.graphics.Typeface.MONOSPACE;setPadding(dp(16),dp(12),dp(16),dp(12))}
  val sc=ScrollView(this);sc.addView(log)
  var apkGuest:String?=null;var proc:java.lang.Process?=null;var running=true;var cancelled=false
  val dlg=AlertDialog.Builder(this).setTitle("⚒ Compilar APK").setView(sc)
   .setNegativeButton("Cancelar compilação",null)
   .setPositiveButton("📲 Instalar APK",null).create()
  dlg.setCancelable(false)
  dlg.setOnShowListener{
   val install=dlg.getButton(AlertDialog.BUTTON_POSITIVE);install.isEnabled=false
   install.setOnClickListener{apkGuest?.let{installApk(it)}}
   dlg.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener{
    if(running){cancelled=true;proc?.destroyForcibly();log.append("\nCancelando...\n")}
    else dlg.dismiss()
   }
  }
  dlg.show()
  TerminalService.start(this)
  Thread{
   var code=-1;val out=StringBuilder()
   try{
    // Script/template sempre na versao do app, sob o lock de manutencao
    runCatching{mgr.writeApkBuildAssetsLocked()}
    val rootfs=File(filesDir,"rootfs");val bin=ProotRuntime.unpack(this)
    val safe=projectGuest.replace("'","'\\''")
    val pb=ProcessBuilder(*ProotRuntime.argv(this,bin,rootfs,projectGuest,"alforge-build '$safe'"))
     .directory(filesDir).redirectErrorStream(true)
    pb.environment().putAll(ProotRuntime.env(this,bin).associate{it.substringBefore("=") to it.substringAfter("=")})
    val pr=pb.start();proc=pr
    pr.inputStream.bufferedReader().useLines{lines->lines.forEach{line->out.append(line).append('\n')
     runOnUiThread{if(!isDestroyed){if(log.text.length>60000)log.text=log.text.takeLast(40000);log.append(line+"\n");sc.post{sc.fullScroll(View.FOCUS_DOWN)}}}}}
    code=pr.waitFor()
   }catch(e:Throwable){out.append("ERRO ao iniciar a compilacao: ${e.message}\n")}
   MaintenanceLock.release("compilar")
   running=false;proc=null
   apkGuest=if(cancelled)null else ApkBuild.parseApkPath(out.toString())
   runOnUiThread{stopServiceIfIdle();if(isDestroyed)return@runOnUiThread
    dlg.getButton(AlertDialog.BUTTON_NEGATIVE).text="Fechar"
    when{
     cancelled->log.append("\nCompilacao cancelada.\n")
     code==0&&apkGuest!=null->{log.append("\nPronto! Toque em Instalar APK.\n");dlg.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled=true}
     else->log.append("\nFalhou (codigo $code). Veja o erro nomeado acima; corrija e compile de novo.\n")
    }
    sc.post{sc.fullScroll(View.FOCUS_DOWN)}}
  }.start()
 }
 /** A6: copia snapshot privado, inspeciona (nome/pacote/permissoes/hash) e
  *  so instala o snapshot conferido — nunca o caminho vivo do rootfs. */
 private fun installApk(guest:String){
  Toast.makeText(this,"Inspecionando APK...",Toast.LENGTH_SHORT).show()
  Thread{
   val staged=try{
    val host=FilesCore.hostFile(File(filesDir,"rootfs"),guest)?:error("APK fora da pasta do usuario.")
    if(!host.isFile||!host.name.lowercase().endsWith(".apk"))error("Arquivo nao e um APK.")
    if(host.length()>500_000_000L)error("APK grande demais (limite 500 MB).")
    val dir=File(filesDir,"apk-staging")
    if(java.nio.file.Files.isSymbolicLink(dir.toPath()))java.nio.file.Files.delete(dir.toPath())
    dir.mkdirs()
    val cutoff=System.currentTimeMillis()-24L*3600*1000
    dir.listFiles()?.forEach{if(it.lastModified()<cutoff)it.delete()}
    val tmp=File.createTempFile(".staging-",".tmp",dir)
    val digest=java.security.MessageDigest.getInstance("SHA-256")
    try{
     host.inputStream().use{inp->tmp.outputStream().use{out->
      val buf=ByteArray(65536);var total=0L
      while(true){val n=inp.read(buf);if(n<0)break;total+=n;if(total>500_000_000L)error("APK grande demais (limite 500 MB).");digest.update(buf,0,n);out.write(buf,0,n)}
     }}
     val sha=digest.digest().joinToString(""){"%02x".format(it)}
     val dest=File(dir,"$sha.apk")
     if(dest.isFile&&!java.nio.file.Files.isSymbolicLink(dest.toPath()))tmp.delete()
     else{try{java.nio.file.Files.move(tmp.toPath(),dest.toPath(),java.nio.file.StandardCopyOption.ATOMIC_MOVE,java.nio.file.StandardCopyOption.REPLACE_EXISTING)}catch(_:java.nio.file.AtomicMoveNotSupportedException){java.nio.file.Files.move(tmp.toPath(),dest.toPath(),java.nio.file.StandardCopyOption.REPLACE_EXISTING)}}
     Triple(dest,sha,host.name)
    }finally{tmp.delete()}
   }catch(e:Throwable){
    runOnUiThread{if(!isDestroyed)Toast.makeText(this,"Nao consegui inspecionar o APK: ${e.message}",Toast.LENGTH_LONG).show()}
    return@Thread
   }
   val (file,sha,originalName)=staged
   val flags=android.content.pm.PackageManager.GET_PERMISSIONS or
     if(android.os.Build.VERSION.SDK_INT>=28)android.content.pm.PackageManager.GET_SIGNING_CERTIFICATES else @Suppress("DEPRECATION")android.content.pm.PackageManager.GET_SIGNATURES
   val info=packageManager.getPackageArchiveInfo(file.absolutePath,flags)
   runOnUiThread{
    if(isDestroyed)return@runOnUiThread
    if(info==null){Toast.makeText(this,"APK invalido ou corrompido: o Android nao reconheceu o pacote.",Toast.LENGTH_LONG).show();return@runOnUiThread}
    info.applicationInfo?.let{it.sourceDir=file.absolutePath;it.publicSourceDir=file.absolutePath}
    val label=info.applicationInfo?.let{packageManager.getApplicationLabel(it).toString()}?:originalName
    val perms=info.requestedPermissions?.toList().orEmpty()
    val cert=runCatching{
      val sigs=if(android.os.Build.VERSION.SDK_INT>=28)info.signingInfo?.apkContentsSigners else @Suppress("DEPRECATION")info.signatures
      sigs?.firstOrNull()?.let{java.security.MessageDigest.getInstance("SHA-256").digest(it.toByteArray()).joinToString(""){b->"%02x".format(b)}}
    }.getOrNull()
    val msg=buildString{
     append("App: $label\nPacote: ${info.packageName}\nVersao: ${info.versionName?:info.versionCode} (${info.versionCode})\n")
     append("Arquivo: $originalName • ${FilesCore.formatSize(file.length())}\n")
     append("SHA-256: $sha\n")
     if(cert!=null)append("Certificado SHA-256: $cert\n")
     append("\nPermissoes pedidas (${perms.size}):\n")
     append(if(perms.isEmpty())"nenhuma" else perms.joinToString("\n"){"• "+it.removePrefix("android.permission.")})
     append("\n\nConfira se e o app que voce compilou antes de instalar.")
    }
    AlertDialog.Builder(this).setTitle("Instalar APK inspecionado").setMessage(msg)
     .setNegativeButton("Cancelar",null)
     .setPositiveButton("Instalar"){_,_->launchInstaller(file)}
     .show()
   }
  }.start()
 }
 private fun launchInstaller(staged:File){
  if(android.os.Build.VERSION.SDK_INT>=26&&!packageManager.canRequestPackageInstalls()){
   AlertDialog.Builder(this).setTitle("Permitir instalacao")
    .setMessage("O Android pede sua permissao para o ALFORGE instalar apps. Toque em Abrir ajustes, ative \"Permitir desta fonte\" e volte para instalar.")
    .setNegativeButton("Cancelar",null)
    .setPositiveButton("Abrir ajustes"){_,_->
     runCatching{startActivity(Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,android.net.Uri.parse("package:$packageName")))}
      .onFailure{Toast.makeText(this,"Nao consegui abrir os ajustes: ${it.message}",Toast.LENGTH_LONG).show()}
    }.show();return
  }
  val uri=android.net.Uri.Builder().scheme("content").authority("com.offtec.claudeterminal.apkprovider")
   .appendPath("staged").appendPath(staged.name).build()
  val intent=Intent(Intent.ACTION_VIEW).setDataAndType(uri,"application/vnd.android.package-archive")
   .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
  intent.clipData=android.content.ClipData.newUri(contentResolver,"APK",uri)
  runCatching{startActivity(intent)}.onFailure{
   Toast.makeText(this,"Nao consegui abrir o instalador: ${it.message}",Toast.LENGTH_LONG).show()}
 }
 override fun onPause(){stopBridgeWatch();super.onPause()}
 override fun onResume(){super.onResume();if(screen!="setup"&&!isDestroyed&&!isFinishing)startBridgeWatch()}
 override fun onDestroy(){storePoll?.let{storeHandler.removeCallbacks(it)};storePoll=null;storeViews.clear();stopBridgeWatch();cancelJsOut("agent");cancelJsOut("manual");pendingExport=null;exportBusy=false;manualDialogPending=false;TerminalSession.current?.clearCallbacks();TerminalSession.manualSession?.clearCallbacks();webAgent?.destroy();webManual?.destroy();webAgent=null;webManual=null;super.onDestroy()}
}

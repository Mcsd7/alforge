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
import com.offtec.claudeterminal.core.TerminalPrompt
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
class MainActivity:Activity(){ lateinit var web:WebView; var webAgent:WebView?=null; var webManual:WebView?=null; var termKind="agent"; lateinit var status:TextView; val ctrl=TerminalCtrl(); val storeBusy=ToolBusy(); val sessionEpoch=SessionEpoch(); private var envUsedCache=-1L; private var envUsedAt=0L; private var pendingAgent:String?=null; private var pendingManual:String?=null; private val pageLoaded=mutableMapOf<String,Boolean>(); private var ctrlButton:Button?=null; private val storeViews=mutableMapOf<String,Triple<Button,ProgressBar,TextView>>(); private var screen="setup"; private var sessionSetupReady=false; private var filesGuest="/root/workspace"

 private fun dp(v:Int)=(v*resources.displayMetrics.density).toInt()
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
 override fun setContentView(view:View?){if(view!=null)styleTree(view);super.setContentView(view)}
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
 override fun onCreate(b:Bundle?){super.onCreate(b);if(android.os.Build.VERSION.SDK_INT>=33&&checkSelfPermission("android.permission.POST_NOTIFICATIONS")!=0)runCatching{requestPermissions(arrayOf("android.permission.POST_NOTIFICATIONS"),7)};window.statusBarColor=Color.rgb(5,5,5);window.navigationBarColor=Color.rgb(5,5,5);migrateProviders();if(!setupReady()){showSetup();return};Thread{runCatching{SetupManager(this@MainActivity,{},{_,_,_->}).writeApkBuildAssets()}}.start();TerminalSession.current?.let{if(!it.running()){it.stop();TerminalSession.current=null}};TerminalSession.manualSession?.let{if(!it.running()){it.stop();TerminalSession.manualSession=null}};showTerminal() }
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
  for((n,icon) in listOf("Terminal" to "⌨","Arquivos" to "📁","Loja" to "🛒","API" to "🔑","Config" to "⚙","Setup" to "⬇")){
   nav.addView(Button(this).apply{tag=if(n==active)"navActive" else "nav";text="$icon $n";contentDescription=n;setOnClickListener{val dest=when(n){"Terminal"->"terminal";"Arquivos"->"files";"Loja"->"store";"Setup"->"setup";"API"->"providers";else->"config"};if(dest==screen)return@setOnClickListener;when(n){"Terminal"->if(setupReady())showTerminal() else showSetup();"Arquivos"->showFiles();"Loja"->showStore();"Setup"->showSetup();"API"->showProviders();else->showConfig()}}},
    LinearLayout.LayoutParams(-2,-2).apply{setMargins(0,0,dp(8),0)})
  }
  root.addView(HorizontalScrollView(this).apply{isHorizontalScrollBarEnabled=false;addView(nav)})
  return root
 }
 fun showSetup(){screen="setup";val root=LinearLayout(this).apply{orientation=1;setPadding(dp(20),dp(20),dp(20),dp(16));setBackgroundColor(Color.rgb(5,5,5))};root.addView(TextView(this).apply{text="ALFORGE";setTextColor(Color.WHITE);textSize=22f;typeface=android.graphics.Typeface.DEFAULT_BOLD});val nav=LinearLayout(this);listOf("🔑 Chaves de API","⚙ Configurações").forEach{n->nav.addView(Button(this).apply{tag="nav";text=n;textSize=11f;setPadding(6,4,6,4);setOnClickListener{if(n.startsWith("🔑"))showProviders()else showConfig()}})};root.addView(HorizontalScrollView(this).apply{isHorizontalScrollBarEnabled=false;addView(nav)});root.addView(TextView(this).apply{text="IA grátis pra programar no celular. Configure o ambiente Linux e o Claude Code. Para usar, salve uma chave gratuita Gemini ou de um provedor OpenAI-compativel em API Providers. A cota gratuita varia por provedor e modelo.";setTextColor(Color.LTGRAY);textSize=15f;setPadding(0,20,0,20)});val steps=card();for((num,txt) in listOf("1" to "Instale o ambiente Linux (uma vez só)","2" to "Cole uma chave gratuita de API","3" to "Abra o terminal e peça ao agente")){val row=LinearLayout(this).apply{gravity=Gravity.CENTER_VERTICAL;setPadding(0,dp(4),0,dp(4))};row.addView(TextView(this).apply{text=num;setTextColor(Color.rgb(24,12,0));textSize=13f;typeface=android.graphics.Typeface.DEFAULT_BOLD;gravity=Gravity.CENTER;background=GradientDrawable().apply{shape=GradientDrawable.OVAL;setColor(Color.rgb(255,122,0))}},LinearLayout.LayoutParams(dp(26),dp(26)).apply{setMargins(0,0,dp(10),0)});row.addView(TextView(this).apply{text=txt;setTextColor(Color.rgb(232,232,235));textSize=14f});steps.addView(row)};root.addView(steps,cardLp())
 val phase=TextView(this).apply{text="Pronto para configurar";setTextColor(Color.WHITE);textSize=15f;typeface=android.graphics.Typeface.DEFAULT_BOLD;setPadding(0,dp(4),0,dp(6))};root.addView(phase);var began=0L;val bar=ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);bar.max=1000;root.addView(bar,LinearLayout.LayoutParams(-1,dp(14)));val log=TextView(this).apply{setTextColor(Color.rgb(170,170,176));textSize=11f;typeface=android.graphics.Typeface.MONOSPACE;text=runCatching{val diag=com.offtec.claudeterminal.core.GuestFs.diagnose(File(filesDir,"rootfs"));if(diag.isEmpty())"Diagnostico: estrutura essencial OK\n" else "Diagnostico: ${diag.joinToString("; ")}\n"}.getOrDefault("")};val sc=ScrollView(this);sc.addView(log);root.addView(sc,LinearLayout.LayoutParams(-1,0,1f));lateinit var start:Button;lateinit var restart:Button;start=Button(this).apply{tag="primary";text="⬇  Instalar / continuar";setOnClickListener{began=System.currentTimeMillis();isEnabled=false;restart.isEnabled=false;stopSessions();startForegroundService(Intent(this@MainActivity,TerminalService::class.java));Thread{try{SetupManager(this@MainActivity,{s->runOnUiThread{if(isDestroyed)return@runOnUiThread;if(log.text.length>60000)log.text=log.text.takeLast(40000);log.append(s);sc.post{sc.fullScroll(View.FOCUS_DOWN)}}},{name,n,total->runOnUiThread{if(isDestroyed)return@runOnUiThread;val shown=com.offtec.claudeterminal.core.SetupDecision.displayProgress(n,total);val mb=shown/1_000_000;val sec=(System.currentTimeMillis()-began)/1000;phase.text=if(total>0)"$name — $mb / ${total/1_000_000} MB • ${sec}s" else "$name — $mb MB • ${sec}s";if(total>0)bar.progress=((shown*990)/total).toInt()}}).run();runOnUiThread{stopService(Intent(this@MainActivity,TerminalService::class.java));if(!isDestroyed){sessionSetupReady=true;showTerminal()}}}catch(e:Throwable){runOnUiThread{stopService(Intent(this@MainActivity,TerminalService::class.java))};runOnUiThread{if(isDestroyed)return@runOnUiThread;phase.text="Falha: ${e.message}";start.isEnabled=true;restart.isEnabled=true;start.alpha=1f;start.text="Tentar novamente"}}}.start()}};root.addView(start);restart=Button(this).apply{tag="danger";text="Reiniciar ambiente";setOnClickListener{AlertDialog.Builder(this@MainActivity).setMessage("Apagar rootfs, downloads, ferramentas e TODOS os projetos em /root/workspace? So as chaves de API ficam.").setNegativeButton("Cancelar",null).setPositiveButton("Apagar"){_,_->phase.text="Removendo ambiente...";start.isEnabled=false;restart.isEnabled=false;TerminalSession.current?.stop();TerminalSession.manualSession?.stop();stopService(Intent(this@MainActivity,TerminalService::class.java));Thread{Thread.sleep(600);val ok=SetupManager(this@MainActivity,{}, {_,_,_->}).restart();runOnUiThread{if(isDestroyed)return@runOnUiThread;if(ok){sessionSetupReady=false;phase.text="Ambiente removido. Toque em instalar para iniciar de novo.";start.isEnabled=true;start.text="Instalar novamente"}else phase.text="Falha ao remover ambiente; ainda existem arquivos.";restart.isEnabled=true}}.start()}.show()}};root.addView(restart);if(coreReady())root.addView(Button(this).apply{text="⌨  Abrir terminal mesmo assim";setOnClickListener{sessionSetupReady=true;showTerminal()}});root.addView(TextView(this).apply{text="Node.js v26.15.1 • Claude Code 2.1.357 • Python 3 + Git + zsh + micro/neofetch";setTextColor(Color.GRAY);textSize=12f});setContentView(root)}
 fun activeProvider():String {val p=getSharedPreferences("providers",0);val v=ProviderVault(this);val id=p.getString("active_provider","").orEmpty();if(id !in listOf("gemini","groq","nvidia","inferway")||v.get(id).isBlank())return "";val model=p.getString("$id.model","").orEmpty().ifBlank{ProviderCore.presetModels(id).firstOrNull().orEmpty()};return " • ${id.uppercase()} $model"}
 fun sessionFor(kind:String):TerminalSession=synchronized(TerminalSession::class.java){
   if(kind=="manual"){var s=TerminalSession.manualSession;if(s==null){s=TerminalSession(this,{},true);TerminalSession.manualSession=s};s}
   else{var s=TerminalSession.current;if(s==null){s=TerminalSession(this,{});TerminalSession.current=s};s}
 }
 fun peekSession(kind:String)=if(kind=="manual")TerminalSession.manualSession else TerminalSession.current
 fun webFor(kind:String):WebView{
   val existing=if(kind=="manual")webManual else webAgent
   if(existing!=null)return existing
   val w=WebView(this);w.setBackgroundColor(Color.rgb(5,5,5));w.settings.javaScriptEnabled=true;w.settings.allowFileAccess=false;w.settings.allowContentAccess=false;w.settings.allowFileAccessFromFileURLs=false;w.settings.allowUniversalAccessFromFileURLs=false;w.settings.mixedContentMode=android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW;w.settings.domStorageEnabled=false
   w.addJavascriptInterface(object{
     @JavascriptInterface fun write(s:String){peekSession(kind)?.write(ctrl.consume(kind,s));runOnUiThread{if(!isDestroyed)refreshCtrlButton()}}
     @JavascriptInterface fun resize(r:Int,c:Int){TerminalSession.rememberSize(r,c);peekSession(kind)?.resize(r,c)}
     @JavascriptInterface fun copyText(t:String){runOnUiThread{val cm=getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager;cm.setPrimaryClip(android.content.ClipData.newPlainText("ALFORGE",t));Toast.makeText(this@MainActivity,"Copiado ✓",Toast.LENGTH_SHORT).show()}}
   },"Host")
   w.isFocusable=true;w.isFocusableInTouchMode=true
   w.webViewClient=object:WebViewClient(){override fun onRenderProcessGone(v:WebView?,d:android.webkit.RenderProcessGoneDetail?):Boolean{pageLoaded[kind]=false;if(kind=="manual")webManual=null else webAgent=null;if(screen=="terminal"&&termKind==kind)showTerminal(kind);return true}override fun shouldOverrideUrlLoading(v:WebView?,r:android.webkit.WebResourceRequest?):Boolean{val u=r?.url?.toString().orEmpty();return !(u.startsWith("file:///android_asset/"))}override fun onPageFinished(v:WebView?,url:String?){if(pageLoaded[kind]==true)return;pageLoaded[kind]=true;w.evaluateJavascript("(()=>{window.fitNow();return [term.rows,term.cols]})()",ValueCallback{value->runCatching{val a=org.json.JSONArray(value);TerminalSession.rememberSize(a.getInt(0),a.getInt(1));sessionFor(kind).resize(a.getInt(0),a.getInt(1))};attach(kind,true);if(termKind==kind)w.evaluateJavascript("if(window.term){term.focus();}",null)})}}
   w.loadUrl("file:///android_asset/terminal.html")
   if(kind=="manual")webManual=w else webAgent=w
   return w
 }
 fun setTermStatus(ended:Boolean=false){if(!::status.isInitialized)return;val st=peekSession(termKind)?.state;status.text=when{ended||st=="encerrada"->"● ENCERRADA";st=="iniciando"||st=="nova"||st==null->"● INICIANDO…";st=="manutencao"->"● MANUTENÇÃO";else->UiNav.statusLabel(termKind,activeProvider(),false)};status.setTextColor(if(ended||st=="encerrada")Color.rgb(255,138,128) else if(st=="iniciando"||st=="nova"||st==null||st=="manutencao")Color.rgb(255,196,150) else Color.rgb(145,212,157))}
 fun showTerminal(kind:String=termKind){
   termKind=kind;screen="terminal"
   if(kind=="agent"&&activeProvider().isBlank()){showProviders();return}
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
   val tabs=LinearLayout(this).apply{setPadding(dp(4),dp(4),dp(4),dp(4));background=surface(Color.rgb(16,16,18),Color.rgb(44,44,48),14)}
   for((k,label) in listOf("agent" to "🤖 Agente","manual" to "⌨ Manual")){
     tabs.addView(Button(this).apply{text=label;tag=if(k==kind)"tabActive" else "tab";contentDescription="Terminal $label";setOnClickListener{if(k!=termKind)showTerminal(k)}},
       LinearLayout.LayoutParams(0,-2,1f).apply{setMargins(dp(2),0,dp(2),0)})
   }
   root.addView(tabs,LinearLayout.LayoutParams(-1,-2).apply{setMargins(0,dp(6),0,dp(6))})
   val existed=(if(kind=="manual")webManual else webAgent)!=null
   web=webFor(kind)
   (web.parent as? android.view.ViewGroup)?.removeView(web)
   root.addView(web,LinearLayout.LayoutParams(-1,0,1f))
   val keyScroll=HorizontalScrollView(this).apply{isHorizontalScrollBarEnabled=false;setBackground(surface(Color.rgb(17,18,19),Color.rgb(48,48,48)))}
   val keys=LinearLayout(this)
   for(k in listOf("ESC","TAB","CTRL","^C","^D","↑","↓","←","→","HOME","END","PgUp","PgDn","⧉ Copiar","📋 Colar","⬇ Fim")){
     keys.addView(Button(this).apply{text=k;isFocusable=false;if(k=="CTRL")ctrlButton=this;setOnClickListener{if(k=="⧉ Copiar"){web.evaluateJavascript("window.copySelection&&window.copySelection()",null);return@setOnClickListener};if(k=="📋 Colar"){val cm=getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager;val t=cm.primaryClip?.getItemAt(0)?.coerceToText(this@MainActivity)?.toString().orEmpty();if(t.isNotEmpty())web.evaluateJavascript("window.pasteText("+org.json.JSONObject.quote(t)+")",null) else Toast.makeText(this@MainActivity,"Nada copiado ainda",Toast.LENGTH_SHORT).show();return@setOnClickListener};if(k=="⬇ Fim"){web.evaluateJavascript("if(window.term)term.scrollToBottom()",null);return@setOnClickListener};val s=when(k){"ESC"->"\u001b";"TAB"->"\t";"CTRL"->{ctrl.toggle(kind);refreshCtrlButton();""};"^C"->"\u0003";"^D"->"\u0004";"↑"->"\u001b[A";"↓"->"\u001b[B";"←"->"\u001b[D";"→"->"\u001b[C";"HOME"->"\u001b[H";"END"->"\u001b[F";"PgUp"->"\u001b[5~";else->"\u001b[6~"};sessionFor(kind).write(s)}},LinearLayout.LayoutParams(-2,-2).apply{setMargins(dp(2),dp(4),dp(2),dp(4))})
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
   controls.addView(Button(this).apply{tag="primary";text="↻ Nova sessão";setOnClickListener{sessionFor(kind).stop();startForegroundService(Intent(this@MainActivity,TerminalService::class.java));attach(kind,false);setTermStatus(false)}},LinearLayout.LayoutParams(0,-2,1f).apply{setMargins(dp(4),dp(6),0,0)})
   root.addView(controls);setContentView(root);refreshCtrlButton();setTermStatus()
   // Consentimento com a UI ja visivel atras (sem janela preta).
   if(kind=="agent"){
     val prefs=getSharedPreferences("app",0)
     if(PermissionModes.valid(prefs.getString("permission_mode","bypassPermissions"))=="bypassPermissions"&&!prefs.getBoolean("bypass_consent",false)){
       AlertDialog.Builder(this).setTitle("O agente executa sem pedir")
         .setMessage("No modo padrao, o agente cria arquivos e roda comandos no Linux do app SEM pedir confirmacao a cada acao.\n\nImportante: esse Linux NAO e uma sandbox isolada. Codigo executado pelo agente (ou de um projeto que voce abrir) roda com as permissoes do ALFORGE e pode alterar arquivos do ambiente e gastar sua cota de API. Use so projetos em que voce confia.\n\nSua chave fica criptografada no Android e e enviada somente ao provedor que voce escolheu.")
         .setPositiveButton("Entendi, executar sem pedir"){_,_->prefs.edit().putBoolean("bypass_consent",true).commit();showTerminal("agent")}
         .setNeutralButton("Perguntar tudo"){_,_->prefs.edit().putString("permission_mode","manual").putBoolean("bypass_consent",true).commit();TerminalSession.current?.stop();TerminalSession.current=null;showTerminal("agent")}
         .setNegativeButton("Agora nao"){_,_->showProviders()}
         .setCancelable(false).show()
       return
     }
   }
   startForegroundService(Intent(this,TerminalService::class.java))
   if(existed&&pageLoaded[kind]==true){attach(kind,false);web.post{web.requestFocus();web.evaluateJavascript("if(window.term){window.fitNow();term.refresh(0,term.rows-1);term.focus();}",null);val imm=getSystemService(android.content.Context.INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager;imm.showSoftInput(web,0)}}
   val pollKind=kind;fun poll(n:Int){if(isDestroyed||screen!="terminal"||termKind!=pollKind||n<=0)return;setTermStatus();Handler(Looper.getMainLooper()).postDelayed({poll(n-1)},700)};poll(40)
 }
 /** Feedback visual do CTRL armado da aba atual. */
 fun refreshCtrlButton(){val b=ctrlButton?:return;val armed=ctrl.isArmed(termKind);b.text=if(armed)"CTRL●" else "CTRL";b.setTextColor(if(armed)Color.rgb(255,122,0) else Color.rgb(238,238,240));b.background=btnBg(if(armed)Color.rgb(84,48,16) else Color.rgb(28,29,31),if(armed)Color.rgb(255,122,0) else Color.rgb(66,66,70),Color.rgb(84,48,16),10)}
 fun stopServiceIfIdle(){if(TerminalSession.current?.running()!=true&&TerminalSession.manualSession?.running()!=true&&storeBusy.isEmpty())stopService(Intent(this,TerminalService::class.java))}
 fun attach(kind:String=termKind,replay:Boolean=true){
   val s=sessionFor(kind);val w=webFor(kind);val wasRunning=s.running();val epoch=sessionEpoch.next(kind)
   s.onExit={runOnUiThread{if(!isDestroyed&&sessionEpoch.isCurrent(kind,epoch)){stopServiceIfIdle();if(termKind==kind)setTermStatus(true)}}}
   s.setOutput{data->runOnUiThread{if(!isDestroyed&&(if(kind=="manual")webManual else webAgent)===w)w.evaluateJavascript("window.output('$data')",null)}}
   if(!wasRunning&&!replay&&com.offtec.claudeterminal.core.MaintenanceLock.isFree())w.evaluateJavascript("if(window.term){term.reset();}",null)
   Thread{s.start();s.attachReadThread(replay);if(s.state=="manutencao"){var waited=0;while(!com.offtec.claudeterminal.core.MaintenanceLock.isFree()&&waited<600){Thread.sleep(1000);waited++}
     // Apos a espera: nao ressuscita sessao morta/trocada nem toca UI destruida.
     if(!isDestroyed&&sessionEpoch.isCurrent(kind,epoch)&&peekSession(kind)===s&&com.offtec.claudeterminal.core.MaintenanceLock.isFree()&&!s.running()){s.start();s.attachReadThread(false);runOnUiThread{if(!isDestroyed&&screen=="terminal"&&termKind==kind)setTermStatus()}}}}.apply{name="offtec-session-start";isDaemon=true;start()}
 }

 fun showStore(){screen="store"
   val root=page("Loja de ferramentas","Loja","Grátis • download oficial verificado • só baixa o que você quiser")
   
   val search=EditText(this).apply{hint="🔎  Buscar ferramenta…";setTextColor(Color.WHITE);setHintTextColor(Color.GRAY)}
   lateinit var searchDebounce:Runnable
   root.addView(search)
   val sc=ScrollView(this);val box=LinearLayout(this).apply{orientation=1};sc.addView(box);root.addView(sc,LinearLayout.LayoutParams(-1,0,1f))
   fun render(){
     box.removeAllViews()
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
                 .setPositiveButton("Remover"){_,_->if(!storeBusy.tryStart(t.id,"Removendo…"))return@setPositiveButton;isEnabled=false;text="Removendo…";info.text="Removendo…";Thread{var waited=0;while(!MaintenanceLock.tryAcquire("loja-remover-${t.id}")&&waited<300){Thread.sleep(1000);waited++};val ok=if(waited>=300)false else try{runOnUiThread{stopSessions()};Thread.sleep(300);runCatching{SetupManager(this@MainActivity,{},{_,_,_->}).removeOptionalHeld(t.id)}.getOrDefault(false)}finally{MaintenanceLock.release("loja-remover-${t.id}")};storeBusy.finish(t.id);runOnUiThread{if(isDestroyed)return@runOnUiThread;Toast.makeText(this@MainActivity,if(ok)"${t.name} removido" else "Falha ao remover ${t.name}",Toast.LENGTH_LONG).show();if(screen=="store")render()}}.start()}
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
   fun pollStore(){if(isDestroyed||screen!="store")return;for((id,views) in storeViews.toMap()){val st=storeBusy.state(id);if(st!=null){views.first.isEnabled=false;views.first.text=st.label;views.second.visibility=View.VISIBLE;if(st.fraction>=0)views.second.progress=st.fraction;views.third.text=st.info}};Handler(Looper.getMainLooper()).postDelayed({pollStore()},700)}
   pollStore()
 }
 fun installTool(t:com.offtec.claudeterminal.core.ToolStore.Tool,action:Button,progress:ProgressBar,info:TextView,render:()->Unit){
   if(!storeBusy.tryStart(t.id,"Instalando…"))return
   // Estado visual IMEDIATO (antes de esperar lock): botao/progresso vivos
   // mesmo se outra manutencao estiver segurando a fila.
   action.isEnabled=false;action.text="Instalando…";progress.visibility=View.VISIBLE;progress.progress=0;info.text="Aguardando manutencao livre…";storeBusy.update(t.id,"Aguardando manutencao livre…",0)
   Thread{
     var waited=0;while(!MaintenanceLock.tryAcquire("loja-${t.id}")&&waited<300){Thread.sleep(1000);waited++}
     if(waited>=300){storeBusy.finish(t.id);runOnUiThread{if(!isDestroyed){progress.visibility=View.GONE;info.text="Outra manutencao nao terminou; tente de novo.";action.isEnabled=true;action.text="⬇  Tentar de novo (${t.downloadMb} MB)"}};return@Thread}
     try{
       // Lock ja nosso ANTES de matar sessoes: sem janela p/ terminal subir.
       runOnUiThread{if(!isDestroyed){stopSessions();info.text="Baixando…";storeBusy.update(t.id,"Baixando…",0);startForegroundService(Intent(this@MainActivity,TerminalService::class.java))}}
       Thread.sleep(300)
       var lastUi=0L;SetupManager(this@MainActivity,{msg->storeBusy.update(t.id,msg.trim(),storeBusy.state(t.id)?.fraction?:-1);val now=System.currentTimeMillis();if(now-lastUi>200){lastUi=now;runOnUiThread{if(!isDestroyed&&screen=="store")info.text=msg.trim()}}},{name,n,total->val frac=if(total>0)((n.coerceAtMost(total)*1000)/total).toInt() else -1;val label=if(total>0)"$name — ${n/1_000_000} / ${total/1_000_000} MB" else "$name — ${n/1_000_000} MB";storeBusy.update(t.id,label,frac);val now2=System.currentTimeMillis();if(now2-lastUi>200||frac>=1000){lastUi=now2;runOnUiThread{if(!isDestroyed&&screen=="store"){info.text=label;if(frac>=0)progress.progress=frac}}}}).installOptionalHeld(t.id)
       storeBusy.finish(t.id);runOnUiThread{if(isDestroyed)return@runOnUiThread;stopServiceIfIdle();Toast.makeText(this@MainActivity,"${t.name} instalado ✓ — o agente reinicia ao abrir o terminal",Toast.LENGTH_LONG).show();if(screen=="store")render()}
     }catch(e:Throwable){
       storeBusy.finish(t.id);runOnUiThread{if(isDestroyed)return@runOnUiThread;stopServiceIfIdle();progress.visibility=View.GONE;info.text="Falha: ${e.message}";action.isEnabled=true;action.text="⬇  Tentar de novo (${t.downloadMb} MB)"}
     }finally{MaintenanceLock.release("loja-${t.id}")}
   }.start()
 }
 fun showProviders(){
  screen="providers"
  val root=page("Chaves de API","API","Cole a chave, escolha o modelo, toque em Salvar e usar")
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
   val guide=ProviderCore.providerGuide(id);if(guide.isNotBlank())c.addView(TextView(this).apply{text=guide;setTextColor(Color.rgb(200,200,205));textSize=13f;setPadding(0,dp(6),0,dp(2))})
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
    Thread{val result=try{val base=ProviderCore.presetBase(id);if(id=="inferway"){val conn=URL("$base/models").openConnection() as HttpURLConnection;try{conn.connectTimeout=15000;conn.readTimeout=15000;conn.requestMethod="GET";conn.instanceFollowRedirects=false;conn.setRequestProperty("User-Agent","Alforge/2.9.0");conn.setRequestProperty("Authorization","Bearer $secret");val code=conn.responseCode;if(code !in 200..299)ProviderCore.httpError(code)else{val listed=runCatching{val buf=ByteArray(262144);var total=0;conn.inputStream.use{inp->while(total<buf.size){val n=inp.read(buf,total,buf.size-total);if(n<0)break;total+=n}};ProviderCore.openAiModels(String(buf,0,total,Charsets.UTF_8))}.getOrDefault(emptyList());if(listed.isNotEmpty()&&selected !in listed)"Modelo não listado para esta chave no Inferway. Confira o console." else "OK"}}finally{conn.disconnect()}}else{val endpoint=if(id=="gemini")"$base/models/${selected}:generateContent" else "$base/chat/completions";val conn=URL(endpoint).openConnection() as HttpURLConnection;try{conn.connectTimeout=15000;conn.readTimeout=15000;conn.requestMethod="POST";conn.doOutput=true;conn.instanceFollowRedirects=false;conn.setRequestProperty("User-Agent","Alforge/2.9.0");conn.setRequestProperty("Content-Type","application/json");if(id=="gemini")conn.setRequestProperty("x-goog-api-key",secret)else conn.setRequestProperty("Authorization","Bearer $secret");val body=if(id=="gemini")"{\"contents\":[{\"parts\":[{\"text\":\"ok\"}]}],\"generationConfig\":{\"maxOutputTokens\":1}}" else "{\"model\":\"$selected\",\"messages\":[{\"role\":\"user\",\"content\":\"ok\"}],\"max_tokens\":1}";conn.outputStream.use{it.write(body.toByteArray())};val code=conn.responseCode;if(code !in 200..299)ProviderCore.httpError(code)else "OK"}finally{conn.disconnect()}}}catch(_:Exception){"Falha de rede. Verifique a conexão e tente novamente."}
     runOnUiThread{if(isDestroyed)return@runOnUiThread;if(result=="OK"){vault.put(id,secret);prefs.edit().putString("$id.model",selected).putString("$id.base",ProviderCore.presetBase(id)).putString("active_provider",id).apply();TerminalSession.current?.stop();TerminalSession.current=null;Toast.makeText(this@MainActivity,"✓ $label ativo. Toque em Abrir terminal.",Toast.LENGTH_LONG).show();showProviders()}else{isEnabled=true;info.text=result}}}.start()
   }})
   if(vault.get(id).isNotBlank())c.addView(Button(this).apply{tag="danger";text="Excluir chave salva";setOnClickListener{
     AlertDialog.Builder(this@MainActivity).setTitle("Excluir chave do $label?")
       .setMessage("A chave salva neste aparelho sera apagada. Voce pode colar outra depois.")
       .setNegativeButton("Cancelar",null)
       .setPositiveButton("Excluir"){_,_->vault.remove(id);if(prefs.getString("active_provider","")==id)prefs.edit().remove("active_provider").commit();TerminalSession.current?.stop();TerminalSession.current=null;Toast.makeText(this@MainActivity,"Chave do $label excluida.",Toast.LENGTH_LONG).show();showProviders()}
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
  section(box,"Provedor e modelo");note(box,"Ativo:${activeProvider().ifBlank{" nenhum — salve uma chave em Providers"}}")
  box.addView(Button(this).apply{text="🔑  Abrir chaves de API";setOnClickListener{showProviders()}})
  section(box,"Permissões do agente")
  note(box,"Sem classificador: no modo \"Executar sem pedir\", o agente roda comandos e edita arquivos sem confirmacao e sem gastar cota com verificacoes. O Linux do app NAO e uma sandbox isolada: codigo executado roda com as permissoes do ALFORGE. Use so projetos confiaveis, ou escolha \"Perguntar tudo\" para aprovar cada acao.")
  val permSpinner=Spinner(this);permSpinner.adapter=ArrayAdapter(this,android.R.layout.simple_spinner_dropdown_item,PermissionModes.options.map{it.second})
  permSpinner.setSelection(PermissionModes.options.indexOfFirst{it.first==PermissionModes.valid(prefs.getString("permission_mode","bypassPermissions"))}.coerceAtLeast(0));box.addView(permSpinner)
  box.addView(Button(this).apply{tag="primary";text="Salvar permissões";setOnClickListener{val chosen=PermissionModes.options[permSpinner.selectedItemPosition].first;prefs.edit().putString("permission_mode",chosen).putBoolean("bypass_consent",chosen!="bypassPermissions"||prefs.getBoolean("bypass_consent",false)).commit();TerminalSession.current?.stop();TerminalSession.current=null;Toast.makeText(this@MainActivity,"Permissões salvas; vale na próxima sessão.",Toast.LENGTH_LONG).show()}})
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
  val tools=File(downloads,"tools.ok").takeIf{it.isFile}?.readText()?.trim()?.replace("\n"," • ")?:if(File(rootfs,"usr/local/bin/python3").exists())"Ferramentas presentes" else "Ferramentas: serão instaladas no Setup"

  val diagnostics=TextView(this).apply{text="ALFORGE 2.9.0 (39)\n${File(filesDir,"versions.txt").takeIf{it.exists()}?.readText()?: "Claude Code/Node: ainda nao registrados"}$tools\nAmbiente: ${if(setup)"pronto" else "nao configurado"}\nArmazenamento: calculando em segundo plano...\nLivre: ${FilesCore.formatSize(android.os.StatFs(filesDir.path).availableBytes)}\nDiagnostico: arch=${System.getProperty("os.arch")}; proot=${File(filesDir,"bin/proot").canExecute()}; rootfs=${rootfs.exists()}; setup.done=$setup";setTextColor(Color.rgb(200,200,205));textSize=12.5f;typeface=android.graphics.Typeface.MONOSPACE;background=surface(Color.rgb(18,18,20),Color.rgb(52,52,56),14);setPadding(dp(14),dp(12),dp(14),dp(12))};box.addView(diagnostics)





  Thread{val r=if(envUsedCache>=0&&System.currentTimeMillis()-envUsedAt<60000)envUsedCache else rootfs.walkTopDown().onEnter{!java.nio.file.Files.isSymbolicLink(it.toPath())}.filter{it.isFile&&!java.nio.file.Files.isSymbolicLink(it.toPath())}.sumOf{it.length()}.also{envUsedCache=it;envUsedAt=System.currentTimeMillis()};val d=downloads.walkTopDown().filter{it.isFile}.sumOf{it.length()};runOnUiThread{if(!isDestroyed)diagnostics.append("\nArmazenamento: ambiente ${FilesCore.formatSize(r)}; downloads ${FilesCore.formatSize(d)}")}}.start()

  val work=EditText(this).apply{hint="Diretorio de trabalho";setText(prefs.getString("workdir","/root/workspace"))};box.addView(work)
  box.addView(Button(this).apply{text="Salvar diretorio";setOnClickListener{val s=work.text.toString();val norm=FilesCore.normalize(s);if(norm!=null){prefs.edit().putString("workdir",norm).apply();Toast.makeText(this@MainActivity,"Salvo",Toast.LENGTH_SHORT).show()}else work.error="Use um caminho dentro de /root, ex.: /root/workspace"}})
  box.addView(Button(this).apply{text="📁  Abrir Arquivos";setOnClickListener{showFiles()}})
  section(box,"Manutenção")
  box.addView(Button(this).apply{text="Atualizar Claude Code";setOnClickListener{isEnabled=false;val button=this;TerminalSession.current?.stop();TerminalSession.manualSession?.stop();startForegroundService(Intent(this@MainActivity,TerminalService::class.java));Thread{val out=try{SetupManager(this@MainActivity,{},{_,_,_->},forceClaude=true).run();"Claude Code 2.1.357 instalado e verificado."}catch(e:Exception){"Falha: ${e.message}"};runOnUiThread{stopServiceIfIdle();if(isDestroyed)return@runOnUiThread;button.isEnabled=true;AlertDialog.Builder(this@MainActivity).setTitle("Atualizacao Claude").setMessage(out).setPositiveButton("OK",null).show()}}.start()}})
  box.addView(Button(this).apply{text="Instalar / reparar ambiente";setOnClickListener{showSetup()}})
  box.addView(Button(this).apply{tag="danger";text="⚠  Reiniciar ambiente (apaga projetos)";setOnClickListener{AlertDialog.Builder(this@MainActivity).setMessage("Apagar rootfs, setup, downloads, ferramentas e TODOS os projetos em /root/workspace? So as chaves de API ficam.").setNegativeButton("Cancelar",null).setPositiveButton("Apagar"){_,_->TerminalSession.current?.stop();TerminalSession.manualSession?.stop();stopService(Intent(this@MainActivity,TerminalService::class.java));Toast.makeText(this@MainActivity,"Removendo ambiente...",Toast.LENGTH_SHORT).show();Thread{Thread.sleep(600);val ok=SetupManager(this@MainActivity,{}, {_,_,_->}).restart();runOnUiThread{if(isDestroyed)return@runOnUiThread;if(ok){sessionSetupReady=false;showSetup()} else Toast.makeText(this@MainActivity,"Falha ao remover ambiente; tente novamente.",Toast.LENGTH_LONG).show()}}.start()}.show()}})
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
  val showSpace={used:Long->val free=android.os.StatFs(filesDir.path).availableBytes;space.text="Ambiente Linux: ${FilesCore.formatSize(used)} usados • ${FilesCore.formatSize(free)} livres no aparelho";spaceBar.progress=if(used+free>0)((used*1000)/(used+free)).toInt() else 0};if(envUsedCache>=0&&System.currentTimeMillis()-envUsedAt<60000)showSpace(envUsedCache)else Thread{val used=runCatching{rootfs.walkTopDown().onEnter{!java.nio.file.Files.isSymbolicLink(it.toPath())}.filter{it.isFile&&!java.nio.file.Files.isSymbolicLink(it.toPath())}.sumOf{it.length()}}.getOrDefault(0L);envUsedCache=used;envUsedAt=System.currentTimeMillis();runOnUiThread{if(!isDestroyed&&screen=="files")showSpace(used)}}.start()
  if(ApkBuild.isProject(childrenNames(guest)))root.addView(Button(this).apply{tag="primary";text="⚒  Compilar APK deste projeto";setOnClickListener{compileApk(guest)}})
  if(guest!=FilesCore.HOME)root.addView(Button(this).apply{text="⬆  Pasta acima";setOnClickListener{showFiles(FilesCore.parent(guest),"",sort,grid)}})
  val host=FilesCore.hostFile(rootfs,guest)
  val children=host?.listFiles()?.map{FilesCore.Entry(it.name,it.isDirectory,if(it.isDirectory)0L else it.length(),it.lastModified())}?:emptyList()
  val entries=FilesCore.visible(children,query,sort)
  val dateFmt=SimpleDateFormat("dd/MM/yyyy HH:mm",Locale("pt","BR"))
  val sc=ScrollView(this);val box=LinearLayout(this).apply{orientation=1};sc.addView(box);root.addView(sc,LinearLayout.LayoutParams(-1,0,1f))
  if(entries.isEmpty())note(box,if(query.isBlank())"Pasta vazia. Arquivos criados pelo agente aparecem aqui." else "Nada encontrado para \"$query\".")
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
  if(grid){var i=0;while(i<entries.size){val line=LinearLayout(this);line.addView(entryView(entries[i]),LinearLayout.LayoutParams(0,-2,1f).apply{setMargins(0,0,dp(4),dp(8))});if(i+1<entries.size)line.addView(entryView(entries[i+1]),LinearLayout.LayoutParams(0,-2,1f).apply{setMargins(dp(4),0,0,dp(8))}) else line.addView(View(this),LinearLayout.LayoutParams(0,-2,1f));box.addView(line);i+=2}}
  else for(e in entries)box.addView(entryView(e),LinearLayout.LayoutParams(-1,-2).apply{setMargins(0,0,0,dp(8))})
  note(root,"Toque longo num item: editar no micro, abrir no terminal, analisar com o agente, copiar caminho, renomear ou apagar.")
  setContentView(root)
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
  val host=FilesCore.hostFile(File(filesDir,"rootfs"),guest)?:return
  val options=if(isDir)arrayOf("⚒ Compilar APK","Abrir no terminal","Analisar com agente","Copiar caminho","Renomear","Apagar") else arrayOf("Editar no micro (IDE)","Abrir no terminal","Analisar com agente","Copiar caminho","Renomear","Apagar")
  AlertDialog.Builder(this).setTitle(host.name).setItems(options,DialogInterface.OnClickListener{_,which->when(if(isDir)which+10 else which){
   10->compileApk(guest)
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
  startForegroundService(Intent(this,TerminalService::class.java))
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
 override fun onDestroy(){TerminalSession.current?.clearCallbacks();TerminalSession.manualSession?.clearCallbacks();webAgent?.destroy();webManual?.destroy();webAgent=null;webManual=null;super.onDestroy()}
}

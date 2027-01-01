import com.offtec.claudeterminal.core.*
import java.io.File
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.security.MessageDigest
import java.util.zip.GZIPOutputStream
import java.util.zip.GZIPInputStream

fun main(){
 check(BridgeCore.bridgeDepth(null)==0);check(BridgeCore.bridgeDepth("-2")==0);check(BridgeCore.canBridge("1"));check(!BridgeCore.canBridge("2"));check(BridgeCore.exportPath("/root/workspace/out.apk")=="/root/workspace/out.apk");check(BridgeCore.exportPath("relative.apk")==null);check(BridgeCore.exportPath("/root/../etc/passwd")==null);check(BridgeCore.exportPath("/root/../root/file.apk")==null);check(BridgeCore.exportPath("/root/file\nname")==null);check(BridgeCore.exportPath("/root/.alforge/gateway.env")==null);check(BridgeCore.exportResolvedPath("/root/.codex/auth.json")==null);check(BridgeCore.mime("app.apk")=="application/vnd.android.package-archive");check(BridgeCore.mime("readme.txt")=="text/plain");check(BridgeCore.mime("x.unknown")=="application/octet-stream")
 check(BridgeCore.manualCommand("ls -la")=="ls -la");check(BridgeCore.manualCommand("ls\nrm -rf /")==null);check(BridgeCore.manualCommand("ls\rrm")==null);check(BridgeCore.manualCommand("a\u0003b")==null);check(BridgeCore.manualCommand("  ")==null);check(BridgeCore.manualCommand("ls‮txt")==null);check(BridgeCore.manualCommand("ls⁦x⁩")==null);check(BridgeCore.manualCommand("x".repeat(2001))==null)
 check(BridgeCore.reqNames(listOf("manual-200-5.req","manual.req","manual-100-9.req","export-1-1.req","manual-x.req","manual-100-3.req.tmp"),"manual")==listOf("manual.req","manual-100-9.req","manual-200-5.req"))
 check(ProviderCore.testKeyMessage(" ")!!.contains("API key"));check(ProviderCore.testKeyMessage("secret")==null);check(ProviderCore.resolve("provider0",true)=="");check(ProviderCore.resolve("gemini",true)=="gemini");check(ProviderCore.resolve("groq",false)=="")
 check(ProviderCore.openAiModels("{\"data\":[{\"id\":\"z\"},{\"id\":\"a\"}]}")==listOf("a","z"))
 check(ProviderCore.openAiModels("{\"data\":[{\"id\":\"anthropic/claude-fable-5.2\",\"supported_sampling_parameters\":[\"max_tokens\",\"stop\"]},{\"id\":\"qwen/qwen4-35b-a3b-uncensored\"}]}").contains("qwen/qwen4-35b-a3b-uncensored"))
 check(ProviderCore.geminiModels("{\"models\":[{\"name\":\"models/gemini-free\"}]}")==listOf("gemini-free"))
 check(ProviderCore.httpError(401).contains("Chave invalida")); check(ProviderCore.httpError(429).contains("Quota"))
 check(ProviderCore.mask("secret1234")=="****1234")
 check(ProviderCore.normalizeBase(" https://example.test/v1/// ")=="https://example.test/v1")
 check(ProviderCore.openAiModels("{\"data\":[{\"id\":\"z\"},{\"id\":\"a-free\"}]}")==listOf("a-free","z"))
 check(ProviderCore.geminiModels("{\"models\":[{\"name\":\"models/gemini-ok\",\"supportedGenerationMethods\":[\"generateContent\"]},{\"name\":\"models/gemini-no\",\"supportedGenerationMethods\":[\"embedContent\"]}]}")==listOf("gemini-ok"))
 check(ProviderCore.httpError(404).contains("Base ou modelo"));check(ProviderCore.httpError(404,"Groq","modelo-x").contains("Groq")&&ProviderCore.httpError(404,"Groq","modelo-x").contains("modelo-x")&&ProviderCore.httpError(404,"Groq","modelo-x").contains("Chaves de API"));check(ProviderCore.httpError(400).contains("Requisicao"))
 check(ProviderCore.httpError(403).contains("sem permissao"));check(ProviderCore.httpError(503).contains("indisponivel"))
 check(ProviderCore.selectModel(listOf("a","b"),"b")=="b");check(ProviderCore.selectModel(listOf("a","b"),"x")=="a")
 check(ProviderCore.presetModels("groq").contains("openai/gpt-oss-120b"));check(ProviderCore.presetModels("nvidia").contains("openai/gpt-oss-120b"));check(ProviderCore.presetBase("nvidia").contains("integrate.api.nvidia.com"));check(ProviderCore.migrateProvider("provider1","")=="gemini");check(ProviderCore.migrateProvider("provider0","https://api.groq.com/openai/v1")=="groq");check(ProviderCore.rotation("groq","custom",listOf("a","b"))==listOf("custom","a","b"))
 check(ProviderCore.presetModels("inferway").first()==ProviderCore.inferwayFree);check(ProviderCore.presetBase("inferway")=="https://api.inferway.ai/v1");check(ProviderCore.isPaidModel("inferway",ProviderCore.inferwayPaid));check(!ProviderCore.isPaidModel("inferway",ProviderCore.inferwayFree));check(ProviderCore.modelLabel("inferway",ProviderCore.inferwayPaid).contains("PAGO"));check(ProviderCore.modelLabel("inferway",ProviderCore.inferwayFree).contains("grátis"));check(ProviderCore.rotation("inferway",ProviderCore.inferwayFree)==listOf(ProviderCore.inferwayFree));check(ProviderCore.rotation("inferway",ProviderCore.inferwayPaid)==listOf(ProviderCore.inferwayPaid,ProviderCore.inferwayFree));check(ProviderCore.migrateProvider("provider0","https://api.inferway.ai/v1")=="inferway");check(ProviderCore.httpError(402).contains("Sem saldo ou cota"));check(ProviderCore.providerGuide("inferway").contains("inferway.ai"));check(ProviderCore.providerGuide("gemini").contains("aistudio.google.com/apikey"));check(ProviderCore.providerGuide("groq").contains("console.groq.com/keys"));check(ProviderCore.providerGuide("nvidia").contains("build.nvidia.com"))
 val f=File.createTempFile("setup-state","txt"); SetupState.write(f,SetupStage.NODE);check(SetupState.read(f)==SetupStage.NODE);f.delete()
 val bytes="hash fixture".toByteArray();val h=MessageDigest.getInstance("SHA-256").digest(bytes).joinToString(""){"%02x".format(it)}
 val hf=File.createTempFile("setup-hash","bin");hf.writeBytes(bytes);check(SetupDownloads.sha256(hf)==h);hf.delete()
 val h512=MessageDigest.getInstance("SHA-512").digest(bytes).joinToString(""){"%02x".format(it)};val hfile=File.createTempFile("setup-hash512","bin");hfile.writeBytes(bytes);check(SetupDownloads.sha512(hfile)==h512);hfile.delete()
 check(SetupDecision.hasSpace(600,600));check(!SetupDecision.hasSpace(599,600));check(!SetupDecision.needsStructuralRepair(false,true));check(SetupDecision.needsStructuralRepair(true,false));check(SetupDecision.displayProgress(120,100)==100L);check(SetupDecision.displayProgress(120,0)==120L)
 val tar=ByteArrayOutputStream();fun entry(name:String,type:Char,data:ByteArray=byteArrayOf(),mode:Int=493,link:String=""){val head=ByteArray(512);fun put(o:Int,n:Int,s:String){s.toByteArray().copyInto(head,o,0,minOf(n,s.toByteArray().size))};put(0,100,name);put(100,8,"%07o".format(mode));put(108,8,"0000000");put(116,8,"0000000");put(124,12,"%011o".format(data.size));put(136,12,"00000000000");put(157,100,link);head[156]=type.code.toByte();put(257,6,"ustar\u0000");put(263,2,"00");tar.write(head);tar.write(data);repeat((512-data.size%512)%512){tar.write(0)}}
 fun paxRecord(k:String,v:String):ByteArray{var n=k.length+v.toByteArray().size+3;while((n.toString().length+k.length+v.toByteArray().size+3)!=n)n=n.toString().length+k.length+v.toByteArray().size+3;return "$n $k=$v\n".toByteArray()}
 fun long(type:Char,value:String){entry("././@LongLink",type,(value+"\u0000").toByteArray())}
 entry("pkg/usr/local/bin/node",'0',"node!".toByteArray());entry("pkg/escape/../bad",'0',byteArrayOf(1));entry("pkg/dev",'3');entry("pkg/dir",'5');entry("pkg/link",'2',link="usr/local/bin/node")
 long('L',"pkg/__generated__");entry("truncated",'5');long('L',"pkg/__generated__/a-very-long-generated-file-name-that-must-not-be-truncated.txt");entry("truncated",'0',"longname".toByteArray())
 entry("pkg/target",'0',"hardtarget".toByteArray());entry("pkg/hard",'1',link="pkg/target")
 entry("pkg/absolute-link",'2',link="/target");entry("pkg/escape-link",'2',link="../../../../outside")
 entry("pkg/readonly",'0',"locked".toByteArray(),292)
 entry("pkg/NetLock...Fotanusítvány.pem",'0',"certificado".toByteArray())
 entry("pkg/usr",'5');entry("pkg/merged-usr",'2',link="usr");entry("./pkg/merged-usr/bin/tool",'0',"internal-link".toByteArray())
 val paxPath="./pkg/merged-usr/bin/pax-tool";val paxData=paxRecord("path",paxPath);entry("PaxHeaders/x",'x',paxData);entry("ignored",'0',"paxpath".toByteArray())
 val paxDir=paxRecord("path","pkg/pax-directory/long-pax-file.txt");entry("PaxHeaders/dir",'x',paxDir);entry("ignored-dir",'0',"paxpath".toByteArray())
 val paxLink=paxRecord("linkpath","./pkg/target");entry("PaxHeaders/hard",'x',paxLink);entry("pkg/pax-hard-dot",'1',link="bad")
 entry("pkg/pax-hard",'1',link="./pkg/target")
 entry("pkg/change",'5');entry("pkg/change",'0',"replaced-dir".toByteArray());entry("pkg/replace-file",'0',"old".toByteArray());entry("pkg/replace-file/sub",'5');entry("pkg/replace-link",'2',link="target");entry("pkg/replace-link",'0',"regular".toByteArray())
 tar.write(ByteArray(1024));val out=File.createTempFile("tar-test","dir");out.delete();out.mkdirs();TarReader.extract(tar.toByteArray().inputStream(),out,1)
 
 check(File(out,"usr/local/bin/node").readText()=="node!");
 check(!File(out,"bad").exists());
 check(!File(out,"dev").exists());
 check(File(out,"__generated__/a-very-long-generated-file-name-that-must-not-be-truncated.txt").readText()=="longname");
 check(File(out,"pax-directory/long-pax-file.txt").readText()=="paxpath");
 check(File(out,"usr/bin/tool").readText()=="internal-link");check(File(out,"usr/bin/pax-tool").readText()=="paxpath");
 check(File(out,"hard").readText()=="hardtarget");
 check(File(out,"absolute-link").isFile&&File(out,"absolute-link").readText()=="hardtarget");check(!File(out,"escape-link").exists())
 check(File(out,"NetLock...Fotanusítvány.pem").readText()=="certificado");
 check(File(out,"pax-hard").readText()=="hardtarget");
 check(File(out,"change").readText()=="replaced-dir");
 check(File(out,"replace-file/sub").isDirectory);
 check(File(out,"replace-link").readText()=="regular");
 // A second extraction must repair owner permissions left read-only by the archive.
 File(out,"__generated__").walkTopDown().filter{it.isFile}.forEach{it.setWritable(false,false)}
 File(out,"__generated__").walkBottomUp().filter{it.isDirectory}.forEach{it.setWritable(false,false);it.setExecutable(false,false)}
 TarReader.extract(tar.toByteArray().inputStream(),out,1)
 check(File(out,"usr/local/bin/node").readText()=="node!");check(File(out,"readonly").readText()=="locked"&&File(out,"readonly").canWrite());check(File(out,"__generated__/a-very-long-generated-file-name-that-must-not-be-truncated.txt").canWrite());check(File(out,"__generated__").canWrite()&&File(out,"__generated__").canExecute())
 check(File(out,"replace-link").readText()=="regular");out.deleteRecursively()
 val gz=ByteArrayOutputStream();GZIPOutputStream(gz).use{it.write(tar.toByteArray())};val gzOut=File.createTempFile("gzip-tar","dir");gzOut.delete();gzOut.mkdirs();GZIPInputStream(gz.toByteArray().inputStream()).use{TarReader.extract(it,gzOut,1)};check(File(gzOut,"usr/local/bin/node").readText()=="node!");check(File(gzOut,"__generated__/a-very-long-generated-file-name-that-must-not-be-truncated.txt").isFile);gzOut.deleteRecursively()
 check(SetupDownloads.shouldAppend(10,206));check(!SetupDownloads.shouldAppend(10,200));check(!SetupDownloads.shouldAppend(0,206));check(SetupDownloads.shouldResetAfter416(8,416));check(!SetupDownloads.shouldResetAfter416(0,416))
 check(SetupDownloads.validContentRange("bytes 10-19/30",10));check(!SetupDownloads.validContentRange("bytes 9-19/30",10));check(!SetupDownloads.validContentRange("bytes 10-19/19",10));check(!SetupDownloads.validContentRange(null,10));check(SetupDownloads.isHtmlContentType("text/html; charset=UTF-8"));check(!SetupDownloads.isHtmlContentType("application/x-xz"))
 check(SetupDownloads.debAlternatives("https://deb.debian.org/debian-security/pool/updates/main/g/git/git.deb").let{it.first().startsWith("https://ftp.debian.org/debian-security/pool/updates/")&&it.any{a->a.startsWith("https://snapshot.debian.org/archive/debian-security/")}});check(SetupDownloads.debAlternatives("https://deb.debian.org/debian/pool/main/g/git.deb").all{it.contains("git.deb")});check(SetupDownloads.debAlternatives("https://example.com/git.deb").isEmpty())
 check(SetupDownloads.stripAnsi("\u001b[31mvermelho\u001b[0m\r\n") == "vermelho\r\n")
 check(SetupDownloads.compareVersions("v2.11.0-teste","2.10.10-teste")>0);check(SetupDownloads.compareVersions("2.11.0","2.11.0-teste")==0)
 val diag=SetupDownloads.diagnostic("2.11.0-teste",60,"15","Marca Modelo","groq","modelo-x","claude",true,"", "1 GB","pronta");check(diag.contains("vc60")&&diag.contains("groq/modelo-x")&&!diag.contains("secret")&&!diag.contains("chave="))
 check(SetupDownloads.replayRequired(true,true));check(!SetupDownloads.replayRequired(false,true));check(SetupDownloads.replayRequired(false,false))
 val hist=OutputHistory(8);hist.append("abé🙂c");check(hist.byteSize()<=8);check(hist.snapshot()=="bé🙂c");val big=OutputHistory(1024);big.append("x".repeat(5000));check(big.byteSize()==1024&&big.snapshot().length==1024);check(SessionDecision.shouldReconnect(true,true));check(!SessionDecision.shouldReconnect(false,true));check(!SessionDecision.shouldReconnect(true,false))
 check(SetupDecision.needsRootfs(false,true));check(SetupDecision.needsRootfs(true,false));check(!SetupDecision.needsRootfs(true,true))
 check(RootfsSource.latestVersion("<a href=\"20261224_05%3A45/\">x</a><a href=\"20261226_05%3A24/\">y</a>")=="20261226_05:24");check(RootfsSource.shaForRootfs("c9c71b5e64267ff5c5a22a5c4d687a4001860b90c7a2585025345ca512a0cfff  rootfs.tar.xz\n88f6f847e4b138248efb5d429daa315b157148b7ce32bd785bc8d562318b2d46  rootfs.squashfs")=="c9c71b5e64267ff5c5a22a5c4d687a4001860b90c7a2585025345ca512a0cfff");check(RootfsSource.rootfsUrl("20261226_05:24").endsWith("20261226_05%3A24/rootfs.tar.xz"))
 for(mask in 0 until 64){val bits=(0..5).map{mask and (1 shl it)!=0};check(SetupDecision.ready(bits[0],bits[1],bits[2],bits[3],bits[4],bits[5])==(mask==63))}
 check(SetupDecision.ready(true,true,true,true,true,true));check(!SetupDecision.ready(true,false,true,true,true,true))
 // Simulated upgrades from 1.0.2 and interrupted 1.0.3 installs must not be treated as ready.
 check(!SetupDecision.ready(true,false,true,true,true,true));check(!SetupDecision.ready(true,true,true,true,true,false));check(SetupDecision.needsRootfs(true,false))
 val publishDir=File.createTempFile("publish-test","dir");publishDir.delete();publishDir.mkdirs();val part=File(publishDir,"item.part");val dest=File(publishDir,"item");part.writeText("verified-by-caller");dest.writeText("corrupt old destination");check(SetupDownloads.publishPart(part,dest));check(dest.readText()=="verified-by-caller"&&!part.exists());val empty=File(publishDir,"empty");empty.createNewFile();check(!SetupDownloads.publishPart(empty,File(publishDir,"never")));publishDir.deleteRecursively()
 check(SetupStage.entries.toList()==listOf(SetupStage.ROOTFS,SetupStage.NODE,SetupStage.LIBATOMIC,SetupStage.CLAUDE,SetupStage.DONE))

 // 2.1.0 atalhos/arquivos/permissoes
 check(Shortcuts.defaults.any{it.first=="Executar projeto"})
 check(Shortcuts.decode(Shortcuts.encode(listOf("Meu" to "rode x","" to "y")))==listOf("Meu" to "rode x"))
 check(FilesCore.normalize("/root/workspace/../workspace")== "/root/workspace")
 check(FilesCore.normalize("/etc/passwd")==null);check(FilesCore.normalize("/root/../../etc")==null)
 check(FilesCore.parent("/root/workspace/a")=="/root/workspace");check(FilesCore.parent("/root")=="/root")
 check(FilesCore.breadcrumbs("/root/workspace/x")==listOf("root" to "/root","workspace" to "/root/workspace","x" to "/root/workspace/x"))
 check(FilesCore.isSensitive(".offtec-gateway.json"));check(FilesCore.isSensitive(".offtec-signatures.json"));check(listOf(".alforge",".alforge-bridge","gateway.env",".codex","auth.json").all{FilesCore.isSensitive(it)});check(!FilesCore.isSensitive("hello.py"))
 check(FilesCore.kind("a.py",false)=="codigo");check(FilesCore.kind("a.apk",false)=="apk");check(FilesCore.kind("x",true)=="pasta")
 check(FilesCore.formatSize(512)=="512 B");check(FilesCore.formatSize(2048)=="2.0 KB")
 val ents=listOf(FilesCore.Entry("b.txt",false,10,2),FilesCore.Entry("pasta",true,0,1),FilesCore.Entry(".offtec-gateway.json",false,5,3),FilesCore.Entry("a.py",false,99,4))
 check(FilesCore.visible(ents,"",FilesCore.Sort.NOME).map{it.name}==listOf("pasta","a.py","b.txt"))
 check(FilesCore.visible(ents,"py",FilesCore.Sort.TAMANHO).map{it.name}==listOf("a.py"))
 check(FilesCore.shellQuote("/root/a'b")=="'/root/a'\\''b'")
 check(FilesCore.cdCommand("/root/minha pasta")=="cd '/root/minha pasta' && pwd")
 check(FilesCore.cdCommand("/etc")==null)
 val fsRoot=File.createTempFile("rootfs","dir");fsRoot.delete();File(fsRoot,"root/workspace").mkdirs();File(fsRoot,"root/workspace/ok.txt").writeText("oi")
 check(FilesCore.hostFile(fsRoot,"/root/workspace/ok.txt")!=null);check(FilesCore.hostFile(fsRoot,"/etc/passwd")==null)
 java.nio.file.Files.createSymbolicLink(File(fsRoot,"root/workspace/escape").toPath(),File("/etc").toPath())
 check(FilesCore.hostFile(fsRoot,"/root/workspace/escape/passwd")==null);fsRoot.deleteRecursively()
 check(PermissionModes.valid("auto")=="bypassPermissions");check(PermissionModes.claudeArgs("acceptEdits")=="--permission-mode acceptEdits")
 check(AgentKind.valid("codex")=="codex"&&AgentKind.valid("bad")=="claude")
 check(AgentKind.codexArgs("bypassPermissions")=="--yolo"&&AgentKind.codexArgs("manual")=="")
 check(AgentKind.codexCommand("bypassPermissions").contains("CODEX_HOME=/root/.codex")&&AgentKind.codexCommand("bypassPermissions").contains("codex login --device-auth")&&AgentKind.codexCommand("bypassPermissions").endsWith("exec /usr/local/bin/codex --no-alt-screen --yolo"))
 check(AgentKind.codexCommand("manual").endsWith("exec /usr/local/bin/codex --no-alt-screen"))
 check(!PasteGuard.needsConfirm("ls -la"));check(PasteGuard.needsConfirm("a\nb"));check(PasteGuard.needsConfirm("x".repeat(2001)))
 check(PasteGuard.needsConfirm("ls\r"));check(PasteGuard.sanitize("a\u001b[201~b\r\n")=="a[201~b");check(PasteGuard.sanitize("x\u0085y\u009fz")=="xyz");check(PasteGuard.sanitize("cmd\n \t\r\n")=="cmd");check(PasteGuard.sanitize("a\nb")=="a\nb");check(PasteGuard.lineCount("a\r\nb\rc")==3);check(PasteGuard.lineCount("a\nb\nc")==3&&PasteGuard.lineCount("")==0&&PasteGuard.preview("\n  oi mundo  \nx")=="oi mundo")
 check(CodexPin.VERSION=="0.180.0"&&CodexPin.URL.endsWith("codex-0.180.0-linux-arm64.tgz")&&Regex("^[0-9a-f]{64}$").matches(CodexPin.SHA256))
 // 2.1.1: preview limitado, delete sem seguir symlink, confinamento sensivel, escape
 val bigFile=File.createTempFile("preview","bin");bigFile.writeBytes(ByteArray(200000){65});check(FilesCore.readPreview(bigFile).size==65536);check(FilesCore.readPreview(bigFile,10).size==10);bigFile.delete()
 val outside=File.createTempFile("outside","dir");outside.delete();outside.mkdirs();File(outside,"keep.txt").writeText("keep")
 val tree=File.createTempFile("tree","dir");tree.delete();tree.mkdirs();File(tree,"a.txt").writeText("a")
 java.nio.file.Files.createSymbolicLink(File(tree,"link-out").toPath(),outside.toPath())
 check(FilesCore.deleteEntry(File(tree,"link-out")));check(File(outside,"keep.txt").exists())
 java.nio.file.Files.createSymbolicLink(File(tree,"link-out2").toPath(),outside.toPath())
 check(FilesCore.deleteEntry(tree));check(!tree.exists());check(File(outside,"keep.txt").readText()=="keep");outside.deleteRecursively()
 val fs2=File.createTempFile("rootfs2","dir");fs2.delete();File(fs2,"root/workspace").mkdirs();File(fs2,"root/.offtec-gateway.json").writeText("{}")
 check(FilesCore.hostFile(fs2,"/root/.offtec-gateway.json")==null)
 java.nio.file.Files.createSymbolicLink(File(fs2,"root/workspace/inocente").toPath(),File(fs2,"root/.offtec-gateway.json").toPath())
 check(FilesCore.hostFile(fs2,"/root/workspace/inocente")==null);fs2.deleteRecursively()
 check(FilesCore.analyzeCommand("/root/workspace/a\nb")==null);check(FilesCore.analyzeCommand("/root/workspace/a b.py")=="analisa este arquivo: /root/workspace/a b.py")
 // 2.2.1: Loja sem instalacao concorrente, dependencia generica, epoca de sessao, CTRL por aba
 val busy=ToolBusy();check(busy.tryStart("jdk","Instalando…"));check(!busy.tryStart("jdk","Instalando…"));check(busy.tryStart("go","Instalando…"))
 busy.update("jdk","JDK — 10 / 206 MB",48);check(busy.state("jdk")!!.fraction==48);check(busy.state("jdk")!!.label=="Instalando…");check(!busy.isEmpty())
 busy.finish("jdk");check(busy.state("jdk")==null);check(busy.tryStart("jdk","Removendo…"));busy.finish("jdk");busy.finish("go");check(busy.isEmpty())
 val gradle=ToolStore.byId("gradle")!!;check(ToolStore.dependencyMessage(gradle).contains("JDK 21 (Java)"));check(ToolStore.dependencyNote(gradle).contains("JDK 21 (Java)"))
 check(ToolStore.dependents("jdk").map{it.id}==listOf("gradle","apktool","apkbuild"));check(ToolStore.dependents("go").isEmpty())
 val epoch=SessionEpoch();val e1=epoch.next("agent");check(epoch.isCurrent("agent",e1));val e2=epoch.next("agent");check(!epoch.isCurrent("agent",e1));check(epoch.isCurrent("agent",e2))
 val em=epoch.next("manual");check(epoch.isCurrent("manual",em));check(epoch.isCurrent("agent",e2))
 val ctrl=TerminalCtrl();ctrl.arm("agent");check(ctrl.consume("manual","c")=="c");check(ctrl.isArmed("agent"));check(ctrl.consume("agent","c")=="\u0003");check(!ctrl.isArmed("agent"))
 ctrl.arm("manual");check(ctrl.consume("manual","longo")=="longo");check(ctrl.isArmed("manual"));check(ctrl.consume("manual","d")=="\u0004")
 // 2.3.0: navegacao/voltar e rotulo de status
 check(UiNav.backTarget("terminal",true,true)==null);check(UiNav.backTarget("setup",false,false)==null)
 check(UiNav.backTarget("providers",true,true)=="terminal");check(UiNav.backTarget("providers",true,false)=="manual")
 check(UiNav.backTarget("providers",false,false)=="setup");check(UiNav.backTarget("store",true,false)=="terminal")
 check(UiNav.backTarget("config",false,false)=="setup");check(UiNav.backTarget("files",true,true)=="terminal")
 check(UiNav.statusLabel("agent"," • GEMINI gemini-3.1-flash-lite",false)=="● GEMINI gemini-3.1-flash-lite")
 check(UiNav.statusLabel("manual","",false)=="● MANUAL • zsh");check(UiNav.statusLabel("agent"," • GROQ x",true)=="● ENCERRADA")
 check(UiNav.statusLabel("agent","",false)=="● SEM CHAVE")
 // 2.5.0: IDE micro + ferramentas do Linux no nucleo
 check(FilesCore.editCommand("/root/workspace/a b.py")=="micro '/root/workspace/a b.py'")
 check(FilesCore.editCommand("/root/workspace/a'b.py")=="micro '/root/workspace/a'\\''b.py'")
 check(FilesCore.editCommand("/root/workspace/a\nb")==null);check(FilesCore.editCommand("/etc/passwd")==null)
 check(ToolStore.byId("micro")!!.core);check(ToolStore.byId("neofetch")!!.core);check(ToolStore.byId("utils")!!.core)
 check(ToolStore.visible("micro").any{it.id=="micro"});check(ToolStore.visible("neofetch").any{it.id=="neofetch"})
 check(ToolStore.catalog.filter{it.core}.map{it.id}.containsAll(listOf("python","node","git","zsh","micro","neofetch","utils","claude")))

 // 2.5.1 regressao: upgrade de estado 2.3.0 nao rebaixa componente valido.
 // machine-id 0444, awk -> /usr/bin/mawk (absoluto guest), Claude sem cli.js.
 val up=File.createTempFile("upgrade-230","dir");up.delete();up.mkdirs()
 val uroot=File(up,"rootfs");val usetup=File(up,"setup");usetup.mkdirs()
 fun ufile(path:String,exec:Boolean=false){val f=File(uroot,path);f.parentFile.mkdirs();if(path.endsWith("node")||path.endsWith("claude.exe")||path.endsWith("linux-arm64/claude"))f.writeBytes(byteArrayOf(0x7f,69,76,70)+ByteArray(1_000_000)) else f.writeText("x");if(exec)f.setExecutable(true,false)}
 ufile("etc/os-release");ufile("etc/machine-id");File(uroot,"etc/machine-id").setWritable(false,false)
 ufile("usr/bin/mawk",true);ufile("usr/bin/sh",true);File(uroot,"etc/alternatives").mkdirs()
 java.nio.file.Files.createSymbolicLink(File(uroot,"etc/alternatives/awk").toPath(),java.nio.file.Paths.get("/usr/bin/mawk"))
 java.nio.file.Files.createSymbolicLink(File(uroot,"bin").toPath(),java.nio.file.Paths.get("usr/bin"))
 ufile("usr/local/bin/node",true)
 File(uroot,"usr/local/lib/node_modules/npm/node_modules/@sigstore/protobuf-specs/dist/__generated__").mkdirs()
 ufile("usr/lib/aarch64-linux-gnu/libatomic.so.1")
 ufile("usr/local/lib/node_modules/@anthropic-ai/claude-code/bin/claude.exe",true)
 ufile("usr/local/lib/node_modules/@anthropic-ai/claude-code-linux-arm64/claude",true)
 ufile("usr/local/lib/node_modules/@anthropic-ai/claude-code/cli-wrapper.cjs")
 ufile("usr/local/lib/node_modules/@anthropic-ai/claude-code/install.cjs")
 check(!File(uroot,"usr/local/lib/node_modules/@anthropic-ai/claude-code/cli.js").exists())
 java.nio.file.Files.createSymbolicLink(File(uroot,"usr/local/bin/claude").toPath(),java.nio.file.Paths.get("../lib/node_modules/@anthropic-ai/claude-code/bin/claude.exe"))
 ufile("usr/local/bin/python3",true);ufile("usr/bin/git",true);ufile("usr/bin/zsh",true)
 ufile("usr/bin/neofetch",true);ufile("usr/bin/micro",true);ufile("usr/bin/jq",true)
 check(GuestFs.resolve(uroot,"/etc/alternatives/awk")==File(uroot,"usr/bin/mawk"))
 check(GuestFs.resolve(uroot,"/bin/zsh")==File(uroot,"usr/bin/zsh"))
 check(GuestFs.structureValid(uroot));check(GuestFs.claudeValid(uroot));check(GuestFs.toolsValid(uroot))
 // marcadores ausentes (estado pre-upgrade) sao curados sem download
 val healed=GuestFs.healMarkers(usetup,uroot,mapOf("rootfs.ok" to "r","node.ok" to "n","atomic.ok" to "a","claude.ok" to "ok","tools.ok" to "ok"))
 check(healed.toSet()==setOf("rootfs.ok","node.ok","atomic.ok","claude.ok","tools.ok"))
 check(GuestFs.healMarkers(usetup,uroot,emptyMap()).isEmpty())
 // marcador com hash diferente nao e sobrescrito (upgrade real pendente)
 File(usetup,"node.ok").writeText("hash-antigo")
 check(GuestFs.healMarkers(usetup,uroot,mapOf("node.ok" to "novo")).isEmpty());check(File(usetup,"node.ok").readText()=="hash-antigo")
 // forceClaude: skip nao cura claude.ok
 File(usetup,"claude.ok").delete()
 check(GuestFs.healMarkers(usetup,uroot,mapOf("claude.ok" to "ok"),setOf("claude.ok")).isEmpty());check(!File(usetup,"claude.ok").exists())
 // Claude quebrado de verdade (sem exe) nao e curado nem valido
 File(uroot,"usr/local/lib/node_modules/@anthropic-ai/claude-code/bin/claude.exe").delete()
 check(!GuestFs.claudeValid(uroot));check(GuestFs.healMarkers(usetup,uroot,mapOf("claude.ok" to "ok")).isEmpty())
 // symlink em loop / escape nao trava nem valida
 java.nio.file.Files.createSymbolicLink(File(uroot,"usr/bin/loop").toPath(),java.nio.file.Paths.get("/usr/bin/loop"))
 check(GuestFs.resolve(uroot,"/usr/bin/loop")==null);check(GuestFs.resolve(uroot,"/../../etc")==null)
 File(uroot,"etc/machine-id").setWritable(true,false);up.deleteRecursively()
 // 2.5.2 regressao A07: boas-vindas colorida do .bashrc vazando na captura
 val polluted="\u001B[38;5;208mOFFTEC\u001B[0m terminal manual (bash)\n2.1.357 (Claude Code)"
 check(CommandOutput.claudeVersion(polluted,"2.1.357")=="2.1.357 (Claude Code)")
 check(CommandOutput.claudeVersion("[38;5;208mOFFTEC[0m terminal manual (bash)\n2.1.357 (Claude Code)","2.1.357")=="2.1.357 (Claude Code)")
 check(CommandOutput.claudeVersion(polluted,"9.9.9")==null)
 check(CommandOutput.claudeVersion("2.1.357 (Claude Code)","2.1.357")=="2.1.357 (Claude Code)")
 check(!CommandOutput.clean(polluted).contains("terminal manual"))
 check(CommandOutput.lineStartingWith("\u001B[38;5;208mOFFTEC\u001B[0m terminal manual (zsh)\nPython 3.12.16","Python 3")=="Python 3.12.16")
 check(CommandOutput.lineStartingWith("OFFTEC terminal manual (bash)\ngit version 2.39.5","git version")=="git version 2.39.5")
 check(CommandOutput.numericVersionLine("OFFTEC terminal manual (bash)\n2.12.1")=="2.12.1")
 check(CommandOutput.numericVersionLine("OFFTEC terminal manual (bash)")==null)
 check(CommandOutput.lineStartingWith("ALFORGE terminal manual (zsh)\ngit version 2.39.5","git version")=="git version 2.39.5")
 // 2.5.3 regressao A07: neofetch --version imprime "Neofetch 7.1.0" e faz
 // exit 1 (script oficial); a cadeia com && morria e o Setup falhava com a
 // propria versao como mensagem. Saida real completa nao falta nada; saida
 // so com a linha do neofetch reporta as demais como aviso (nunca erro).
 val coreFull="Neofetch 7.1.0\nVersion: 2.0.11\nGNU Wget 1.21.3 built on linux-gnu.\ntree v2.1.0 (c) 1996 - 2022 by Steve Baker\nfile-5.44\nless 590 (PCRE2 regular expressions)\nhtop 3.2.2\nman 2.11.2\njq-1.6\nGNU Make 4.3\n3.40.1 2022-12-28 14:03:47"
 check(CommandOutput.coreToolsMissing(coreFull).isEmpty())
 check(CommandOutput.coreToolsMissing("\u001B[38;5;208mOFFTEC\u001B[0m terminal manual (bash)\n"+coreFull).isEmpty())
 val neoOnly=CommandOutput.coreToolsMissing("Neofetch 7.1.0")
 check(!neoOnly.contains("neofetch"));check(neoOnly.containsAll(listOf("micro","wget","jq","sqlite3")))
 check(CommandOutput.coreToolsMissing("bash: neofetch: command not found").contains("neofetch"))
 // cosmetica nao bloqueia: marcador novo + essenciais abre o terminal;
 // marcador antigo (pre-2.5) sem cosmeticas ainda pede Setup uma vez.
 check(SetupDecision.toolsReady("Python 3.12.16\nneofetch + micro + utilidades\n",true,false))
 check(!SetupDecision.toolsReady("Python 3.12.16\ngit version 2.39.5\nzsh 5.9\n",true,false))
 check(SetupDecision.toolsReady("Python 3.12.16\n",true,true))
 check(!SetupDecision.toolsReady(null,true,true));check(!SetupDecision.toolsReady("neofetch",false,true))
 // essenciais validos sem cosmeticas: heal cura tools.ok, toolsValid segue
 // falso p/ installTools tentar completar na mesma passada (auto-cura).
 val elfDir=java.nio.file.Files.createTempDirectory("offtec-tools").toFile();val troot=File(elfDir,"rootfs");val tsetup=File(elfDir,"setup")
 for(f in listOf("usr/local/bin/python3","usr/bin/git","usr/bin/zsh")){val x=File(troot,f);x.parentFile.mkdirs();x.writeText("x")}
 java.nio.file.Files.createSymbolicLink(File(troot,"bin").toPath(),java.nio.file.Paths.get("usr/bin"))
 check(GuestFs.essentialToolsValid(troot));check(!GuestFs.toolsValid(troot))
 check(GuestFs.healMarkers(tsetup,troot,mapOf("tools.ok" to "ok\nneofetch + micro + utilidades")).contains("tools.ok"))
 elfDir.deleteRecursively()

 // 2.5.4 pos-AI-Studio: mergeRc com $b/$(git_branch)/$- nao pode lancar
 // IllegalArgumentException nem manter rc antigo; bloco truncado substituido.
 val rcBlock="git_branch(){ local b=\$(git symbolic-ref --short HEAD 2>/dev/null); [ -n \"\$b\" ] && echo \" (\$b)\"; }\nPROMPT='\$(git_branch) '\ncase \$- in *i*) echo oi;; esac"
 val rcOld="# meu rc\nexport EDITOR=vim\n\n# >>> OFFTEC >>>\nbloco velho sem guarda\n# <<< OFFTEC <<<\n"
 val rcMerged=RcMerge.merge(rcOld,rcBlock)
 check(rcMerged.contains("export EDITOR=vim"));check(!rcMerged.contains("bloco velho"))
 check(rcMerged.contains("\$(git_branch)"));check(rcMerged.contains("case \$- in *i*)"))
 check(RcMerge.merge(rcMerged,rcBlock)==rcMerged) // idempotente, sem duplicar
 val rcTrunc=RcMerge.merge("export X=1\n# >>> OFFTEC >>>\nbloco cortado sem fim\n",rcBlock)
 check(rcTrunc.contains("export X=1"));check(!rcTrunc.contains("bloco cortado"))
 check(rcTrunc.contains("# <<< OFFTEC <<<"))
 check(RcMerge.merge("",rcBlock).startsWith("# >>> OFFTEC >>>"))
 check(RcMerge.merge("export Y=2\n",rcBlock).contains("export Y=2"))
 // symlink absoluto de .deb resolve dentro do guest (toolInstalled/installTools)
 val sp=java.nio.file.Files.createTempDirectory("offtec-symlink").toFile();val sroot=File(sp,"rootfs")
 File(sroot,"usr/bin").mkdirs();File(sroot,"etc/alternatives").mkdirs()
 File(sroot,"usr/bin/php8.2").writeText("x")
 java.nio.file.Files.createSymbolicLink(File(sroot,"etc/alternatives/php").toPath(),java.nio.file.Paths.get("/usr/bin/php8.2"))
 java.nio.file.Files.createSymbolicLink(File(sroot,"usr/bin/php").toPath(),java.nio.file.Paths.get("/etc/alternatives/php"))
 check(!File(sroot,"usr/bin/php").exists()) // host: falso negativo que rebaixava
 check(GuestFs.exists(sroot,"/usr/bin/php"));check(GuestFs.exists(sroot,"/etc/alternatives/php"))
 check(!GuestFs.exists(sroot,"/usr/bin/nao-existe"))
 sp.deleteRecursively()
 // installDebs: sem token esperado = nao executou = erro antes do marcador
 check(ToolVerify.missing("PHP 8.2.32 (cli)",listOf("PHP 8")).isEmpty())
 check(ToolVerify.missing("bash: php: command not found",listOf("PHP 8"))==listOf("PHP 8"))
 check(ToolVerify.missing("",listOf("gcc"))==listOf("gcc"))
 check(ToolVerify.missing("jq-1.6\nGNU Make 4.3",listOf("jq-","GNU Make","nano"))==listOf("nano"))
 // requireSpace: desconto do existente e orcamento cosmetico menor
 check(SetupDecision.spaceNeed(300_000_000L,250_000_000L)==50_000_000L)
 check(SetupDecision.spaceNeed(60_000_000L,80_000_000L)==0L)
 check(SetupDecision.toolsSpaceBytes(true)==60_000_000L)
 check(SetupDecision.toolsSpaceBytes(false)==300_000_000L)
 // 2.5.5 regressao A07: Setup concluiu, terminal abriu, Loja -> Terminal
 // caia no Setup/reparo. Estrutura so exige essencial (sem __generated__ do
 // npm, sem bin==usr/bin exato, sem awk); sessao pronta nunca reavalia.
 check(SetupDecision.canOpenTerminal(true,false));check(SetupDecision.canOpenTerminal(false,true))
 check(!SetupDecision.canOpenTerminal(false,false))
 val np=java.nio.file.Files.createTempDirectory("offtec-nav").toFile();val nroot=File(np,"rootfs")
 fun nfile(path:String,exec:Boolean=false){val f=File(nroot,path);f.parentFile.mkdirs();if(path.endsWith("node")||path.endsWith("claude.exe")||path.endsWith("linux-arm64/claude"))f.writeBytes(byteArrayOf(0x7f,69,76,70)+ByteArray(1_000_000)) else f.writeText("x");if(exec)f.setExecutable(true,false)}
 nfile("etc/os-release");nfile("etc/machine-id");nfile("usr/local/bin/node",true)
 nfile("bin/sh",true);nfile("usr/bin/git",true) // bin real (nao symlink), sem awk, sem npm
 check(GuestFs.structureValid(nroot))
 File(nroot,"bin/sh").delete();check(!GuestFs.structureValid(nroot)) // sem shell = quebrado de verdade
 nfile("usr/bin/sh",true);java.nio.file.Files.createSymbolicLink(File(nroot,"bin/sh").toPath(),java.nio.file.Paths.get("/usr/bin/sh"))
 check(GuestFs.structureValid(nroot))
 np.deleteRecursively()
 // 2.6.2 regressao A07: fechar e abrir caia no Setup como primeira vez.
 // Abertura (processo novo) com instalacao valida vai direto ao terminal
 // mesmo sem marcadores/extractor/cosmeticas; parcial sem setup.done e
 // sem essenciais continua no Setup; so Reiniciar (sem rootfs) volta.
 check(SetupDecision.diskReady(true,true,true,false)) // done+estrutura+claude, sem essenciais/cosmetica
 check(SetupDecision.diskReady(false,true,true,true)) // sem setup.done, disco prova completo
 check(!SetupDecision.diskReady(false,true,true,false)) // parcial: Setup completa
 check(!SetupDecision.diskReady(true,false,true,true)) // sem estrutura = quebrado
 check(!SetupDecision.diskReady(true,true,false,true)) // sem Claude = quebrado
 check(SetupDecision.healSetupDone(false,true,true,true))
 check(!SetupDecision.healSetupDone(true,true,true,true))
 check(!SetupDecision.healSetupDone(false,true,true,false))
 // Fecha/reabre simulado em disco: instalacao completa, NENHUM marcador.
 val rp=java.nio.file.Files.createTempDirectory("offtec-reopen").toFile()
 val rroot=File(rp,"rootfs");val rsetup=File(rp,"setup")
 fun rfile(path:String,exec:Boolean=false){val f=File(rroot,path);f.parentFile.mkdirs();if(path.endsWith("node")||path.endsWith("claude.exe")||path.endsWith("linux-arm64/claude")){f.writeBytes(byteArrayOf(0x7f,69,76,70)+ByteArray(1_000_000))}else f.writeText("x");if(exec)f.setExecutable(true,false)}
 rfile("etc/os-release");rfile("etc/machine-id");rfile("usr/local/bin/node",true);rfile("bin/sh",true)
 rfile("usr/local/lib/node_modules/@anthropic-ai/claude-code/bin/claude.exe",true)
 rfile("usr/local/lib/node_modules/@anthropic-ai/claude-code-linux-arm64/claude",true)
 rfile("usr/local/lib/node_modules/@anthropic-ai/claude-code/cli-wrapper.cjs")
 rfile("usr/local/lib/node_modules/@anthropic-ai/claude-code/install.cjs")
 rfile("usr/local/bin/python3",true);rfile("usr/bin/git",true);rfile("bin/zsh",true)
 // 1a abertura pos-upgrade: sem setup.done/marcadores -> terminal + cura
 check(SetupDecision.diskReady(File(rp,"setup.done").isFile,GuestFs.structureValid(rroot),GuestFs.claudeValid(rroot),GuestFs.essentialToolsValid(rroot)))
 GuestFs.healMarkers(rsetup,rroot,mapOf("rootfs.ok" to "ok","node.ok" to "ok","atomic.ok" to "ok","claude.ok" to "ok","tools.ok" to "ok\nneofetch + micro + utilidades"))
 if(SetupDecision.healSetupDone(false,GuestFs.structureValid(rroot),GuestFs.claudeValid(rroot),GuestFs.essentialToolsValid(rroot)))File(rp,"setup.done").writeText("ALFORGE setup complete\n")
 check(File(rp,"setup.done").isFile&&File(rsetup,"claude.ok").isFile&&File(rsetup,"tools.ok").isFile)
 // 2a abertura (processo novo, sem latch): direto ao terminal
 check(SetupDecision.diskReady(File(rp,"setup.done").isFile,GuestFs.structureValid(rroot),GuestFs.claudeValid(rroot),GuestFs.essentialToolsValid(rroot)))
 // Marcador apagado de novo nao expulsa: done+estrutura+claude bastam
 File(rsetup,"tools.ok").delete();File(rsetup,"atomic.ok").delete()
 check(SetupDecision.diskReady(true,GuestFs.structureValid(rroot),GuestFs.claudeValid(rroot),false))
 rp.deleteRecursively()

 // 2.6.3 regressao A07: "Estrutura essencial incompleta" em loop apos
 // instalar. Cada item fragil isolado: diagnostico nomeia, auto-reparo
 // conserta so o item, funcional nunca bloqueia.
 val dp2=java.nio.file.Files.createTempDirectory("offtec-diag").toFile();val droot=File(dp2,"rootfs")
 fun dfile(path:String,exec:Boolean=false){val f=File(droot,path);f.parentFile.mkdirs();if(path.endsWith("node")||path.endsWith("claude.exe")||path.endsWith("linux-arm64/claude")){f.writeBytes(byteArrayOf(0x7f,69,76,70)+ByteArray(1_000_000))}else f.writeText("x");if(exec)f.setExecutable(true,false)}
 dfile("usr/lib/os-release");dfile("usr/bin/dash",true);dfile("usr/local/bin/node") // node sem +x
 dfile("usr/local/lib/node_modules/@anthropic-ai/claude-code/bin/claude.exe") // exe sem +x, sem install.cjs
 dfile("usr/local/lib/node_modules/@anthropic-ai/claude-code-linux-arm64/claude",true)
 dfile("usr/local/lib/node_modules/@anthropic-ai/claude-code/cli-wrapper.cjs")
 // etc/os-release e bin ausentes, machine-id symlink quebrado, sem link claude
 File(droot,"etc").mkdirs()
 java.nio.file.Files.createSymbolicLink(File(droot,"etc/machine-id").toPath(),java.nio.file.Paths.get("/var/lib/dbus/machine-id"))
 val diag0=GuestFs.diagnose(droot)
 check(diag0.any{it.contains("os-release")});check(diag0.any{it.contains("machine-id")})
 check(diag0.any{it.contains("node sem permissao")});check(diag0.any{it.contains("claude.exe sem permissao")})
 check(diag0.any{it.contains("install.cjs")});check(diag0.any{it.contains("link usr/local/bin/claude")})
 check(!GuestFs.functional(droot)) // sem os-release/shell ainda
 val fixed=GuestFs.repairStructure(droot)
 check(fixed.any{it.contains("machine-id")});check(fixed.any{it.contains("os-release")})
 check(fixed.any{it.contains("bin -> usr/bin")});check(fixed.any{it.contains("link claude")})
 check(GuestFs.functional(droot));check(GuestFs.structureValid(droot));check(GuestFs.claudeValid(droot))
 check(GuestFs.nodeValid(droot));check(GuestFs.rootfsValid(droot))
 // so resta pendencia que nao bloqueia (install.cjs)
 check(GuestFs.diagnose(droot)==listOf("install.cjs ausente (nao bloqueia)"))
 check(GuestFs.repairStructure(droot).isEmpty()) // idempotente
 // machine-id apagado / node sem +x de novo: continua funcional, sem loop
 File(droot,"etc/machine-id").delete();File(droot,"usr/local/bin/node").setExecutable(false,false)
 check(GuestFs.functional(droot));check(GuestFs.structureValid(droot))
 check(GuestFs.diagnose(droot).any{it.contains("machine-id")})
 GuestFs.repairStructure(droot);check(GuestFs.isFile(droot,"/etc/machine-id"))
 // quebrado de verdade: sem exe nao e funcional nem valido
 File(droot,"usr/local/lib/node_modules/@anthropic-ai/claude-code/bin/claude.exe").delete()
 check(!GuestFs.functional(droot));check(!GuestFs.claudeValid(droot))
 check(GuestFs.diagnose(droot).any{it.contains("claude.exe ausente")})
 dp2.deleteRecursively()
 // 2.6.4 auditoria: binario truncado/nao-ELF nao passa como valido
 val elfAuditDir=java.nio.file.Files.createTempDirectory("offtec-elf").toFile()
 val trunc=File(elfAuditDir,"node");trunc.writeBytes(byteArrayOf(0x7f,69,76,70)+ByteArray(100))
 check(!GuestFs.elfValid(trunc,1_000_000))
 val notElf=File(elfAuditDir,"x");notElf.writeBytes(ByteArray(2_000_000))
 check(!GuestFs.elfValid(notElf,1_000_000))
 val okElf=File(elfAuditDir,"y");okElf.writeBytes(byteArrayOf(0x7f,69,76,70)+ByteArray(1_000_000))
 check(GuestFs.elfValid(okElf,1_000_000));check(!GuestFs.elfValid(null,1))
 elfAuditDir.deleteRecursively()
 // 2.6.5 regressao A07 15:03: install.cjs linkSync + proot --link2symlink
 // deixa bin/claude.exe como symlink ABSOLUTO DO HOST. GuestFs re-raizava
 // como guest e o exe instalado/funcional parecia ausente p/ sempre:
 // Setup rebaixava 170 MB, instalava OK, checagem final reprovava (loop).
 val lp=java.nio.file.Files.createTempDirectory("offtec-link2symlink").toFile();val lroot=File(lp,"files/rootfs")
 fun lfile(path:String,elf:Boolean=false){val f=File(lroot,path);f.parentFile.mkdirs();if(elf)f.writeBytes(byteArrayOf(0x7f,69,76,70)+ByteArray(1_000_000))else f.writeText("x");f.setExecutable(true,false)}
 lfile("etc/os-release");lfile("etc/machine-id");lfile("usr/bin/dash",true);lfile("usr/local/bin/node",true)
 lfile("usr/local/lib/node_modules/@anthropic-ai/claude-code/cli-wrapper.cjs")
 lfile("usr/local/lib/node_modules/@anthropic-ai/claude-code/install.cjs")
 lfile("usr/local/lib/node_modules/@anthropic-ai/claude-code-linux-arm64/claude",true)
 File(lroot,"usr/local/lib/node_modules/@anthropic-ai/claude-code/bin").mkdirs()
 File(lroot,"usr/local/bin").mkdirs()
 // symlink absoluto do host, como o link2symlink cria no aparelho
 java.nio.file.Files.createSymbolicLink(File(lroot,"usr/local/lib/node_modules/@anthropic-ai/claude-code/bin/claude.exe").toPath(),
   java.nio.file.Paths.get(File(lroot,"usr/local/lib/node_modules/@anthropic-ai/claude-code-linux-arm64/claude").absolutePath))
 java.nio.file.Files.createSymbolicLink(File(lroot,"usr/local/bin/claude").toPath(),
   java.nio.file.Paths.get("../lib/node_modules/@anthropic-ai/claude-code/bin/claude.exe"))
 check(GuestFs.claudeValid(lroot));check(GuestFs.functional(lroot))
 check(GuestFs.diagnose(lroot).none{it.contains("claude.exe ausente")||it.contains("link usr/local/bin/claude")})
 // auto-reparo normaliza p/ relativo e continua valido/idempotente
 val lfixed=GuestFs.repairStructure(lroot)
 check(lfixed.any{it.contains("claude.exe religado")})
 check(java.nio.file.Files.readSymbolicLink(File(lroot,"usr/local/lib/node_modules/@anthropic-ai/claude-code/bin/claude.exe").toPath()).toString()=="../../claude-code-linux-arm64/claude")
 check(GuestFs.claudeValid(lroot));check(GuestFs.functional(lroot))
 check(GuestFs.repairStructure(lroot).none{it.contains("claude.exe religado")})
 // 2.6.6 pos-AI-Studio: alvo == hostPrefix exato = raiz guest
 java.nio.file.Files.createSymbolicLink(File(lroot,"usr/local/bin/raiz").toPath(),java.nio.file.Paths.get(lroot.absolutePath))
 check(GuestFs.resolve(lroot,"/usr/local/bin/raiz")==lroot)
 check(GuestFs.resolve(lroot,"/usr/local/bin/raiz/etc/os-release")==File(lroot,"etc/os-release"))
 // alias restrito ao formato filesDir Android
 java.nio.file.Files.createSymbolicLink(File(lroot,"usr/local/bin/alias").toPath(),java.nio.file.Paths.get("/data/user/0/com.offtec.claudeterminal/files/rootfs/usr/bin/dash"))
 check(GuestFs.resolve(lroot,"/usr/local/bin/alias")==File(lroot,"usr/bin/dash"))
 java.nio.file.Files.createSymbolicLink(File(lroot,"usr/local/bin/aliasraiz").toPath(),java.nio.file.Paths.get("/data/data/com.offtec.claudeterminal/files/rootfs"))
 check(GuestFs.resolve(lroot,"/usr/local/bin/aliasraiz")==lroot)
 // "/files/rootfs/" fora do formato NAO e alias: re-raiza como guest comum
 java.nio.file.Files.createSymbolicLink(File(lroot,"usr/local/bin/falso").toPath(),java.nio.file.Paths.get("/home/user/files/rootfs/usr/bin/dash"))
 check(GuestFs.resolve(lroot,"/usr/local/bin/falso")==File(lroot,"home/user/files/rootfs/usr/bin/dash"))
 check(!GuestFs.exists(lroot,"/usr/local/bin/falso"))
 java.nio.file.Files.createSymbolicLink(File(lroot,"usr/local/bin/falso2").toPath(),java.nio.file.Paths.get("/data/user/abc/pkg/files/rootfs/usr/bin/dash"))
 check(!GuestFs.exists(lroot,"/usr/local/bin/falso2"))
 // nodeValid nao depende de canExecute do host (toolInstalled consistente)
 File(lroot,"usr/local/bin/node").setExecutable(false,false)
 check(GuestFs.nodeValid(lroot))
 // chmod do reparo nunca segue symlink p/ fora do root
 val foraDoRoot=File(lp,"fora.txt");foraDoRoot.writeText("intacto")
 java.nio.file.Files.setPosixFilePermissions(foraDoRoot.toPath(),setOf(java.nio.file.attribute.PosixFilePermission.OWNER_READ))
 File(lroot,"etc/machine-id").delete()
 java.nio.file.Files.createSymbolicLink(File(lroot,"etc/machine-id").toPath(),foraDoRoot.toPath())
 GuestFs.repairStructure(lroot)
 check(foraDoRoot.readText()=="intacto")
 check(java.nio.file.attribute.PosixFilePermission.OWNER_WRITE !in java.nio.file.Files.getPosixFilePermissions(foraDoRoot.toPath()))
 check(GuestFs.isFile(lroot,"/etc/machine-id")&&!java.nio.file.Files.isSymbolicLink(File(lroot,"etc/machine-id").toPath()))
 lp.deleteRecursively()
 // 2.8.1 pos-AI-Studio: repairStructure via ConfinedFs — etc/ e usr/local/bin
 // como symlink plantado p/ fora nao recebem escrita/delete do host.
 val rp2=java.nio.file.Files.createTempDirectory("offtec-repair-confined").toFile()
 val rroot2=File(rp2,"rootfs");val rout=File(rp2,"fora");rout.mkdirs()
 File(rout,"intacto.txt").writeText("intacto")
 File(rroot2,"usr/lib").mkdirs();File(rroot2,"usr/lib/os-release").writeText("x")
 File(rroot2,"usr/bin").mkdirs();File(rroot2,"usr/bin/dash").writeText("x")
 File(rroot2,"usr/local/lib/node_modules/@anthropic-ai/claude-code/bin").mkdirs()
 File(rroot2,"usr/local/lib/node_modules/@anthropic-ai/claude-code/bin/claude.exe")
   .writeBytes(byteArrayOf(0x7f,69,76,70)+ByteArray(1_000_000))
 java.nio.file.Files.createSymbolicLink(File(rroot2,"etc").toPath(),rout.toPath())
 File(rroot2,"usr/local").mkdirs()
 java.nio.file.Files.createSymbolicLink(File(rroot2,"usr/local/bin").toPath(),rout.toPath())
 GuestFs.repairStructure(rroot2)
 check(File(rout,"intacto.txt").readText()=="intacto")
 check(!File(rout,"machine-id").exists()&&!File(rout,"os-release").exists())
 check(!File(rout,"claude").exists()&&!File(rout,"node").exists())
 check(rout.listFiles()!!.map{it.name}==listOf("intacto.txt"))
 rp2.deleteRecursively()
 println("Core JVM tests passed (resume/200/416 policy, marker recovery and read-only double extraction)")
 apkBuildTests()

}
// 2.7.0 Compilador APK
fun apkBuildTests(){
 check(ToolStore.byId("apkbuild")!!.needs=="jdk")
 check(ToolStore.dependents("jdk").any{it.id=="apkbuild"})
 check(ToolStore.byId("apkbuild")!!.downloadMb==73)
 check(ApkBuild.isProject(listOf("AndroidManifest.xml","src")))
 check(!ApkBuild.isProject(listOf("src","README.md")))
 check(ApkBuild.apkGuestPath("/root/workspace/meu-app")=="/root/workspace/meu-app/build/meu-app.apk")
 check(ApkBuild.apkGuestPath("/root/workspace/meu app!")=="/root/workspace/meu app!/build/meuapp.apk")
 check(ApkBuild.parseApkPath("log\nAPK_PATH=/root/workspace/meu-app/build/meu-app.apk\n")=="/root/workspace/meu-app/build/meu-app.apk")
 check(ApkBuild.parseApkPath("sem caminho")==null)
 check(ApkBuild.parseApkPath("APK_PATH=/etc/passwd.apk")==null)
 check(ApkBuild.isApk("app.APK"));check(!ApkBuild.isApk("app.zip"))

 // ConfinedFs (C3): symlink plantado p/ fora nunca recebe escrita/delete/chmod
 val cfRoot=File.createTempFile("confined","dir");cfRoot.delete();cfRoot.mkdirs()
 val cfOut=File.createTempFile("confined-out","dir");cfOut.delete();cfOut.mkdirs()
 File(cfOut,"segredo.txt").writeText("intacto")
 File(cfRoot,"root").mkdirs();File(cfRoot,"usr/bin").mkdirs()
 java.nio.file.Files.createSymbolicLink(File(cfRoot,"root/.config").toPath(),cfOut.toPath())
 check(!ConfinedFs.writeTextAtomic(cfRoot,"/root/.config/segredo.txt","trocado"))
 check(File(cfOut,"segredo.txt").readText()=="intacto")
 check(!ConfinedFs.delete(cfRoot,"/root/.config/segredo.txt"))
 check(File(cfOut,"segredo.txt").exists())
 check(!ConfinedFs.chmod(cfRoot,"/root/.config/segredo.txt",writable=false))
 // symlink final: escrita atomica substitui o link, nao o alvo
 java.nio.file.Files.createSymbolicLink(File(cfRoot,"root/link.txt").toPath(),File(cfOut,"segredo.txt").toPath())
 check(ConfinedFs.writeTextAtomic(cfRoot,"/root/link.txt","novo"))
 check(File(cfOut,"segredo.txt").readText()=="intacto")
 check(!java.nio.file.Files.isSymbolicLink(File(cfRoot,"root/link.txt").toPath()))
 check(ConfinedFs.readText(cfRoot,"/root/link.txt")=="novo")
 // symlink interno legitimo (merged-usr) continua funcionando
 java.nio.file.Files.createSymbolicLink(File(cfRoot,"bin").toPath(),java.nio.file.Paths.get("usr/bin"))
 check(ConfinedFs.writeTextAtomic(cfRoot,"/bin/ferramenta","x",executable=true))
 check(File(cfRoot,"usr/bin/ferramenta").readText()=="x")
 check(ConfinedFs.delete(cfRoot,"/bin/ferramenta"))
 check(!File(cfRoot,"usr/bin/ferramenta").exists())
 // delete de arvore com link p/ fora apaga o link, preserva o alvo
 File(cfRoot,"root/proj").mkdirs()
 java.nio.file.Files.createSymbolicLink(File(cfRoot,"root/proj/escape").toPath(),cfOut.toPath())
 check(ConfinedFs.delete(cfRoot,"/root/proj"))
 check(File(cfOut,"segredo.txt").readText()=="intacto")
 check(ConfinedFs.ensureDir(cfRoot,"/root/a/b")!=null)
 check(ConfinedFs.ensureDir(cfRoot,"/root/.config/sub")==null)
 check(ConfinedFs.writeTextAtomic(cfRoot,"/../fora.txt","x")==false)
 check(ConfinedFs.replaceSymlink(cfRoot,"/usr/local/bin/tool","../lib/tool"))
 // MaintenanceLock (A4)
 check(MaintenanceLock.tryAcquire("setup"))
 check(!MaintenanceLock.tryAcquire("loja"))
 check(MaintenanceLock.holder()=="setup")
 MaintenanceLock.release("loja");check(MaintenanceLock.holder()=="setup")
 MaintenanceLock.release("setup");check(MaintenanceLock.isFree())
 check(MaintenanceLock.withLock("compilar"){42}==42);check(MaintenanceLock.isFree())
 check(MaintenanceLock.tryAcquire("wait-owner"))
 check(!MaintenanceLock.acquireWait("wait-timeout",120))
 check(MaintenanceLock.holder()=="wait-owner")
 MaintenanceLock.release("wait-owner");check(MaintenanceLock.isFree())
 val deadOwner=Thread{check(MaintenanceLock.tryAcquire("dead-owner"))};deadOwner.start();deadOwner.join()
 check(MaintenanceLock.holderInfo()?.owner=="dead-owner")
 check(MaintenanceLock.forceReleaseStale(10*60_000L)=="dead-owner");check(MaintenanceLock.isFree())
 val liveReady=java.util.concurrent.CountDownLatch(1);val liveDone=java.util.concurrent.CountDownLatch(1)
 val liveOwner=Thread{check(MaintenanceLock.tryAcquire("live-owner"));liveReady.countDown();liveDone.await();MaintenanceLock.release("live-owner")}
 liveOwner.start();check(liveReady.await(2,java.util.concurrent.TimeUnit.SECONDS))
 check(MaintenanceLock.forceReleaseStale(10*60_000L)==null);check(MaintenanceLock.holder()=="live-owner")
 liveDone.countDown();liveOwner.join();check(MaintenanceLock.isFree())
 // 2.8.3 pos-AI-Studio: decoder UTF-8 REPLACE, prompt bash, CTRL toggle
 val dec=Utf8StreamDecoder()
 val inv=dec.decode(byteArrayOf(0x61,0xFF.toByte(),0x62),3)
 check(inv=="a\uFFFD b".replace(" ","")) // 1 byte invalido nao congela
 check(dec.decode("ok\n".toByteArray(),3)=="ok\n") // saida continua depois
 val dec2=Utf8StreamDecoder();val eacute="é".toByteArray()
 check(dec2.decode(eacute,1)=="");check(dec2.decode(byteArrayOf(eacute[1]),1)=="é") // multibyte partido
 val dec3=Utf8StreamDecoder();val flood=ByteArray(100000){0xFF.toByte()}
 check(dec3.decode(flood,flood.size).length==100000) // sem OOM/loop
 check(TerminalPrompt.manualReady("ALFORGE ~/workspace ❯ "))
 check(TerminalPrompt.manualReady("root@localhost:~# "))
 check(TerminalPrompt.manualReady("user@host:/root/workspace$ "))
 check(TerminalPrompt.manualReady("\u001B[38;5;208mALFORGE\u001B[0m \u001B[36m~\u001B[0m ❯ "))
 check(!TerminalPrompt.manualReady("ALFORGE ~/workspace ❯\nbaixando pacotes..."));check(!TerminalPrompt.agentReady("Claude Code\nresposta parcial"))
 check(!TerminalPrompt.agentReady("Welcome to Claude Code"));check(!TerminalPrompt.agentReady("pensando"))
 check(TerminalPrompt.agentReady("resposta\n❯ \nbypass permissions on"));check(!TerminalPrompt.agentReady("❯ antigo\nl1\nl2\nl3\nl4\nstreaming..."))
 check(TerminalPrompt.agentReady("\u001B[?25l\u001B[38;5;208m❯\u001B[0m"))
 val ub=("a".repeat(12287)+"é"+"b".repeat(100)).toByteArray();val ue=Utf8Chunks.chunkEnd(ub,0,12288);check(ue==12287);check(String(ub,0,ue).endsWith("a"));check(String(ub,ue,ub.size-ue).startsWith("é"))
 check(!SetupDownloads.captivePortal(404,"text/html"));check(!SetupDownloads.captivePortal(403,"text/html; charset=UTF-8"));check(SetupDownloads.captivePortal(200,"text/html"));check(!SetupDownloads.captivePortal(200,"application/x-xz"))
 val ctrl2=TerminalCtrl();check(ctrl2.toggle("agent"));check(ctrl2.isArmed("agent"));check(!ctrl2.toggle("agent"));check(!ctrl2.isArmed("agent"))
 ctrl2.arm("manual");check(ctrl2.consume("manual","l")=="\u000C");check(!ctrl2.isArmed("manual"))
 // ServiceBusy: servico nao morre com sessao/loja/manutencao; assets nao segura
 check(!ServiceBusy.busy(false,false,"encerrada","encerrada",null,false))
 check(!ServiceBusy.busy(false,false,null,null,"assets",false))
 check(ServiceBusy.busy(true,false,null,null,null,false))
 check(ServiceBusy.busy(false,false,"iniciando",null,null,false))
 check(ServiceBusy.busy(false,false,null,"manutencao",null,false))
 check(ServiceBusy.busy(false,false,null,null,"loja-jdk",false))
 check(ServiceBusy.busy(false,false,null,null,"setup",false))
 check(ServiceBusy.busy(false,false,null,null,null,true))
}

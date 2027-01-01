package com.offtec.claudeterminal.core

import java.io.*
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.nio.file.Files
import java.nio.file.LinkOption

object SetupDownloads {
    fun debAlternatives(url:String):List<String> {
        val security=url.startsWith("https://deb.debian.org/debian-security/")
        if(!security&&!url.startsWith("https://deb.debian.org/debian/"))return emptyList()
        val path=if(security)url.substringAfter("https://deb.debian.org/debian-security/") else url.substringAfter("https://deb.debian.org/debian/")
        val repo=if(security)"debian-security" else "debian"
        val mirrors=listOf("https://ftp.debian.org/$repo/$path","https://archive.debian.org/$repo/$path")
        val snapshots=listOf("20261201T000000Z","20250101T000000Z","20240101T000000Z").map{ "https://snapshot.debian.org/archive/$repo/$it/$path" }
        return (mirrors+snapshots).distinct()
    }
    fun stripAnsi(s:String):String=Regex("\\u001B(?:\\[[0-?]*[ -/]*[@-~]|\\][^\\u0007]*(?:\\u0007|\\u001B\\\\)|[@-_])|[\\u0000-\\u0008\\u000B\\u000C\\u000E-\\u001F]").replace(s,"")
    fun versionParts(tag:String):List<Int>?=Regex("(?:^|[^0-9])(\\d+(?:\\.\\d+){1,3})").find(tag)?.groupValues?.get(1)?.split('.')?.mapNotNull{it.toIntOrNull()}
    fun compareVersions(a:String,b:String):Int { val x=versionParts(a)?:return 0;val y=versionParts(b)?:return 0;for(i in 0 until maxOf(x.size,y.size)){val d=(x.getOrElse(i){0}).compareTo(y.getOrElse(i){0});if(d!=0)return d};return 0 }
    fun replayRequired(pageIsNew:Boolean,hasTerminalContent:Boolean)=pageIsNew||!hasTerminalContent
    fun diagnostic(version:String,vc:Int,android:String,device:String,provider:String,model:String,agent:String,setup:Boolean,lastError:String,free:String,session:String)=
        "ALFORGE $version (vc$vc) • Android $android • $device • $provider/$model • agente $agent • setup ${if(setup)"pronto" else "pendente"} • livre $free • sessão $session"+(if(lastError.isBlank())"" else "\nÚltimo erro: $lastError")
    fun isHtmlContentType(value:String?):Boolean=value?.substringBefore(';')?.trim()?.equals("text/html",true)==true
    /** Portal cativo so em sucesso HTTP: 404/403 text/html e erro real do servidor. */
    fun captivePortal(status:Int,contentType:String?):Boolean=status in 200..299&&isHtmlContentType(contentType)
    fun validContentRange(header:String?,offset:Long):Boolean { if(offset<0)return false;val m=Regex("^bytes (\\d+)-(\\d+)/(\\d+|\\*)$").matchEntire(header?.trim()?:return false)?:return false;val start=m.groupValues[1].toLongOrNull()?:return false;val end=m.groupValues[2].toLongOrNull()?:return false;val total=m.groupValues[3];return start==offset&&end>=start&&(total=="*"||(total.toLongOrNull()?.let{it>end}==true)) }
    fun publishPart(part:File,dest:File):Boolean { if(!part.isFile||part.length()==0L)return false; dest.parentFile?.mkdirs();val size=part.length();return runCatching{Files.move(part.toPath(),dest.toPath(),java.nio.file.StandardCopyOption.ATOMIC_MOVE,java.nio.file.StandardCopyOption.REPLACE_EXISTING);dest.isFile&&dest.length()==size}.getOrDefault(false) }
    fun shouldAppend(offset:Long,status:Int)=offset>0 && status==206
    fun shouldResetAfter416(offset:Long,status:Int)=offset>0&&status==416
    fun sha256(file: File): String = digest(file,"SHA-256")
    fun sha512(file: File): String = digest(file,"SHA-512")
    private fun digest(file:File,algorithm:String):String { val md=MessageDigest.getInstance(algorithm); file.inputStream().use { i -> val b=ByteArray(65536); while(true){val n=i.read(b);if(n<0)break;md.update(b,0,n)} }; return md.digest().joinToString(""){ "%02x".format(it) } }
    fun download(url:String, part:File, expected:String, progress:(Long,Long)->Unit={_,_->}, cancelled:()->Boolean={false}, algorithm:String="SHA-256") { part.parentFile?.mkdirs();val sidecar=File(part.parentFile,part.name+".meta");val tag="$url\n$expected";if(part.exists()&&(!sidecar.isFile||runCatching{sidecar.readText()!=tag}.getOrDefault(true)))part.delete();runCatching{sidecar.writeText(tag)};var failure:Exception?=null;repeat(4){attempt->if(cancelled())throw InterruptedIOException("Download cancelado");var c:HttpURLConnection?=null;try{val offset=if(part.exists())part.length()else 0L;c=(URL(url).openConnection() as HttpURLConnection).apply{connectTimeout=20000;readTimeout=60000;setRequestProperty("User-Agent","Alforge/2.9.0");if(offset>0)setRequestProperty("Range","bytes=$offset-");connect()};val code=c.responseCode;if(shouldResetAfter416(offset,code)){part.delete();throw IOException("Servidor recusou retomada; reiniciando download")};if(code !in 200..299)throw IOException(if(code==404||code==403)"HTTP $code: arquivo nao esta mais no servidor (versao pinada saiu do ar). Atualize o ALFORGE e tente de novo." else "HTTP $code");if(captivePortal(code,c.contentType)){throw IOException("A rede/Wi-Fi retornou uma página de login em vez do arquivo. Conecte-se à rede e tente de novo.")};val append=shouldAppend(offset,code);if(append&&!validContentRange(c.getHeaderField("Content-Range"),offset)){part.delete();throw IOException("Content-Range invalido; reiniciando download")};if(offset>0&&!append)part.delete();val total=(c.getHeaderField("Content-Length")?.toLongOrNull()?:-1L)+(if(append)offset else 0L);c.inputStream.use{input->FileOutputStream(part,append).use{out->val b=ByteArray(65536);while(true){if(cancelled())throw InterruptedIOException("Download cancelado");val n=input.read(b);if(n<0)break;out.write(b,0,n);progress(part.length(),total)};out.fd.sync()}};if(!digest(part,algorithm).equals(expected,true)){part.delete();sidecar.delete();throw IOException("$algorithm invalido (arquivo do servidor nao confere; nao vou baixar de novo)")};sidecar.delete();return}catch(e:Exception){failure=e;if(cancelled())throw InterruptedIOException("Download cancelado");if(e.message?.contains("invalido (arquivo")==true||e.message?.startsWith("HTTP 404")==true||e.message?.startsWith("HTTP 403")==true)throw e;if(attempt<3)Thread.sleep(500L shl attempt)}finally{c?.disconnect()}};throw IOException("Download falhou: ${failure?.message}",failure) }
}

class OutputHistory(private val capBytes:Int=512*1024){private val chunks=ArrayDeque<Pair<String,Int>>();private var bytes=0
 @Synchronized fun append(s:String){if(s.isEmpty())return;val b=s.toByteArray(Charsets.UTF_8).size;chunks.addLast(s to b);bytes+=b;while(bytes>capBytes&&chunks.size>1){bytes-=chunks.removeFirst().second};if(bytes>capBytes&&chunks.isNotEmpty()){val (only,ob)=chunks.removeFirst();val excess=ob-capBytes;var cut=0;var removed=0;while(removed<excess&&cut<only.length){val cp=Character.codePointAt(only,cut);cut+=Character.charCount(cp);removed+=when{cp<128->1;cp<2048->2;cp<65536->3;else->4}};val kept=only.substring(cut);val kb=kept.toByteArray(Charsets.UTF_8).size;chunks.addFirst(kept to kb);bytes=kb}}
 @Synchronized fun clear(){chunks.clear();bytes=0};@Synchronized fun snapshot()=chunks.joinToString(""){it.first};@Synchronized fun byteSize()=bytes}
object SessionDecision { fun shouldReconnect(alive:Boolean,fdValid:Boolean)=alive&&fdValid }

/**
 * Debian rootfs do linuxcontainers: o servidor mantem so os ultimos ~3 dias
 * de builds datados, entao pinar uma data quebra o Setup inicial em poucos
 * dias (404 em 26/12/2026 com a build de 20/12). Resolve a build mais nova
 * da listagem oficial e confere o SHA-256 publicado ao lado dela; o fallback
 * datado so entra se a listagem falhar.
 */
object RootfsSource {
    const val BASE="https://images.linuxcontainers.org/images/debian/bookworm/arm64/default/"
    fun latestVersion(indexHtml:String):String? =
        Regex("""href="(\d{8}_\d{2}(?::|%3A)\d{2})/"""").findAll(indexHtml)
            .map{it.groupValues[1].replace("%3A",":")}.maxOrNull()
    fun shaForRootfs(sums:String):String? =
        sums.lineSequence().map{it.trim()}.firstOrNull{it.endsWith("rootfs.tar.xz")}
            ?.substringBefore(' ')?.lowercase()?.takeIf{Regex("^[0-9a-f]{64}$").matches(it)}
    fun rootfsUrl(version:String)=BASE+version.replace(":","%3A")+"/rootfs.tar.xz"
    fun sumsUrl(version:String)=BASE+version.replace(":","%3A")+"/SHA256SUMS"
}

/** Pure marker decision: stage is informational; valid files/markers drive recovery. */
object SetupDecision {
    fun needsStructuralRepair(marker:Boolean,structureValid:Boolean)=!structureValid
    fun hasSpace(free:Long,required:Long)=free>=required
    fun displayProgress(current:Long,total:Long)=if(total>0) current.coerceIn(0,total) else current.coerceAtLeast(0)
    fun needsRootfs(rootfsOk:Boolean,rootfsValid:Boolean)=!rootfsOk||!rootfsValid
    fun ready(done:Boolean,v3:Boolean,rootfs:Boolean,node:Boolean,atomic:Boolean,claude:Boolean)=done&&v3&&rootfs&&node&&atomic&&claude
    /**
     * Ferramentas do nucleo prontas p/ abrir o terminal: essenciais
     * (python3/git/zsh) + marcador. O marcador antigo (pre-2.5, sem a linha
     * neofetch) com cosmeticas ausentes ainda pede Setup uma vez p/ instalar
     * o nucleo novo; marcador novo com cosmetica faltando NAO bloqueia
     * (degrada com aviso, auto-cura ao abrir o Setup de novo).
     */
    fun toolsReady(marker:String?,essential:Boolean,full:Boolean)=
        essential&&marker!=null&&(full||marker.contains("neofetch"))
    /**
     * Navegacao entre abas NUNCA reavalia estrutura: uma vez que o Setup
     * concluiu nesta sessao (ou o disco provou pronto uma vez), voltar da
     * Loja/Arquivos/Config p/ a aba Terminal abre o terminal. Recheck de
     * disco so decide a primeira abertura; faltante cosmetico auto-cura
     * sem expulsar ninguem do terminal (A07 24/12: Setup concluiu, terminal
     * abriu, Loja -> Terminal caia no Setup/reparo).
     */
    fun canOpenTerminal(sessionReady:Boolean,diskReady:Boolean)=sessionReady||diskReady
    /**
     * Abertura do app (processo novo, sem latch de sessao): instalacao
     * valida abre direto no terminal. A regra antiga exigia setup.done +
     * extractor + 5 marcadores + ferramentas + estrutura, enquanto o
     * Setup concluia so com a estrutura essencial — qualquer marcador/
     * ferramenta reprovando no aparelho fazia fechar e abrir cair no
     * Setup como primeira vez, toda vez (A07 24/12 12:08). Marcador e
     * cosmetica nao bloqueiam: auto-curam sem expulsar. Sem setup.done,
     * so abre se o disco prova instalacao completa (essenciais presentes);
     * instalacao parcial continua indo p/ o Setup completar. So
     * "Reiniciar ambiente" (apaga rootfs/setup.done) volta ao Setup.
     */
    fun diskReady(done:Boolean,structure:Boolean,claude:Boolean,essential:Boolean)=
        structure&&claude&&(done||essential)
    /** setup.done ausente com instalacao completa provada = marcador a curar. */
    fun healSetupDone(done:Boolean,structure:Boolean,claude:Boolean,essential:Boolean)=
        !done&&structure&&claude&&essential
    /** Espaco ainda necessario descontando o que ja existe em disco. */
    fun spaceNeed(bytes:Long,existingBytes:Long)=(bytes-existingBytes).coerceAtLeast(0)
    /** So completar cosmeticas nao exige o orcamento do nucleo inteiro. */
    fun toolsSpaceBytes(essentialValid:Boolean)=if(essentialValid)60_000_000L else 300_000_000L
}

/**
 * Saida de comando capturado (setup/loja) nunca e limpa por garantia: o shell
 * de login le o .bashrc/.zshrc OFFTEC e a boas-vindas colorida vazava antes da
 * versao ("[38;5;208mOFFTEC[0m terminal manual (bash)\n2.1.357 (Claude Code)"),
 * fazendo o parser startsWith falhar, limpar e repetir em loop no A07.
 * Limpar ANSI (com ou sem ESC, como aparece na UI) e procurar a versao em
 * qualquer posicao; nunca assumir que ela e a primeira linha.
 */
object CommandOutput {
    private val ansi=Regex("\u001B\\[[0-9;?]*[ -/]*[@-~]|\u001B\\][^\u0007\u001B]*(?:\u0007|\u001B\\\\)|\u001B[@-Z\\\\-_]|\u001B")
    private val bareAnsi=Regex("\\[(?:\\d+;)*\\d+m")
    fun clean(output:String):String=output.replace(ansi,"").replace(bareAnsi,"").replace("\r","")
        .lines().filterNot{it.contains("OFFTEC terminal manual")||it.contains("ALFORGE terminal manual")}.joinToString("\n").trim()
    /** Primeira linha (limpa) que comeca com [prefix], em qualquer posicao. */
    fun lineStartingWith(output:String,prefix:String):String?=
        clean(output).lines().map{it.trim()}.firstOrNull{it.startsWith(prefix)}
    /** "2.1.357 (Claude Code)" achado em qualquer posicao, ou null. */
    fun claudeVersion(output:String,expected:String):String?=
        if(Regex("(?:^|\\s)${Regex.escape(expected)}\\s*\\(Claude Code\\)").containsMatchIn(clean(output)))
            "$expected (Claude Code)" else null
    /** Linha de versao numerica solta (ex.: apktool "2.12.1"), ou null. */
    fun numericVersionLine(output:String):String?=
        clean(output).lines().map{it.trim()}.firstOrNull{Regex("^\\d+\\.\\d+(\\.\\d+)?$").matches(it)}
    /**
     * Ferramentas cosmeticas do nucleo ausentes na saida combinada de versoes.
     * NUNCA confiar no exit code aqui: `neofetch --version` imprime
     * "Neofetch 7.1.0" e faz `exit 1` no script oficial, entao a cadeia com
     * && morria no primeiro comando e o Setup falhava com a propria versao
     * como mensagem (print A07 24/12). Quem manda e o token na saida limpa;
     * faltante vira aviso, nao erro que bloqueia o terminal.
     */
    fun coreToolsMissing(output:String):List<String> {
        val clean=clean(output)
        val expected=listOf(
            "neofetch" to Regex("Neofetch \\d"),
            "micro" to Regex("Version: 2\\."),
            "wget" to Regex("GNU Wget"),
            "tree" to Regex("tree v\\d"),
            "file" to Regex("file-\\d"),
            "less" to Regex("(?m)^less \\d"),
            "htop" to Regex("htop \\d"),
            "man" to Regex("(?m)^man \\d"),
            "jq" to Regex("jq-\\d"),
            "make" to Regex("GNU Make"),
            "sqlite3" to Regex("(?m)^\\d+\\.\\d+\\.\\d+ ")
        )
        return expected.filterNot{it.second.containsMatchIn(clean)}.map{it.first}
    }
}

/**
 * Guest-aware filesystem checks for the private Debian rootfs.
 *
 * Host canonicalFile() is wrong here: an absolute guest symlink such as
 * etc/alternatives/awk -> /usr/bin/mawk resolves against the Android host
 * (where /usr/bin/mawk does not exist / escapes the rootfs), and etc/machine-id
 * legitimately stays 0444. Both made a healthy install look structurally
 * invalid on device, so every Setup open entered "repair" and re-downloaded
 * components that were already valid. Resolve symlinks lexically inside the
 * rootfs instead, and never require machine-id to be writable.
 */
object GuestFs {
    /** Resolve a guest absolute path ("/etc/alternatives/awk") inside [root],
     *  following symlinks component by component. Absolute symlink targets are
     *  re-rooted in the guest; relative ones resolve against the guest parent.
     *  Returns the host File, or null on symlink loops / escape above guest "/". */
    fun resolve(root:File,guestPath:String):File? {
        var pending=guestPath.split('/').filter{it.isNotEmpty()&&it!="."}.toMutableList()
        val done=mutableListOf<String>();var hops=0
        while(pending.isNotEmpty()){
            val part=pending.removeAt(0)
            if(part==".."){if(done.isEmpty())return null;done.removeAt(done.size-1);continue}
            done.add(part)
            val host=done.fold(root){f,p->File(f,p)}
            if(Files.isSymbolicLink(host.toPath())){
                if(++hops>40)return null
                val target=runCatching{Files.readSymbolicLink(host.toPath()).toString()}.getOrNull()?:return null
                done.removeAt(done.size-1)
                // proot --link2symlink: hardlink vira symlink com caminho
                // ABSOLUTO DO HOST (ex. install.cjs linka claude.exe ->
                // /data/user/0/<pkg>/files/rootfs/usr/local/.../claude).
                // Re-raizar isso como guest (/data/user/0/... dentro do
                // rootfs) fazia exe instalado e funcional parecer ausente
                // p/ sempre: Setup rebaixava 170 MB, instalava OK e a
                // checagem final reprovava em loop (A07 24/12 15:03).
                // Alvo absoluto dentro do rootfs host = caminho guest sem
                // o prefixo do rootfs.
                val hostPrefixes=listOf(root.absolutePath,runCatching{root.canonicalPath}.getOrNull()).filterNotNull().distinct()
                val hostPrefix=hostPrefixes.firstOrNull{target==it||target.startsWith("$it/")}
                // Alias /data/data vs /data/user/0: mesmo rootfs, prefixo
                // diferente do absolutePath/canonicalPath conhecidos. Restrito
                // ao formato real do filesDir Android: um alvo qualquer com
                // "/files/rootfs/" no meio NAO e o nosso rootfs.
                val alias=Regex("^/data/(?:user/\\d+|data)/[^/]+/files/rootfs(?:/(.*))?$").matchEntire(target)
                val effective=when{
                    hostPrefix!=null->target.removePrefix(hostPrefix)
                    alias!=null->alias.groupValues[1].let{if(it.isEmpty())"" else "/$it"}
                    else->target}
                val targetParts=effective.split('/').filter{it.isNotEmpty()&&it!="."}
                // effective vazio = alvo era exatamente o rootfs host
                // (target == hostPrefix ou .../files/rootfs sem sufixo):
                // isso e a raiz guest "/", nao o diretorio pai do link.
                if(effective.isEmpty()||effective.startsWith("/"))done.clear()
                pending=(targetParts+pending).toMutableList()
            }
        }
        return done.fold(root){f,p->File(f,p)}
    }
    fun guestFile(root:File,guestPath:String):File?=resolve(root,guestPath)?.takeIf{it.isFile}
    fun exists(root:File,guestPath:String):Boolean=resolve(root,guestPath)?.exists()==true
    fun isFile(root:File,guestPath:String):Boolean=guestFile(root,guestPath)!=null
    fun isDirectory(root:File,guestPath:String):Boolean=resolve(root,guestPath)?.isDirectory==true
    fun canExecute(root:File,guestPath:String):Boolean=guestFile(root,guestPath)?.canExecute()==true
    /** Real Claude Code 2.1.357 layout: bin/claude.exe + cli-wrapper.cjs.
     *  install.cjs NAO e exigido: e script de pos-instalacao, pode sumir
     *  depois de rodar, e exigi-lo fazia instalacao funcional reprovar p/
     *  sempre em loop de reparo (A07 24/12 14:13). Quem roda e o exe. */
    /** Binario nativo real: pacote linux-arm64 presente OU claude.exe ja
     *  e a copia integral dele (install.cjs rodou). Placeholder pequeno
     *  sem o pacote nativo = "native binary not found" na sessao. */
    fun claudeNativeValid(root:File):Boolean {
        val exe=guestFile(root,"/usr/local/lib/node_modules/@anthropic-ai/claude-code/bin/claude.exe")
        if(elfValid(exe,10_000_000))return true
        return elfValid(guestFile(root,"/usr/local/lib/node_modules/@anthropic-ai/claude-code-linux-arm64/claude"),1_000_000)
    }
    fun claudeValid(root:File):Boolean {
        val exe=guestFile(root,"/usr/local/lib/node_modules/@anthropic-ai/claude-code/bin/claude.exe")?:return false
        return elfValid(exe,1_000_000)&&claudeNativeValid(root)&&isFile(root,"/usr/local/lib/node_modules/@anthropic-ai/claude-code/cli-wrapper.cjs")
    }
    /** Node presente e nao-vazio. canExecute() do host NAO decide: no
     *  Android ele pode dar falso negativo (mount/SELinux) p/ binario que
     *  roda via proot; permissao se repara com chmod, nao com re-download. */
    fun elfValid(f:File?,minBytes:Long):Boolean { if(f==null||f.length()<minBytes)return false; return runCatching{f.inputStream().use{val b=ByteArray(4);it.read(b)==4&&b[0]==0x7f.toByte()&&b[1]=='E'.code.toByte()&&b[2]=='L'.code.toByte()&&b[3]=='F'.code.toByte()}}.getOrDefault(false) }
    fun nodeValid(root:File):Boolean=elfValid(guestFile(root,"/usr/local/bin/node"),1_000_000)
    /** Debian presente = os-release. machine-id ausente/quebrado (symlink
     *  p/ dbus inexistente, 0444, vazio) nao bloqueia nada: auto-repara. */
    fun rootfsValid(root:File):Boolean=isFile(root,"/etc/os-release")
    fun shellValid(root:File):Boolean=listOf("/bin/sh","/usr/bin/sh","/usr/bin/dash","/bin/zsh","/usr/bin/zsh","/bin/bash","/usr/bin/bash").any{exists(root,it)}
    /** Instalacao funcional de verdade (terminal ja abriu): Debian + Node +
     *  Claude exe + algum shell. Funcional NUNCA bloqueia: abre com aviso. */
    fun functional(root:File):Boolean=rootfsValid(root)&&nodeValid(root)&&
        elfValid(guestFile(root,"/usr/local/lib/node_modules/@anthropic-ai/claude-code/bin/claude.exe"),1_000_000)&&shellValid(root)
    /** Diagnostico nomeado item a item (print conclusivo, reparo dirigido). */
    fun diagnose(root:File):List<String> {
        val out=mutableListOf<String>()
        if(!isFile(root,"/etc/os-release"))out.add("etc/os-release ausente")
        if(!isFile(root,"/etc/machine-id"))out.add("etc/machine-id ausente/quebrado")
        val node=guestFile(root,"/usr/local/bin/node")
        if(node==null||node.length()==0L)out.add("usr/local/bin/node ausente/vazio")
        else if(!node.canExecute())out.add("node sem permissao de execucao")
        if(!isDirectory(root,"/usr/bin"))out.add("usr/bin ausente")
        if(!shellValid(root))out.add("shell (/bin/sh) ausente")
        val exe=guestFile(root,"/usr/local/lib/node_modules/@anthropic-ai/claude-code/bin/claude.exe")
        if(exe==null||exe.length()==0L)out.add("claude.exe ausente/vazio")
        else if(!exe.canExecute())out.add("claude.exe sem permissao de execucao")
        if(!isFile(root,"/usr/local/lib/node_modules/@anthropic-ai/claude-code/cli-wrapper.cjs"))out.add("cli-wrapper.cjs ausente")
        if(!isFile(root,"/usr/local/lib/node_modules/@anthropic-ai/claude-code/install.cjs"))out.add("install.cjs ausente (nao bloqueia)")
        if(!claudeNativeValid(root))out.add("binario nativo linux-arm64/claude ausente/quebrado")
        if(!exists(root,"/usr/local/bin/claude"))out.add("link usr/local/bin/claude ausente/quebrado")
        return out
    }
    /**
     * Auto-reparo dirigido: conserta SO link/permissao/arquivo trivial do
     * item faltante, sem rebaixar componente valido. Retorna o que reparou.
     */
    fun repairStructure(root:File):List<String> {
        // C3 (revisao AI Studio 2.8.0): TODA escrita/link/chmod daqui passa
        // pelo ConfinedFs — symlink plantado em etc/ ou usr/ apontando p/
        // fora do rootfs nao recebe escrita nem delete do host.
        val done=mutableListOf<String>()
        // machine-id: symlink quebrado/ausente -> arquivo novo confinado
        if(!isFile(root,"/etc/machine-id")){
            val id=java.util.UUID.randomUUID().toString().replace("-","")+"\n"
            if(ConfinedFs.writeTextAtomic(root,"/etc/machine-id",id)||
                (ConfinedFs.delete(root,"/etc/machine-id")&&ConfinedFs.writeTextAtomic(root,"/etc/machine-id",id)))
                done.add("etc/machine-id recriado")}
        // os-release: symlink padrao se o alvo existe
        if(!isFile(root,"/etc/os-release")&&isFile(root,"/usr/lib/os-release")&&
            ConfinedFs.replaceSymlink(root,"/etc/os-release","../usr/lib/os-release"))
            done.add("etc/os-release religado")
        // bin -> usr/bin (merged-usr) se bin sumiu
        if(!ConfinedFs.existsNoFollow(root,"/bin")&&isDirectory(root,"/usr/bin")&&
            ConfinedFs.replaceSymlink(root,"/bin","usr/bin"))
            done.add("bin -> usr/bin recriado")
        // sh -> dash se o shell sumiu mas o dash existe (pai /bin confinado:
        // merged-usr legitimo resolve dentro; link p/ fora e recusado)
        if(!exists(root,"/bin/sh")&&exists(root,"/usr/bin/dash")&&
            ConfinedFs.replaceSymlink(root,"/bin/sh","dash"))
            done.add("sh -> dash recriado")
        // permissoes de execucao (chmod confinado, nunca re-download)
        for((path,label) in listOf("/usr/local/bin/node" to "node +x",
            "/usr/local/lib/node_modules/@anthropic-ai/claude-code/bin/claude.exe" to "claude.exe +x")){
            val f=guestFile(root,path)
            if(f!=null&&f.length()>0&&!f.canExecute()&&
                ConfinedFs.chmod(root,path,executable=true))done.add(label)}
        // claude.exe symlink absoluto do host (link2symlink) -> relativo
        // estavel, p/ nenhuma checagem host/guest voltar a divergir. Leitura
        // do link so com pai resolvido confinado dentro do rootfs.
        val exeGuest="/usr/local/lib/node_modules/@anthropic-ai/claude-code/bin/claude.exe"
        val exeParent=resolve(root,"/usr/local/lib/node_modules/@anthropic-ai/claude-code/bin")
        val rootCanon=runCatching{root.canonicalFile}.getOrNull()
        val parentCanon=exeParent?.let{runCatching{it.canonicalFile}.getOrNull()}
        if(rootCanon!=null&&parentCanon!=null&&
            (parentCanon==rootCanon||parentCanon.path.startsWith(rootCanon.path+File.separator))&&
            isFile(root,"/usr/local/lib/node_modules/@anthropic-ai/claude-code-linux-arm64/claude")){
            val exeHost=File(parentCanon,"claude.exe")
            if(Files.isSymbolicLink(exeHost.toPath())){
                val cur=runCatching{Files.readSymbolicLink(exeHost.toPath()).toString()}.getOrNull()
                if(cur!="../../claude-code-linux-arm64/claude"&&
                    ConfinedFs.replaceSymlink(root,exeGuest,"../../claude-code-linux-arm64/claude"))
                    done.add("claude.exe religado (relativo)")}}
        // link do claude: recria se ausente, quebrado ou vazio (exists()
        // sozinho aceitava arquivo vazio e o terminal morria com
        // "exec: claude: not found" — A07 26/12)
        if((guestFile(root,exeGuest)?.length()?:0)>0&&
            (guestFile(root,"/usr/local/bin/claude")?.length()?:0)==0L&&
            ConfinedFs.replaceSymlink(root,"/usr/local/bin/claude","../lib/node_modules/@anthropic-ai/claude-code/bin/claude.exe"))
            done.add("link claude recriado")
        return done
    }
    fun atomicValid(root:File):Boolean=exists(root,"/usr/lib/aarch64-linux-gnu/libatomic.so.1")
    /** Essenciais do nucleo (agente/manual dependem): python3, git, zsh. */
    fun essentialToolsValid(root:File):Boolean=listOf("/usr/local/bin/python3","/usr/bin/git","/bin/zsh").all{exists(root,it)}
    /** Nucleo completo, incl. cosmeticas (neofetch/micro/jq). Usado p/ decidir
     *  reinstalar/auto-curar, nunca p/ bloquear a abertura do terminal. */
    fun toolsValid(root:File):Boolean=essentialToolsValid(root)&&listOf("/usr/bin/neofetch","/usr/bin/micro","/usr/bin/jq").all{exists(root,it)}
    /** Structural health of an installed rootfs, guest-aware: SO o essencial
     *  p/ o terminal rodar (Debian + Node + shell). Nao exigir interno do npm
     *  (__generated__: npm saiu do caminho na 1.0.3), nem bin ser exatamente
     *  symlink p/ usr/bin (bin real com sh funciona), nem awk (cosmetico):
     *  exigencia alem do que o Setup garante fazia o Setup concluir e a aba
     *  Terminal reprovar na volta da Loja, em loop de reparo (A07 24/12).
     *  machine-id so precisa existir (0444 e normal). */
    fun structureValid(root:File):Boolean =
        rootfsValid(root)&&nodeValid(root)&&isDirectory(root,"/usr/bin")&&shellValid(root)
    /**
     * Self-heal missing markers for components whose files are already valid,
     * so an upgrade/repair never re-downloads a working component. Only writes
     * a marker that is absent (an existing marker with a different pinned hash
     * still means a real upgrade is pending). Returns healed marker names.
     * [skip] names are left alone (e.g. explicit "Atualizar Claude Code").
     */
    fun healMarkers(setupDir:File,root:File,contents:Map<String,String>,skip:Set<String> = emptySet()):List<String> {
        val valid=mapOf(
            "rootfs.ok" to rootfsValid(root),
            "node.ok" to nodeValid(root),
            "atomic.ok" to atomicValid(root),
            "claude.ok" to claudeValid(root),
            // Cosmetica ausente nao impede curar tools.ok: installTools ainda
            // roda na mesma passada se !toolsValid e tenta completar o nucleo.
            "tools.ok" to essentialToolsValid(root)
        )
        val healed=mutableListOf<String>()
        for((name,ok) in valid){
            if(!ok||name in skip)continue
            val marker=File(setupDir,name)
            if(!marker.isFile&&runCatching{setupDir.mkdirs();marker.writeText(contents[name]?:"ok")}.isSuccess)healed.add(name)
        }
        return healed
    }
}

/** POSIX tar reader with GNU long names and PAX path metadata. Every write stays below dest. */
object TarReader {
    fun extract(input:InputStream,dest:File,strip:Int=0,progress:(Long)->Unit={}) {
        val din=DataInputStream(BufferedInputStream(input));val header=ByteArray(512);val pending=mutableListOf<Triple<File,String,Int>>();val checkedDirs=HashSet<String>();val dirs=mutableListOf<Pair<File,Int>>();val root=dest.canonicalFile;root.mkdirs();var longName:String?=null;var longLink:String?=null;var local=emptyMap<String,String>();var global=emptyMap<String,String>();var count=0L
        fun str(b:ByteArray,o:Int,n:Int)=String(b,o,n,Charsets.UTF_8).substringBefore('\u0000')
        fun num(b:ByteArray,o:Int,n:Int):Long {if(b[o].toInt() and 0x80!=0){var v=(b[o].toInt() and 0x7f).toLong();for(i in 1 until n)v=(v shl 8) or (b[o+i].toInt() and 255).toLong();return v};val s=String(b,o,n,Charsets.US_ASCII).trim('\u0000',' ');return if(s.isEmpty())0 else s.toLong(8)}
        fun pax(bytes:ByteArray):Map<String,String>{val m=linkedMapOf<String,String>();var at=0;while(at<bytes.size){var space=at;while(space<bytes.size&&bytes[space]!=32.toByte())space++;if(space==bytes.size)break;val len=String(bytes,at,space-at,Charsets.US_ASCII).toIntOrNull()?:break;if(len<=space-at||len>bytes.size-at)break;val recordEnd=at+len;val contentStart=space+1;val contentEnd=if(recordEnd>contentStart&&bytes[recordEnd-1]==10.toByte())recordEnd-1 else recordEnd;val rec=String(bytes,contentStart,contentEnd-contentStart,Charsets.UTF_8);val eq=rec.indexOf('=');if(eq>0)m[rec.substring(0,eq)]=rec.substring(eq+1);at=recordEnd};return m}
        // Do lexical containment here. canonicalFile follows existing symlinks, which
        // can redirect a later archive member (including a hardlink target) elsewhere
        // inside the tree and overwrite its actual target.
        fun safePath(raw:String):File?{val parts=raw.replace('\\','/').split('/').filter{it.isNotEmpty()&&it!="."};if(parts.any{it==".."})return null;val kept=parts.drop(strip);if(kept.isEmpty())return null;return kept.fold(root){f,part->File(f,part)}}
        // Android's app user cannot replace entries in a directory left 0555 by an
        // earlier extraction. chmod the owner bits before touching entries; never
        // follow symlinks while doing so (the lexical/canonical confinement below
        // remains the authority for archive paths).
        fun ownerAccess(f:File,dir:Boolean){if(Files.isSymbolicLink(f.toPath()))return;runCatching{val p=Files.getPosixFilePermissions(f.toPath()).toMutableSet();p.add(java.nio.file.attribute.PosixFilePermission.OWNER_READ);p.add(java.nio.file.attribute.PosixFilePermission.OWNER_WRITE);if(dir)p.add(java.nio.file.attribute.PosixFilePermission.OWNER_EXECUTE);Files.setPosixFilePermissions(f.toPath(),p)}.onFailure{f.setReadable(true,true);f.setWritable(true,true);if(dir)f.setExecutable(true,true)}}
        fun applyMode(f:File,mode:Int,dir:Boolean){if(Files.isSymbolicLink(f.toPath()))return;val p=linkedSetOf<java.nio.file.attribute.PosixFilePermission>();val bits=listOf(0x100,0x80,0x40,0x20,0x10,0x8,0x4,0x2,0x1);val perms=java.nio.file.attribute.PosixFilePermission.values();bits.forEachIndexed{i,b->if(mode and b!=0)p.add(perms[i])};p.add(java.nio.file.attribute.PosixFilePermission.OWNER_WRITE);if(dir)p.add(java.nio.file.attribute.PosixFilePermission.OWNER_EXECUTE);runCatching{Files.setPosixFilePermissions(f.toPath(),p)}.getOrElse{f.setReadable(mode and 0x124!=0,false);f.setWritable(true,false);f.setExecutable(dir||mode and 0x49!=0,false)}}
        fun remove(f:File){checkedDirs.removeAll{it==f.path||it.startsWith(f.path+File.separator)};runCatching{if(Files.isSymbolicLink(f.toPath())){ownerAccess(f.parentFile?:return,true);f.delete()}else if(f.isDirectory){ownerAccess(f,true);f.listFiles()?.forEach{remove(it)};ownerAccess(f.parentFile?:return,true);f.delete()}else if(f.exists()){ownerAccess(f.parentFile?:return,true);f.setWritable(true,true);f.delete()}}}
        fun parents(f:File):Boolean{val key=f.parentFile?.path.orEmpty();if(key.isNotEmpty()&&key in checkedDirs)return true;val chain=mutableListOf<File>();var p=f.parentFile;while(p!=null&&p!=root&&p.path.startsWith(root.path+File.separator)){chain.add(p);p=p.parentFile};var cacheable=true;for(d in chain.asReversed()){val sym=runCatching{Files.isSymbolicLink(d.toPath())}.getOrDefault(false);if(sym){cacheable=false;val resolved=runCatching{d.canonicalFile}.getOrNull()?:return false;if(resolved==root||!resolved.path.startsWith(root.path+File.separator))return false;ownerAccess(resolved,true);continue};if(runCatching{d.exists()&&!d.isDirectory}.getOrDefault(false))remove(d);ownerAccess(d.parentFile?:return false,true);if(!runCatching{d.exists()}.getOrDefault(false)&&!runCatching{d.mkdir()}.getOrDefault(false))return false;ownerAccess(d,true);if(cacheable)checkedDirs.add(d.path)};if(cacheable&&key.isNotEmpty())checkedDirs.add(key);return true}
        while(true){try{din.readFully(header)}catch(_:EOFException){break};if(header.all{it==0.toByte()})break
            val rawName=str(header,0,100);val prefix=str(header,345,155);val base=if(prefix.isEmpty())rawName else "$prefix/$rawName";val type=header[156].toInt().toChar();val size=num(header,124,12);val mode=num(header,100,8).toInt() and 0x1ff;val rawLink=str(header,157,100)
            if(type=='L'||type=='K'||type=='x'||type=='g'){if(size>65536)throw IOException("Tar metadata excede 64 KB");val data=ByteArray(size.toInt());din.readFully(data);val pad=(512-size%512)%512;if(pad>0)skipExact(din,pad);when(type){'L'->longName=String(data,Charsets.UTF_8).trimEnd('\u0000','\n');'K'->longLink=String(data,Charsets.UTF_8).trimEnd('\u0000','\n');'x'->local=pax(data);'g'->global=global+pax(data)};continue}
            val meta=global+local;val name=meta["path"]?:longName?:base;val link=meta["linkpath"]?:longLink?:rawLink;val actualSize=meta["size"]?.toLongOrNull()?:size;val actualMode=meta["mode"]?.toIntOrNull(8)?.and(0x1ff)?:mode
            longName=null;longLink=null;local=emptyMap()
            val out=safePath(name);var consumed=false
            if(out!=null)when(type){
                '5'->{if(parents(out)){if(Files.isSymbolicLink(out.toPath())&&out.isDirectory){/* merged-usr: mantem symlink bin/lib */}else{if(out.exists()&&!out.isDirectory)remove(out);ownerAccess(out.parentFile?:root,true);out.mkdirs();ownerAccess(out,true);dirs.add(out to actualMode)}}}
                '0','\u0000','7'->{if(parents(out)){if(out.exists()&&!out.isFile||Files.isSymbolicLink(out.toPath()))remove(out);else if(out.exists())remove(out);ownerAccess(out.parentFile?:root,true);FileOutputStream(out).use{copyExact(din,it,actualSize)};consumed=true;applyMode(out,actualMode,false);count+=actualSize;progress(count)}else{skipExact(din,actualSize);consumed=true}}
                '2'->{if(parents(out)){remove(out);ownerAccess(out.parentFile?:root,true);val target=link.replace('\\','/');val absolute=target.startsWith('/');val lexical=if(absolute)File(root,target.trimStart('/')) else File(out.parentFile,target);val resolved=lexical.canonicalFile;if(resolved.path==root.path||resolved.path.startsWith(root.path+File.separator)){val actual=if(absolute)relative(out.parentFile,lexical) else target;runCatching{Files.createSymbolicLink(out.toPath(),java.nio.file.Paths.get(actual))}.getOrElse{androidSymlink(out,actual)}}}}
                '1'->{val target=safePath(link);if(target!=null)pending.add(Triple(out,target.path,actualMode))}
            }
            /* skip unico abaixo cobre caminho rejeitado e tipos nao-regulares */
            val pad=((actualSize+511)/512)*512-actualSize;if(!consumed&&actualSize>0)skipExact(din,actualSize);if(pad>0)skipExact(din,pad)
        }
        pending.forEach{(out,target,mode)->val src=runCatching{File(target).canonicalFile}.getOrNull();val parentCanon=runCatching{out.parentFile?.canonicalFile}.getOrNull();if(src!=null&&src.isFile&&(src==root||src.path.startsWith(root.path+File.separator))&&parentCanon!=null&&(parentCanon==root||parentCanon.path.startsWith(root.path+File.separator))&&parents(out)){remove(out);ownerAccess(out.parentFile?:root,true);runCatching{Files.createLink(out.toPath(),src.toPath())}.getOrElse{src.copyTo(out,true)};applyMode(out,mode,false)}}
        dirs.asReversed().forEach{(d,m)->ownerAccess(d.parentFile?:root,true);applyMode(d,m,true)}
    }
    private fun copyExact(i:InputStream,o:OutputStream,n:Long){var left=n;val b=ByteArray(65536);while(left>0){val r=i.read(b,0,minOf(left,b.size.toLong()).toInt());if(r<0)throw EOFException();o.write(b,0,r);left-=r}}
    private fun skipExact(i:InputStream,n:Long){var left=n;while(left>0){val r=i.skip(left);if(r<=0){if(i.read()<0)throw EOFException();left--}else left-=r}}
    private fun androidSymlink(f:File,target:String){try{val m=Class.forName("android.system.Os");m.getMethod("symlink",String::class.java,String::class.java).invoke(null,target,f.path)}catch(_:Throwable){}}
    private fun relative(from:File,to:File):String { val a=from.toPath().normalize();val b=to.toPath().normalize();return runCatching{a.relativize(b).toString()}.getOrDefault(to.path) }
}

/**
 * Merge do bloco OFFTEC no .zshrc/.bashrc. O bloco contem $b, $(git_branch)
 * e $-: sem Regex.escapeReplacement o replace() lanca
 * IllegalArgumentException (grupo inexistente), o runCatching engolia e o
 * rc antigo ficava sem a guarda interativa da boas-vindas. Bloco truncado
 * (inicio sem fim) e substituido do marcador ate o fim do arquivo.
 */
object RcMerge {
    private const val START="# >>> OFFTEC >>>"
    private const val END="# <<< OFFTEC <<<"
    fun merge(old:String,block:String):String {
        val marked="$START\n"+block.trim()+"\n$END\n"
        val start=old.indexOf(START)
        return when{
            start>=0&&old.indexOf(END,start)>=0->
                old.replace(Regex("(?s)"+Regex.escape(START)+".*?"+Regex.escape(END)+"\\n?"),
                    Regex.escapeReplacement(marked))
            start>=0->old.substring(0,start).trimEnd().let{if(it.isEmpty())marked else it+"\n\n"+marked}
            old.isBlank()->marked
            else->old.trimEnd()+"\n\n"+marked
        }
    }
}

/**
 * Verificacao pos-instalacao de ferramenta .deb da Loja: quem manda e o
 * token esperado na saida limpa, nao o exit code isolado nem a ausencia de
 * excecao. Sem token = binario nao executou = erro antes de gravar o
 * marcador tool-<id>.ok (nunca marcar instalado o que falhou).
 */
object ToolVerify {
    fun missing(output:String,expected:List<String>):List<String> {
        val clean=CommandOutput.clean(output)
        return expected.filterNot{clean.contains(it)}
    }
}

/**
 * Helper central confinado (auditoria C3): TODA escrita/delete/chmod do host
 * sobre caminho do guest passa por aqui. Regras:
 * - caminho guest absoluto, sem controle; ".." resolvido lexicalmente e
 *   nunca acima da raiz guest;
 * - componente symlink do pai so e seguido se o alvo resolvido (guest-aware,
 *   GuestFs.resolve) continuar dentro do rootfs — symlink plantado p/ fora
 *   (ex.: /root/.config -> /data/.../shared_prefs) faz a operacao falhar;
 * - escrita e atomica (tmp O_EXCL no mesmo diretorio confinado + rename):
 *   rename substitui o proprio symlink final, nunca segue p/ o alvo;
 * - delete nunca segue symlink (link = delete simples, arvore sem atravessar);
 * - chmod so no arquivo resolvido confinado, nunca atraves de link p/ fora.
 */
object ConfinedFs {
    private fun parts(guest:String):List<String>?{
        if(!guest.startsWith("/")||guest.any{it.isISOControl()})return null
        val out=mutableListOf<String>()
        for(p in guest.split('/')){when{p.isEmpty()||p=="."->{};p==".."->{if(out.isEmpty())return null;out.removeAt(out.size-1)};else->out.add(p)}}
        return out
    }
    private fun inside(root:File,f:File):Boolean{
        val rc=runCatching{root.canonicalFile}.getOrNull()?:return false
        val fc=runCatching{f.canonicalFile}.getOrNull()?:return false
        return fc==rc||fc.path.startsWith(rc.path+File.separator)
    }
    /** Diretorio guest garantido (cria o que falta), ou null se algum
     *  componente for symlink p/ fora do rootfs ou nao-diretorio. */
    fun ensureDir(root:File,guest:String):File?{
        val ps=parts(guest)?:return null
        if(!root.isDirectory&&!root.mkdirs())return null
        var host=root;var acc=""
        for(p in ps){
            acc+="/$p";host=File(host,p)
            if(Files.isSymbolicLink(host.toPath())){
                val resolved=GuestFs.resolve(root,acc)?:return null
                if(!inside(root,resolved))return null
                host=resolved
            }
            if(!host.exists()){if(!host.mkdir())return null}
            if(!host.isDirectory)return null
            if(!inside(root,host))return null
        }
        return host
    }
    private fun parentAndName(root:File,guest:String):Pair<File,String>?{
        val ps=parts(guest)?:return null
        if(ps.isEmpty())return null
        val parentGuest="/"+ps.dropLast(1).joinToString("/")
        val parent=ensureDir(root,parentGuest)?:return null
        return parent to ps.last()
    }
    /** Escrita atomica confinada. Substitui symlink final (nao segue). */
    fun writeAtomic(root:File,guest:String,bytes:ByteArray,executable:Boolean=false):Boolean{
        val (parent,name)=parentAndName(root,guest)?:return false
        return writeAtomicIn(parent,name,bytes,executable)&&inside(root,File(parent,name))
    }
    fun writeTextAtomic(root:File,guest:String,text:String,executable:Boolean=false)=
        writeAtomic(root,guest,text.toByteArray(Charsets.UTF_8),executable)
    /** Copia stream p/ destino confinado, atomico (tmp+rename). */
    fun copyAtomic(root:File,guest:String,input:InputStream,executable:Boolean=false):Boolean{
        val (parent,name)=parentAndName(root,guest)?:return false
        val tmp=tmpFile(parent,name)?:return false
        val ok=runCatching{tmp.outputStream().use{o->input.copyTo(o);o.fd.sync()};true}.getOrDefault(false)
        if(!ok){tmp.delete();return false}
        return publish(parent,tmp,name,executable)
    }
    private fun tmpFile(parent:File,name:String):File?{
        repeat(20){
            val tmp=File(parent,".$name.alforge-tmp-"+java.util.UUID.randomUUID().toString().take(12))
            if(runCatching{Files.createFile(tmp.toPath())}.isSuccess)return tmp
        }
        return null
    }
    private fun writeAtomicIn(parent:File,name:String,bytes:ByteArray,executable:Boolean):Boolean{
        val tmp=tmpFile(parent,name)?:return false
        val ok=runCatching{tmp.outputStream().use{o->o.write(bytes);o.fd.sync()};true}.getOrDefault(false)
        if(!ok){tmp.delete();return false}
        return publish(parent,tmp,name,executable)
    }
    private fun publish(parent:File,tmp:File,name:String,executable:Boolean):Boolean{
        // Reconfere o pai imediatamente antes do rename (janela TOCTOU):
        // se o diretorio virou symlink p/ fora, nao publica.
        if(Files.isSymbolicLink(parent.toPath())){tmp.delete();return false}
        runCatching{tmp.setReadable(true,true);tmp.setWritable(true,true);tmp.setExecutable(executable,false)}
        val dest=File(parent,name)
        val moved=runCatching{Files.move(tmp.toPath(),dest.toPath(),
            java.nio.file.StandardCopyOption.ATOMIC_MOVE,java.nio.file.StandardCopyOption.REPLACE_EXISTING);true}
            .getOrDefault(false)
        if(!moved)tmp.delete()
        return moved
    }
    /** Leitura confinada (resolve guest-aware; fora do rootfs = null). */
    fun readBytes(root:File,guest:String,maxBytes:Int=1_048_576):ByteArray?{
        if(parts(guest)==null)return null
        val f=GuestFs.guestFile(root,guest)?:return null
        if(!inside(root,f))return null
        return runCatching{f.inputStream().buffered().use{input->val out=java.io.ByteArrayOutputStream();val buf=ByteArray(8192);var left=maxBytes;while(left>0){val n=input.read(buf,0,minOf(left,buf.size));if(n<0)break;out.write(buf,0,n);left-=n};out.toByteArray()}}.getOrNull()
    }
    fun readText(root:File,guest:String,maxBytes:Int=1_048_576):String?=
        readBytes(root,guest,maxBytes)?.toString(Charsets.UTF_8)
    /** Delete confinado sem seguir symlink em nenhum nivel. */
    fun delete(root:File,guest:String):Boolean{
        val ps=parts(guest)?:return false
        if(ps.isEmpty())return false
        val parentGuest="/"+ps.dropLast(1).joinToString("/")
        // Pai precisa existir confinado; nao criar diretorio p/ apagar.
        val parent=GuestFs.resolve(root,parentGuest)?:return false
        if(!parent.isDirectory||!inside(root,parent))return false
        val target=File(parent,ps.last())
        if(!Files.exists(target.toPath(),LinkOption.NOFOLLOW_LINKS))return true
        return deleteEntry(target)
    }
    fun deleteEntry(file:File):Boolean{
        val path=file.toPath()
        if(Files.isSymbolicLink(path))return runCatching{Files.deleteIfExists(path)}.getOrDefault(false)
        if(!Files.isDirectory(path,LinkOption.NOFOLLOW_LINKS)){
            runCatching{file.setWritable(true,true)}
            return runCatching{Files.deleteIfExists(path)}.getOrDefault(false)
        }
        runCatching{file.setWritable(true,true);file.setExecutable(true,true)}
        val children=file.listFiles()?:return false
        var ok=true
        for(child in children)if(!deleteEntry(child))ok=false
        return ok&&runCatching{Files.deleteIfExists(path)}.getOrDefault(false)
    }
    /** chmod confinado: resolve o alvo dentro do rootfs; link p/ fora = false. */
    fun chmod(root:File,guest:String,readable:Boolean?=null,writable:Boolean?=null,executable:Boolean?=null):Boolean{
        if(parts(guest)==null)return false
        val f=GuestFs.resolve(root,guest)?:return false
        if(!f.exists()||!inside(root,f))return false
        var ok=true
        if(readable!=null)ok=f.setReadable(readable,true)&&ok
        if(writable!=null)ok=f.setWritable(writable,true)&&ok
        if(executable!=null)ok=f.setExecutable(executable,true)&&ok
        return ok
    }
    /** Substitui entrada por symlink (pai confinado; nao segue o antigo). */
    fun replaceSymlink(root:File,guest:String,target:String):Boolean{
        val (parent,name)=parentAndName(root,guest)?:return false
        val link=File(parent,name)
        if(Files.exists(link.toPath(),LinkOption.NOFOLLOW_LINKS)){
            if(!Files.isSymbolicLink(link.toPath()))runCatching{link.setWritable(true,true)}
            if(!deleteEntry(link))return false
        }
        return runCatching{Files.createSymbolicLink(link.toPath(),java.nio.file.Paths.get(target));true}.getOrDefault(false)
    }
    fun existsNoFollow(root:File,guest:String):Boolean{
        val ps=parts(guest)?:return false
        if(ps.isEmpty())return root.exists()
        val parent=GuestFs.resolve(root,"/"+ps.dropLast(1).joinToString("/"))?:return false
        if(!inside(root,parent))return false
        return Files.exists(File(parent,ps.last()).toPath(),LinkOption.NOFOLLOW_LINKS)
    }
}

/**
 * Lock unico de manutencao (auditoria A4): Setup, Loja (instalar/remover),
 * compilacao e escrita de assets nunca rodam ao mesmo tempo nem com sessao
 * usando os arquivos que serao mutados. Quem nao pega o lock recebe erro
 * nomeado em vez de corromper estado (TOCTOU symlink incluso).
 */
object MaintenanceLock {
    data class HolderInfo(val owner:String,val acquiredAtMs:Long,val thread:Thread){val ageMs:Long get()=(System.currentTimeMillis()-acquiredAtMs).coerceAtLeast(0)}
    private val busy=java.util.concurrent.atomic.AtomicReference<HolderInfo?>(null)
    fun tryAcquire(owner:String):Boolean {
        forceReleaseStale(Long.MAX_VALUE) // auto: so dono morto; idade e recuperacao manual
        return busy.compareAndSet(null,HolderInfo(owner,System.currentTimeMillis(),Thread.currentThread()))
    }
    fun acquireWait(owner:String,timeoutMs:Long):Boolean {
        val deadline=System.nanoTime()+timeoutMs.coerceAtLeast(0)*1_000_000L
        if(tryAcquire(owner))return true
        while(System.nanoTime()<deadline){
            val remainingMs=((deadline-System.nanoTime())/1_000_000L).coerceAtLeast(1)
            try{Thread.sleep(minOf(100L,remainingMs))}catch(_:InterruptedException){Thread.currentThread().interrupt();return false}
            if(System.nanoTime()>=deadline)return false
            if(tryAcquire(owner))return true
        }
        return false
    }
    fun release(owner:String){val current=busy.get();if(current?.owner==owner)busy.compareAndSet(current,null)}
    fun holder():String?=busy.get()?.owner
    fun holderInfo():HolderInfo?=busy.get()
    /** Retorna o dono removido; lock antigo ou dono cuja thread morreu. */
    fun forceReleaseStale(maxAgeMs:Long):String? {
        val info=busy.get()?:return null
        if(info.thread.isAlive&&info.ageMs<=maxAgeMs)return null
        return if(busy.compareAndSet(info,null))info.owner else null
    }
    fun isFree():Boolean=busy.get()==null
    /** Executa [block] com o lock; null se ocupado por outro dono. */
    fun <T> withLock(owner:String,block:()->T):T?{
        if(!tryAcquire(owner))return null
        try{return block()}finally{release(owner)}
    }
}

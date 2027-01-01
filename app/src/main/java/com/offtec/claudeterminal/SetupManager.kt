package com.offtec.claudeterminal

import android.content.Context
import android.os.StatFs
import com.offtec.claudeterminal.core.*
import org.tukaani.xz.XZInputStream
import java.io.*
import java.util.zip.GZIPInputStream
import java.util.concurrent.atomic.AtomicBoolean

class SetupManager(private val context:Context, private val emit:(String)->Unit, private val progress:(String,Long,Long)->Unit, private val forceClaude:Boolean=false) {
    private val cancelled=companionCancelled
    private val dir=File(context.filesDir,"setup")
    private val root=File(context.filesDir,"rootfs")
    fun cancel(){cancelled.set(true)}
    fun restart():Boolean { if(running.get())return false; if(!MaintenanceLock.tryAcquire("restart"))return false; try{return restartLocked()}finally{MaintenanceLock.release("restart")} }
    private fun restartLocked():Boolean { cancel(); fun writable(f:File){ if(java.nio.file.Files.isSymbolicLink(f.toPath()))return; if(!f.exists())return; if(f.isDirectory)f.listFiles()?.forEach(::writable); f.setWritable(true,true);f.setExecutable(true,true) }; writable(root);writable(dir);val a=!root.exists()||FilesCore.deleteEntry(root);val b=!dir.exists()||FilesCore.deleteEntry(dir);if(a&&b)File(context.filesDir,"setup.done").delete();File(context.filesDir,"proot-tmp").let{if(it.exists())FilesCore.deleteEntry(it)};File(context.filesDir,"versions.txt").delete();return a&&b&&!root.exists()&&!dir.exists() }
    /** Reparo dirigido SO do Claude Code (sessao/Nova sessao): religa via
     *  install.cjs oficial se o nativo existe; senao reinstala so ele
     *  reusando tarball em cache com hash valido. Dados/chaves/projetos
     *  intactos. Retorna true se ficou valido. */
    fun repairClaude():Boolean {
        if(GuestFs.claudeValid(root)){runCatching{ensureClaudeLink()};return true}
        if(!MaintenanceLock.tryAcquire("reparo-claude"))error("Outra manutencao em execucao (${MaintenanceLock.holder()}); aguarde terminar.")
        try{
            cancelled.set(false);dir.mkdirs();ProotRuntime.unpack(context)
            GuestFs.repairStructure(root)
            if(GuestFs.claudeValid(root)){ensureClaudeLink();return true}
            val nativeOk=GuestFs.elfValid(GuestFs.guestFile(root,"/usr/local/lib/node_modules/@anthropic-ai/claude-code-linux-arm64/claude"),1_000_000)
            if(nativeOk&&GuestFs.isFile(root,"/usr/local/lib/node_modules/@anthropic-ai/claude-code/install.cjs")){
                emit("Binario nativo presente; religando com install.cjs oficial...\n")
                runCatching{runProot("node /usr/local/lib/node_modules/@anthropic-ai/claude-code/install.cjs")}
                GuestFs.repairStructure(root);runCatching{ensureClaudeLink()}
                val v=runCapture("claude --version",tolerant=true)
                if(GuestFs.claudeValid(root)&&CommandOutput.claudeVersion(v,"2.1.357")!=null){File(dir,"claude.ok").writeText("ok");emit("Claude Code reparado sem baixar nada.\n");return true}
            }
            emit("Reinstalando so o Claude Code (reusa cache valido; dados e chaves intactos)...\n")
            requireSpace(600_000_000L,"reparar Claude Code",File(dir,"claude-code.tgz"),File(dir,"claude-code-linux-arm64.tgz"),File(root,"usr/local/lib/node_modules/@anthropic-ai"))
            installClaude()
            return GuestFs.claudeValid(root)
        }finally{MaintenanceLock.release("reparo-claude")}
    }
    fun run(){if(!MaintenanceLock.tryAcquire("setup"))error("Outra manutencao em execucao (${MaintenanceLock.holder()}); aguarde terminar.");try{runLocked()}finally{MaintenanceLock.release("setup")} }
    private fun runLocked(){if(!running.compareAndSet(false,true))error("Setup ja esta em execucao");try{cancelled.set(false);dir.mkdirs();ProotRuntime.unpack(context)
        // Auto-cura: componente valido sem marcador ganha o marcador de volta;
        // nunca rebaixar o que ja funciona (forceClaude = atualizacao explicita).
        if(forceClaude)File(dir,"claude.ok").delete()
        val healed=GuestFs.healMarkers(dir,root,mapOf("rootfs.ok" to ROOT_SHA,"node.ok" to NODE_SHA,"atomic.ok" to ATOMIC_SHA,"claude.ok" to "ok","tools.ok" to "ok\nneofetch + micro + utilidades"),if(forceClaude)setOf("claude.ok") else emptySet())
        if(healed.isNotEmpty())emit("Marcadores restaurados sem rebaixar: ${healed.joinToString(", ")}\n")
        if(File(root,"etc").exists()){val diag=GuestFs.diagnose(root)
            if(diag.isNotEmpty())emit("Diagnostico: ${diag.joinToString("; ")}\n")
            val fixed=GuestFs.repairStructure(root)
            if(fixed.isNotEmpty())emit("Auto-reparo sem rebaixar: ${fixed.joinToString(", ")}\n")}
        if(!forceClaude&&GuestFs.claudeValid(root)&&!GuestFs.exists(root,"/usr/local/bin/claude"))runCatching{ensureClaudeLink()}
        val extractor=File(dir,"extractor.v3");val structure=structurallyValid();val repair=SetupDecision.needsStructuralRepair(extractor.isFile&&runCatching{extractor.readText().contains("TarReader 1.0.3")}.getOrDefault(false),structure)||(File(dir,"claude.ok").isFile&&!GuestFs.claudeValid(root))
        if(repair){emit("Reparando instalacao: estrutura incompleta ou invalida\n");if(!GuestFs.rootfsValid(root))File(dir,"rootfs.ok").delete();if(!GuestFs.nodeValid(root))File(dir,"node.ok").delete();if(!GuestFs.atomicValid(root))File(dir,"atomic.ok").delete();if(!GuestFs.claudeValid(root))File(dir,"claude.ok").delete()}
        if(!repair&&!extractor.exists())atomicWrite(extractor,"TarReader 1.0.3\n")
        // Upgrade: reescreve o bloco OFFTEC do rc ja (boas-vindas so interativa),
        // antes de qualquer comando capturado ler o shell de login.
        if(File(root,"etc/os-release").isFile)cosmetic{writeShellRc()}
        cleanupBeforeClaude(repair)
        if(SetupDecision.needsRootfs(File(dir,"rootfs.ok").isFile,GuestFs.isFile(root,"/etc/os-release"))){requireSpace(650_000_000L,"baixar e extrair Debian",File(dir,"rootfs.tar.xz"),File(dir,"rootfs.tar.xz.part"),root);val (rootUrl,rootSha)=resolveRootfs();val f=fetch("rootfs.tar.xz",rootUrl,rootSha);if(java.nio.file.Files.isSymbolicLink(root.toPath()))java.nio.file.Files.delete(root.toPath());root.mkdirs();progress("Extraindo Debian",0,0);XZInputStream(java.io.BufferedInputStream(f.inputStream(),65536)).use{TarReader.extract(it,root,0){progress("Extraindo Debian",it,0)}};File(dir,"rootfs.ok").writeText(rootSha)}
        if(!GuestFs.nodeValid(root)||!File(dir,"node.ok").exists()||File(dir,"node.ok").readText().trim().let{Regex("^[0-9a-f]{64}$").matches(it)&&it!=NODE_SHA}){requireSpace(250_000_000L,"baixar e extrair Node.js",File(dir,"node.tar.xz"),File(dir,"node.tar.xz.part"),File(root,"usr/local/lib/node_modules"),File(root,"usr/local/bin/node"));val f=fetch("node.tar.xz",NODE_URL,NODE_SHA);val usr=ConfinedFs.ensureDir(root,"/usr/local")?:error("Destino do Node inseguro");progress("Extraindo Node.js",0,0);XZInputStream(java.io.BufferedInputStream(f.inputStream(),65536)).use{TarReader.extract(it,usr,1){progress("Extraindo Node.js",it,0)}};File(dir,"node.ok").writeText(NODE_SHA)}
        if(!GuestFs.atomicValid(root)){requireSpace(40_000_000L,"instalar libatomic");val f=fetch("atomic.deb",ATOMIC_URL,ATOMIC_SHA);extractDeb(f,root,"libatomic");postFiles();File(dir,"atomic.ok").writeText(ATOMIC_SHA)}
        cleanupBeforeClaude(repair)
        if(forceClaude||!GuestFs.claudeValid(root)){emit("Claude Code ausente/quebrado (${GuestFs.diagnose(root).filter{it.contains("claude")||it.contains("cli-wrapper")}.joinToString("; ").ifBlank{"atualizacao forcada"}}); baixando e reinstalando so ele (170 MB)\n");requireSpace(600_000_000L,"baixar e instalar Claude Code",File(dir,"claude-code.tgz"),File(dir,"claude-code-linux-arm64.tgz"),File(root,"usr/local/lib/node_modules/@anthropic-ai"));installClaude()}
        if(!File(dir,"tools.ok").isFile||!GuestFs.toolsValid(root)){requireSpace(SetupDecision.toolsSpaceBytes(GuestFs.essentialToolsValid(root)),"instalar Python, Git, zsh e ferramentas do Linux",File(root,"usr/local/python"),File(dir,"python.tar.gz"),File(dir,"python.tar.gz.part"));installTools()}
        postFiles();atomicWrite(extractor,"TarReader 1.0.3\n")
        // Setup so declara concluido o que a aba Terminal aceita: mesma
        // validacao essencial dos dois lados, sem loop concluir->reprovar.
        val fixedFinal=GuestFs.repairStructure(root)
        if(fixedFinal.isNotEmpty())emit("Auto-reparo final: ${fixedFinal.joinToString(", ")}\n")
        val missing=GuestFs.diagnose(root)
        if(!GuestFs.functional(root))error("Estrutura essencial incompleta apos instalacao. Faltando: ${missing.joinToString("; ").ifBlank{"desconhecido"}}. Toque em Tentar novamente.")
        if(missing.isNotEmpty())emit("Aviso: instalacao funcional com pendencias (${missing.joinToString("; ")}). Abrindo o terminal mesmo assim; o Setup auto-cura na proxima abertura.\n")
        // Grava/cura todos os marcadores antes do setup.done: o estado que
        // o Setup declara concluido e exatamente o que a abertura aceita.
        GuestFs.healMarkers(dir,root,mapOf("rootfs.ok" to ROOT_SHA,"node.ok" to NODE_SHA,"atomic.ok" to ATOMIC_SHA,"claude.ok" to "ok","tools.ok" to "ok\nneofetch + micro + utilidades"))
        save(SetupStage.DONE);atomicWrite(File(context.filesDir,"setup.done"),"ALFORGE setup complete\n")
    }finally{running.set(false)} }
    private fun structurallyValid():Boolean=GuestFs.structureValid(root)
    private fun cleanupBeforeClaude(repair:Boolean){ConfinedFs.delete(root,"/root/.npm");if(!File(dir,"claude.ok").exists()&&!GuestFs.claudeValid(root))ConfinedFs.delete(root,"/usr/local/lib/node_modules/@anthropic-ai");if(!GuestFs.exists(root,"/usr/local/bin/claude"))ConfinedFs.delete(root,"/usr/local/bin/claude");if(!repair&&listOf("rootfs.ok" to "rootfs.tar.xz","node.ok" to "node.tar.xz","atomic.ok" to "atomic.deb").all{File(dir,it.first).isFile})listOf("rootfs.tar.xz","rootfs.tar.xz.part","node.tar.xz","node.tar.xz.part","atomic.deb","atomic.deb.part").forEach{File(dir,it).delete()}}
    private fun existingBytes(vararg files:File):Long=files.sumOf{f->when{!f.exists()->0L;f.isFile->f.length();else->runCatching{f.walkTopDown().onEnter{!java.nio.file.Files.isSymbolicLink(it.toPath())}.filter{it.isFile}.sumOf{it.length()}}.getOrDefault(0L)}}
    private fun cosmetic(onFailure:(Exception)->Unit={},block:()->Unit){try{block()}catch(e:Exception){if(e is InterruptedIOException||cancelled.get())throw e;onFailure(e)}}
    private fun requireSpace(bytes:Long,stage:String,vararg existing:File){val need=SetupDecision.spaceNeed(bytes,existingBytes(*existing));val free=StatFs(context.filesDir.path).availableBytes;if(!SetupDecision.hasSpace(free,need))error("Espaco insuficiente para $stage: livre ${fmt(free)}, necessario ${fmt(need)}. Libere pelo menos ${fmt(need-free)}.")}
    private fun fmt(n:Long)=if(n>=1_000_000_000L)"%.2f GB".format(n/1e9) else "%.0f MB".format(n/1e6)
    private fun installClaude(){val main=fetch("claude-code.tgz",CLAUDE_URL,CLAUDE_SHA,"SHA-512");val native=fetch("claude-code-linux-arm64.tgz",NATIVE_URL,NATIVE_SHA,"SHA-512");var success=false;var last=""
        repeat(2){attempt->try{ConfinedFs.delete(root,"/usr/local/lib/node_modules/@anthropic-ai");val baseDir=ConfinedFs.ensureDir(root,"/usr/local/lib/node_modules/@anthropic-ai")?:error("Destino do Claude Code inseguro");for((file,name,total) in listOf(Triple(main,"claude-code",212_717L),Triple(native,"claude-code-linux-arm64",350_677_146L))){progress("Extraindo Claude Code",0,total);GZIPInputStream(BufferedInputStream(file.inputStream())).use{TarReader.extract(it,File(baseDir,name),1){progress("Extraindo Claude Code",it,total)}}};progress("Verificando Claude Code",0,0);runProot("node /usr/local/lib/node_modules/@anthropic-ai/claude-code/install.cjs");GuestFs.repairStructure(root);ensureClaudeLink();val raw=runCapture("claude --version",tolerant=true);val version=CommandOutput.claudeVersion(raw,"2.1.357")?:error("Versao inesperada: ${CommandOutput.clean(raw).take(200)}");GuestFs.repairStructure(root);if(!GuestFs.claudeValid(root))error("Claude instalou mas a checagem no aparelho reprovou: ${GuestFs.diagnose(root).joinToString("; ")}");versionFile(version);File(dir,"claude.ok").writeText("ok");main.delete();native.delete();success=true;return}catch(e:Exception){last=e.message?:e.javaClass.simpleName;if(attempt==0){emit("Falha na verificacao Claude Code; limpando e tentando novamente\n");ConfinedFs.delete(root,"/usr/local/lib/node_modules/@anthropic-ai");ConfinedFs.delete(root,"/usr/local/bin/claude")}}}
        if(!success)error("Claude Code 2.1.357 falhou apos duas tentativas: $last")
    }
    private fun installTools(force:Set<String> = emptySet()){
        // GuestFs: symlink absoluto de .deb (ex. /usr/bin/php -> /etc/alternatives/php)
        // nao pode dar falso negativo pelo host e rebaixar pacote valido.
        val needPy="python" in force||!GuestFs.exists(root,"/usr/local/bin/python3");val needGit="git" in force||!GuestFs.exists(root,"/usr/bin/git");val needZsh="zsh" in force||!GuestFs.exists(root,"/bin/zsh")
        val needUtils=listOf("jq","make","zip","unzip","sqlite3","nano").any{!GuestFs.exists(root,"/usr/bin/$it")}
        val needCore=listOf("neofetch","micro","wget","tree","file","less","htop","man").any{!GuestFs.exists(root,"/usr/bin/$it")}
        if(needPy){progress("Instalando Python",0,0);emit("Baixando Python 3.12 (29 MB)...\n")

        val py=fetch("python.tar.gz",PYTHON_URL,PYTHON_SHA)
        ConfinedFs.delete(root,"/usr/local/python");val dest=ConfinedFs.ensureDir(root,"/usr/local/python")?:error("Destino do Python inseguro")
        progress("Extraindo Python",0,0);GZIPInputStream(BufferedInputStream(py.inputStream())).use{TarReader.extract(it,dest,1){progress("Extraindo Python",it,0)}}
        for(n in listOf("python3","python"))linkBin(n,"../python/bin/python3")
        py.delete()}
        if(needGit){emit("Baixando Git e dependencias (15 MB)...\n")

        for((name,url,sha) in GIT_DEBS){val deb=fetch("$name.deb",url,sha);progress("Instalando Git",0,0);extractDeb(deb,root,"Git");deb.delete()}}
        if(needZsh){emit("Baixando zsh (5 MB)...\n")
        for((name,url,sha) in ZSH_DEBS){val deb=fetch("$name.deb",url,sha);progress("Instalando zsh",0,0);extractDeb(deb,root,"zsh");deb.delete()}}
        // Cosmeticas/utilidades nunca bloqueiam o terminal: falha de download
        // ou extracao degrada com aviso e o Setup conclui o nucleo essencial;
        // abrir o Setup de novo tenta completar (auto-cura via !toolsValid).
        if(needUtils){emit("Baixando utilidades jq/make/zip/sqlite3/nano (4 MB)...\n")
        cosmetic({emit("Aviso: utilidades nao instalaram agora (${it.message}); o terminal abre mesmo assim.\n")}){for((name,url,sha) in UTIL_DEBS){val deb=fetch("$name.deb",url,sha);progress("Instalando utilidades",0,0);extractDeb(deb,root,"Utilidades");deb.delete()}}}
        if(needCore){emit("Baixando neofetch, micro (IDE) e Linux essencial (8 MB)...\n")
        cosmetic({emit("Aviso: neofetch/micro nao instalaram agora (${it.message}); o terminal abre mesmo assim.\n")}){for((name,url,sha) in CORE_DEBS){val deb=fetch("$name.deb",url,sha);progress("Instalando ferramentas do Linux",0,0);extractDeb(deb,root,"Linux essencial");deb.delete()}}}
        cosmetic{writeShellRc()};cosmetic{writeToolConfigs()}
        val pyv=runCapture("python3 --version",tolerant=true);val gitv=runCapture("git --version",tolerant=true);val zshv=runCapture("zsh --version",tolerant=true)
        val pyLine=CommandOutput.lineStartingWith(pyv,"Python 3");val gitLine=CommandOutput.lineStartingWith(gitv,"git version");val zshLine=CommandOutput.lineStartingWith(zshv,"zsh 5")
        // Binario existe mas nao executa (lib quebrada/extracao parcial):
        // reinstala SO o grupo reprovado uma vez, nunca reprova p/ sempre.
        val broken=listOfNotNull(if(pyLine==null)"python" else null,if(gitLine==null)"git" else null,if(zshLine==null)"zsh" else null)
        if(broken.isNotEmpty()){if(force.isEmpty()){emit("Ferramenta presente mas nao executa (${broken.joinToString(", ")}); reinstalando esse grupo...\n");installTools(broken.toSet());return}
            error("Ferramentas nao executam apos reinstalar: ${broken.joinToString(", ")}. Saida: ${CommandOutput.clean(pyv+gitv+zshv).take(200)}")}
        // Sem && e sem confiar em exit code: `neofetch --version` imprime a
        // versao e faz exit 1 (script oficial), o que matava a cadeia inteira
        // e o Setup falhava exibindo "Neofetch 7.1.0" (A07 24/12). Cada
        // comando isolado com || true; faltante vira aviso, nunca erro.
        val corev=runCapture("neofetch --version || true; micro --version | head -1; wget --version | head -1; tree --version || true; file --version | head -1; less --version | head -1; htop --version || true; man --version | head -1; jq --version || true; make --version | head -1; sqlite3 --version || true; true",tolerant=true)
        val missing=CommandOutput.coreToolsMissing(corev)
        if(missing.isNotEmpty())emit("Aviso: ferramentas opcionais sem confirmacao: ${missing.joinToString(", ")}. O terminal abre mesmo assim; abra o Setup de novo p/ tentar completar.\n")
        emit("$pyLine / $gitLine / $zshLine + neofetch/micro/utilidades instalados\n");File(dir,"tools.ok").writeText("$pyLine\n$gitLine\n$zshLine\nneofetch + micro + utilidades\n"+if(missing.isEmpty())"" else "avisos: ${missing.joinToString(",")}\n")



    }

    private fun mergeRc(guest:String,block:String){val old=ConfinedFs.readText(root,guest)?:"";check(ConfinedFs.writeTextAtomic(root,guest,RcMerge.merge(old,block))){"Nao foi possivel escrever $guest"}}
    private fun writeShellRc(){
        ConfinedFs.ensureDir(root,"/root")
        mergeRc("/root/.zshrc","""
# ALFORGE terminal manual
export JAVA_HOME=/usr/local/jdk
export PATH=/usr/local/jdk/bin:/usr/local/go/bin:/usr/local/gradle/bin:/usr/local/bin:/usr/local/sbin:/usr/sbin:/usr/bin:/sbin:/bin
autoload -Uz compinit && compinit -i 2>/dev/null
setopt PROMPT_SUBST HIST_IGNORE_DUPS SHARE_HISTORY
HISTSIZE=2000; SAVEHIST=2000; HISTFILE=~/.zsh_history
git_branch(){ local b=$(git symbolic-ref --short HEAD 2>/dev/null); [ -n "${'$'}b" ] && echo " %F{green}(${'$'}b)%f"; }
PROMPT='%F{208}ALFORGE%f %F{cyan}%~%f$(git_branch) %F{208}❯%f '
RPROMPT='%F{240}%*%f'
alias ll='ls -la --color=auto'; alias ls='ls --color=auto'; alias gs='git status'
alias ide='micro'; alias edit='micro'
export EDITOR=micro VISUAL=micro
[[ -o interactive ]] && echo -e "\e[38;5;208mALFORGE\e[0m terminal manual (zsh) — python3, git, node, micro prontos. Digite 'ajuda' ou 'neofetch'."
ajuda(){ cat <<'EOF'
ALFORGE terminal manual — comandos:
  neofetch          mostra o sistema (Debian) bonito
  micro arquivo     IDE leve: Ctrl+S salva, Ctrl+Q sai (ou botoes ^S/^Q)
  ide / edit        atalhos p/ o micro    nano arquivo  editor simples
  ll                lista arquivos         tree          arvore de pastas
  gs                git status             htop / top    processos
  python3, node, git, curl, wget, jq, sqlite3, zip/unzip, make
  man comando       manual (ex.: man tree)   file arquivo  tipo do arquivo
  alforge-build .   compila o projeto Android da pasta em APK assinado
  clear             limpa a tela
Ferramentas extras (JDK, Gradle, Go...) na aba LOJA do app.
EOF
}
""".trimIndent()+"\n")
        mergeRc("/root/.bashrc","""
# ALFORGE terminal manual (fallback bash)
export JAVA_HOME=/usr/local/jdk
export PATH=/usr/local/jdk/bin:/usr/local/go/bin:/usr/local/gradle/bin:/usr/local/bin:/usr/local/sbin:/usr/sbin:/usr/bin:/sbin:/bin
PS1='\[\e[38;5;208m\]ALFORGE\[\e[0m\] \[\e[36m\]\w\[\e[0m\] \[\e[38;5;208m\]❯\[\e[0m\] '
alias ll='ls -la --color=auto'; alias ls='ls --color=auto'; alias gs='git status'
alias ide='micro'; alias edit='micro'
export EDITOR=micro VISUAL=micro
ajuda(){ echo "alforge-build . (compila APK do projeto), neofetch, micro arquivo (Ctrl+S salva, Ctrl+Q sai), ll, tree, gs, htop, python3, node, git, curl, wget, jq, man comando. Extras na aba LOJA."; }
case $- in *i*) echo -e "\e[38;5;208mALFORGE\e[0m terminal manual (bash) — digite 'ajuda' ou 'neofetch'.";; esac
""".trimIndent()+"\n")
    }
    /** Configs OFFTEC do neofetch/micro; so cria se nao existir (preserva a do usuario). */
    private fun writeToolConfigs(){
        if(!GuestFs.exists(root,"/root/.config/neofetch/config.conf")){check(ConfinedFs.writeTextAtomic(root,"/root/.config/neofetch/config.conf","""
            # ALFORGE neofetch
            print_info() {
                info title
                info underline
                info "OS" distro
                info "Host" model
                info "Kernel" kernel
                info "Uptime" uptime
                info "Packages" packages
                info "Shell" shell
                info "Terminal" term
                info "CPU" cpu
                info "Memory" memory
                info cols
            }
            ascii_distro="debian"
            ascii_colors=(208 34)
            colors=(208 15 208 34 15 7)
            bold="on"
            underline_enabled="on"
            separator=":"
            cpu_brand="on"
            memory_percent="on"
            package_managers="on"
        """.trimIndent()+"\n"))}
        if(!GuestFs.exists(root,"/root/.config/micro/colorschemes/offtec.micro")){check(ConfinedFs.writeTextAtomic(root,"/root/.config/micro/colorschemes/offtec.micro","""
            color-link default "#E8E8E8,#0B0B0C"
            color-link comment "#7A7A82"
            color-link constant "#FFB26B"
            color-link constant.string "#91D49D"
            color-link constant.number "#FFB26B"
            color-link identifier "#E8E8E8"
            color-link statement "#FF7A00"
            color-link symbol "#68AAA5"
            color-link preproc "#D3A4DD"
            color-link type "#6B9BD1"
            color-link special "#FF7A00"
            color-link underlined "#68AAA5"
            color-link error "#FFFFFF,#B3261E"
            color-link todo "#0B0B0C,#FF7A00"
            color-link gutter "#55555C,#141416"
            color-link gutter-error "#FF776F,#141416"
            color-link gutter-warning "#FFB26B,#141416"
            color-link cursor-line "#1C1C1F"
            color-link color-column "#1C1C1F"
            color-link line-number "#55555C,#141416"
            color-link current-line-number "#FF7A00,#141416"
            color-link indent-char "#2E2E33"
            color-link statusline "#E8E8E8,#1C1C1F"
            color-link tabbar "#B9B9BF,#141416"
            color-link message "#91D49D,#141416"
            color-link selection "#FFFFFF,#4A2B16"
        """.trimIndent()+"\n"))}
        if(!GuestFs.exists(root,"/root/.config/micro/settings.json")){check(ConfinedFs.writeTextAtomic(root,"/root/.config/micro/settings.json","{\n  \"colorscheme\": \"offtec\",\n  \"mouse\": true,\n  \"tabsize\": 4,\n  \"softwrap\": true,\n  \"scrollbar\": true,\n  \"savecursor\": true,\n  \"wordwrap\": true\n}\n"))}
        if(!GuestFs.exists(root,"/root/.config/micro/bindings.json")){check(ConfinedFs.writeTextAtomic(root,"/root/.config/micro/bindings.json","{\n  \"CtrlS\": \"Save\",\n  \"CtrlQ\": \"Quit\",\n  \"CtrlF\": \"Find\"\n}\n"))}
    }
    fun toolInstalled(id:String):Boolean { if(id in setOf("jdk","gradle","apktool","go","php","ruby","gcc","apkbuild")&&!File(dir,"tool-$id.ok").isFile)return false; return when(id){
        "jdk"->GuestFs.exists(root,"/usr/local/jdk/bin/java")
        "gradle"->GuestFs.exists(root,"/usr/local/gradle/bin/gradle")
        "apktool"->GuestFs.exists(root,"/usr/local/lib/apktool.jar")
        "apkbuild"->listOf("/usr/bin/aapt","/usr/bin/zipalign","/usr/share/java/ecj.jar","/usr/share/java/apksigner.jar","/usr/local/alforge-apk/android.jar","/usr/local/alforge-apk/r8.jar").all{GuestFs.exists(root,it)}
        "go"->GuestFs.exists(root,"/usr/local/go/bin/go")
        "php"->GuestFs.exists(root,"/usr/bin/php8.2")||GuestFs.exists(root,"/usr/bin/php")
        "ruby"->GuestFs.exists(root,"/usr/bin/ruby3.1")||GuestFs.exists(root,"/usr/bin/ruby")
        "gcc"->GuestFs.exists(root,"/usr/bin/gcc-12")||GuestFs.exists(root,"/usr/bin/gcc")
        "utils"->listOf("jq","make","zip","unzip","sqlite3","nano").all{GuestFs.exists(root,"/usr/bin/$it")}
        "micro"->GuestFs.exists(root,"/usr/bin/micro")
        "neofetch"->listOf("neofetch","wget","tree","file","less","htop","man").all{GuestFs.exists(root,"/usr/bin/$it")}
        "python"->GuestFs.exists(root,"/usr/local/bin/python3")
        "node"->GuestFs.nodeValid(root)
        "git"->GuestFs.exists(root,"/usr/bin/git")
        "zsh"->GuestFs.exists(root,"/bin/zsh")
        "claude"->GuestFs.exists(root,"/usr/local/bin/claude")
        else->false
    } }
    fun codexInstalled():Boolean=File(root,"usr/local/lib/codex/bin/codex").length()>1_000_000&&File(dir,"codex.ok").isFile
    fun removeCodex():Boolean{
        if(running.get()||!MaintenanceLock.tryAcquire("codex-remover"))return false
        try{if(running.get())return false;val a=ConfinedFs.delete(root,"/usr/local/lib/codex");val b=ConfinedFs.delete(root,"/usr/local/bin/codex");File(dir,"codex.ok").delete();return a&&b}finally{MaintenanceLock.release("codex-remover")}
    }
    fun installCodex(){
        if(!MaintenanceLock.tryAcquire("codex"))error("Outra manutencao em execucao (${MaintenanceLock.holder()}); aguarde terminar.")
        try {
            if(!running.compareAndSet(false,true))error("Outra instalacao em execucao")
            try {
                cancelled.set(false);dir.mkdirs();ProotRuntime.unpack(context)
                requireSpace(700_000_000L,"instalar Codex",File(dir,"codex.tgz"),File(dir,"codex.tgz.part"),File(root,"usr/local/lib/codex"))
                val f=fetchFallback("codex.tgz",CodexPin.URLS,CodexPin.SHA256)
                File(dir,"codex.ok").delete();ConfinedFs.delete(root,"/usr/local/lib/codex")
                val dest=ConfinedFs.ensureDir(root,"/usr/local/lib/codex")?:error("Destino do Codex inseguro")
                GZIPInputStream(BufferedInputStream(f.inputStream())).use{TarReader.extract(it,dest,3){progress("Extraindo Codex",it,CodexPin.EXTRACTED_BYTES)}}
                linkBin("codex","../lib/codex/bin/codex")
                for(p in listOf("/usr/local/lib/codex/bin/codex","/usr/local/lib/codex/bin/codex-code-mode-host","/usr/local/lib/codex/codex-path/rg","/usr/local/lib/codex/codex-resources/bwrap")) check(ConfinedFs.chmod(root,p,executable=true)){"Nao foi possivel habilitar executavel do Codex: $p"}
                val v=runCapture("/usr/local/bin/codex --version",tolerant=true)
                if(!v.contains(CodexPin.VERSION))error("Codex instalado, mas a versao nao confere: ${CommandOutput.clean(v).take(300)}")
                File(dir,"codex.ok").writeText(CodexPin.VERSION);f.delete();emit("Codex ${CodexPin.VERSION} instalado.\n")
            } finally { running.set(false) }
        } finally { MaintenanceLock.release("codex") }
    }
    private fun linkBin(name:String,target:String){check(ConfinedFs.replaceSymlink(root,"/usr/local/bin/$name",target)){"Nao foi possivel criar link $name"}}
    private fun extractZip(file:File,guestDest:String,strip:Int,label:String){ConfinedFs.ensureDir(root,guestDest);java.util.zip.ZipInputStream(BufferedInputStream(file.inputStream())).use{z->var e=z.nextEntry;var done=0L;while(e!=null){val parts=e.name.split("/").filter{it.isNotEmpty()&&it!="."};if(parts.size>strip&&!parts.contains("..")&&parts.none{it.any{c->c.isISOControl()}}){val guest=guestDest+"/"+parts.drop(strip).joinToString("/");if(e.isDirectory)ConfinedFs.ensureDir(root,guest) else check(ConfinedFs.copyAtomic(root,guest,z,parts.last() in listOf("gradle","java","javac"))){"Extracao recusada (caminho inseguro): $guest"}};done+=e.size.coerceAtLeast(0);progress(label,done,file.length()*4);e=z.nextEntry}}}
    fun installOptional(id:String){
        if(!MaintenanceLock.tryAcquire("loja-$id"))error("Outra manutencao em execucao (${MaintenanceLock.holder()}); aguarde terminar.")
        try{installOptionalLocked(id)}finally{MaintenanceLock.release("loja-$id")}
    }
    /** Chamador ja segura MaintenanceLock("loja-$id"): lock ANTES de matar
     *  sessoes fecha a janela em que o terminal subia no meio (AI Studio). */
    fun installOptionalHeld(id:String){installOptionalLocked(id)}
    private fun installOptionalLocked(id:String){
        if(!running.compareAndSet(false,true))error("Outra instalacao em execucao")
        try{cancelled.set(false);dir.mkdirs();ProotRuntime.unpack(context);File(dir,"tool-$id.ok").delete()
            when(id){
                "jdk"->{requireSpace(700_000_000L,"instalar JDK",File(dir,"jdk.tar.gz"),File(dir,"jdk.tar.gz.part"),File(root,"usr/local/jdk"));val f=fetch("jdk.tar.gz",JDK_URL,JDK_SHA);ConfinedFs.delete(root,"/usr/local/jdk");val dest=ConfinedFs.ensureDir(root,"/usr/local/jdk")?:error("Destino inseguro");progress("Extraindo JDK",0,0);GZIPInputStream(BufferedInputStream(f.inputStream())).use{TarReader.extract(it,dest,1){progress("Extraindo JDK",it,0)}};linkBin("java","../jdk/bin/java");linkBin("javac","../jdk/bin/javac");f.delete();val v=runCapture("java -version 2>&1 | head -3",tolerant=true);val jv=CommandOutput.lineStartingWith(v,"openjdk")?:error("java nao executou: ${CommandOutput.clean(v).take(200)}");emit("JDK instalado: $jv\n")}
                "gradle"->{requireSpace(500_000_000L,"instalar Gradle",File(dir,"gradle.zip"),File(dir,"gradle.zip.part"),File(root,"usr/local/gradle"));val f=fetch("gradle.zip",GRADLE_URL,GRADLE_SHA);ConfinedFs.delete(root,"/usr/local/gradle");extractZip(f,"/usr/local/gradle",1,"Extraindo Gradle");linkBin("gradle","../gradle/bin/gradle");f.delete();val v=runCapture("gradle --version 2>&1 | head -5",tolerant=true);val gv=CommandOutput.lineStartingWith(v,"Gradle")?:error("gradle nao executou: ${CommandOutput.clean(v).take(200)}");emit("Gradle instalado: $gv\n")}
                "apktool"->{requireSpace(80_000_000L,"instalar apktool",File(dir,"apktool.jar"),File(root,"usr/local/lib/apktool.jar"));val f=fetch("apktool.jar",APKTOOL_URL,APKTOOL_SHA);check(ConfinedFs.copyAtomic(root,"/usr/local/lib/apktool.jar",f.inputStream())){"Destino do apktool inseguro"};f.delete();check(ConfinedFs.writeTextAtomic(root,"/usr/local/bin/apktool","#!/bin/sh\nexec /usr/local/jdk/bin/java -jar /usr/local/lib/apktool.jar \"\$@\"\n",true)){"Destino do apktool inseguro"};val v=runCapture("apktool --version 2>&1 | tail -1",tolerant=true);val av=CommandOutput.numericVersionLine(v)?:error("apktool nao executou: ${CommandOutput.clean(v).take(200)}");emit("apktool instalado: $av\n")}
                "go"->{requireSpace(350_000_000L,"instalar Go",File(dir,"go.tar.gz"),File(dir,"go.tar.gz.part"),File(root,"usr/local/go"));val f=fetch("go.tar.gz",GO_URL,GO_SHA);ConfinedFs.delete(root,"/usr/local/go");val dest=ConfinedFs.ensureDir(root,"/usr/local/go")?:error("Destino inseguro");progress("Extraindo Go",0,0);GZIPInputStream(BufferedInputStream(f.inputStream())).use{TarReader.extract(it,dest,1){progress("Extraindo Go",it,0)}};linkBin("go","../go/bin/go");linkBin("gofmt","../go/bin/gofmt");f.delete();val v=runCapture("go version",tolerant=true);val gv2=CommandOutput.lineStartingWith(v,"go version")?:error("go nao executou: ${CommandOutput.clean(v).take(200)}");emit("Go instalado: $gv2\n")}
                "apkbuild"->installApkBuild()
                "php"->installDebs(PHP_DEBS,"PHP","php -v | head -1",listOf("PHP 8"))
                "ruby"->installDebs(RUBY_DEBS,"Ruby","ruby -v",listOf("ruby 3"))
                "gcc"->installDebs(GCC_DEBS,"C/C++","gcc --version | head -1",listOf("gcc"))
                "utils"->installDebs(UTIL_DEBS,"Utilidades","jq --version; make --version | head -1; zip -v | head -1; unzip -v | head -1; sqlite3 --version; nano --version | head -1; true",listOf("jq-","GNU Make","Zip","UnZip","nano"))
                else->error("Ferramenta desconhecida: $id")
            }
            File(dir,"tool-$id.ok").writeText("2.2.0\n")
        }finally{running.set(false)}
    }
    private fun installDebs(debs:List<Triple<String,String,String>>,label:String,verify:String,expected:List<String>){
        requireSpace(160_000_000L,"instalar $label")
        for((name,url,sha) in debs){val deb=fetch("$name.deb",url,sha);progress("Instalando $label",0,0);extractDeb(deb,root,label);deb.delete()}
        // symlinks de conveniencia quando o pacote so traz binario versionado
        for((link,target) in listOf("php" to "php8.2","ruby" to "ruby3.1","gcc" to "gcc-12","g++" to "g++-12","cc" to "gcc-12")){if(GuestFs.exists(root,"/usr/bin/$target")&&!ConfinedFs.existsNoFollow(root,"/usr/bin/$link"))ConfinedFs.replaceSymlink(root,"/usr/bin/$link",target)}
        val v=runCapture(verify,tolerant=true);val missing=ToolVerify.missing(v,expected);if(missing.isNotEmpty())error("$label nao executou (faltando: ${missing.joinToString(", ")}): ${CommandOutput.clean(v).take(200)}");emit("$label instalado: ${CommandOutput.clean(v).lines().firstOrNull{it.isNotBlank()}.orEmpty()}\n")
    }
    fun removeOptional(id:String):Boolean{
        if(running.get())return false
        if(!MaintenanceLock.tryAcquire("loja-remover-$id"))return false
        try{return removeOptionalLocked(id)}finally{MaintenanceLock.release("loja-remover-$id")}
    }
    /** Chamador ja segura MaintenanceLock("loja-remover-$id"). */
    fun removeOptionalHeld(id:String):Boolean=if(running.get())false else removeOptionalLocked(id)
    private fun removeOptionalLocked(id:String):Boolean{
        if(id in setOf("python","node","git","zsh","claude","micro","neofetch","utils"))return false
        val targets=when(id){
            "jdk"->listOf("usr/local/jdk","usr/local/bin/java","usr/local/bin/javac")
            "gradle"->listOf("usr/local/gradle","usr/local/bin/gradle")
            "apktool"->listOf("usr/local/lib/apktool.jar","usr/local/bin/apktool")
            "apkbuild"->listOf("usr/local/alforge-apk","usr/bin/aapt","usr/bin/zipalign","usr/share/java/ecj.jar","usr/share/java/eclipse-ecj.jar","usr/share/java/eclipse-ecj-3.16.0.jar","usr/share/java/apksigner.jar","usr/share/java/apksigner-31.0.2.jar","usr/share/java/apksig.jar","usr/share/java/apksig-0.9.jar","usr/lib/aarch64-linux-gnu/7z.so")
            "go"->listOf("usr/local/go","usr/local/bin/go","usr/local/bin/gofmt")
            "php"->listOf("usr/bin/php8.2","usr/bin/php")
            "ruby"->listOf("usr/bin/ruby3.1","usr/bin/ruby")
            "gcc"->listOf("usr/bin/gcc-12","usr/bin/g++-12","usr/bin/gcc","usr/bin/g++","usr/bin/cc")
            else->return false
        }
        var ok=true;for(t in targets){if(ConfinedFs.existsNoFollow(root,"/"+t)&&!ConfinedFs.delete(root,"/"+t))ok=false}
        File(dir,"tool-$id.ok").delete();return ok
    }

    /** Script alforge-build + template: sempre presentes (erro nomeado se o
     *  Compilador APK ainda nao foi instalado na Loja). */
    fun writeApkBuildAssets(){
        if(!MaintenanceLock.tryAcquire("assets"))return
        try{writeApkBuildAssetsLocked()}finally{MaintenanceLock.release("assets")}
    }
    fun writeApkBuildAssetsLocked(){
        // Reparo no upgrade/abertura (sem refazer Setup): 7z.so apontava p/
        // ../../p7zip (inexistente); alvo certo e ../p7zip/7z.so.
        if(GuestFs.isFile(root,"/usr/lib/p7zip/7z.so"))ConfinedFs.replaceSymlink(root,"/usr/lib/aarch64-linux-gnu/7z.so","../p7zip/7z.so")
        ConfinedFs.ensureDir(root,"/usr/local/bin")
        context.assets.open("apkbuild/alforge-build.sh").use{input->check(ConfinedFs.copyAtomic(root,"/usr/local/bin/alforge-build",input,true)){"Destino do alforge-build inseguro"}}
        for(name in listOf("alforge-agent","alforge-manual","alforge-export")) context.assets.open("bridge/$name").use{input->check(ConfinedFs.copyAtomic(root,"/usr/local/bin/$name",input,true)){"Destino do $name inseguro"}}
        ensureBridgeInstructions()
        for(rel in listOf("AndroidManifest.xml","LEIA-ME.txt","res/values/strings.xml","src/com/exemplo/meuapp/MainActivity.java")){
            context.assets.open("apkbuild/template/$rel").use{input->check(ConfinedFs.copyAtomic(root,"/usr/local/share/alforge/template/$rel",input)){"Destino do template inseguro"}}
        }
    }
    /** Compilador APK: aapt/zipalign arm64 (Debian) + ecj/apksigner (jars) +
     *  d8 (R8 oficial Google) + android.jar (platform-30 oficial, so esse
     *  arquivo do zip). Pipeline manual leve: sem Gradle/Android Studio. */
    private fun installApkBuild(){
        requireSpace(220_000_000L,"instalar Compilador APK",File(dir,"platform-30.zip"),File(dir,"platform-30.zip.part"),File(root,"usr/local/alforge-apk"))
        for((name,url,sha) in APKBUILD_DEBS){val deb=fetch("$name.deb",url,sha);progress("Instalando Compilador APK",0,0);extractDeb(deb,root,"Compilador APK");deb.delete()}
        // libbacktrace (dep do aapt) precisa de 7z.so no caminho do loader
        ConfinedFs.ensureDir(root,"/usr/lib/aarch64-linux-gnu")
        ConfinedFs.replaceSymlink(root,"/usr/lib/aarch64-linux-gnu/7z.so","../p7zip/7z.so")
        ConfinedFs.ensureDir(root,"/usr/local/alforge-apk")
        val r8=fetch("r8.jar",R8_URL,R8_SHA);check(ConfinedFs.copyAtomic(root,"/usr/local/alforge-apk/r8.jar",r8.inputStream())){"Destino do r8 inseguro"};r8.delete()
        val plat=fetch("platform-30.zip",PLATFORM_URL,PLATFORM_SHA)
        progress("Extraindo android.jar",0,0)
        var found=false
        java.util.zip.ZipInputStream(BufferedInputStream(plat.inputStream())).use{z->var e=z.nextEntry;while(e!=null){if(e.name=="android-11/android.jar"){found=ConfinedFs.copyAtomic(root,"/usr/local/alforge-apk/android.jar",z);break};e=z.nextEntry}}
        plat.delete()
        if(!found||!GuestFs.isFile(root,"/usr/local/alforge-apk/android.jar"))error("android.jar nao encontrado no platform-30.zip oficial")
        writeApkBuildAssetsLocked()
        val v=runCapture("aapt version 2>&1 | head -1; zipalign 2>&1 | head -1; ls /usr/local/alforge-apk; true",tolerant=true)
        if(!v.contains("Android Asset Packaging Tool")||!v.contains("android.jar"))error("Compilador APK nao verificou: ${CommandOutput.clean(v).take(200)}")
        emit("Compilador APK instalado: aapt + ecj + d8 + zipalign + apksigner. Use o botao Compilar em Arquivos ou o comando alforge-build.\n")
    }
    private fun ensureClaudeLink(){GuestFs.repairStructure(root);check(ConfinedFs.replaceSymlink(root,"/usr/local/bin/claude","../lib/node_modules/@anthropic-ai/claude-code/bin/claude.exe")){"Nao foi possivel criar o link do claude"};ConfinedFs.chmod(root,"/usr/local/lib/node_modules/@anthropic-ai/claude-code/bin/claude.exe",true)}
        // Exe resolvido confinado ao rootfs (guestFile segue o symlink
        // link2symlink sem sair do guest). chmod e best-effort: canExecute()
        // do host pode dar falso negativo no Android p/ binario que roda
        // via proot, entao NAO aborta aqui — quem valida execucao real e
        // o runCapture("claude --version") no proot, logo em seguida.
    private fun versionFile(claude:String){val node=runCatching{CommandOutput.lineStartingWith(runCapture("node --version",tolerant=true),"v")}.getOrNull()?:"?";atomicWrite(File(context.filesDir,"versions.txt"),"Node: $node\nClaude Code: $claude\n")}
    private fun atomicWrite(file:File,text:String){file.parentFile?.mkdirs();if(java.nio.file.Files.isSymbolicLink(file.toPath()))java.nio.file.Files.delete(file.toPath());val tmp=File.createTempFile(".${file.name}-",".tmp",file.parentFile);try{tmp.writeText(text);RandomAccessFile(tmp,"rw").use{it.fd.sync()};try{java.nio.file.Files.move(tmp.toPath(),file.toPath(),java.nio.file.StandardCopyOption.ATOMIC_MOVE,java.nio.file.StandardCopyOption.REPLACE_EXISTING)}catch(_:java.nio.file.AtomicMoveNotSupportedException){java.nio.file.Files.move(tmp.toPath(),file.toPath(),java.nio.file.StandardCopyOption.REPLACE_EXISTING)}}finally{tmp.delete()}}
    private fun save(s:SetupStage)=SetupState.write(File(dir,"stage"),s)
    /** Build datada do Debian expira em ~3 dias no servidor: resolve a mais
     *  nova da listagem oficial + SHA publicado. Fallback datado so se a
     *  listagem falhar (rede/parse), nunca como caminho principal. */
    private fun resolveRootfs():Pair<String,String> = runCatching{
        val version=RootfsSource.latestVersion(fetchText(RootfsSource.BASE))?:error("listagem sem build")
        val sha=RootfsSource.shaForRootfs(fetchText(RootfsSource.sumsUrl(version)))?:error("SHA256SUMS sem rootfs")
        emit("Debian bookworm arm64 build $version (mais nova do servidor)\n")
        RootfsSource.rootfsUrl(version) to sha
    }.getOrElse{ emit("Aviso: nao resolvi a build nova do Debian (${it.message}); usando fallback datado.\n"); ROOT_URL to ROOT_SHA }
    private fun fetchText(url:String):String {
        val c=(java.net.URL(url).openConnection() as java.net.HttpURLConnection).apply{connectTimeout=15000;readTimeout=15000;instanceFollowRedirects=false;setRequestProperty("User-Agent","Alforge/2.9.4")}
        try{check(c.responseCode in 200..299){"Baixando lista Debian: servidor respondeu HTTP ${c.responseCode}. Toque em Tentar novamente ou atualize o ALFORGE."};return c.inputStream.use{input->val out=java.io.ByteArrayOutputStream();val buf=ByteArray(8192);var total=0;while(true){val n=input.read(buf);if(n<0)break;total+=n;if(total>2*1024*1024)throw java.io.IOException("Resposta excede 2 MB");out.write(buf,0,n)};out.toByteArray().toString(Charsets.UTF_8)}}finally{c.disconnect()}
    }
    /** Tenta cada espelho; DNS/host fora do ar cai pro proximo. Hash pinado
     *  e o mesmo em todos, entao espelho adulterado nao passa. */
    private fun fetchFallback(name:String,urls:List<String>,sha:String):File {
        var last:Exception?=null
        for((i,url) in urls.withIndex()){
            try{return fetch(name,url,sha)}catch(e:Exception){
                if(cancelled.get())throw e
                last=e;emit("Aviso: download de $name falhou em ${java.net.URL(url).host} (${e.message}); ${if(i<urls.lastIndex)"tentando espelho..." else "sem mais espelhos."}\n")
            }
        }
        val host=last?.message.orEmpty()
        if(host.contains("Unable to resolve host",true)||host.contains("No address associated",true))
            error("Sem DNS/internet pra baixar o Codex. Confira a conexao (troque Wi-Fi/dados, desligue DNS privado/VPN se tiver) e toque em Codex de novo.")
        throw last?:error("Download do Codex falhou")
    }
    private fun fetch(name:String,url:String,sha:String,algorithm:String="SHA-256"):File {
        val f=File(dir,name);val hash=if(algorithm=="SHA-512")SetupDownloads::sha512 else SetupDownloads::sha256
        if(f.exists()&&runCatching{hash(f).equals(sha,true)}.getOrDefault(false))return f
        val part=File(dir,"$name.part")
        if(part.exists()&&runCatching{hash(part).equals(sha,true)}.getOrDefault(false)){if(SetupDownloads.publishPart(part,f))return f}
        val step=when { name=="rootfs.tar.xz"->"Debian";name=="node.tar.xz"->"Node.js";name=="atomic.deb"->"libatomic";name=="python.tar.gz"->"Python";name.endsWith(".deb")->name.removeSuffix(".deb");name=="r8.jar"->"d8 (R8)";name=="platform-30.zip"->"Android platform (android.jar)";name=="codex.tgz"->"Codex";else->"Claude Code" }
        val progressName="Baixando $step"
        fun downloadAt(target:String){SetupDownloads.download(target,part,sha,{a,b->progress(progressName,a,b)},{cancelled.get()},algorithm)}
        var last:Exception?=null
        val urls=listOf(url)+if(name.endsWith(".deb"))SetupDownloads.debAlternatives(url) else emptyList()
        for((i,target) in urls.withIndex())try{downloadAt(target);last=null;break}catch(e:Exception){if(cancelled.get())throw e;last=e
            val m=e.message.orEmpty();val mirrorWorth=m.contains("HTTP 404")||m.contains("HTTP 403")||m.contains("Unable to resolve host",true)||m.contains("No address associated",true)
            if(i<urls.lastIndex&&mirrorWorth)emit("Aviso: $step ($name) indisponivel no servidor; tentando espelho Debian verificado pelo mesmo SHA-256.\n") else break
        }
        if(last!=null){val detail=last.message.orEmpty();val friendly="Baixando $step ($name): $detail. Toque em Tentar novamente ou atualize o ALFORGE."
            recordSetupError("Baixando $step ($name)",friendly);throw java.io.IOException(friendly,last)}
        if(!SetupDownloads.publishPart(part,f))error("Baixando $step ($name): nao foi possivel publicar o arquivo. Toque em Tentar novamente.")
        return f
    }
    private fun recordSetupError(stage:String,message:String){runCatching{val stamp=java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss 'UTC'",java.util.Locale.US).apply{timeZone=java.util.TimeZone.getTimeZone("UTC")}.format(java.util.Date());File(context.filesDir,"last-error.txt").writeText("$stamp | $stage | ${message.take(500)}")}}

    private fun extractDeb(file:File,dest:File,label:String){var found=false;DataInputStream(BufferedInputStream(file.inputStream())).use{d->val magic=ByteArray(8);d.readFully(magic);check(String(magic)=="!<arch>\n"){"DEB ar invalido (${file.name})"};while(true){val h=ByteArray(60);try{d.readFully(h)}catch(_:EOFException){break};val name=String(h,0,16).trim().removeSuffix("/");val size=String(h,48,10).trim().toLongOrNull()?:error("DEB com tamanho invalido (${file.name})");check(size>=0){"DEB com tamanho negativo (${file.name})"};if(name=="data.tar.xz"||name=="data.tar.gz"){progress("Extraindo $label",0,0);val raw=NonClosingInput(d);val input=if(name.endsWith(".gz"))GZIPInputStream(BufferedInputStream(raw)) else XZInputStream(java.io.BufferedInputStream(raw,65536));input.use{TarReader.extract(it,dest){progress("Extraindo $label",it,0)}};found=true;break};skipExact(d,size);if(size%2L!=0L&&d.read()<0)throw EOFException("DEB desalinhado (${file.name})")}};check(found){"DEB sem data.tar (${file.name})"}}
    private fun postFiles(){runCatching{writeApkBuildAssets()};ConfinedFs.ensureDir(root,"/etc");for(n in arrayOf("resolv.conf","hosts")){val guest="/etc/$n";val f=GuestFs.guestFile(root,guest);if(f!=null&&f.isFile&&!java.nio.file.Files.isSymbolicLink(f.toPath()))continue;check(ConfinedFs.writeTextAtomic(root,guest,if(n=="hosts")"127.0.0.1 localhost\n::1 localhost\n" else "nameserver 1.1.1.1\nnameserver 8.8.8.8\n")){"Nao foi possivel escrever $guest"}};ConfinedFs.ensureDir(root,"/root/workspace")}
    private fun ensureBridgeInstructions(){
        val text="""# Instrucoes ALFORGE

Este workspace e compartilhado por Claude Code e Codex.
Use alforge-agent codex "prompt" ou alforge-agent claude "prompt" para chamar o outro agente.
Use alforge-manual "comando" para enviar um comando a aba Manual e alforge-export /root/workspace/arquivo para pedir exportacao em Downloads.
O agente tem acesso total ao Linux do app. O proot NAO e uma sandbox.
Ao criar ou compilar um arquivo final, ofereca alforge-export para entrega em Downloads.
Limite a ponte a 2 rodadas; nao crie chamadas recursivas adicionais.
"""
        ConfinedFs.ensureDir(root,"/root/workspace");for(path in listOf("/root/workspace/AGENTS.md","/root/workspace/CLAUDE.md")) if(!ConfinedFs.existsNoFollow(root,path)) ConfinedFs.writeTextAtomic(root,path,text)
    }
    private fun skipExact(d:InputStream,n:Long){var left=n;while(left>0){val x=d.skip(left);if(x>0)left-=x else {if(d.read()<0)throw EOFException("DEB truncado");left--}}}
    private fun command(vararg args:String):Process {val bin=File(context.filesDir,"bin");val p=ProcessBuilder(*args).directory(context.filesDir).redirectErrorStream(true);p.environment().putAll(ProotRuntime.env(context,bin).associate{it.substringBefore("=") to it.substringAfter("=")});return p.start()}
    private fun runProot(cmd:String){val bin=ProotRuntime.unpack(context);val work=context.getSharedPreferences("app",Context.MODE_PRIVATE).getString("workdir","/root/workspace")?:"/root/workspace";val p=command(*ProotRuntime.argv(context,bin,root,work,cmd));val reader=Thread{p.inputStream.bufferedReader().useLines{lines->lines.forEach{val l=CommandOutput.clean(it);if(l.isNotBlank())emit(l+"\n")}}};reader.start();if(!p.waitFor(600,java.util.concurrent.TimeUnit.SECONDS)){p.destroyForcibly();error("Comando excedeu 600 s: $cmd")};reader.join(5000);if(p.exitValue()!=0)error("Comando falhou (exit ${p.exitValue()})")}
    private fun runCapture(cmd:String,tolerant:Boolean=false):String {val bin=ProotRuntime.unpack(context);val work=context.getSharedPreferences("app",Context.MODE_PRIVATE).getString("workdir","/root/workspace")?:"/root/workspace";val p=command(*ProotRuntime.argv(context,bin,root,work,cmd));var s="";val reader=Thread{s=CommandOutput.clean(p.inputStream.bufferedReader().readText())};reader.start();if(!p.waitFor(300,java.util.concurrent.TimeUnit.SECONDS)){p.destroyForcibly();error("Comando excedeu 300 s: $cmd")};reader.join(5000);if(p.exitValue()!=0&&!tolerant)error(s.ifBlank{"Comando falhou: $cmd"});return s}
    private class NonClosingInput(i:InputStream):FilterInputStream(i){override fun close(){}}
    companion object {private val running=AtomicBoolean(false);private val companionCancelled=AtomicBoolean(false);fun isRunning()=running.get();const val ROOT_URL="https://images.linuxcontainers.org/images/debian/bookworm/arm64/default/20261226_05%3A24/rootfs.tar.xz";const val ROOT_SHA="c9c71b5e64267ff5c5a22a5c4d687a4001860b90c7a2585025345ca512a0cfff";const val NODE_URL="https://nodejs.org/dist/v26.15.1/node-v26.15.1-linux-arm64.tar.xz";const val NODE_SHA="47740c479c839dec174bfffccda8207540211c4d33031759fa168472f2fa6420";const val ATOMIC_URL="https://deb.debian.org/debian/pool/main/g/gcc-12/libatomic1_12.2.0-14+deb12u1_arm64.deb";const val ATOMIC_SHA="1693aa13ce2b30d061a519fc28b77b9bab8c8e45804ced5969d99821e1bc2159";const val PYTHON_URL="https://github.com/astral-sh/python-build-standalone/releases/download/20261026/cpython-3.12.16%2B20261026-aarch64-unknown-linux-gnu-install_only_stripped.tar.gz";const val PYTHON_SHA="bb4b6392670c5d3f93876996fcaa19858a4a413a0c7720144c18b0d6f1f0db2d";const val R8_URL="https://dl.google.com/dl/android/maven2/com/android/tools/r8/8.2.42/r8-8.2.42.jar";const val R8_SHA="a1d7f902d56cfa8d1e8cd64aa250e63549359fcd096eb793286787b1a1e76db1";const val PLATFORM_URL="https://dl.google.com/android/repository/platform-30_r03.zip";const val PLATFORM_SHA="f3f5b75744dbf6ee6ed3e8174a71e513bfee502d0bc3463ea97e517bff68d84e";val APKBUILD_DEBS=listOf(Triple("aapt","https://deb.debian.org/debian/pool/main/a/android-platform-frameworks-base/aapt_10.0.0+r36-10_arm64.deb","ec2d2e6ae414ac6eae52626e74715af5d7402f4b24f329c94f706934a15034fb"),Triple("android-libaapt","https://deb.debian.org/debian/pool/main/a/android-platform-frameworks-base/android-libaapt_10.0.0+r36-10_arm64.deb","a784a933ce7219920116a23badae2dfb6373c3c252c699654ff7756f936579c2"),Triple("android-libandroidfw","https://deb.debian.org/debian/pool/main/a/android-platform-frameworks-base/android-libandroidfw_10.0.0+r36-10_arm64.deb","3833d44f55b1c63b985455ada8f08dc15a7a0cca7f22ebf11096515a9dd29a4b"),Triple("android-libbase","https://deb.debian.org/debian/pool/main/a/android-platform-tools/android-libbase_29.0.6-28_arm64.deb","cae49d095f25ab9fbadf2c062123885e87ac5bf861e2ab415510e5b60575decd"),Triple("android-liblog","https://deb.debian.org/debian/pool/main/a/android-platform-tools/android-liblog_29.0.6-28_arm64.deb","d21c4868a3118dd24feb5b7f82b7e1eaaf3c85544a1f26cd94fb0f9d9def9108"),Triple("android-libutils","https://deb.debian.org/debian/pool/main/a/android-platform-tools/android-libutils_29.0.6-28_arm64.deb","22148b383dd323d9d431571eb94247c7aef07c9503f9c0f8e2af4d553892d8bf"),Triple("android-libziparchive","https://deb.debian.org/debian/pool/main/a/android-platform-tools/android-libziparchive_29.0.6-28_arm64.deb","bcec60dac69fa6bd1a1124a78ae1a8aeec5e95ef4ea2cda27960bfe753664cc4"),Triple("android-libcutils","https://deb.debian.org/debian/pool/main/a/android-platform-tools/android-libcutils_29.0.6-28_arm64.deb","ac1565d9f4b4c1c8a3e50d577e785086856c8928089e0bb857adb9a5c52e4839"),Triple("android-libbacktrace","https://deb.debian.org/debian/pool/main/a/android-platform-tools/android-libbacktrace_29.0.6-28_arm64.deb","354de7435e9d4c52b2db26648629c8768fa9b88df61b430f87bfc204d7cb446f"),Triple("libpng16-16","https://deb.debian.org/debian/pool/main/libp/libpng1.6/libpng16-16_1.6.39-2+deb12u5_arm64.deb","69aba3963ddfb11b98e5bf4b0d022f76b797436568884b10f2da32e0f4b8c2dd"),Triple("libprotobuf-lite32","https://deb.debian.org/debian/pool/main/p/protobuf/libprotobuf-lite32_3.21.12-3+deb12u1_arm64.deb","c854436ba2ebc40976fda685252908deeb6d41ce6a79e2b42d501ae8f6bcce1c"),Triple("zipalign","https://deb.debian.org/debian/pool/main/a/android-platform-build/zipalign_10.0.0+r36-1_arm64.deb","51a72c132ce2d61839112a7edb1f20cefedff186b427edad6f4cd535cc497ea6"),Triple("libzopfli1","https://deb.debian.org/debian/pool/main/z/zopfli/libzopfli1_1.0.3-1_arm64.deb","439b03d8369fb65de4b81cdb354562cdf7f8da271bebf026bd83e03bdf195f21"),Triple("p7zip-full","https://deb.debian.org/debian/pool/main/p/p7zip/p7zip-full_16.02+really26.01+dfsg-0+deb12u1_arm64.deb","4505bf77bc4bf430cc6ab00f1a63064f4ea70cb575008db7fe107f167ac3b5b0"),Triple("apksigner","https://deb.debian.org/debian/pool/main/a/android-platform-tools-apksig/apksigner_31.0.2-1_all.deb","6ded96d6156f8b0bc1355e87b5fad8e6ebfcf8a694dedd9987768b37a41878d4"),Triple("libapksig-java","https://deb.debian.org/debian/pool/main/a/android-platform-tools-apksig/libapksig-java_31.0.2-1_all.deb","cfb1babb843de0c7490c4554dca31187ceb326ea7f53c9cd77e9ce46342cba59"),Triple("libecj-java","https://deb.debian.org/debian/pool/main/e/ecj/libecj-java_3.16.0-1_all.deb","1486a073f3dfcd11f16ecc52d3d11be77fdbf64fdf5e1dda16ecd58b20f631f3"))
val GIT_DEBS=listOf(Triple("libcurl3-gnutls","https://deb.debian.org/debian-security/pool/updates/main/c/curl/libcurl3-gnutls_7.88.1-10+deb12u5_arm64.deb","cdc11a939112d85caee55a98105da8b15064d15f24b4867fa3cbac46bd069644"),Triple("perl-modules-5.36","https://deb.debian.org/debian-security/pool/updates/main/p/perl/perl-modules-5.36_5.36.0-7+deb12u4_all.deb","3ed38ffa8320e9bf7597cefa01b6a6ace4a08ccc77cdfd15ef7d8b711dea7166"),Triple("libgdbm6","https://deb.debian.org/debian/pool/main/g/gdbm/libgdbm6_1.23-3_arm64.deb","3c704feaf89c5f2709a76b84126ac8affe4ddff69dc0b91af0ca9910c7e75714"),Triple("libgdbm-compat4","https://deb.debian.org/debian/pool/main/g/gdbm/libgdbm-compat4_1.23-3_arm64.deb","acc13a12acbf3b17dbacc77e3c22c6c273a552150cd50fdc9bd70cdb5169af73"),Triple("libperl5.36","https://deb.debian.org/debian-security/pool/updates/main/p/perl/libperl5.36_5.36.0-7+deb12u4_arm64.deb","35013c8ce9c319abd608d27719d71ff5d2090002e5a424708df26c11d18bffb3"),Triple("perl","https://deb.debian.org/debian-security/pool/updates/main/p/perl/perl_5.36.0-7+deb12u4_arm64.deb","b20b172eff2f1edef5c29ebb9fec09ceec5b32ca62aeb9b3700e7c71a58b5071"),Triple("liberror-perl","https://deb.debian.org/debian/pool/main/libe/liberror-perl/liberror-perl_0.17029-2_all.deb","5a466348531b9c38c8e5ccb18c231f27a98b9fdab61b37ea22592553de5d2ced"),Triple("git","https://deb.debian.org/debian-security/pool/updates/main/g/git/git_2.39.5-0+deb12u2_arm64.deb","4a3dd32f0ebce7f6f70f2ef7d2d44f46a66d46632f7f45c03b5a8cae75a6c710")) ;val ZSH_DEBS=listOf(Triple("zsh","https://deb.debian.org/debian/pool/main/z/zsh/zsh_5.9-4+b15_arm64.deb","c6ef58b84ecc669776024866821c89d2247307f1fb6b174fcbe281ad58bfba90"),Triple("zsh-common","https://deb.debian.org/debian/pool/main/z/zsh/zsh-common_5.9-4_all.deb","4f263aa88910f750965b1a83dcbca1355b2cf509acffe96cc2d856333909a7b5"))
val CORE_DEBS=listOf(Triple("neofetch","https://deb.debian.org/debian/pool/main/n/neofetch/neofetch_7.1.0-4_all.deb","977499a6860467a709c68ec278bdce2c837a23ddc6fc5bd6039f5777757244aa"),Triple("wget","https://deb.debian.org/debian/pool/main/w/wget/wget_1.21.3-1+deb12u1_arm64.deb","a5ff67df5132ab6792524b18b7139833d5fabc85512976bdd1ebf9eac695921c"),Triple("tree","https://deb.debian.org/debian/pool/main/t/tree/tree_2.1.0-1_arm64.deb","f83d01326a0071cea2d0bdea2d465add7c50e9d68c247cbe8f22f1dc7eb0eb2f"),Triple("file","https://deb.debian.org/debian/pool/main/f/file/file_5.44-3_arm64.deb","de027231666482a8ae108f7f9c64711e08382b23476bb1f67979f9e3c39905c6"),Triple("libmagic1","https://deb.debian.org/debian/pool/main/f/file/libmagic1_5.44-3_arm64.deb","2fbaa1e2efdb80cf20cb13b2c523e82602c117cf5ec922c6d1d4ce6e18440052"),Triple("libmagic-mgc","https://deb.debian.org/debian/pool/main/f/file/libmagic-mgc_5.44-3_arm64.deb","ff57ca94d3c1231b16d10587e60a2cf6c53b53249879235c59fa0b19e832974c"),Triple("less","https://deb.debian.org/debian/pool/main/l/less/less_590-2.1~deb12u2_arm64.deb","eb430d92921f98b163031ee3ac81a96110d1f20bd84f67faab06dad50c75d744"),Triple("htop","https://deb.debian.org/debian/pool/main/h/htop/htop_3.2.2-2_arm64.deb","3cd8f5612c694a1748fbf661f71d83ca3d8b6d71e629dd492f3ef6ab641c3b0a"),Triple("libnl-3-200","https://deb.debian.org/debian/pool/main/libn/libnl3/libnl-3-200_3.7.0-0.2+b1_arm64.deb","72b85c8d07ddfd135a9a372f156500961f95ce109474e95a76e4de2a96f94401"),Triple("libnl-genl-3-200","https://deb.debian.org/debian/pool/main/libn/libnl3/libnl-genl-3-200_3.7.0-0.2+b1_arm64.deb","5e8a3d1881f003badc7ba25cfe022798f3c3498493056a404ea17423b7b7432d"),Triple("man-db","https://deb.debian.org/debian/pool/main/m/man-db/man-db_2.11.2-2_arm64.deb","baece28f5fd871b471f9e67c9172e1c06cbabe9ff297cc12051b3772be1f9c35"),Triple("groff-base","https://deb.debian.org/debian/pool/main/g/groff/groff-base_1.22.4-10_arm64.deb","9767e79f76610264af54ebdf8b47eb6fcf401df64d98113b54b4e29a56e4ef23"),Triple("bsdextrautils","https://deb.debian.org/debian/pool/main/u/util-linux/bsdextrautils_2.38.1-5+deb12u3_arm64.deb","a0a2bfdb1387aebf53689901ba950eea7034b45181d5124816e669a421d81934"),Triple("libpipeline1","https://deb.debian.org/debian/pool/main/libp/libpipeline/libpipeline1_1.5.7-1_arm64.deb","65ffdc3f5543434668ade3b287b71cbc6643af09e70246964da540d41e03f448"),Triple("libuchardet0","https://deb.debian.org/debian/pool/main/u/uchardet/libuchardet0_0.0.7-1_arm64.deb","237f7d242ce0f39bd912cf48f737aad98c25cc2126f57f4117afa4262a7abea5"),Triple("micro","https://deb.debian.org/debian/pool/main/m/micro/micro_2.0.11-2+b1_arm64.deb","f7470ba8c7e7fd3bbb0ed4a65a1a544eefb5bb7c74c791e6de025b48d540c498"))
val PHP_DEBS=listOf(Triple("php8.2-cli","https://deb.debian.org/debian/pool/main/p/php8.2/php8.2-cli_8.2.32-1~deb12u1_arm64.deb","adbd3c9ba7a301f04711a4d0afdb7930541388320a8f4d3d067b8666294cd0da"),Triple("libmagic1","https://deb.debian.org/debian/pool/main/f/file/libmagic1_5.44-3_arm64.deb","2fbaa1e2efdb80cf20cb13b2c523e82602c117cf5ec922c6d1d4ce6e18440052"),Triple("media-types","https://deb.debian.org/debian/pool/main/m/media-types/media-types_10.0.0_all.deb","aaa46dcb3b39948ae2e0fdb72cfcb2f48c0b59f19785a3da8045c05eb19955dd"),Triple("php8.2-common","https://deb.debian.org/debian/pool/main/p/php8.2/php8.2-common_8.2.32-1~deb12u1_arm64.deb","fff6271a6e97261a7b986ca95f5e7cab0ab0310afc65db4c7cee3446e0ea7471"),Triple("php8.2-opcache","https://deb.debian.org/debian/pool/main/p/php8.2/php8.2-opcache_8.2.32-1~deb12u1_arm64.deb","02e4fe1b2f0af2b970f63f0f76ae30b4579e809a60789591ae2d9bf6cdee4188"),Triple("php8.2-readline","https://deb.debian.org/debian/pool/main/p/php8.2/php8.2-readline_8.2.32-1~deb12u1_arm64.deb","3ca42701e601c947f899c12d4899d7fe2c4bf993db5490a3fa6bb99202464165"),Triple("ucf","https://deb.debian.org/debian/pool/main/u/ucf/ucf_3.0043+nmu1+deb12u1_all.deb","928f2d5d327ef0f8d1b9c03a506134f56564cd2acf3e9f041df3dbdc68b00525"),Triple("libmagic-mgc","https://deb.debian.org/debian/pool/main/f/file/libmagic-mgc_5.44-3_arm64.deb","ff57ca94d3c1231b16d10587e60a2cf6c53b53249879235c59fa0b19e832974c"),Triple("php-common","https://deb.debian.org/debian/pool/main/p/php-defaults/php-common_93_all.deb","91f4c80b289c3ae8fd85cb1fe607c71cd6a8572ecd4e5debed2fdbc971a7ae74"),Triple("sensible-utils","https://deb.debian.org/debian/pool/main/s/sensible-utils/sensible-utils_0.0.17+nmu1_all.deb","e0e66f783996ec4670ed5041c446160ec671c723d4be47d3bc27af93c2958a76"))
val RUBY_DEBS=listOf(Triple("ruby3.1","https://deb.debian.org/debian/pool/main/r/ruby3.1/ruby3.1_3.1.2-7+deb12u1_arm64.deb","e0a7c23c674cb6f952530d5b4ff8d100bf0a5357cc20b2487bbbcd66e2d1648c"),Triple("libruby3.1","https://deb.debian.org/debian/pool/main/r/ruby3.1/libruby3.1_3.1.2-7+deb12u1_arm64.deb","1f5bf4b8c71389178627aae4d87e9cc3af3a926172d4c1c8470a2a0f861a2405"),Triple("rubygems-integration","https://deb.debian.org/debian/pool/main/r/rubygems-integration/rubygems-integration_1.18_all.deb","8a0f590154c7d2239a84434093096c3ac60ad88fb2b4fbd89a67c2fd20ed7328"),Triple("rake","https://deb.debian.org/debian/pool/main/r/rake/rake_13.0.6-3_all.deb","9818519ad01d850db5b52c35bddee7571764cb6838f9ba4b1efab76613a4b9f9"),Triple("ruby-net-telnet","https://deb.debian.org/debian/pool/main/r/ruby-net-telnet/ruby-net-telnet_0.2.0-1_all.deb","e8a5b95e359894fbca0fa1cc70cdd349c125f43e883775491735a44ced957256"),Triple("ruby-xmlrpc","https://deb.debian.org/debian/pool/main/r/ruby-xmlrpc/ruby-xmlrpc_0.3.2-2_all.deb","9135e8be628682bce290308a2170ad2a53e81cd515bf415a6ed1358c1078e815"),Triple("ruby-webrick","https://deb.debian.org/debian/pool/main/r/ruby-webrick/ruby-webrick_1.8.1-1_all.deb","65c31aff127cda20f8a10258b0ec28f512fd6f9e89b525e9d3a0bdbe1da7a007"),Triple("ruby-sdbm","https://deb.debian.org/debian/pool/main/r/ruby-sdbm/ruby-sdbm_1.0.0-5+b1_arm64.deb","27e4e1430f9cccf6e697aff5b03086a094566ecfa5ed77f659da41cd6cbb63a2"),Triple("libncurses6","https://deb.debian.org/debian/pool/main/n/ncurses/libncurses6_6.4-4_arm64.deb","bb5013fc7f24f3ed740d50449bfea3fb4ffce1e33787b6bc7f82ea3d377bc03c"),Triple("libyaml-0-2","https://deb.debian.org/debian/pool/main/liby/libyaml/libyaml-0-2_0.2.5-1_arm64.deb","4da1a8966803efcfe320b6737e1a2a8306eced0cc578205a2a5ee65e3247fc76"),Triple("libruby","https://deb.debian.org/debian/pool/main/r/ruby-defaults/libruby_3.1_arm64.deb","137e939bb088f11d6ca8cff4955acb172125d9c71da37e5ce83c5db7b2923295"))
val GCC_DEBS=listOf(Triple("gcc-12","https://deb.debian.org/debian/pool/main/g/gcc-12/gcc-12_12.2.0-14+deb12u1_arm64.deb","d4f6bc31cefeb188eddc7e0f738f51c12f863cd03502935c388a9f305f558996"),Triple("g++-12","https://deb.debian.org/debian/pool/main/g/gcc-12/g++-12_12.2.0-14+deb12u1_arm64.deb","cb6c11930cf7ad0e9baa5561b1f5fd033bed829e4acfc4472335bef99ca4cd71"),Triple("cpp-12","https://deb.debian.org/debian/pool/main/g/gcc-12/cpp-12_12.2.0-14+deb12u1_arm64.deb","f95ae5b0f967bf9de96c952e12b865b133756f3f07f904a64a1fec5fcf3d20e7"),Triple("libcc1-0","https://deb.debian.org/debian/pool/main/g/gcc-12/libcc1-0_12.2.0-14+deb12u1_arm64.deb","ed4d33378031fb5138486e3aa648d57003456f257265a54059042fe952026fd8"),Triple("binutils","https://deb.debian.org/debian/pool/main/b/binutils/binutils_2.40-2_arm64.deb","546129bb85470fa3b5398d7429cd87c5353ab47f37e9d5e28abc57e6923a24fa"),Triple("libgcc-12-dev","https://deb.debian.org/debian/pool/main/g/gcc-12/libgcc-12-dev_12.2.0-14+deb12u1_arm64.deb","c83d28b7c3397c25f15ae17783fce78716a3d7cd415940940cc2af8dc4db8d6d"),Triple("libisl23","https://deb.debian.org/debian/pool/main/i/isl/libisl23_0.25-1.1_arm64.deb","e7232e299714254a9473d7eacdf6879eedf02b950c87da145f5d605800710c6c"),Triple("libmpc3","https://deb.debian.org/debian/pool/main/m/mpclib3/libmpc3_1.3.1-1_arm64.deb","19fd1712d02a9ee3eeff5b6678a8766a12f2858c3384258c7abc15edd891739f"),Triple("libmpfr6","https://deb.debian.org/debian/pool/main/m/mpfr4/libmpfr6_4.2.0-1_arm64.deb","d818fbfb555561bff56694cc628dc9939f393a07026aefd237e9c818b9f2cb77"),Triple("libstdc++-12-dev","https://deb.debian.org/debian/pool/main/g/gcc-12/libstdc++-12-dev_12.2.0-14+deb12u1_arm64.deb","b74b18927037498c10c8c5dd7a0abe132b4d90188ca5d6e899a4f777c6d52a74"),Triple("binutils-common","https://deb.debian.org/debian/pool/main/b/binutils/binutils-common_2.40-2_arm64.deb","2e340788164c94d876ab88c41f85ec0875a9f4324f83c93a44a14879925a11a0"),Triple("libbinutils","https://deb.debian.org/debian/pool/main/b/binutils/libbinutils_2.40-2_arm64.deb","1987db5a2ca550be3153dce8b23d6b2e038079c4de0b26b349e5b742e293ad23"),Triple("binutils-aarch64-linux-gnu","https://deb.debian.org/debian/pool/main/b/binutils/binutils-aarch64-linux-gnu_2.40-2_arm64.deb","fa154fed9b3bb5e11c4c152c3faaa5b56dce9ea39fed68156c3d656c97b4a11e"),Triple("libgomp1","https://deb.debian.org/debian/pool/main/g/gcc-12/libgomp1_12.2.0-14+deb12u1_arm64.deb","a48b70dd1a95585466b40bd94564bce56ebcb2566e49ccdb6441e996aaab2098"),Triple("libitm1","https://deb.debian.org/debian/pool/main/g/gcc-12/libitm1_12.2.0-14+deb12u1_arm64.deb","bec6094592fe01ac103ef45d7f16ffa3ada2e98e26769bd1ed43283703bb08bd"),Triple("libatomic1","https://deb.debian.org/debian/pool/main/g/gcc-12/libatomic1_12.2.0-14+deb12u1_arm64.deb","1693aa13ce2b30d061a519fc28b77b9bab8c8e45804ced5969d99821e1bc2159"),Triple("libasan8","https://deb.debian.org/debian/pool/main/g/gcc-12/libasan8_12.2.0-14+deb12u1_arm64.deb","e458ed0f5a845d0f247de5985aa2478e78619e3bf054de7a2a02ec5e200e34f4"),Triple("liblsan0","https://deb.debian.org/debian/pool/main/g/gcc-12/liblsan0_12.2.0-14+deb12u1_arm64.deb","1422f9aafe1ef8adfe8568e34040409db374f06696990cd3a7a16de3f490dd58"),Triple("libtsan2","https://deb.debian.org/debian/pool/main/g/gcc-12/libtsan2_12.2.0-14+deb12u1_arm64.deb","c805db45db024c7c38bdf5b2ab8fd126a6c5572893bd8a458c541a555dae3334"),Triple("libubsan1","https://deb.debian.org/debian/pool/main/g/gcc-12/libubsan1_12.2.0-14+deb12u1_arm64.deb","3c658e6b8091f133bac398a4629383d74bef230215224cd2add6dab38ca4e4d8"),Triple("libhwasan0","https://deb.debian.org/debian/pool/main/g/gcc-12/libhwasan0_12.2.0-14+deb12u1_arm64.deb","48085824a1a42c0a85bbe37381b49eeee3e43305827ac193e184d0d9a5306481"),Triple("libc6-dev","https://deb.debian.org/debian/pool/main/g/glibc/libc6-dev_2.36-9+deb12u14_arm64.deb","8bc395bf2ee9939f1a6ae395f974cffdcf541d98f99adfe89ce7e4bef36d159e"),Triple("libctf-nobfd0","https://deb.debian.org/debian/pool/main/b/binutils/libctf-nobfd0_2.40-2_arm64.deb","27a232cba9b33bd8495e7ccc8ffbe24c729574a8073df0851decba037fb12a63"),Triple("libctf0","https://deb.debian.org/debian/pool/main/b/binutils/libctf0_2.40-2_arm64.deb","539036b9ecf8af5e803962ffcf0639332dcb3a027a7ab10b174f8f92272f5b21"),Triple("libgprofng0","https://deb.debian.org/debian/pool/main/b/binutils/libgprofng0_2.40-2_arm64.deb","dd0d7fe758461a2a5560b272a7b71b26b571258554adfb5e9b72c4f18ddf6b24"),Triple("libjansson4","https://deb.debian.org/debian/pool/main/j/jansson/libjansson4_2.14-2_arm64.deb","49fda2bcfdf6b78098a5cdc9eaee23ef1f3b331559f02f1e32bc26f1fb6b4aec"),Triple("libc-dev-bin","https://deb.debian.org/debian/pool/main/g/glibc/libc-dev-bin_2.36-9+deb12u14_arm64.deb","8fc74833f9eb19e39e760bff5b9d7e85a06d6513edf3685bf2ea6f9c710867a6"),Triple("linux-libc-dev","https://deb.debian.org/debian/pool/main/l/linux/linux-libc-dev_6.1.176-1_arm64.deb","eeca5ec13bed7206f8171fab9a48e84119dcc20cc79557f104628447a524ad10"),Triple("libcrypt-dev","https://deb.debian.org/debian/pool/main/libx/libxcrypt/libcrypt-dev_4.4.33-2_arm64.deb","8f40a050f6d54b47b0972f77ea29932573e0e6b4521b833c9d825f46a9db8b75"),Triple("libnsl-dev","https://deb.debian.org/debian/pool/main/libn/libnsl/libnsl-dev_1.3.0-2_arm64.deb","baf8a2ef1e9faec26dd84e62d0e8b653f54d2211a7a89c1b67965aee8a3da790"),Triple("rpcsvc-proto","https://deb.debian.org/debian/pool/main/r/rpcsvc-proto/rpcsvc-proto_1.4.3-1_arm64.deb","2915158484a5bcb7fe2124944e66f859e7fb030d8ec6a4478ce273d385708851"),Triple("libnsl2","https://deb.debian.org/debian/pool/main/libn/libnsl/libnsl2_1.3.0-2_arm64.deb","8f9ba58b219779b43c4ccc78c79b0a23f721fc96323c202abb31e02f942104b3"),Triple("libtirpc-dev","https://deb.debian.org/debian/pool/main/libt/libtirpc/libtirpc-dev_1.3.3+ds-1_arm64.deb","bec1ab917db9f30e08e209281ce5f073a2d4f7ac43aabb658780fccaa822341a"))
val UTIL_DEBS=listOf(Triple("make","https://deb.debian.org/debian/pool/main/m/make-dfsg/make_4.3-4.1_arm64.deb","7ef5f5c0e3f909c811f941598107119af0a0554641b5cc590f584cea6a55d204"),Triple("zip","https://deb.debian.org/debian/pool/main/z/zip/zip_3.0-13_arm64.deb","466ba35ece2f7b2dbdae389a36b6b5c7a92cb2de426ec2921682ddec399379f1"),Triple("unzip","https://deb.debian.org/debian/pool/main/u/unzip/unzip_6.0-28_arm64.deb","2ab1b850b61f4c5666903827f04e6c6297363868354d0a6c1ff2f5edb106d243"),Triple("jq","https://deb.debian.org/debian/pool/main/j/jq/jq_1.6-2.1+deb12u2_arm64.deb","c232e9407e0f47006dd6077804c1274fd2e4f8be02efc78822db748ed65bea99"),Triple("sqlite3","https://deb.debian.org/debian/pool/main/s/sqlite3/sqlite3_3.40.1-2+deb12u2_arm64.deb","1f14747c3e019164bc6ed4c1aba47d9705fd7ec990594669b073cd8e3ddc737d"),Triple("nano","https://deb.debian.org/debian/pool/main/n/nano/nano_7.2-1+deb12u1_arm64.deb","5bff6e5ebceacca19a3df4777ac967aedaf6fe1148bbb51c2ed4b14a93d4a858"),Triple("libjq1","https://deb.debian.org/debian/pool/main/j/jq/libjq1_1.6-2.1+deb12u2_arm64.deb","2f5b9f70fd6d954123c3c8d0a1b306fe3703dc88c6362ccbe28713e55e7a730b"),Triple("libreadline8","https://deb.debian.org/debian/pool/main/r/readline/libreadline8_8.2-1.3_arm64.deb","f3b162b7c1e05430607e792ebdbfc417cbd1f1d32cf83664133ae63d811a72d2"),Triple("libsqlite3-0","https://deb.debian.org/debian/pool/main/s/sqlite3/libsqlite3-0_3.40.1-2+deb12u2_arm64.deb","a690f7f2aa6435bd1fd7cbbd2216acb9acbb8c48c9721f2c195766375439eb13"),Triple("libonig5","https://deb.debian.org/debian/pool/main/libo/libonig/libonig5_6.9.8-1_arm64.deb","4693ac0f4fc8f2b8b4a7854463a8061a5b0fe7a7c2eb46b9cc21bc4c3adaf1ee"),Triple("readline-common","https://deb.debian.org/debian/pool/main/r/readline/readline-common_8.2-1.3_all.deb","69317523fe56429aa361545416ad339d138c1500e5a604856a80dd9074b4e35c"));const val JDK_URL="https://github.com/adoptium/temurin21-binaries/releases/download/jdk-21.0.13.1%2B2/OpenJDK21U-jdk_aarch64_linux_hotspot_21.0.13.1_2.tar.gz";const val JDK_SHA="8c72816a6b308842d5ed1f13e5826b69c567da4784f7238d7e800efa71fe54b1";const val GRADLE_URL="https://downloads.gradle.org/distributions/gradle-8.14.3-bin.zip";const val GRADLE_SHA="bd71102213493060956ec229d946beee57158dbd89d0e62b91bca0fa2c5f3531";const val APKTOOL_URL="https://github.com/iBotPeaches/Apktool/releases/download/v2.12.1/apktool_2.12.1.jar";const val APKTOOL_SHA="66cf4524a4a45a7f56567d08b2c9b6ec237bcdd78cee69fd4a59c8a0243aeafa";const val GO_URL="https://go.dev/dl/go1.27.5.linux-arm64.tar.gz";const val GO_SHA="6646f0fca41f88090aef3ebbfc2b93a80b33c329f16f8a140302809eea0ebbdb";const val CLAUDE_URL="https://registry.npmjs.org/@anthropic-ai/claude-code/-/claude-code-2.1.357.tgz";const val CLAUDE_SHA="15446a44026f13b821e9809362ac0369c28ecef775e8c4d375d0ad46dcc3d2d904eb3838067a66fcd205004e575ad88d297137e0b4dcb1f34b9955e4a934a587";const val NATIVE_URL="https://registry.npmjs.org/@anthropic-ai/claude-code-linux-arm64/-/claude-code-linux-arm64-2.1.357.tgz";const val NATIVE_SHA="9e593a75d6349dadc6937bbbd1ec8bbff9093de01467e789a86498dfbeda94bdb3bd9fb7c896c2ae21e19901a0043f50b220202e3ac0a98b9f13c0e2fbed78a6" }
}

package com.offtec.claudeterminal.core

import java.io.File

/** Atalhos rápidos do terminal: rótulo -> comando enviado ao agente. */
object Shortcuts {
    val defaults = listOf(
        "Continuar" to "continue de onde parou",
        "Corrigir erro" to "corrija o ultimo erro que apareceu e teste de novo",
        "Executar projeto" to "execute o projeto atual e me mostre a saida",
        "Testar" to "rode os testes do projeto e corrija o que falhar",
        "Explicar código" to "explique o codigo principal deste projeto de forma simples",
        "Criar app" to "crie um app simples e funcional nesta pasta e teste",
        "Listar arquivos" to "liste os arquivos desta pasta e diga para que serve cada um",
        "Git status" to "rode git status e resuma o estado do repositorio",
        "Limpar tela" to "/clear",
        "Compactar" to "/compact",
        "Nova conversa" to "/clear"
    )
    /** Codifica atalhos personalizados p/ SharedPreferences (uma linha "rotulo\tcomando"). */
    fun encode(custom: List<Pair<String,String>>): String =
        custom.filter { it.first.isNotBlank() && it.second.isNotBlank() }
            .joinToString("\n") { it.first.replace("\t"," ").replace("\n"," ") + "\t" + it.second.replace("\n"," ") }
    fun decode(raw: String?): List<Pair<String,String>> =
        raw.orEmpty().lines().mapNotNull { line ->
            val p = line.split("\t", limit = 2)
            if (p.size == 2 && p[0].isNotBlank() && p[1].isNotBlank()) p[0].trim() to p[1].trim() else null
        }
    fun all(customRaw: String?): List<Pair<String,String>> = defaults + decode(customRaw)
}

/** Navegação de arquivos confinada ao /root do rootfs privado. */
object FilesCore {
    const val HOME = "/root"
    const val START = "/root/workspace"
    private val sensitiveNames = setOf(".offtec-gateway.json", ".offtec-signatures.json", ".offtec-gateway.pid")
    fun isSensitive(name: String): Boolean =
        name in sensitiveNames || name.startsWith(".offtec-") ||
        name == ".credentials.json" || name == "credentials.json"
    /** Normaliza caminho guest; null se sair de /root ou tiver .. */
    fun normalize(path: String): String? {
        val parts = mutableListOf<String>()
        for (p in path.split("/")) {
            when {
                p.isEmpty() || p == "." -> {}
                p == ".." -> { if (parts.isEmpty()) return null; parts.removeAt(parts.lastIndex) }
                else -> parts.add(p)
            }
        }
        val out = "/" + parts.joinToString("/")
        return if (out == HOME || out.startsWith("$HOME/")) out else null
    }
    fun parent(path: String): String {
        val n = normalize(path) ?: return HOME
        if (n == HOME) return HOME
        return n.substringBeforeLast("/").ifBlank { HOME }.let { if (it.length < HOME.length) HOME else it }
    }
    fun breadcrumbs(path: String): List<Pair<String,String>> {
        val n = normalize(path) ?: return listOf("root" to HOME)
        val segs = n.split("/").filter { it.isNotEmpty() }
        val out = mutableListOf<Pair<String,String>>()
        var cur = ""
        for (s in segs) { cur += "/$s"; out.add(s to cur) }
        return out
    }
    /** Arquivo host correspondente, garantindo confinamento real (symlink p/ fora = null). */
    fun hostFile(rootfs: File, guestPath: String): File? {
        val n = normalize(guestPath) ?: return null
        if (n.split("/").any { isSensitive(it) }) return null
        val home = File(rootfs, "root")
        val f = File(rootfs, n.trimStart('/'))
        val canonHome = home.canonicalFile
        val canon = f.canonicalFile
        if (canon.path.split(File.separator).any { isSensitive(it) }) return null
        return if (canon == canonHome || canon.path.startsWith(canonHome.path + File.separator)) f else null
    }
    /** Preview limitado: nunca carrega o arquivo inteiro (OOM em arquivo grande). */
    fun readPreview(file: File, maxBytes: Int = 65536): ByteArray {
        val buf = ByteArray(maxBytes.coerceAtLeast(0)); var total = 0
        file.inputStream().buffered().use { input ->
            while (total < buf.size) {
                val n = input.read(buf, total, buf.size - total)
                if (n < 0) break; total += n
            }
        }
        return buf.copyOf(total)
    }
    /** Apaga sem seguir symlink: link vira delete() simples; pasta real apaga
     *  filhos recursivamente sem atravessar links p/ fora. */
    fun deleteEntry(file: File): Boolean {
        val path = file.toPath()
        if (java.nio.file.Files.isSymbolicLink(path)) {
            return runCatching { java.nio.file.Files.deleteIfExists(path) }.getOrDefault(false)
        }
        if (!java.nio.file.Files.isDirectory(path, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
            file.setWritable(true, true)
            return runCatching { java.nio.file.Files.deleteIfExists(path) }.getOrDefault(false)
        }
        file.setWritable(true, true); file.setExecutable(true, true)
        val children = file.listFiles() ?: return false
        var ok = true
        for (child in children) if (!deleteEntry(child)) ok = false
        return ok && runCatching { java.nio.file.Files.deleteIfExists(path) }.getOrDefault(false)
    }
    fun kind(name: String, isDir: Boolean): String {
        if (isDir) return "pasta"
        val ext = name.substringAfterLast('.', "").lowercase()
        return when (ext) {
            "py","js","ts","kt","java","c","cpp","h","html","css","json","sh","php","rb","go","rs" -> "codigo"
            "txt","md","log","csv","xml","yml","yaml","toml","ini" -> "texto"
            "png","jpg","jpeg","gif","webp","svg","bmp" -> "imagem"
            "apk" -> "apk"
            "zip","tar","gz","xz","rar","7z" -> "zip"
            "mp3","wav","ogg" -> "audio"
            "mp4","mkv","webm" -> "video"
            "pdf" -> "pdf"
            else -> "arquivo"
        }
    }
    fun icon(kind: String): String = when (kind) {
        "pasta" -> "📁"; "codigo" -> "💻"; "texto" -> "📄"; "imagem" -> "🖼️"
        "apk" -> "📱"; "zip" -> "🗜️"; "audio" -> "🎵"; "video" -> "🎬"; "pdf" -> "📕"
        else -> "📦"
    }
    fun formatSize(bytes: Long): String = when {
        bytes < 1024 -> "$bytes B"
        bytes < 1024*1024 -> "%.1f KB".format(bytes/1024.0)
        bytes < 1024L*1024*1024 -> "%.1f MB".format(bytes/1048576.0)
        else -> "%.2f GB".format(bytes/1073741824.0)
    }
    enum class Sort { NOME, DATA, TAMANHO }
    data class Entry(val name:String, val isDir:Boolean, val size:Long, val modified:Long)
    fun visible(entries: List<Entry>, query: String, sort: Sort): List<Entry> {
        val q = query.trim().lowercase()
        val filtered = entries.filter { !isSensitive(it.name) && (q.isEmpty() || it.name.lowercase().contains(q)) }
        val cmp = when (sort) {
            Sort.NOME -> compareBy<Entry> { it.name.lowercase() }
            Sort.DATA -> compareByDescending<Entry> { it.modified }
            Sort.TAMANHO -> compareByDescending<Entry> { it.size }
        }
        return filtered.sortedWith(compareByDescending<Entry> { it.isDir }.then(cmp))
    }
    /** Aspas simples seguras p/ shell. */
    fun shellQuote(s: String): String = "'" + s.replace("'", "'\\''") + "'"
    fun cdCommand(guestPath: String): String? =
        normalize(guestPath)?.let { "cd ${shellQuote(it)} && pwd" }
    fun analyzeCommand(guestPath: String): String? {
        if (guestPath.any { it.isISOControl() }) return null
        return normalize(guestPath)?.let { "analisa este arquivo: $it" }
    }
    /** Comando p/ editar o arquivo no micro (IDE leve) no terminal Manual. */
    fun editCommand(guestPath: String): String? {
        if (guestPath.any { it.isISOControl() }) return null
        return normalize(guestPath)?.let { "micro ${shellQuote(it)}" }
    }
}

object PermissionModes {
    val options = listOf(
        "bypassPermissions" to "Executar sem pedir (recomendado no app)",
        "acceptEdits" to "Aceitar edições, perguntar comandos",
        "manual" to "Perguntar tudo"
    )
    fun valid(mode: String?): String =
        options.firstOrNull { it.first == mode }?.first ?: "bypassPermissions"
    fun claudeArgs(mode: String?): String = "--permission-mode ${valid(mode)}"
}

/** Catálogo da Loja de ferramentas (grátis, downloads oficiais pinados). */
object ToolStore {
    data class Tool(val id:String,val name:String,val category:String,val desc:String,val downloadMb:Int,val installedMb:Int,val core:Boolean=false,val needs:String="")
    val catalog = listOf(
        Tool("python","Python 3.12","Linguagens","Linguagem mais usada p/ scripts, automação e IA.",29,80,true),
        Tool("node","Node.js 26","Linguagens","JavaScript no terminal: APIs, bots e apps web.",34,120,true),
        Tool("go","Go 1.27","Linguagens","Linguagem rápida do Google p/ APIs e ferramentas.",67,250),
        Tool("php","PHP 8.2","Linguagens","Sites e APIs web clássicas, WordPress e afins.",4,25),
        Tool("ruby","Ruby 3.1","Linguagens","Scripts, automação e Rails.",7,35),
        Tool("gcc","C/C++ (GCC 12)","Linguagens","Compilador C e C++ com make.",57,220),
        Tool("jdk","JDK 21 (Java)","Android/APK","Java e Kotlin: base p/ Gradle e apktool.",206,320),
        Tool("gradle","Gradle 8.14","Android/APK","Build de apps Android e projetos Java/Kotlin.",137,160,false,"jdk"),
        Tool("apktool","apktool 2.12","Android/APK","Desmonta e remonta APKs p/ estudo e mod.",26,26,false,"jdk"),
        Tool("apkbuild","Compilador APK","Android/APK","Compila, assina e instala apps Android no celular: botão Compilar em Arquivos + comando alforge-build.",73,45,false,"jdk"),
        Tool("git","Git 2.39","Build","Controle de versão dos seus projetos.",15,60,true),
        Tool("zsh","zsh 5.9","Utilidades","Shell bonito do terminal Manual, com autocomplete.",5,18,true),
        Tool("micro","micro (IDE leve)","Utilidades","Editor/IDE de terminal: cores, mouse, abas, Ctrl+S salva e Ctrl+Q sai.",3,12,true),
        Tool("neofetch","neofetch + Linux essencial","Utilidades","neofetch, wget, tree, file, less, htop e man.",8,18,true),
        Tool("utils","Utilidades (jq, make, zip…)","Utilidades","jq, make, zip/unzip, sqlite3 e editor nano.",4,20,true),
        Tool("claude","Claude Code 2.1.357","Utilidades","O agente do terminal principal.",170,351,true)
    )
    val categories = listOf("Linguagens","Android/APK","Build","Utilidades")
    fun visible(query:String):List<Tool>{
        val q=query.trim().lowercase()
        return if(q.isEmpty())catalog else catalog.filter{it.name.lowercase().contains(q)||it.desc.lowercase().contains(q)||it.category.lowercase().contains(q)}
    }
    fun sizeLabel(t:Tool):String="⬇ ${t.downloadMb} MB • instalado ~${t.installedMb} MB"
    fun byId(id:String):Tool?=catalog.firstOrNull{it.id==id}
    /** Mensagem generica de dependencia (sem hardcode de JDK). */
    fun dependencyMessage(t:Tool):String{
        val dep=byId(t.needs)?:return "Instale a dependencia primeiro."
        return "Instale ${dep.name} primeiro (categoria ${dep.category})."
    }
    fun dependencyNote(t:Tool):String=byId(t.needs)?.let{" Precisa de ${it.name} instalado."}?:""
    /** Ferramentas do catalogo que dependem de [id] (p/ bloquear remocao). */
    fun dependents(id:String): List<Tool> = catalog.filter{it.needs==id}
}

/**
 * Ferramentas da Loja em instalacao/remocao. Sobrevive ao render() da busca:
 * o botao recriado le este estado e nasce desabilitado, sem instalacao dupla.
 */
class ToolBusy {
    data class State(val label:String,var info:String="",var fraction:Int=-1)
    private val states=mutableMapOf<String,State>()
    @Synchronized fun tryStart(id:String,label:String):Boolean{
        if(states.containsKey(id))return false
        states[id]=State(label);return true
    }
    @Synchronized fun update(id:String,info:String,fraction:Int){states[id]?.let{it.info=info;it.fraction=fraction}}
    @Synchronized fun finish(id:String){states.remove(id)}
    @Synchronized fun state(id:String):State?=states[id]?.copy()
    @Synchronized fun isEmpty():Boolean=states.isEmpty()
}

/**
 * Epoca por terminal: cada attach() gera uma epoca nova; callbacks de saida
 * postados pela sessao antiga sao ignorados se a epoca ja trocou (Nova sessao).
 */
class SessionEpoch {
    private val epochs=mutableMapOf<String,Int>()
    @Synchronized fun next(kind:String):Int{val e=(epochs[kind]?:0)+1;epochs[kind]=e;return e}
    @Synchronized fun isCurrent(kind:String,epoch:Int):Boolean=epochs[kind]==epoch
}

/**
 * Decoder UTF-8 incremental da saida do PTY. REPLACE nos dois erros: 1 byte
 * invalido (binario, locale quebrado) vira U+FFFD e a saida continua — com
 * REPORT (padrao) o decode lancava, pending crescia sem fim e a tela
 * congelava/OOM (revisao AI Studio 2.8.2). Multibyte partido entre chunks
 * fica em pending ate completar.
 */
class Utf8StreamDecoder {
    private val decoder=Charsets.UTF_8.newDecoder()
        .onMalformedInput(java.nio.charset.CodingErrorAction.REPLACE)
        .onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPLACE)
    private var pending=java.nio.ByteBuffer.allocate(0)
    fun decode(bytes:ByteArray,length:Int):String{
        val buf=java.nio.ByteBuffer.allocate(pending.remaining()+length)
        buf.put(pending);buf.put(bytes,0,length);buf.flip()
        val out=StringBuilder()
        val cb=java.nio.CharBuffer.allocate(4096)
        while(true){
            val r=decoder.decode(buf,cb,false)
            cb.flip();out.append(cb);cb.clear()
            if(r.isUnderflow)break
            check(r.isOverflow){"decoder UTF-8: $r"}
        }
        pending=buf
        return out.toString()
    }
}

/** Prompt pronto p/ flush de comando pendente (zsh ALFORGE e fallback bash). */
object TerminalPrompt {
    private val ansi=Regex("\u001B\\[[0-9;]*[A-Za-z]")
    fun manualReady(tail:String):Boolean{
        val clean=ansi.replace(tail.takeLast(600),"")
        if(clean.contains("❯"))return true
        val last=clean.lines().lastOrNull{it.isNotBlank()}?.trimEnd().orEmpty()
        // bash sem rc OFFTEC: "root@host:~#" / "user@host:~$"; boas-vindas ALFORGE.
        return last.endsWith("#")||last.endsWith("$")||last.contains("terminal manual")
    }
    fun agentReady(tail:String):Boolean=
        tail.contains("❯")||tail.contains("Claude Code")||tail.contains("bypass permissions")
}

/** CTRL armado por aba (Agente/Manual nao compartilham o estado). */
class TerminalCtrl {
    private val armed=mutableSetOf<String>()
    @Synchronized fun arm(kind:String){armed.add(kind)}
    @Synchronized fun disarm(kind:String){armed.remove(kind)}
    /** Toque no CTRL alterna armado/desarmado; retorna o novo estado. */
    @Synchronized fun toggle(kind:String):Boolean=
        if(kind in armed){armed.remove(kind);false}else{armed.add(kind);true}
    @Synchronized fun isArmed(kind:String):Boolean=kind in armed
    /** Consome o CTRL armado da aba, convertendo 1 caractere p/ controle. */
    @Synchronized fun consume(kind:String,text:String):String{
        if(kind !in armed||text.length!=1)return text
        armed.remove(kind)
        return String(charArrayOf((text[0].code and 31).toChar()))
    }
}

/** Navegacao da interface: voltar previsivel e rotulo de status do terminal. */
object UiNav {
    /**
     * Destino do botao Voltar por tela; null = comportamento padrao (sair).
     * Sem chave, Providers volta p/ o terminal Manual (funciona sem API);
     * sem setup, telas internas voltam p/ o Setup.
     */
    fun backTarget(screen: String, setupReady: Boolean, hasKey: Boolean): String? = when (screen) {
        "terminal", "setup" -> null
        "providers" -> when {
            !setupReady -> "setup"
            hasKey -> "terminal"
            else -> "manual"
        }
        else -> if (setupReady) "terminal" else "setup"
    }
    /** Rotulo curto do status: "● GEMINI modelo", "● MANUAL • zsh", "● ENCERRADA". */
    fun statusLabel(kind: String, providerLabel: String, ended: Boolean): String = when {
        ended -> "● ENCERRADA"
        kind == "manual" -> "● MANUAL • zsh"
        providerLabel.isBlank() -> "● SEM CHAVE"
        else -> "● " + providerLabel.trim().removePrefix("•").trim()
    }
}

/** Compilador APK: convencoes do projeto e saida do alforge-build. */
object ApkBuild {
    /** Pasta e projeto Android se tem AndroidManifest.xml. */
    fun isProject(names: Collection<String>): Boolean = names.contains("AndroidManifest.xml")
    /** APK gerado: <projeto>/build/<nome-da-pasta>.apk (nome saneado igual ao script). */
    fun apkGuestPath(projectGuest: String): String {
        val clean = projectGuest.trimEnd('/')
        val name = clean.substringAfterLast('/').filter { it.isLetterOrDigit() || it in "._-" }.ifBlank { "app" }
        return "$clean/build/$name.apk"
    }
    /** Linha final do script: APK_PATH=/caminho/absoluto.apk */
    fun parseApkPath(log: String): String? =
        log.lineSequence().map { it.trim() }.lastOrNull { it.startsWith("APK_PATH=") }
            ?.removePrefix("APK_PATH=")?.takeIf { it.startsWith("/root/") && it.endsWith(".apk") }
    fun isApk(name: String): Boolean = name.lowercase().endsWith(".apk")
}

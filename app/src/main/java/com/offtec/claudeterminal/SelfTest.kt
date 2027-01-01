package com.offtec.claudeterminal

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.util.Base64
import com.offtec.claudeterminal.core.FilesCore
import com.offtec.claudeterminal.core.GuestFs
import com.offtec.claudeterminal.core.MaintenanceLock
import com.offtec.claudeterminal.core.TerminalPrompt
import com.offtec.claudeterminal.core.ToolBusy
import com.offtec.claudeterminal.core.ToolStore
import com.offtec.claudeterminal.core.Utf8StreamDecoder
import java.io.File
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.ServerSocket
import java.net.URL
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * Autoteste completo (build SO do marcos; remover da publica = apagar este
 * arquivo + o botao em Configuracoes, como na 2.9.0).
 *
 * Usa o app de verdade: sessoes PTY reais do terminal Manual, gateway local
 * com provedor MOCK em 127.0.0.1 (nenhuma cota de API gasta), Loja, Arquivos,
 * compilador e clipboard. Seguro: pasta propria .alforge-autoteste com
 * limpeza, nao apaga dados/projetos, nao remove ferramenta do usuario e
 * restaura as referencias das sessoes do usuario ao terminar.
 * O que exige toque (teclado visual, selecao com o dedo, troca de aba na
 * tela) continua no roteiro manual — dito no relatorio.
 */
object SelfTest {
    val running = java.util.concurrent.atomic.AtomicBoolean(false)
    @Volatile var suppressBridgeDialogs = false
    private class Skip(msg: String) : Exception(msg)

    /** Sessao PTY de teste: acumula a saida decodificada do canal Base64. */
    private class PtyProbe(ctx: Context, manual: Boolean = true) {
        private val buf = StringBuilder()
        @Volatile var totalChars = 0L; private set
        private val emit: (String) -> Unit = { b64 ->
            val text = runCatching {
                String(Base64.decode(b64, Base64.DEFAULT), Charsets.UTF_8)
            }.getOrDefault("")
            synchronized(buf) {
                buf.append(text); totalChars += text.length
                if (buf.length > 2_000_000) buf.delete(0, buf.length - 1_000_000)
            }
        }
        val session = TerminalSession(ctx, emit, manual = manual)
        fun restoreOutput() = session.setOutput(emit)

        fun text(): String = synchronized(buf) { buf.toString() }
        fun start() { session.start(); session.attachReadThread(replay = false) }
        fun write(s: String) = session.write(s)
        fun stop() = runCatching { session.stop() }
        fun running() = session.running()

        fun waitFor(marker: String, timeoutMs: Long = 30_000): Boolean {
            val deadline = System.currentTimeMillis() + timeoutMs
            while (System.currentTimeMillis() < deadline) {
                if (text().contains(marker)) return true
                // Sessao morta nunca vai responder: aborta na hora em vez de
                // queimar o timeout inteiro (cascata de 30-90s da 2.9.1).
                if (session.state == "encerrada" && !running()) return false
                Thread.sleep(100)
            }
            return text().contains(marker)
        }

        fun waitPrompt(timeoutMs: Long = 30_000): Boolean {
            val deadline = System.currentTimeMillis() + timeoutMs
            while (System.currentTimeMillis() < deadline) {
                if (TerminalPrompt.manualReady(text().takeLast(2000))) return true
                Thread.sleep(150)
            }
            return false
        }

        /** Roda comando e exige o marcador na saida (nao no eco digitado). */
        fun command(cmd: String, marker: String, timeoutMs: Long = 30_000): String {
            val before = text().length
            write(cmd + "\r")
            check(waitFor(marker, timeoutMs)) {
                "sem '$marker' apos: $cmd | saida: ${text().drop(before).takeLast(300).replace("\n", " ")}"
            }
            return marker
        }
    }

    fun run(ctx: Context, progress: (String) -> Unit, done: (File, String) -> Unit) {
        if (!running.compareAndSet(false, true)) {
            progress("[SKIP] autoteste ja em execucao; aguarde terminar")
            done(File(ctx.cacheDir, "alforge-autoteste.txt"), "Autoteste ja em execucao.")
            return
        }
        Thread { try {
            val lines = mutableListOf<String>()
            fun log(s: String) { synchronized(lines) { lines.add(s) }; progress(s) }
            fun test(name: String, block: () -> String) {
                val t0 = System.currentTimeMillis()
                val active = java.util.concurrent.atomic.AtomicBoolean(true)
                log("[..] $name rodando...")
                val heartbeat = Thread {
                    while (active.get()) {
                        try { Thread.sleep(5_000) } catch (_: InterruptedException) { return@Thread }
                        if (active.get()) log("... $name (${(System.currentTimeMillis() - t0) / 1000}s)")
                    }
                }.apply { isDaemon = true; start() }
                try {
                    val detail = block()
                    log("[PASS] $name (${System.currentTimeMillis() - t0}ms) $detail")
                } catch (e: Skip) {
                    log("[SKIP] $name (${System.currentTimeMillis() - t0}ms) ${e.message}")
                } catch (e: Throwable) {
                    log("[FAIL] $name (${System.currentTimeMillis() - t0}ms) ${e.javaClass.simpleName}: ${e.message}")
                } finally { active.set(false); heartbeat.interrupt() }
            }
            val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager
            fun freeRamMb(): Long {
                val mi = android.app.ActivityManager.MemoryInfo(); am.getMemoryInfo(mi)
                return mi.availMem / 1048576
            }
            val mi0 = android.app.ActivityManager.MemoryInfo(); am.getMemoryInfo(mi0)
            val pkg = runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0) }.getOrNull()
            log("ALFORGE autoteste COMPLETO ${java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(java.util.Date())}")
            log("App ${pkg?.versionName ?: "?"} (${pkg?.versionCode ?: "?"}) Android ${android.os.Build.VERSION.RELEASE} (API ${android.os.Build.VERSION.SDK_INT}) ${android.os.Build.MODEL} RAM livre ${mi0.availMem / 1048576}MB/${mi0.totalMem / 1048576}MB")
            log("Usa o app de verdade: Manual/Debian, Claude e Codex REAIS com prompts curtos (cota minima), ponte entre as IAs, Loja, Arquivos, compilador e export pra Downloads. Pasta propria de teste, limpa no fim.")
            val root = File(ctx.filesDir, "rootfs")
            val testDir = File(root, "root/workspace/.alforge-autoteste")
            val lastSetupProgress = java.util.concurrent.atomic.AtomicLong(0)
            val mgr = SetupManager(ctx, { s -> if (s.isNotBlank()) log("[SETUP] ${s.trim()}") }, { name, n, total ->
                val now = System.currentTimeMillis()
                if (now - lastSetupProgress.get() >= 1_000 || total > 0 && n >= total) {
                    lastSetupProgress.set(now)
                    if (total > 0) log("[SETUP] $name ${n / 1_000_000}/${total / 1_000_000}MB") else log("[SETUP] $name ${n / 1_000_000}MB")
                }
            })
            val lockBusyAtStart = MaintenanceLock.holder()
            if (lockBusyAtStart != null) log("Aviso: manutencao em execucao no inicio ($lockBusyAtStart); vou esperar ela terminar antes do terminal.")
            // Espera o lock de manutencao liberar (nomeando o dono). A 2.9.1
            // so olhava o lock no inicio: uma manutencao que comecava no meio
            // (ex.: instalacao na Loja, escrita de assets na abertura) fazia
            // TerminalSession.start() recusar com state=manutencao, a sessao
            // nunca era re-tentada e todos os testes dependentes queimavam
            // timeout cheio em cascata. Agora: espera curta + diagnostico.
            var staleLockReported = false
            fun waitLockFree(timeoutMs: Long = 30_000): String? {
                val deadline = System.currentTimeMillis() + timeoutMs
                var lastHolder: String? = null
                while (true) {
                    val released = MaintenanceLock.forceReleaseStale(Long.MAX_VALUE)
                    if (released != null && !staleLockReported) { log("LOCK: liberado lock travado de $released (thread encerrada).") ; staleLockReported = true }
                    val holder = MaintenanceLock.holder()
                    if (holder == null) return null
                    if (holder != lastHolder) {
                        log("Aguardando manutencao terminar: $holder")
                        lastHolder = holder
                    }
                    if (System.currentTimeMillis() >= deadline) return holder
                    Thread.sleep(250)
                }
            }
            // Abre sessao PTY de teste esperando o lock e re-tentando o start
            // se uma manutencao comecar bem no instante da abertura.
            var ptyOpenMs = 0L
            fun openProbe(): PtyProbe {
                val holder = waitLockFree()
                if (holder != null) throw Skip(
                    "manutencao em execucao ($holder) nao terminou em 30s; " +
                    "rode o autoteste de novo quando ela acabar")
                val openStarted = System.currentTimeMillis()
                val p = PtyProbe(ctx)
                try {
                val deadline = System.currentTimeMillis() + 75_000
                while (true) {
                    p.start()
                    if (p.running()) break
                    if (p.session.state != "manutencao" ||
                        System.currentTimeMillis() >= deadline) break
                    val h = waitLockFree(
                        (deadline - System.currentTimeMillis()).coerceAtMost(30_000))
                    if (h != null) throw Skip(
                        "manutencao em execucao ($h) bloqueou a abertura da sessao; " +
                        "rode o autoteste de novo quando ela acabar")
                }
                check(p.running()) {
                    "processo PTY nao esta vivo (state=${p.session.state}, " +
                    "lock=${MaintenanceLock.holder() ?: "livre"}) saida: ${p.text().takeLast(300)}"
                }
                ptyOpenMs += System.currentTimeMillis() - openStarted
                check(p.waitPrompt(45_000)) {
                    "prompt nao apareceu (state=${p.session.state}, " +
                    "lock=${MaintenanceLock.holder() ?: "livre"}); saida: ${p.text().takeLast(300)}"
                }
                return p
                } catch (e: Throwable) {
                    // Nao vaza sessao de teste viva nem referencia manual.
                    p.stop(); throw e
                }
            }

            // ---------- 1. Estrutura ----------
            test("estrutura essencial") {
                val d = GuestFs.diagnose(root); check(d.isEmpty()) { d.joinToString("; ") }; "OK"
            }
            test("setup.done + ferramentas essenciais") {
                check(File(ctx.filesDir, "setup.done").isFile) { "sem setup.done" }
                check(GuestFs.essentialToolsValid(root)) { "ferramentas essenciais ausentes" }; "OK"
            }
            test("binarios proot executaveis") {
                val b = File(ctx.filesDir, "bin/proot")
                check(b.canExecute() && b.length() > 0) { "proot nao executavel" }
                "${b.length()} bytes"
            }
            test("espaco livre") {
                val free = android.os.StatFs(ctx.filesDir.path).availableBytes
                check(free > 200_000_000) { "so ${free / 1048576}MB livres" }
                "${free / 1048576}MB livres"
            }
            test("provedor configurado (sem chamar a API)") {
                val pp = ctx.getSharedPreferences("providers", Context.MODE_PRIVATE)
                val id = pp.getString("active_provider", "").orEmpty()
                if (id.isBlank() || ProviderVault(ctx).get(id).isBlank())
                    throw Skip("nenhum provedor ativo com chave (gateway mock cobre o resto)")
                "$id modelo=${pp.getString("$id.model", "")}"
            }

            // ---------- 2. Arquivos ----------
            test("arquivos: criar/editar/renomear/preview/apagar") {
                testDir.mkdirs()
                val f = File(testDir, "teste.txt"); f.writeText("alforge-ok")
                f.appendText("-editado")
                val renamed = File(testDir, "renomeado.txt")
                check(f.renameTo(renamed)) { "renomear falhou" }
                val preview = String(FilesCore.readPreview(renamed), Charsets.UTF_8)
                check(preview == "alforge-ok-editado") { "preview divergiu: $preview" }
                check(FilesCore.hostFile(root, "/root/workspace/.alforge-autoteste/renomeado.txt") != null) {
                    "hostFile recusou caminho legitimo"
                }
                check(renamed.delete()) { "apagar falhou" }; "OK"
            }
            test("arquivos: symlink p/ fora e sensivel recusados") {
                testDir.mkdirs()
                val alvo = File(testDir, "alvo.txt"); alvo.writeText("alvo")
                val link = File(testDir, "link-alvo")
                Files.deleteIfExists(link.toPath())
                Files.createSymbolicLink(link.toPath(), alvo.toPath())
                check(FilesCore.deleteEntry(link) && alvo.isFile) { "apagar link atingiu o alvo" }
                val escape = File(testDir, "escape")
                Files.deleteIfExists(escape.toPath())
                Files.createSymbolicLink(escape.toPath(), File("/etc").toPath())
                check(FilesCore.hostFile(root, "/root/workspace/.alforge-autoteste/escape") == null) {
                    "symlink p/ fora NAO foi recusado"
                }
                check(FilesCore.hostFile(root, "/root/.offtec-signatures.json") == null) {
                    "arquivo sensivel NAO foi recusado"
                }
                Files.deleteIfExists(escape.toPath()); alvo.delete(); "OK"
            }

            // ---------- 3. Loja ----------
            test("loja: catalogo, busca, dependencias e estados") {
                check(ToolStore.catalog.size >= 16) { "catalogo pequeno: ${ToolStore.catalog.size}" }
                check(ToolStore.visible("compilador").any { it.id == "apkbuild" }) { "busca nao achou o Compilador APK" }
                check(ToolStore.dependents("jdk").any { it.id == "apkbuild" }) { "dependencia jdk->apkbuild ausente" }
                val states = ToolStore.catalog.joinToString(", ") {
                    "${it.id}=${if (mgr.toolInstalled(it.id)) "instalado" else "ausente"}"
                }
                states
            }
            fun installPhp(): String {
                    val holder = MaintenanceLock.holder()
                    if (holder != null) throw Skip("PHP ausente; instalacao pulada: lock de manutencao pertence a '$holder'")
                    if (TerminalSession.current?.running() == true || TerminalSession.manualSession?.running() == true)
                        throw Skip("PHP ausente; instalacao pulada porque ha sessoes ativas")
                    try { mgr.installOptional("php") } catch (e: Throwable) {
                        throw IllegalStateException("instalacao PHP falhou (timeout/erro reportado pelo SetupManager): ${e.message}", e)
                    }
                    check(mgr.toolInstalled("php")) { "SetupManager terminou sem validar PHP" }
                    return "PHP instalado pela Loja e validado"
            }
            test("loja: PHP presente ou instalar se ausente") {
                val markerValid = mgr.toolInstalled("php")
                val phpBinaryPresent = GuestFs.exists(root, "/usr/bin/php") || GuestFs.exists(root, "/usr/local/bin/php")
                if (markerValid || phpBinaryPresent) {
                    val beforeManual = TerminalSession.manualSession; val beforeCurrent = TerminalSession.current
                    val p = openProbe()
                    val valid = try { p.command("php --version && echo ALFORGE_PHP_''OK", "ALFORGE_PHP_OK"); true } catch (_: Throwable) { false } finally {
                        p.stop(); TerminalSession.manualSession = beforeManual; TerminalSession.current = beforeCurrent
                    }
                    if (valid) "PHP ja instalado e executavel (instalacao valida preservada)"
                    else if (markerValid) error("PHP marcado como instalado, mas php --version falhou; preservado sem sobrescrever")
                    else installPhp()
                } else installPhp()
            }
            test("loja: lock de manutencao e protecoes") {
                val stale = MaintenanceLock.forceReleaseStale(Long.MAX_VALUE)
                if (stale != null) log("LOCK: liberado lock travado de $stale (thread encerrada).")
                if (MaintenanceLock.holder() != null) throw IllegalStateException("LOCK ocupado por ${MaintenanceLock.holder()} (${MaintenanceLock.holderInfo()?.ageMs ?: 0} ms); nenhum teste da Loja foi pulado em cascata")
                check(MaintenanceLock.tryAcquire("autoteste")) { "nao pegou o lock livre" }
                try {
                    check(!MaintenanceLock.tryAcquire("autoteste-2")) { "segundo dono pegou o lock ocupado" }
                } finally { MaintenanceLock.release("autoteste") }
                check(MaintenanceLock.tryAcquire("autoteste-timeout-owner"))
                try { check(!MaintenanceLock.acquireWait("autoteste-timeout", 150)) { "acquireWait adquiriu lock ainda ocupado" }; check(MaintenanceLock.holder() == "autoteste-timeout-owner") { "acquireWait alterou o dono" } }
                finally { MaintenanceLock.release("autoteste-timeout-owner") }
                val busy = ToolBusy()
                check(busy.tryStart("php", "Instalando") && !busy.tryStart("php", "Instalando")) {
                    "ToolBusy permitiu instalacao dupla"
                }
                busy.finish("php")
                // Ferramenta do nucleo nao pode ser removida pela Loja.
                check(!mgr.removeOptional("utils")) { "removeOptional removeu ferramenta do nucleo" }
                "lock exclusivo, sem instalacao dupla, nucleo protegido (install/remove real nao executado p/ nao baixar/apagar ferramenta sua)"
            }

            // ---------- 4. Copiar/colar + canal ----------
            test("copiar/colar: clipboard do Android") {
                val latch = CountDownLatch(1); var result = ""
                Handler(Looper.getMainLooper()).post {
                    try {
                        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        val previous = cm.primaryClip?.getItemAt(0)?.coerceToText(ctx)?.toString()
                        val marker = "ALFORGE_CLIP_${System.currentTimeMillis()}"
                        cm.setPrimaryClip(ClipData.newPlainText("alforge", marker))
                        val read = cm.primaryClip?.getItemAt(0)?.coerceToText(ctx)?.toString()
                        check(read == marker) { "clipboard leu '$read'" }
                        if (previous != null) cm.setPrimaryClip(ClipData.newPlainText("alforge", previous))
                        result = "escreveu/leu/restaurou o clipboard"
                    } catch (e: Throwable) { result = "ERRO ${e.javaClass.simpleName}: ${e.message}" }
                    latch.countDown()
                }
                check(latch.await(10, TimeUnit.SECONDS)) { "clipboard nao respondeu" }
                check(!result.startsWith("ERRO")) { result }; result
            }
            test("canal host<->terminal Base64 + decoder UTF-8") {
                val probe = PtyProbe(ctx)
                probe.session.emitText("ALFORGE_CANAL_OK")
                check(probe.waitFor("ALFORGE_CANAL_OK", 5_000)) { "emitText nao chegou decodificado" }
                val dec = Utf8StreamDecoder()
                val invalid = dec.decode(byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + "OK".toByteArray(), 4)
                check(invalid.endsWith("OK")) { "byte invalido travou o decoder: $invalid" }
                val dec2 = Utf8StreamDecoder()
                val euro = "€".toByteArray(Charsets.UTF_8)
                val part1 = dec2.decode(euro.copyOfRange(0, 1), 1)
                val part2 = dec2.decode(euro.copyOfRange(1, 3), 2)
                check(part1.isEmpty() && part2 == "€") { "multibyte partido quebrou: '$part1' '$part2'" }
                "Base64 integro, invalido vira substituicao, multibyte partido completa"
            }

            // ---------- 5. Terminal Manual via PTY ----------
            val prevManual = TerminalSession.manualSession
            val prevCurrent = TerminalSession.current
            var probeA: PtyProbe? = null
            var probeB: PtyProbe? = null
            var sessionFailReason: String? = null
            // Dependente de sessao que nao abriu = SKIP imediato com motivo,
            // nunca timeout em cascata (falha da 2.9.1 no A07).
            fun readyA(): PtyProbe = probeA ?: throw Skip(
                "sessao de terminal nao abriu (${sessionFailReason ?: "sem motivo"}); dependente pulado")
            try {
                test("terminal manual: abrir sessao PTY e prompt") {
                    try {
                        val p = openProbe(); probeA = p
                    } catch (e: Throwable) {
                        sessionFailReason = e.message
                        throw e
                    }
                    "zsh/bash respondeu no PTY real"
                }
                test("terminal: echo, ls, python, git, node, claude --version") {
                    val p = readyA()
                    p.command("echo ALFORGE_ECHO_\$((6*7))", "ALFORGE_ECHO_42")
                    p.command("ls /root/workspace >/dev/null && echo ALFORGE_LS_''OK", "ALFORGE_LS_OK")
                    p.command("python3 -c \"print('ALFORGE_PY_'+str(2+3))\"", "ALFORGE_PY_5")
                    p.command("git --version && echo ALFORGE_GIT_''OK", "ALFORGE_GIT_OK")
                    p.command("node --version && echo ALFORGE_NODE_''OK", "ALFORGE_NODE_OK")
                    p.command("claude --version && echo ALFORGE_CLAUDE_''OK", "ALFORGE_CLAUDE_OK", 60_000)
                    "comandos reais executaram e responderam"
                }
                test("Linux/proot: uname e arquivo via terminal") {
                    val p = readyA()
                    p.command("uname -a | grep -q Linux && echo ALFORGE_UNAME_''OK", "ALFORGE_UNAME_OK")
                    val ts = System.currentTimeMillis(); val marker = "ALFORGE_PROOT_$ts"
                    p.command("mkdir -p /root/workspace/.alforge-autoteste && printf 'ALFORGE_PROOT_''$ts' > /root/workspace/.alforge-autoteste/proot.txt && cat /root/workspace/.alforge-autoteste/proot.txt", marker)
                    "uname -a e leitura/escrita proot confirmados"
                }
                test("Claude: binario nativo valido") {
                    check(GuestFs.claudeNativeValid(root)) { "binario nativo Claude ausente/invalido" }
                    "GuestFs.claudeNativeValid OK"
                }
                test("Codex: instalacao, versao e login") {
                    if (!mgr.codexInstalled()) throw Skip("Codex nao instalado; instale pela pilula Codex")
                    val p = readyA(); p.command("codex --version && echo ALFORGE_CODEX_''OK", "ALFORGE_CODEX_OK")
                    val auth = File(root, "root/.codex/auth.json")
                    if (!auth.isFile || auth.length() <= 0) throw Skip("Codex instalado, mas sem login (/root/.codex/auth.json ausente/vazio)")
                    "Codex presente e auth.json existe (${auth.length()} bytes; conteudo nao lido)"
                }

                test("Manual: pwd, ls, echo, pasta, arquivo e cat") {
                    val p = readyA()
                    p.command("pwd && echo ALFORGE_PWD_''FIM", "ALFORGE_PWD_FIM")
                    p.command("ls /root/workspace >/dev/null && echo ALFORGE_MANUAL_LS_''OK", "ALFORGE_MANUAL_LS_OK")
                    p.command("mkdir -p /root/workspace/.alforge-autoteste/manual && printf 'ALFORGE_MANUAL_''ARQUIVO' > /root/workspace/.alforge-autoteste/manual/a.txt && cat /root/workspace/.alforge-autoteste/manual/a.txt", "ALFORGE_MANUAL_ARQUIVO")
                    "Manual executou comandos reais e leu o arquivo criado"
                }
                test("Debian: os-release, uname, df, free e ps") {
                    val p = readyA()
                    p.command("grep -q Debian /etc/os-release && echo ALFORGE_DEBIAN_''OK", "ALFORGE_DEBIAN_OK")
                    p.command("uname -a | grep -q Linux && echo ALFORGE_UNAME_''OK", "ALFORGE_UNAME_OK")
                    p.command("df -h /root >/dev/null && echo ALFORGE_DF_''OK", "ALFORGE_DF_OK")
                    p.command("free -m >/dev/null && echo ALFORGE_FREE_''OK", "ALFORGE_FREE_OK")
                    p.command("(ps aux >/dev/null 2>&1 || ps >/dev/null) && echo ALFORGE_PS_''OK", "ALFORGE_PS_OK")
                    "Debian identificado; disco, memoria e processos respondem"
                }
                test("permissoes: workspace gravavel") {
                    val p = readyA()
                    p.command("test -w /root/workspace && touch /root/workspace/.alforge-autoteste/permissao.ok && echo ALFORGE_PERM_''OK", "ALFORGE_PERM_OK")
                    "workspace aceita escrita"
                }
                test("zsh: shell e prompt") {
                    val p = readyA()
                    p.command("echo ALFORGE_SHELL_''OK=\$0", "ALFORGE_SHELL_OK=")
                    "shell respondeu (zsh ou bash de reserva)"
                }
                // Ferramentas instaladas: um PASS/FAIL visivel por ferramenta.
                for ((toolId, label, cmd, marker) in listOf(
                    listOf("python", "Python", "python3 --version", "Python 3"),
                    listOf("node", "Node", "node --version", "v26."),
                    listOf("git", "Git", "git --version", "git version"),
                    listOf("php", "PHP", "php --version", "PHP "),
                    listOf("ruby", "Ruby", "ruby --version", "ruby "),
                    listOf("go", "Go", "go version", "go version"),
                    listOf("gcc", "GCC", "gcc --version | head -1", "gcc"),
                    listOf("jdk", "JDK", "java -version 2>&1 | head -1", "openjdk"),
                    listOf("gradle", "Gradle", "gradle --version 2>&1 | head -5", "Gradle"),
                    listOf("apktool", "apktool", "apktool --version", ""),
                    listOf("micro", "micro", "micro --version", "Version:"),
                    listOf("neofetch", "neofetch", "neofetch --version", "Neofetch"),
                    listOf("utils", "Utilidades", "jq --version && make --version | head -1", "jq-")
                )) {
                    test("ferramenta $label --version") {
                        if (!mgr.toolInstalled(toolId)) throw Skip("$label nao instalada na Loja")
                        val p = readyA()
                        p.command("$cmd && echo ALFORGE_TOOL_''OK", "ALFORGE_TOOL_OK", 60_000)
                        "$label executou"
                    }
                }
                test("rede: DNS e HTTPS rapido") {
                    val p = readyA()
                    p.command("curl -sI --max-time 15 https://example.com | head -1", "HTTP", 30_000)
                    "rede respondeu HTTPS"
                }
                test("terminal: prompt input() do python aparece e responde") {
                    val p = readyA()
                    p.write("python3 -c \"x=input('ALFORGE_''NOME: ');print('ALFORGE_''OLA_'+x)\"\r")
                    check(p.waitFor("ALFORGE_NOME:", 20_000)) { "prompt sem \\n nao apareceu na tela" }
                    p.write("marcos\r")
                    check(p.waitFor("ALFORGE_OLA_marcos", 20_000)) { "resposta do input nao voltou" }
                    "prompt imediato + leitura OK"
                }
                test("terminal: neofetch e micro (versoes)") {
                    val p = readyA()
                    p.command("neofetch --version && echo ALFORGE_NEO_''FIM", "ALFORGE_NEO_FIM")
                    check(p.text().contains("Neofetch")) { "neofetch nao imprimiu versao" }
                    p.command("micro --version && echo ALFORGE_MICRO_''FIM", "ALFORGE_MICRO_FIM")
                    check(p.text().contains("Version:")) { "micro nao imprimiu versao" }
                    "neofetch + micro executam"
                }
                test("terminal: resize chega no PTY (stty size)") {
                    val p = readyA()
                    p.session.resize(30, 100); Thread.sleep(300)
                    p.command("stty size | grep -q '^30 100' && echo ALFORGE_STTY_''OK", "ALFORGE_STTY_OK")
                    "30 linhas x 100 colunas"
                }
                test("terminal: Ctrl+C interrompe processo longo") {
                    val p = readyA()
                    p.write("sleep 30; echo ALFORGE_NAO_DEVE_APARECER\r")
                    Thread.sleep(1_500)
                    p.write("\u0003")
                    Thread.sleep(500)
                    p.command("echo ALFORGE_CTRLC_''OK", "ALFORGE_CTRLC_OK", 20_000)
                    check(!p.text().contains("ALFORGE_NAO_DEVE_APARECER\n") &&
                        !p.text().contains("ALFORGE_NAO_DEVE_APARECER\r")) {
                        "sleep nao foi interrompido"
                    }
                    "sleep morto, shell vivo"
                }
                test("estresse: seq 1 20000 sem travar + UTF-8 invalido") {
                    val p = readyA()
                    val t0 = System.currentTimeMillis()
                    p.command("seq 1 20000 && echo ALFORGE_SEQ_''FIM", "ALFORGE_SEQ_FIM", 90_000)
                    check(p.text().contains("\n20000") || p.text().contains("\r20000")) { "seq nao chegou ao fim" }
                    p.command("printf '\\377\\376ALFORGE_UTF8_''OK\\n'", "ALFORGE_UTF8_OK")
                    p.command("echo ALFORGE_POS_''ESTRESSE", "ALFORGE_POS_ESTRESSE")
                    "20000 linhas em ${System.currentTimeMillis() - t0}ms, shell responsivo depois"
                }
                test("terminal: duas sessoes simultaneas independentes") {
                    val a = readyA()
                    val b = openProbe(); probeB = b
                    b.command("echo ALFORGE_SESSAO_''B", "ALFORGE_SESSAO_B")
                    a.command("echo ALFORGE_SESSAO_''A2", "ALFORGE_SESSAO_A2")
                    check(a.running() && b.running()) { "uma das sessoes morreu" }
                    "A e B vivas ao mesmo tempo"
                }
                test("terminal: fechar e reabrir sessao") {
                    val b = probeB ?: throw Skip("sem sessao B")
                    b.stop(); Thread.sleep(800)
                    check(!b.running()) { "sessao B continuou viva apos stop" }
                    val c = openProbe(); probeB = c
                    c.command("echo ALFORGE_''REABRIU", "ALFORGE_REABRIU")
                    "stop mata, nova sessao nasce limpa"
                }
                test("estresse: troca rapida de callbacks/resize (simula abas)") {
                    val a = readyA()
                    repeat(10) { i ->
                        a.session.resize(24 + (i % 3), 80 + i)
                        a.session.setOutput { }
                        Thread.sleep(60)
                    }
                    // Restaura o canal do probe e confirma que a sessao responde.
                    val latch = CountDownLatch(1)
                    a.session.setOutput { b64 ->
                        val t = runCatching { String(Base64.decode(b64, Base64.DEFAULT), Charsets.UTF_8) }.getOrDefault("")
                        if (t.contains("ALFORGE_TROCA_OK")) latch.countDown()
                    }
                    a.write("echo ALFORGE_TROCA_''OK\r")
                    check(latch.await(20, TimeUnit.SECONDS)) { "sessao nao respondeu apos trocas rapidas" }
                    a.restoreOutput()
                    "10 trocas sem travar (toque real na aba = roteiro manual)"
                }
            test("ponte: executaveis, ajuda e criacao segura de .req") {
                val p = readyA()
                p.command("test -x /usr/local/bin/alforge-agent && test -x /usr/local/bin/alforge-manual && test -x /usr/local/bin/alforge-export && echo ALFORGE_BRIDGES_''OK", "ALFORGE_BRIDGES_OK")
                p.command("alforge-agent 2>&1 | head -1", "Uso:")
                p.command("alforge-manual 2>&1 | head -1", "Uso:")
                p.command("alforge-export 2>&1 | head -1", "Uso:")
                val bridgeDir = File(root, "root/.alforge-bridge"); bridgeDir.mkdirs()
                val testFile = File(testDir, "ponte-teste.txt"); testFile.parentFile?.mkdirs(); testFile.writeText("ALFORGE_BRIDGE_TEST")
                suppressBridgeDialogs = true
                try {
                    p.command("alforge-export /root/workspace/.alforge-autoteste/ponte-teste.txt", "O app vai perguntar")
                    val exportReq = bridgeDir.listFiles()?.firstOrNull { it.name.startsWith("export-") && it.name.endsWith(".req") }
                    check(exportReq != null && exportReq.readText().trim() == "/root/workspace/.alforge-autoteste/ponte-teste.txt") { "alforge-export nao criou .req valido" }
                    exportReq.delete()
                    p.command("alforge-manual 'echo ALFORGE_TESTE'", "enviado para confirmacao")
                    val manualReq = bridgeDir.listFiles()?.firstOrNull { it.name.startsWith("manual-") && it.name.endsWith(".req") }
                    check(manualReq != null && manualReq.readText().trim() == "echo ALFORGE_TESTE") { "alforge-manual nao criou .req valido" }
                    manualReq.delete()
                } finally {
                    bridgeDir.listFiles()?.filter { it.name.endsWith(".req") && runCatching { it.readText().trim() }.getOrDefault("") in setOf("/root/workspace/.alforge-autoteste/ponte-teste.txt", "echo ALFORGE_TESTE") }?.forEach { it.delete() }
                    suppressBridgeDialogs = false
                }
                "3 binarios executaveis; ajuda OK; export/manual criaram .req valido removido sem executar acao"
            }
            } finally {
                probeA?.stop(); probeB?.stop()
                // Devolve as referencias das sessoes do usuario como estavam.
                TerminalSession.manualSession = prevManual
                TerminalSession.current = prevCurrent
            }

            // ---------- 6. Gateway + agente (mock, sem cota) ----------
            test("gateway: handshake HMAC, models, count_tokens, mensagem mock") {
                val holder = waitLockFree()
                if (holder != null) throw Skip("manutencao em execucao ($holder) nao terminou em 30s")
                gatewayMockTest(ctx, root, testDir)
            }

            // ---------- 6b. IA DE VERDADE (prompts curtos, cota minima) ----------
            var iaAgent: PtyProbe? = null
            var iaManual: PtyProbe? = null
            val iaPrevManual = TerminalSession.manualSession
            val iaPrevCurrent = TerminalSession.current
            fun ensureIa(): PtyProbe {
                iaManual?.let { if (it.running()) return it }
                val pp = ctx.getSharedPreferences("providers", Context.MODE_PRIVATE)
                val id = pp.getString("active_provider", "").orEmpty()
                if (id.isBlank() || ProviderVault(ctx).get(id).isBlank())
                    throw Skip("sem provedor/chave configurado em Chaves de API")
                val holder = waitLockFree()
                if (holder != null) throw Skip("manutencao em execucao ($holder)")
                val envFile = File(root, "root/.alforge/gateway.env")
                if (iaPrevCurrent?.running() == true && envFile.isFile && ctx.getSharedPreferences("app", Context.MODE_PRIVATE).getString("agent_kind", "claude") == "claude") {
                    log("[IA] reusando sessao do agente ja aberta (gateway ativo)")
                    val manual = openProbe(); iaManual = manual
                    return manual
                }
                // Sessao do agente sobe o gateway e grava gateway.env p/ ponte.
                val agent = PtyProbe(ctx, manual = false); iaAgent = agent
                agent.start()
                val deadline = System.currentTimeMillis() + 90_000
                while (System.currentTimeMillis() < deadline && !envFile.isFile) {
                    if (agent.session.state == "encerrada" && !agent.running())
                        error("sessao do agente encerrou antes do gateway: ${agent.text().takeLast(300)}")
                    Thread.sleep(500)
                }
                check(envFile.isFile) { "gateway.env nao apareceu em 90s; saida agente: ${agent.text().takeLast(300)}" }
                val manual = openProbe(); iaManual = manual
                return manual
            }
            fun iaCommand(cmd: String, marker: String, timeoutMs: Long = 300_000): String {
                val p = ensureIa()
                val before = p.text().length
                p.command(cmd, marker, timeoutMs)
                val trecho = p.text().drop(before).lines()
                    .filter { it.contains(marker) }.takeLast(2)
                    .joinToString(" | ") { it.trim().take(160) }
                log("[IA] resposta: $trecho")
                return trecho
            }
            try {
                test("IA REAL Claude responde prompt curto") {
                    iaCommand("alforge-agent claude 'responda somente: OK-CLAUDE''-REAL'", "OK-CLAUDE-REAL")
                    "Claude respondeu de verdade pela API configurada"
                }
                test("IA REAL Codex responde prompt curto") {
                    if (!mgr.codexInstalled()) throw Skip("Codex nao instalado")
                    val auth = File(root, "root/.codex/auth.json")
                    if (!auth.isFile || auth.length() <= 0) throw Skip("Codex sem login")
                    iaCommand("alforge-agent codex 'responda somente: OK-CODEX''-REAL'", "OK-CODEX-REAL")
                    "Codex respondeu de verdade pela conta conectada"
                }
                test("IA REAL Claude cria site index.html") {
                    iaCommand(
                        "alforge-agent claude 'Crie o arquivo .alforge-autoteste/site/index.html com titulo ALFORGE-TESTE-SITE e um botao escrito Testar. Depois responda somente: SITE-''CRIADO'",
                        "SITE-CRIADO")
                    val site = File(testDir, "site/index.html")
                    check(site.isFile && site.length() > 0) { "index.html nao foi criado pelo agente" }
                    val html = site.readText()
                    check(html.contains("ALFORGE-TESTE-SITE")) { "site sem o titulo pedido: ${html.take(200)}" }
                    "site criado pelo Claude (${site.length()} bytes) com titulo conferido"
                }
                test("PONTE Claude chama Codex (IAs juntas)") {
                    if (!mgr.codexInstalled()) throw Skip("Codex nao instalado")
                    val auth = File(root, "root/.codex/auth.json")
                    if (!auth.isFile || auth.length() <= 0) throw Skip("Codex sem login")
                    iaCommand(
                        "alforge-agent claude \"Execute no terminal o comando alforge-agent codex com o prompt responda somente OK-PONTE-\"''\"CC e mostre a resposta dele\"",
                        "OK-PONTE-CC", 420_000)
                    "Claude chamou o Codex pela ponte e a resposta voltou"
                }
                test("PONTE Codex chama Claude (IAs juntas)") {
                    if (!mgr.codexInstalled()) throw Skip("Codex nao instalado")
                    val auth = File(root, "root/.codex/auth.json")
                    if (!auth.isFile || auth.length() <= 0) throw Skip("Codex sem login")
                    iaCommand(
                        "alforge-agent codex \"Execute no terminal o comando alforge-agent claude com o prompt responda somente OK-PONTE-\"''\"CX e mostre a resposta dele\"",
                        "OK-PONTE-CX", 420_000)
                    "Codex chamou o Claude pela ponte e a resposta voltou"
                }
            } finally {
                iaManual?.stop(); iaAgent?.stop()
                TerminalSession.manualSession = iaPrevManual
                TerminalSession.current = iaPrevCurrent
            }

            // ---------- 7. Compilador APK ----------
            test("compilador APK: compilar template e inspecionar") {
                if (!mgr.toolInstalled("jdk") || !mgr.toolInstalled("apkbuild"))
                    throw Skip("instale na Loja: JDK 21 + Compilador APK (73 MB) e rode de novo")
                val busyHolder = waitLockFree()
                if (busyHolder != null || !MaintenanceLock.tryAcquire("autoteste-compilar"))
                    throw Skip("manutencao em execucao (${busyHolder ?: MaintenanceLock.holder()}) nao terminou em 30s")
                try {
                    mgr.writeApkBuildAssetsLocked()
                    val template = File(root, "usr/local/share/alforge/template")
                    check(template.isDirectory) { "template ausente" }
                    val project = File(testDir, "meu-app")
                    if (project.exists()) FilesCore.deleteEntry(project)
                    copyTree(template, project)
                    val bin = ProotRuntime.unpack(ctx)
                    val pb = ProcessBuilder(
                        *ProotRuntime.argv(ctx, bin, root, "/root/workspace/.alforge-autoteste/meu-app",
                            "alforge-build '/root/workspace/.alforge-autoteste/meu-app'")
                    ).directory(ctx.filesDir).redirectErrorStream(true)
                    pb.environment().putAll(ProotRuntime.env(ctx, bin).associate {
                        it.substringBefore("=") to it.substringAfter("=")
                    })
                    val proc = pb.start()
                    val out = StringBuilder()
                    val reader = Thread {
                        runCatching { proc.inputStream.bufferedReader().useLines { ls -> ls.forEach { line -> synchronized(out) { out.append(line).append('\n') }; log("[BUILD] ${line.take(240)}") } } }
                    }.apply { isDaemon = true; start() }
                    if (!proc.waitFor(360, TimeUnit.SECONDS)) {
                        proc.destroyForcibly(); error("timeout: compilacao excedeu 360s")
                    }
                    reader.join(5_000)
                    check(proc.exitValue() == 0) { "alforge-build exit ${proc.exitValue()}: ${out.takeLast(400)}" }
                    val apk = File(project, "build/meu-app.apk")
                    check(apk.isFile && apk.length() > 0) { "APK nao gerado em build/meu-app.apk" }
                    val flags = android.content.pm.PackageManager.GET_PERMISSIONS or
                        if (android.os.Build.VERSION.SDK_INT >= 28)
                            android.content.pm.PackageManager.GET_SIGNING_CERTIFICATES
                        else @Suppress("DEPRECATION") android.content.pm.PackageManager.GET_SIGNATURES
                    val info = ctx.packageManager.getPackageArchiveInfo(apk.absolutePath, flags)
                        ?: error("Android nao reconheceu o APK gerado")
                    check(info.packageName == "com.exemplo.meuapp") { "pacote inesperado: ${info.packageName}" }
                    val cert = runCatching {
                        val sigs = if (android.os.Build.VERSION.SDK_INT >= 28)
                            info.signingInfo?.apkContentsSigners
                        else @Suppress("DEPRECATION") info.signatures
                        sigs?.firstOrNull()
                    }.getOrNull()
                    check(cert != null) { "APK sem certificado de assinatura" }
                    val export = exportApk(ctx, apk)
                    "APK ${apk.length()} bytes, pacote ${info.packageName}, assinado; $export"
                } finally { MaintenanceLock.release("autoteste-compilar") }
            }

            // ---------- Resumo ----------
            test("fluidez e memoria do app") {
                val mem = android.os.Debug.MemoryInfo(); android.os.Debug.getMemoryInfo(mem)
                "abertura PTY media ${if (ptyOpenMs > 0) ptyOpenMs / (if (probeB != null) 3 else 2) else 0}ms acumulada ${ptyOpenMs}ms; PSS app ${mem.totalPss}KB; RAM livre ${freeRamMb()}MB (inicio ${mi0.availMem / 1048576}MB)"
            }
            suppressBridgeDialogs = false
            // Limpeza da pasta de teste (relatorio fica fora dela).
            runCatching { if (testDir.exists()) FilesCore.deleteEntry(testDir) }
            log("Obs: teclado visual, selecao com o dedo, troca de aba tocando na tela e download na Loja durante uso sao do roteiro manual de 5 min; todo o resto acima rodou de verdade no aparelho.")
            val pass = lines.count { it.startsWith("[PASS]") }
            val fail = lines.count { it.startsWith("[FAIL]") }
            val skip = lines.count { it.startsWith("[SKIP]") }
            log("RESUMO: $pass PASS, $fail FAIL, $skip SKIP")
            val report = lines.joinToString("\n")
            val out = File(ctx.cacheDir, "alforge-autoteste.txt"); out.writeText(report)
            // Copia visivel em Arquivos p/ ele mandar o arquivo.
            runCatching {
                File(root, "root/workspace/alforge-autoteste-relatorio.txt").writeText(report)
            }
            running.set(false)
            done(out, report)
        } finally { running.set(false); suppressBridgeDialogs = false } }.apply { isDaemon = true; name = "alforge-selftest"; start() }
    }

    private fun exportApk(ctx: Context, apk: File): String {
        if (android.os.Build.VERSION.SDK_INT < 29) throw Skip("Android API <29: exportacao MediaStore/Downloads indisponivel")
        val resolver = ctx.contentResolver
        val values = android.content.ContentValues().apply {
            put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, "ALFORGE-TESTE.apk")
            put(android.provider.MediaStore.MediaColumns.MIME_TYPE, "application/vnd.android.package-archive")
            put(android.provider.MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val collection = android.provider.MediaStore.Downloads.getContentUri(android.provider.MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val uri = resolver.insert(collection, values) ?: error("timeout/erro export: MediaStore nao criou Downloads/ALFORGE-TESTE.apk")
        try {
            val output = resolver.openOutputStream(uri, "w") ?: error("MediaStore nao abriu destino de exportacao")
            val copier = java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "alforge-apk-export").apply { isDaemon = true } }
            try {
                val future = copier.submit<Long> { output.use { out -> apk.inputStream().use { input -> input.copyTo(out) } } }
                try { future.get(60, TimeUnit.SECONDS) }
                catch (_: java.util.concurrent.TimeoutException) { future.cancel(true); runCatching { output.close() }; error("timeout export MediaStore: excedeu 60s") }
            } finally { copier.shutdownNow() }
            values.clear(); values.put(android.provider.MediaStore.MediaColumns.IS_PENDING, 0)
            check(resolver.update(uri, values, null, null) == 1) { "nao foi possivel publicar APK em Downloads" }
            val projection = arrayOf(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, android.provider.MediaStore.MediaColumns.SIZE)
            resolver.query(uri, projection, null, null, null).use { c ->
                check(c != null && c.moveToFirst()) { "APK exportado nao apareceu em MediaStore/Downloads" }
                val size = c.getLong(c.getColumnIndexOrThrow(android.provider.MediaStore.MediaColumns.SIZE))
                check(size == apk.length() && size > 0) { "tamanho exportado diverge: $size/${apk.length()}" }
                check(resolver.delete(uri, null, null) == 1) { "nao foi possivel apagar ALFORGE-TESTE.apk de Downloads apos conferir" }
                return "Downloads/ALFORGE-TESTE.apk confirmado (${size} bytes) e apagado apos conferir"
            }
        } catch (e: Throwable) { runCatching { resolver.delete(uri, null, null) }; throw e }
    }

    private fun copyTree(src: File, dst: File) {
        if (Files.isSymbolicLink(src.toPath())) return
        if (src.isDirectory) {
            dst.mkdirs()
            src.listFiles()?.forEach { copyTree(it, File(dst, it.name)) }
        } else {
            dst.parentFile?.mkdirs()
            src.inputStream().use { i -> dst.outputStream().use { o -> i.copyTo(o) } }
        }
    }

    /** Gateway real (node+proot) contra provedor mock local: zero cota. */
    private fun gatewayMockTest(ctx: Context, root: File, testDir: File): String {
        testDir.mkdirs()
        // Mock OpenAI-compativel em 127.0.0.1 (provedor custom pode loopback;
        // oficial nunca — regra da auditoria mantida).
        val server = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
        val mockHits = java.util.concurrent.atomic.AtomicInteger(0)
        val mockThread = Thread {
            while (!server.isClosed) {
                val sock = runCatching { server.accept() }.getOrNull() ?: break
                Thread {
                    runCatching {
                        sock.soTimeout = 10_000
                        val input = sock.getInputStream().buffered()
                        val header = StringBuilder()
                        var prev = 0; var cur: Int
                        // Le ate \r\n\r\n
                        var state = 0
                        while (true) {
                            cur = input.read(); if (cur < 0) break
                            header.append(cur.toChar())
                            state = when {
                                state == 0 && cur == '\r'.code -> 1
                                state == 1 && cur == '\n'.code -> 2
                                state == 2 && cur == '\r'.code -> 3
                                state == 3 && cur == '\n'.code -> 4
                                else -> 0
                            }
                            if (state == 4) break
                            prev = cur
                        }
                        val len = Regex("(?i)content-length:\\s*(\\d+)").find(header.toString())
                            ?.groupValues?.get(1)?.toIntOrNull() ?: 0
                        var read = 0; val buf = ByteArray(8192)
                        while (read < len) {
                            val n = input.read(buf, 0, minOf(buf.size, len - read))
                            if (n < 0) break; read += n
                        }
                        mockHits.incrementAndGet()
                        val body = """{"id":"chatcmpl-autoteste","object":"chat.completion","model":"mock","choices":[{"index":0,"message":{"role":"assistant","content":"ALFORGE_MOCK_OK"},"finish_reason":"stop"}],"usage":{"prompt_tokens":10,"completion_tokens":3}}"""
                        val resp = "HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: ${body.toByteArray().size}\r\nConnection: close\r\n\r\n$body"
                        sock.getOutputStream().write(resp.toByteArray()); sock.getOutputStream().flush()
                    }
                    runCatching { sock.close() }
                }.apply { isDaemon = true; start() }
            }
        }.apply { isDaemon = true; name = "alforge-mock"; start() }

        var gateway: Process? = null
        try {
            ProotRuntime.installGateway(ctx, root)
            val bin = ProotRuntime.unpack(ctx)
            val token = ByteArray(32).also { java.security.SecureRandom().nextBytes(it) }
                .joinToString("") { "%02x".format(it) }
            val nonce = ByteArray(24).also { java.security.SecureRandom().nextBytes(it) }
                .joinToString("") { "%02x".format(it) }
            val config = org.json.JSONObject()
                .put("key", "chave-falsa-autoteste").put("token", token).put("nonce", nonce)
                .put("model", "mock-modelo").put("type", "openai").put("provider", "custom")
                .put("base", "http://127.0.0.1:${server.localPort}/v1")
                .put("port", 0)
                .put("signatureFile", "/root/workspace/.alforge-autoteste/signatures.json")
            val pb = ProcessBuilder(
                *ProotRuntime.argvDirect(ctx, bin, root, "/root/workspace", false,
                    "/usr/local/bin/node", "/usr/local/lib/offtec-gateway/gateway.js")
            ).directory(ctx.filesDir)
            val env = pb.environment(); env.clear()
            for (e in ProotRuntime.env(ctx, bin)) env[e.substringBefore("=")] = e.substringAfter("=")
            env["OFFTEC_GATEWAY_STDIN"] = "1"
            val proc = pb.start(); gateway = proc
            Thread { runCatching { proc.errorStream.bufferedReader().useLines { } } }
                .apply { isDaemon = true; start() }
            proc.outputStream.write((config.toString() + "\n").toByteArray(Charsets.UTF_8))
            proc.outputStream.flush()
            val queue = LinkedBlockingQueue<String>()
            Thread {
                runCatching { queue.offer(proc.inputStream.bufferedReader().readLine() ?: "") }
                    .onFailure { queue.offer("") }
            }.apply { isDaemon = true; start() }
            val line = queue.poll(30, TimeUnit.SECONDS)
                ?: error("gateway nao respondeu ao handshake em 30s")
            check(line.isNotBlank()) { "gateway encerrou antes do handshake" }
            val hs = org.json.JSONObject(line)
            val port = hs.optInt("port", 0)
            val mac = javax.crypto.Mac.getInstance("HmacSHA256")
            mac.init(javax.crypto.spec.SecretKeySpec(token.toByteArray(Charsets.UTF_8), "HmacSHA256"))
            val expected = mac.doFinal(nonce.toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it) }
            check(hs.optInt("alforgeGateway", 0) == 1 && port in 1..65535 &&
                java.security.MessageDigest.isEqual(
                    hs.optString("proof", "").toByteArray(Charsets.UTF_8),
                    expected.toByteArray(Charsets.UTF_8))) { "handshake HMAC invalido" }
            Thread { runCatching { proc.inputStream.bufferedReader().useLines { } } }
                .apply { isDaemon = true; start() }

            fun http(method: String, path: String, body: String?, auth: String): Pair<Int, String> {
                val conn = URL("http://127.0.0.1:$port$path").openConnection() as HttpURLConnection
                try {
                    conn.connectTimeout = 10_000; conn.readTimeout = 60_000
                    conn.requestMethod = method
                    conn.setRequestProperty("Authorization", "Bearer $auth")
                    if (body != null) {
                        conn.doOutput = true
                        conn.setRequestProperty("Content-Type", "application/json")
                        conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                    }
                    val code = conn.responseCode
                    val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                    val text = stream?.bufferedReader()?.readText().orEmpty()
                    return code to text
                } finally { conn.disconnect() }
            }

            val (modelsCode, modelsBody) = http("GET", "/v1/models", null, token)
            check(modelsCode == 200 && modelsBody.contains("mock-modelo")) {
                "/v1/models -> $modelsCode $modelsBody"
            }
            val (badCode, _) = http("GET", "/v1/models", null, "token-errado")
            check(badCode == 401) { "token errado devia dar 401, deu $badCode" }
            val countBody = """{"model":"mock-modelo","messages":[{"role":"user","content":"oi"}]}"""
            val (countCode, countResp) = http("POST", "/v1/messages/count_tokens", countBody, token)
            check(countCode == 200 && countResp.contains("input_tokens")) {
                "count_tokens -> $countCode $countResp"
            }
            val t0 = System.currentTimeMillis()
            val msgBody = """{"model":"mock-modelo","max_tokens":64,"messages":[{"role":"user","content":"diga ok"}]}"""
            val (msgCode, msgResp) = http("POST", "/v1/messages", msgBody, token)
            val latency = System.currentTimeMillis() - t0
            check(msgCode == 200 && msgResp.contains("ALFORGE_MOCK_OK")) {
                "/v1/messages mock -> $msgCode ${msgResp.take(300)}"
            }
            check(mockHits.get() >= 1) { "mock nao foi chamado" }
            return "handshake HMAC OK, models/count_tokens OK, 401 p/ token errado, mensagem mock em ${latency}ms (zero cota)"
        } finally {
            runCatching { gateway?.outputStream?.close() }
            runCatching { gateway?.destroy() }
            runCatching { server.close() }
        }
    }

    fun share(ctx: Context, report: String) {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"; putExtra(Intent.EXTRA_TEXT, report)
            putExtra(Intent.EXTRA_SUBJECT, "ALFORGE autoteste completo")
        }
        ctx.startActivity(Intent.createChooser(intent, "Enviar relatorio de teste"))
    }
}

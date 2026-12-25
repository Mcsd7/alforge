package com.offtec.claudeterminal

import android.content.Context
import com.offtec.claudeterminal.core.ConfinedFs
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** One environment and executable unpack path shared by setup, terminal and settings. */
object ProotRuntime {
    // --link2symlink keeps absolute links rooted under -R; -R supplies PRoot's
    // standard /dev, /proc and /sys binds. PROOT_TMP_DIR is app-private in env().
    private val names=arrayOf("proot","loader","libtalloc.so.2","libandroid-shmem.so")
    fun installGateway(context:Context,root:File) {
        // Escrita confinada (C3): symlink plantado em usr/local/lib nao pode
        // redirecionar o gateway.js p/ fora do rootfs.
        val bytes=context.assets.open("gateway/gateway.js").use{it.readBytes()}
        check(bytes.isNotEmpty()&&ConfinedFs.writeAtomic(root,"/usr/local/lib/offtec-gateway/gateway.js",bytes)){"Nao foi possivel instalar o gateway"}
        check(ConfinedFs.writeTextAtomic(root,"/usr/local/lib/offtec-gateway/VERSION","2.9.0\n"))
    }
    private fun sha256(bytes:ByteArray):String=
        java.security.MessageDigest.getInstance("SHA-256").digest(bytes).joinToString(""){"%02x".format(it)}
    private fun sha256(file:File):String?{
        if(!file.isFile||Files.isSymbolicLink(file.toPath()))return null
        val md=java.security.MessageDigest.getInstance("SHA-256")
        return runCatching{file.inputStream().use{val b=ByteArray(65536);while(true){val r=it.read(b);if(r<0)break;md.update(b,0,r)}};md.digest().joinToString(""){"%02x".format(it)}}.getOrNull()
    }
    /**
     * C4: hasheia os binarios REAIS em files/bin contra os assets a cada
     * abertura. Carimbo sozinho nao prova nada: binario trocado (escape do
     * guest) diverge do hash e e reextraido atomicamente antes de executar.
     * bin/ fica owner-only.
     */
    @Synchronized fun unpack(context:Context):File {
        val dir=File(context.filesDir,"bin")
        if(Files.isSymbolicLink(dir.toPath())||(dir.exists()&&!dir.isDirectory))ConfinedFs.deleteEntry(dir)
        if(!dir.exists())check(dir.mkdirs()){"Nao foi possivel criar bin/"}
        runCatching{dir.setReadable(true,true);dir.setWritable(true,true);dir.setExecutable(true,true)}
        val assets=names.associateWith{context.assets.open("proot/$it").use{input->input.readBytes()}}
        val expected=assets.mapValues{sha256(it.value)}
        val stamp=File(dir,".assets-v3")
        val stampText="3 "+names.joinToString(" "){expected[it]!!}
        for(n in names){
            val dst=File(dir,n)
            val ok=sha256(dst)==expected[n]&&dst.canExecute()
            if(!ok){
                val tmp=File(dir,".$n.tmp-"+java.util.UUID.randomUUID().toString().take(12))
                tmp.outputStream().use{o->o.write(assets[n]!!);o.fd.sync()}
                check(tmp.length()>0&&sha256(tmp)==expected[n]){"Asset $n corrompido"}
                check(tmp.setExecutable(true,true)){"Nao foi possivel habilitar $n"}
                runCatching{tmp.setReadable(true,true);tmp.setWritable(true,true)}
                // Diretorio/symlink plantado no lugar do binario: remover
                // (sem seguir link) antes da troca atomica, senao o move
                // falha e o binario nunca se auto-cura.
                if(Files.exists(dst.toPath(),java.nio.file.LinkOption.NOFOLLOW_LINKS)&&!dst.isFile)ConfinedFs.deleteEntry(dst)
                Files.move(tmp.toPath(),dst.toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING)
                check(sha256(dst)==expected[n]){"Binario $n divergiu apos reextrair"}
            }
        }
        if(runCatching{stamp.readText()}.getOrNull()!=stampText){
            if(Files.exists(stamp.toPath(),java.nio.file.LinkOption.NOFOLLOW_LINKS)&&!stamp.isFile)ConfinedFs.deleteEntry(stamp)
            val tmp=File(dir,".assets-v3.tmp");if(tmp.isDirectory)ConfinedFs.deleteEntry(tmp);tmp.writeText(stampText)
            Files.move(tmp.toPath(),stamp.toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING)
        }
        return dir
    }
    fun env(context:Context,bin:File)=arrayOf("HOME=/root","TERM=xterm-256color","COLORTERM=truecolor","LANG=C.utf8","PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin","LD_LIBRARY_PATH=${bin.absolutePath}","PROOT_LOADER=${File(bin,"loader").absolutePath}","PROOT_TMP_DIR=${File(context.filesDir,"proot-tmp").absolutePath}","TMPDIR=/tmp")
    /** Repair mutable Claude/Node paths on every launch, including upgrades over old installs. */
    fun prepareWritable(context:Context,root:File,work:String) {
        val privateTmp=File(context.filesDir,"proot-tmp")
        if(Files.isSymbolicLink(privateTmp.toPath()))Files.delete(privateTmp.toPath())
        check(privateTmp.mkdirs() || privateTmp.isDirectory)
        // C3: chmod/criacao do host so via ConfinedFs (symlink plantado em
        // /tmp ou /root nao redireciona chmod p/ fora do rootfs).
        runCatching{android.system.Os.chmod(root.absolutePath,0x1ed)} // 0755
        ConfinedFs.ensureDir(root,"/tmp")
        runCatching{ConfinedFs.chmod(root,"/tmp",readable=true,writable=true,executable=true)}
        val tmpResolved=com.offtec.claudeterminal.core.GuestFs.resolve(root,"/tmp")
        if(tmpResolved!=null&&tmpResolved.isDirectory&&!Files.isSymbolicLink(tmpResolved.toPath()))
            runCatching{android.system.Os.chmod(tmpResolved.absolutePath,0x3ff)} // 01777 sticky
        check(privateTmp.setReadable(true,true) && privateTmp.setWritable(true,true) && privateTmp.setExecutable(true,true))
        val paths=linkedSetOf("/root","/root/.claude","/root/.config","/root/.cache","/root/.npm","/root/workspace")
        for(path in paths){
            val dir=ConfinedFs.ensureDir(root,path)?:continue
            runCatching{dir.setReadable(true,true);dir.setWritable(true,true);dir.setExecutable(true,true)}
            runCatching{dir.listFiles()?.forEach{f->if(!Files.isSymbolicLink(f.toPath()))runCatching{f.setReadable(true,true);f.setWritable(true,true);if(f.isDirectory)f.setExecutable(true,true)}}}
        }
        check(work.startsWith("/") && work.none { it.isISOControl() } && !work.split("/").contains("..")) { "Caminho de trabalho inseguro" }
        if(work!="/"&&work!="/tmp"&&!work.startsWith("/tmp/")){
            val dir=ConfinedFs.ensureDir(root,work)
            check(dir!=null&&dir.isDirectory) { "Caminho de trabalho inseguro" }
            check(dir.setReadable(true,true)&&dir.setWritable(true,true)&&dir.setExecutable(true,true))
        }
    }
    fun argv(context:Context,bin:File,root:File,work:String,command:String,prepare:Boolean=true):Array<String> {
        if(prepare)prepareWritable(context,root,work)
        return arrayOf(File(bin,"proot").absolutePath,"--kill-on-exit","--link2symlink","-R",root.absolutePath,"-b",File(context.filesDir,"proot-tmp").absolutePath+":/tmp","-w",work,"/bin/bash","-lc",command)
    }
    /** argv direto (sem shell) p/ processo gerenciado pelo host (gateway). */
    fun argvDirect(context:Context,bin:File,root:File,work:String,prepare:Boolean,vararg command:String):Array<String> {
        if(prepare)prepareWritable(context,root,work)
        return arrayOf(File(bin,"proot").absolutePath,"--kill-on-exit","--link2symlink","-R",root.absolutePath,"-b",File(context.filesDir,"proot-tmp").absolutePath+":/tmp","-w",work,*command)
    }
}

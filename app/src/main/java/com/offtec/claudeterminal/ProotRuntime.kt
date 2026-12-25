package com.offtec.claudeterminal

import android.content.Context
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.nio.file.FileVisitResult
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes

/** One environment and executable unpack path shared by setup, terminal and settings. */
object ProotRuntime {
    // --link2symlink keeps absolute links rooted under -R; -R supplies PRoot's
    // standard /dev, /proc and /sys binds. PROOT_TMP_DIR is app-private in env().
    private val names=arrayOf("proot","loader","libtalloc.so.2","libandroid-shmem.so")
    fun installGateway(context:Context,root:File) {
        val dir=File(root,"usr/local/lib/offtec-gateway"); check(dir.mkdirs()||dir.isDirectory)
        val tmp=File(dir,".gateway.js.tmp"); context.assets.open("gateway/gateway.js").use{i->tmp.outputStream().use{o->i.copyTo(o);o.fd.sync()}}
        val dst=File(dir,"gateway.js"); check(tmp.renameTo(dst)|| (tmp.delete()&&dst.isFile)); check(dst.length()>0)
        File(dir,"VERSION").writeText("2.2.0\n")
    }
    @Synchronized fun unpack(context:Context):File {
        val dir=File(context.filesDir,"bin"); if(!dir.exists())dir.mkdirs()
        val stamp=File(dir,".assets-v2")
        val actual=names.map{File(dir,it)}
        fun assetHash(n:String):String { val md=java.security.MessageDigest.getInstance("SHA-256");context.assets.open("proot/$n").use{val b=ByteArray(65536);while(true){val r=it.read(b);if(r<0)break;md.update(b,0,r)}};return md.digest().joinToString(""){"%02x".format(it)} }
        val expected="2 "+names.joinToString(" "){assetHash(it)}
        val valid=stamp.isFile&&stamp.readText()==expected&&actual.all{it.isFile&&it.length()>0&&it.canExecute()}
        if(!valid){ for(n in names){val tmp=File(dir,".$n.tmp");context.assets.open("proot/$n").use{i->tmp.outputStream().use{o->i.copyTo(o);o.fd.sync()}};check(tmp.length()>0);if(!tmp.setExecutable(true,true))error("Nao foi possivel habilitar $n");val dst=File(dir,n);Files.move(tmp.toPath(),dst.toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING) }
            val tmp=File(dir,".assets-v2.tmp");tmp.writeText(expected);if(stamp.exists())stamp.delete();check(tmp.renameTo(stamp))
        }
        return dir
    }
    fun env(context:Context,bin:File)=arrayOf("HOME=/root","TERM=xterm-256color","COLORTERM=truecolor","LANG=C.utf8","PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin","LD_LIBRARY_PATH=${bin.absolutePath}","PROOT_LOADER=${File(bin,"loader").absolutePath}","PROOT_TMP_DIR=${File(context.filesDir,"proot-tmp").absolutePath}","TMPDIR=/tmp")
    /** Repair mutable Claude/Node paths on every launch, including upgrades over old installs. */
    fun prepareWritable(context:Context,root:File,work:String) {
        val privateTmp=File(context.filesDir,"proot-tmp")
        check(privateTmp.mkdirs() || privateTmp.isDirectory)
        android.system.Os.chmod(root.absolutePath,0x1ed) // 0755: / nao compartilhado entre sessoes.
        val rootTmp=File(root,"tmp")
        check(rootTmp.mkdirs() || rootTmp.isDirectory)
        android.system.Os.chmod(rootTmp.absolutePath,0x3ff) // 01777: world-writable with sticky bit.
        check(privateTmp.setReadable(true,true) && privateTmp.setWritable(true,true) && privateTmp.setExecutable(true,true))
        val paths=linkedSetOf("root","root/.claude","root/.config","root/.cache","root/.npm","root/workspace")
        for(path in paths){
            if(path.isBlank())continue
            val dir=File(root,path)
            if(!dir.exists())check(dir.mkdirs() || dir.isDirectory){"Nao foi possivel criar /$path"}
            // walkFileTree does not follow symlinks. Repair owner permissions only
            // inside the selected trees, preserving all contents and link targets.
            // Symlink (dotfiles) ou erro pontual nao pode derrubar a sessao:
            // repara so o diretorio e filhos diretos, tolerando falhas.
            if(Files.isSymbolicLink(dir.toPath()))continue
            runCatching{dir.setReadable(true,true);dir.setWritable(true,true);dir.setExecutable(true,true)}
            runCatching{dir.listFiles()?.forEach{f->if(!Files.isSymbolicLink(f.toPath()))runCatching{f.setReadable(true,true);f.setWritable(true,true);if(f.isDirectory)f.setExecutable(true,true)}}}
        }
        check(work.startsWith("/") && work.none { it.isISOControl() } && !work.split("/").contains("..")) { "Caminho de trabalho inseguro" }
        val workPath=work.trimStart('/')
        if(workPath.isNotBlank() && !workPath.startsWith("tmp/") && workPath!="tmp") {
            val dir=File(root,workPath)
            val rootCanonical=root.canonicalFile.toPath()
            // Confinamento antes de criar: pai canonico precisa estar no rootfs
            // (symlink pai p/ fora nao pode redirecionar a criacao).
            var ancestor=dir; while(!ancestor.exists() && ancestor.parentFile!=null) ancestor=ancestor.parentFile!!
            check(ancestor.canonicalFile.toPath().startsWith(rootCanonical)) { "Caminho de trabalho inseguro" }
            if(!dir.exists())check(dir.mkdirs() || dir.isDirectory){"Nao foi possivel criar /$workPath"}
            val workCanonical=dir.canonicalFile.toPath()
            check(workCanonical.startsWith(rootCanonical) && Files.isDirectory(workCanonical)) { "Caminho de trabalho inseguro" }
            check(dir.setReadable(true,true)&&dir.setWritable(true,true)&&dir.setExecutable(true,true))
        }
    }
    fun argv(context:Context,bin:File,root:File,work:String,command:String):Array<String> {
        prepareWritable(context,root,work)
        return arrayOf(File(bin,"proot").absolutePath,"--kill-on-exit","--link2symlink","-R",root.absolutePath,"-b",File(context.filesDir,"proot-tmp").absolutePath+":/tmp","-w",work,"/bin/bash","-lc",command)
    }
}

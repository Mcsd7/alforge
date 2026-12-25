package com.offtec.claudeterminal
import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import java.io.File
import java.io.FileNotFoundException
import java.security.MessageDigest

/**
 * Serve SOMENTE o snapshot inspecionado em filesDir/apk-staging/<sha256>.apk
 * (A6): o nome e o hash do conteudo e o hash e conferido de novo ao abrir,
 * entao trocar o arquivo no rootfs depois da inspecao nao muda o que instala.
 */
class ApkProvider : ContentProvider() {
    private fun stagedFile(uri: Uri): File {
        val seg = uri.pathSegments
        if (seg.size != 2 || seg[0] != "staged") throw FileNotFoundException(uri.toString())
        val name = seg[1]
        if (!Regex("[0-9a-f]{64}\\.apk").matches(name)) throw FileNotFoundException(name)
        val dir = File(context!!.filesDir, "apk-staging")
        if (java.nio.file.Files.isSymbolicLink(dir.toPath())) throw FileNotFoundException(name)
        val f = File(dir, name)
        if (java.nio.file.Files.isSymbolicLink(f.toPath()) || !f.isFile) throw FileNotFoundException(name)
        val digest = MessageDigest.getInstance("SHA-256")
        f.inputStream().use { inp ->
            val buf = ByteArray(65536)
            while (true) { val n = inp.read(buf); if (n < 0) break; digest.update(buf, 0, n) }
        }
        val actual = digest.digest().joinToString("") { "%02x".format(it) }
        if (actual != name.removeSuffix(".apk")) throw FileNotFoundException("hash divergente")
        return f
    }
    override fun onCreate(): Boolean = true
    override fun getType(uri: Uri): String = "application/vnd.android.package-archive"
    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (mode != "r") throw FileNotFoundException("somente leitura")
        return ParcelFileDescriptor.open(stagedFile(uri), ParcelFileDescriptor.MODE_READ_ONLY)
    }
    override fun query(uri: Uri, projection: Array<String>?, selection: String?, args: Array<String>?, sort: String?): Cursor {
        val f = stagedFile(uri)
        return MatrixCursor(arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)).apply {
            addRow(arrayOf(f.name, f.length()))
        }
    }
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, args: Array<String>?): Int = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<String>?): Int = 0
}

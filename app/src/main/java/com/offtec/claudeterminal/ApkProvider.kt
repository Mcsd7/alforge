package com.offtec.claudeterminal
import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import com.offtec.claudeterminal.core.FilesCore
import java.io.File
import java.io.FileNotFoundException

/** Serve APKs do rootfs p/ o instalador do Android (content:// com grant). */
class ApkProvider : ContentProvider() {
    private fun fileFor(uri: Uri): File {
        val guest = "/" + uri.pathSegments.joinToString("/")
        val rootfs = File(context!!.filesDir, "rootfs")
        val f = FilesCore.hostFile(rootfs, guest) ?: throw FileNotFoundException(guest)
        if (!f.isFile || !f.name.lowercase().endsWith(".apk")) throw FileNotFoundException(guest)
        return f
    }
    override fun onCreate(): Boolean = true
    override fun getType(uri: Uri): String = "application/vnd.android.package-archive"
    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor =
        ParcelFileDescriptor.open(fileFor(uri), ParcelFileDescriptor.MODE_READ_ONLY)
    override fun query(uri: Uri, projection: Array<String>?, selection: String?, args: Array<String>?, sort: String?): Cursor {
        val f = fileFor(uri)
        return MatrixCursor(arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)).apply {
            addRow(arrayOf(f.name, f.length()))
        }
    }
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, args: Array<String>?): Int = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<String>?): Int = 0
}

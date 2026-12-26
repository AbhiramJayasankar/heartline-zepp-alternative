package dev.heartline.debug

import android.content.ContentProvider
import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.os.ParcelFileDescriptor
import java.io.File
import java.io.FileNotFoundException

/**
 * Gives adb the app's data, as `run-as` did in debug builds. Only the shell can ask (it holds DUMP), and only for the
 * database and the files folder: the settings, which hold keys, stay closed.
 *
 *     adb exec-out content read --uri content://dev.heartline.shell/db > heartline.db
 *     adb exec-out content read --uri content://dev.heartline.shell/files/blelog            (a folder: its names, newest last)
 *     adb exec-out content read --uri content://dev.heartline.shell/files/blelog/2026-12-24.log
 *     adb shell 'content write --uri content://dev.heartline.shell/files/x.json < /data/local/tmp/x.json'
 */
class ShellData : ContentProvider() {
    override fun onCreate() = true
    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        val context = context!!; val path = uri.path.orEmpty()
        if (path == "/db" && mode == "r") return gone(File(context.cacheDir, "shell-copy.db")) { copy ->
            // One whole file, with what was still in the write-ahead log.
            SQLiteDatabase.openDatabase(context.getDatabasePath("heartline.db").path, null, SQLiteDatabase.OPEN_READWRITE).use { it.execSQL("VACUUM INTO ?", arrayOf(copy.path)) }
        }
        val f = File(context.filesDir, path.removePrefix("/files").trimStart('/')).canonicalFile
        if (!path.startsWith("/files") || !(f.path + "/").startsWith(context.filesDir.canonicalPath + "/")) throw FileNotFoundException("Only /db and /files")
        if (mode != "r") return ParcelFileDescriptor.open(f, ParcelFileDescriptor.parseMode(mode))
        if (f.isDirectory) return gone(File(context.cacheDir, "shell-list.txt")) { l -> l.writeText(f.listFiles().orEmpty().sortedBy { it.lastModified() }.joinToString("") { it.name + "\n" }) }
        return ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY)
    }
    /** A file made for this one read, deleted once it is open. */
    private fun gone(f: File, make: (File) -> Unit): ParcelFileDescriptor {
        f.delete(); make(f)
        return ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY).also { f.delete() }
    }
    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, args: Array<out String>?, order: String?) = null
    override fun getType(uri: Uri) = null
    override fun insert(uri: Uri, values: ContentValues?) = null
    /** Only a dump of the watch's log, once it has been handed on (`content delete --uri .../files/watchdump/07-1.bin`). */
    override fun delete(uri: Uri, selection: String?, args: Array<out String>?) =
        if (uri.path == "/files/watchdump/" + uri.lastPathSegment && File(context!!.filesDir, "watchdump/" + File(uri.lastPathSegment!!).name).delete()) 1 else 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<out String>?) = 0
}

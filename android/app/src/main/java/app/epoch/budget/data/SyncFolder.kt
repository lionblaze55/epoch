package app.epoch.budget.data

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import androidx.documentfile.provider.DocumentFile
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.nio.ByteBuffer

/**
 * Storage Access Framework access to the user-picked Syncthing folder.
 *
 * Listing uses a single DocumentsContract children query (much faster than
 * DocumentFile.listFiles(), which issues one query per file). Files are only ever created
 * with their exact final name; appends use "wa" mode, and whole-file plan writes use "wt".
 */
class SyncFolder(context: Context, val treeUri: Uri) {
    private val appContext = context.applicationContext
    private val resolver: ContentResolver = appContext.contentResolver
    private val treeDocId: String = DocumentsContract.getTreeDocumentId(treeUri)
    private val rootDocUri: Uri = DocumentsContract.buildDocumentUriUsingTree(treeUri, treeDocId)
    private val childrenUri: Uri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, treeDocId)

    /** One file or folder inside the budget folder. `docId` is how Android refers to it. */
    data class Entry(val name: String, val docId: String, val lastModified: Long, val size: Long, val isDir: Boolean)

    /** Human-readable location, e.g. "primary:Syncthing/Budget" → "Internal storage/Syncthing/Budget". */
    val displayPath: String
        get() {
            val parts = treeDocId.split(":", limit = 2)
            val vol = if (parts[0] == "primary") "Internal storage" else parts[0]
            return if (parts.size > 1 && parts[1].isNotEmpty()) "$vol/${parts[1]}" else vol
        }

    /** True if Android still remembers that the user granted access to this folder. */
    fun hasPersistedPermission(): Boolean =
        resolver.persistedUriPermissions.any { it.uri == treeUri && it.isReadPermission && it.isWritePermission }

    /** True if the folder still exists and can be written to (it can vanish if it was moved or the SD card removed). */
    fun isAccessible(): Boolean = try {
        val df = DocumentFile.fromTreeUri(appContext, treeUri)
        df != null && df.exists() && df.isDirectory && df.canWrite()
    } catch (e: Exception) {
        false
    }

    /** Every file directly inside the folder, in one query. */
    fun list(): List<Entry> {
        val out = ArrayList<Entry>()
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED,
            DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
        )
        // Bundle-based query (API 26+) is the provider's native O+ entry point.
        resolver.query(childrenUri, projection, null as Bundle?, null)?.use { c ->
            // Look columns up by name: providers may return them in any order (or add extras).
            val iId = c.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
            val iName = c.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
            val iMod = c.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)
            val iSize = c.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
            val iMime = c.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
            if (iId < 0 || iName < 0) throw IOException("Provider did not return document ids/names")
            while (c.moveToNext()) {
                val docId = c.getString(iId) ?: continue
                val name = c.getString(iName) ?: continue
                out += Entry(
                    name = name,
                    docId = docId,
                    lastModified = if (iMod < 0 || c.isNull(iMod)) 0L else c.getLong(iMod),
                    size = if (iSize < 0 || c.isNull(iSize)) 0L else c.getLong(iSize),
                    isDir = iMime >= 0 && c.getString(iMime) == DocumentsContract.Document.MIME_TYPE_DIR,
                )
            }
        } ?: throw IOException("Cannot list the sync folder (permission revoked?)")
        return out
    }

    /** Cheap change detector: names + mtimes + sizes of budget files only. */
    fun signature(entries: List<Entry> = list()): String =
        entries.asSequence()
            .filter { !it.isDir && (it.name.startsWith("plan-") || it.name.startsWith("tx-")) }
            .sortedBy { it.name }
            .joinToString("|") { "${it.name}:${it.lastModified}:${it.size}" }

    /** The address Android uses for a file in the folder. */
    fun uriOf(entry: Entry): Uri = DocumentsContract.buildDocumentUriUsingTree(treeUri, entry.docId)

    /** A file's whole contents as text, or null if it can't be read. */
    fun readText(entry: Entry): String? = try {
        resolver.openInputStream(uriOf(entry))?.use { it.readBytes().toString(Charsets.UTF_8) }
    } catch (e: Exception) {
        null
    }

    /** The file with this name, created empty if it doesn't exist yet. */
    private fun findOrCreate(name: String): Uri {
        list().firstOrNull { it.name == name && !it.isDir }?.let { return uriOf(it) }
        val created = DocumentsContract.createDocument(resolver, rootDocUri, "application/octet-stream", name)
            ?: throw IOException("Could not create $name")
        // Providers append " (1)" etc. if a file appeared in the meantime; never write under a wrong name.
        val actual = displayName(created)
        if (actual != null && actual != name) {
            try { DocumentsContract.deleteDocument(resolver, created) } catch (e: Exception) { /* ignore */ }
            list().firstOrNull { it.name == name && !it.isDir }?.let { return uriOf(it) }
            throw IOException("Could not create $name (provider renamed it to $actual)")
        }
        return created
    }

    /** The file name Android reports for an address. */
    private fun displayName(uri: Uri): String? =
        resolver.query(uri, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null as Bundle?, null)?.use { c ->
            val i = c.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
            if (i >= 0 && c.moveToFirst()) c.getString(i) else null
        }

    /** The file's last byte, or -1 if it's empty. Used to tell whether the last line was finished. */
    private fun lastByte(uri: Uri): Int {
        resolver.openFileDescriptor(uri, "r")?.use { pfd ->
            val size = pfd.statSize
            if (size <= 0) return -1
            ParcelFileDescriptor.AutoCloseInputStream(pfd.dup()).use { input ->
                input.channel.position(size - 1)
                return input.read()
            }
        }
        return -1
    }

    /**
     * Appends one line to our own log in a single provider round trip ("rw": check the last byte,
     * then write at the end). If a previous write was torn (no trailing newline), start on a fresh
     * line so the new event is never glued to the broken one. [knownDocId] skips the folder listing.
     */
    fun appendLine(name: String, line: String, knownDocId: String? = null) {
        val known = knownDocId?.let { DocumentsContract.buildDocumentUriUsingTree(treeUri, it) }
        if (known != null) {
            try { appendRw(known, line); return } catch (e: Exception) { /* stale id or no "rw": slow path */ }
        }
        val uri = findOrCreate(name)
        try { appendRw(uri, line); return } catch (e: Exception) { /* provider without "rw" support */ }
        val prefix = try { if (lastByte(uri).let { it != -1 && it != '\n'.code }) "\n" else "" } catch (e: Exception) { "" }
        val bytes = (prefix + line + "\n").toByteArray(Charsets.UTF_8)
        try {
            val pfd = resolver.openFileDescriptor(uri, "wa") ?: throw IOException("Cannot open $name")
            ParcelFileDescriptor.AutoCloseOutputStream(pfd).use { out ->
                out.write(bytes)
                out.flush()
                try { out.fd.sync() } catch (e: Exception) { /* best effort */ }
            }
        } catch (e: Exception) {
            // Some providers don't support append mode: fall back to read + rewrite of our own file.
            val existing = resolver.openInputStream(uri)?.use { it.readBytes() } ?: ByteArray(0)
            val pfd = resolver.openFileDescriptor(uri, "wt") ?: throw IOException("Cannot write $name")
            ParcelFileDescriptor.AutoCloseOutputStream(pfd).use { out ->
                out.write(existing)
                out.write(bytes)
                out.flush()
                try { out.fd.sync() } catch (ex: Exception) { /* best effort */ }
            }
        }
    }

    /** Appends to a file by opening it for read and write and seeking to the end, for storage providers that don't support append mode. */
    private fun appendRw(uri: Uri, line: String) {
        val pfd = resolver.openFileDescriptor(uri, "rw") ?: throw IOException("Cannot open for append")
        pfd.use {
            val fd = it.fileDescriptor
            // Streams over a caller-owned fd: closing the ParcelFileDescriptor closes it once.
            val inCh = FileInputStream(fd).channel
            val outCh = FileOutputStream(fd).channel
            val size = inCh.size()
            var prefix = ""
            if (size > 0) {
                val b = ByteBuffer.allocate(1)
                inCh.read(b, size - 1)
                if (b.get(0) != '\n'.code.toByte()) prefix = "\n"
            }
            val buf = ByteBuffer.wrap((prefix + line + "\n").toByteArray(Charsets.UTF_8))
            var pos = size
            while (buf.hasRemaining()) pos += outCh.write(buf, pos)
            try { fd.sync() } catch (e: Exception) { /* best effort */ }
        }
    }

    /** Deletes a file from the folder (used only to tidy away an old device's logs after moving them). */
    fun delete(entry: Entry) {
        if (!DocumentsContract.deleteDocument(resolver, uriOf(entry))) throw IOException("Couldn't delete ${entry.name}")
    }

    /** Whole-file write (plan files). "wt" truncates; plain "w" does not on some Android versions. */
    fun writeText(name: String, text: String, knownDocId: String? = null) {
        val bytes = text.toByteArray(Charsets.UTF_8)
        val known = knownDocId?.let { DocumentsContract.buildDocumentUriUsingTree(treeUri, it) }
        if (known != null) {
            try { writeWt(known, bytes); return } catch (e: Exception) { /* stale id: slow path */ }
        }
        writeWt(findOrCreate(name), bytes)
    }

    /** Replaces a file's contents, truncating what was there. */
    private fun writeWt(uri: Uri, bytes: ByteArray) {
        val pfd = resolver.openFileDescriptor(uri, "wt") ?: throw IOException("Cannot write")
        ParcelFileDescriptor.AutoCloseOutputStream(pfd).use { out ->
            out.write(bytes)
            out.flush()
            try { out.fd.sync() } catch (e: Exception) { /* best effort */ }
        }
    }

    companion object {
        const val PERMISSION_FLAGS = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION

        fun takePermission(context: Context, uri: Uri) {
            context.contentResolver.takePersistableUriPermission(uri, PERMISSION_FLAGS)
        }

        fun releaseOtherPermissions(context: Context, keep: Uri) {
            val r = context.contentResolver
            r.persistedUriPermissions.filter { it.uri != keep }.forEach {
                try { r.releasePersistableUriPermission(it.uri, PERMISSION_FLAGS) } catch (e: Exception) { /* ignore */ }
            }
        }
    }
}

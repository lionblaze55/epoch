package app.epoch.budget

import android.database.Cursor
import android.database.MatrixCursor
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract.Document
import android.provider.DocumentsContract.Root
import android.provider.DocumentsProvider
import java.io.File

/**
 * Minimal flat-folder DocumentsProvider backed by a temp directory, mimicking how Android's
 * ExternalStorageProvider serves a Syncthing folder picked with ACTION_OPEN_DOCUMENT_TREE.
 */
class TestDocsProvider : DocumentsProvider() {
    companion object {
        const val AUTHORITY = "app.epoch.test.documents"
        const val ROOT_ID = "root"
        lateinit var rootDir: File

        /** Provider calls = IPC round trips on a real device. */
        val calls = java.util.concurrent.atomic.AtomicInteger()
        /** Optional simulated latency per call (ms), to approximate a real storage provider. */
        @Volatile var latencyMs = 0L

        private fun hit() { calls.incrementAndGet(); if (latencyMs > 0) Thread.sleep(latencyMs) }
    }

    private val docCols = arrayOf(
        Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE,
        Document.COLUMN_LAST_MODIFIED, Document.COLUMN_SIZE, Document.COLUMN_FLAGS,
    )

    override fun onCreate() = true

    private fun file(id: String) = if (id == ROOT_ID) rootDir else File(rootDir, id)

    private fun addRow(c: MatrixCursor, id: String) {
        val f = file(id)
        val dir = f.isDirectory
        c.addRow(arrayOf<Any?>(
            id, if (id == ROOT_ID) "Budget" else f.name,
            if (dir) Document.MIME_TYPE_DIR else "application/octet-stream",
            f.lastModified(), if (dir) null else f.length(),
            if (dir) Document.FLAG_DIR_SUPPORTS_CREATE else (Document.FLAG_SUPPORTS_WRITE or Document.FLAG_SUPPORTS_DELETE),
        ))
    }

    override fun queryRoots(projection: Array<out String>?): Cursor =
        MatrixCursor(arrayOf(Root.COLUMN_ROOT_ID, Root.COLUMN_DOCUMENT_ID, Root.COLUMN_TITLE)).apply {
            addRow(arrayOf(ROOT_ID, ROOT_ID, "Test"))
        }

    override fun queryDocument(documentId: String, projection: Array<out String>?): Cursor {
        hit()
        return MatrixCursor(docCols).apply { addRow(this, documentId) }
    }

    override fun queryChildDocuments(parentDocumentId: String, projection: Array<out String>?, sortOrder: String?): Cursor {
        hit()
        return MatrixCursor(docCols).apply { rootDir.listFiles()!!.sortedBy { it.name }.forEach { addRow(this, it.name) } }
    }

    override fun openDocument(documentId: String, mode: String, signal: CancellationSignal?): ParcelFileDescriptor {
        hit()
        return ParcelFileDescriptor.open(file(documentId), ParcelFileDescriptor.parseMode(mode))
    }

    override fun createDocument(parentDocumentId: String, mimeType: String, displayName: String): String {
        hit()
        var f = File(rootDir, displayName)
        var n = 1
        while (f.exists()) f = File(rootDir, "$displayName (${n++})") // same uniquing as real providers
        f.createNewFile()
        return f.name
    }

    override fun deleteDocument(documentId: String) { file(documentId).delete() }

    override fun isChildDocument(parentDocumentId: String, documentId: String) = parentDocumentId == ROOT_ID
}

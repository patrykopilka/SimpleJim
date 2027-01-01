package com.simplejim.tracker.data

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document as Columns
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** Uses only this picker's temporary grant. The caller stages the files and runs on IO. */
class SpreadsheetDocuments(private val provider: Provider) {
    constructor(context: Context) : this(AndroidProvider(context))

    data class Document(val uri: Uri, val name: String, val directory: Boolean)

    interface Provider {
        fun children(parent: Uri): List<Document>
        fun create(parent: Uri, mimeType: String, name: String): Uri
        fun write(document: Uri): OutputStream
        fun read(document: Uri): InputStream
        fun remove(document: Uri)
    }

    suspend fun publish(tree: Uri, files: List<File>): String {
        require(files.map { it.name }.sorted() == listOf("bodyweight.csv", "cardio.csv", "sets.csv"))
        require(files.all { it.isFile && it.length() > 0 })
        require(tree.scheme == "content" && !tree.authority.isNullOrBlank())
        require(DocumentsContract.isTreeUri(tree) && tree.pathSegments.size == 2)
        val root = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        val date = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd-HHmm", Locale.ROOT))
        val name = "simplejim-$date-${UUID.randomUUID().toString().take(8)}"
        currentCoroutineContext().ensureActive()
        val existing = provider.children(root)
        check(existing.none { it.name == name })
        val reserved = existing.mapTo(mutableSetOf(root)) { it.uri }

        // Check tree membership, a fresh ID and the parent's listing before opening or deleting anything.
        fun create(parent: Uri, mimeType: String, displayName: String): Document {
            val uri = provider.create(parent, mimeType, displayName)
            check(uri == DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getDocumentId(uri)))
            check(reserved.add(uri))
            return provider.children(parent).single { it.uri == uri }
        }

        val folder = create(root, Columns.MIME_TYPE_DIR, name)
        check(folder.directory && folder.name.isNotBlank() && existing.none { it.name == folder.name })
        check(provider.children(folder.uri).isEmpty())

        val created = mutableListOf<Document>()
        try {
            val receipts = files.map { file ->
                currentCoroutineContext().ensureActive()
                if (created.isNotEmpty()) check(provider.children(folder.uri).toSet() == created.toSet())
                val document = create(folder.uri, "text/csv", file.name)
                check(!document.directory && document.name == file.name)
                created.add(document)
                val length = file.length()
                val digest = provider.write(document.uri).use { output ->
                    file.inputStream().use { it.digest(length, output) }
                }
                Triple(document.uri, length, digest)
            }
            // Verify after closing *all* outputs. A later write can damage an earlier file.
            for ((child, length, expected) in receipts) {
                val actual = provider.read(child).use { it.digest(length) }
                check(expected.contentEquals(actual))
            }
            check(provider.children(folder.uri).toSet() == created.toSet())
            check(folder in provider.children(root))
            currentCoroutineContext().ensureActive()
            return folder.name
        } catch (failure: Exception) {
            removePartials(root, folder, created)
            throw failure
        }
    }

    private suspend fun InputStream.digest(length: Long, output: OutputStream? = null): ByteArray {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(65536)
        var remaining = length
        while (true) {
            currentCoroutineContext().ensureActive()
            val count = read(buffer)
            if (count == -1) break
            check(count > 0 && count <= remaining)
            digest.update(buffer, 0, count)
            output?.write(buffer, 0, count)
            remaining -= count
        }
        check(remaining == 0L)
        return digest.digest()
    }

    private fun removePartials(root: Uri, folder: Document, created: List<Document>) {
        // A grant can disappear mid-copy. Leave anything we can no longer identify alone.
        try {
            if (folder !in provider.children(root)) return
            val children = provider.children(folder.uri)
            for (file in created) {
                if (file !in children) continue
                try {
                    provider.remove(file.uri)
                } catch (_: Exception) {
                    // The remaining documents may still be removable.
                }
            }
            // Some providers delete directories recursively, including unrelated files.
            if (provider.children(folder.uri).isEmpty()) provider.remove(folder.uri)
        } catch (_: Exception) {
            // Preserve the original failure if the provider is no longer accessible.
        }
    }

    private class AndroidProvider(context: Context) : Provider {
        private val resolver = context.applicationContext.contentResolver

        override fun children(parent: Uri): List<Document> {
            val uri = DocumentsContract.buildChildDocumentsUriUsingTree(parent, DocumentsContract.getDocumentId(parent))
            val columns = arrayOf(Columns.COLUMN_DOCUMENT_ID, Columns.COLUMN_DISPLAY_NAME, Columns.COLUMN_MIME_TYPE)
            return checkNotNull(resolver.query(uri, columns, null, null, null)).use { cursor ->
                check(!cursor.extras.getBoolean(DocumentsContract.EXTRA_LOADING))
                check(!cursor.extras.containsKey(DocumentsContract.EXTRA_ERROR))
                buildList {
                    while (cursor.moveToNext()) {
                        val child = DocumentsContract.buildDocumentUriUsingTree(parent, cursor.getString(0))
                        add(Document(child, cursor.getString(1), cursor.getString(2) == Columns.MIME_TYPE_DIR))
                    }
                }
            }
        }

        override fun create(parent: Uri, mimeType: String, name: String): Uri =
            checkNotNull(DocumentsContract.createDocument(resolver, parent, mimeType, name))

        override fun write(document: Uri): OutputStream = checkNotNull(resolver.openOutputStream(document, "w"))
        override fun read(document: Uri): InputStream = checkNotNull(resolver.openInputStream(document))
        override fun remove(document: Uri) {
            check(DocumentsContract.deleteDocument(resolver, document))
        }
    }
}

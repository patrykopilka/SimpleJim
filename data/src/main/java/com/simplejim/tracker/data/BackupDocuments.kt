package com.simplejim.tracker.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.util.Base64

/** Only Android's picker can grant access. A provider can fail even after closing its output stream. */
interface BackupDocuments {
    fun grant(folder: Uri)
    fun release(folder: Uri)
    fun create(folder: Uri, name: String): Uri
    fun write(document: Uri): OutputStream
    fun read(document: Uri): InputStream
    fun remove(document: Uri)
}

internal class AndroidDocuments(context: Context) : BackupDocuments {
    private val resolver = context.applicationContext.contentResolver
    private val access = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION

    override fun grant(folder: Uri) {
        require(folder.scheme == "content" && DocumentsContract.isTreeUri(folder))
        resolver.takePersistableUriPermission(folder, access)
    }

    override fun release(folder: Uri) = resolver.releasePersistableUriPermission(folder, access)

    override fun create(folder: Uri, name: String): Uri {
        val root = DocumentsContract.buildDocumentUriUsingTree(folder, DocumentsContract.getTreeDocumentId(folder))
        val uri = checkNotNull(DocumentsContract.createDocument(resolver, root, "application/octet-stream", name))
        check(uri.authority == folder.authority && DocumentsContract.getTreeDocumentId(uri) ==
            DocumentsContract.getTreeDocumentId(folder) && DocumentsContract.getDocumentId(uri) !=
            DocumentsContract.getTreeDocumentId(folder))
        return uri
    }

    override fun write(document: Uri): OutputStream = checkNotNull(resolver.openOutputStream(document, "w"))
    override fun read(document: Uri): InputStream {
        require(document.scheme == "content")
        return checkNotNull(resolver.openInputStream(document))
    }

    override fun remove(document: Uri) {
        check(DocumentsContract.deleteDocument(resolver, document))
    }
}

internal data class CopyReceipt(val uri: Uri, val digest: String, val date: Long, val encrypted: Boolean)

internal fun InputStream.checkedCopy(output: OutputStream? = null): String {
    val digest = MessageDigest.getInstance("SHA-256")
    val bytes = ByteArray(65536)
    var length = 0L
    while (true) {
        val count = read(bytes)
        if (count == -1) break
        length += count
        require(count > 0 && length <= BackupCipher.MAX_FILE_BYTES)
        digest.update(bytes, 0, count)
        output?.write(bytes, 0, count)
    }
    require(length > 0)
    return Base64.getEncoder().encodeToString(digest.digest())
}

internal fun File.fingerprint(): String = inputStream().use { it.checkedCopy() }

internal fun BackupDocuments.verifiedCopy(
    options: BackupOptions, file: File, name: String, date: Long,
): CopyReceipt {
    val folder = checkNotNull(options.folder)
    val uri = create(folder, name)
    check(options.copies.none { it.uri == uri })
    val digest = write(uri).use { output -> file.inputStream().use { it.checkedCopy(output) } }
    check(read(uri).use { it.checkedCopy() } == digest)
    return CopyReceipt(uri, digest, date, options.secret != null)
}

package com.simplejim.tracker.data

import android.net.Uri
import android.provider.DocumentsContract
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.simplejim.tracker.data.SpreadsheetDocuments.Document
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** Opaque document IDs. All "external" files stay in test memory. */
internal class TestSpreadsheetFolder : SpreadsheetDocuments.Provider {
    val tree: Uri = DocumentsContract.buildTreeDocumentUri("test", "root")
    val root: Uri = DocumentsContract.buildDocumentUriUsingTree(tree, "root")
    private val directories = mutableMapOf<Uri, MutableList<Document>>()
    private val contents = mutableMapOf<Uri, ByteArrayOutputStream>()
    var onWrite: () -> Unit = {}
    var onCreate: (String) -> Uri? = { null }
    var readBack: (ByteArray) -> ByteArray = { it }
    var revoked = false
    var folderSuffix = ""
    var writes = 0
    val removed = mutableListOf<Uri>()

    fun files(folderName: String): Map<String, ByteArray> {
        val folder = children(root).single { it.name == folderName }
        return children(folder.uri).associate { it.name to contents.getValue(it.uri).toByteArray() }
    }

    override fun children(parent: Uri): List<Document> {
        if (revoked) throw SecurityException()
        return directories[parent].orEmpty().toList()
    }

    override fun create(parent: Uri, mimeType: String, name: String): Uri {
        if (revoked) throw SecurityException()
        onCreate(name)?.let { return it }
        val folder = mimeType == DocumentsContract.Document.MIME_TYPE_DIR
        if (!folder) assertEquals("text/csv", mimeType)
        val uri = DocumentsContract.buildDocumentUriUsingTree(tree, UUID.randomUUID().toString())
        val displayName = if (folder) name + folderSuffix else name
        directories.getOrPut(parent) { mutableListOf() }.add(Document(uri, displayName, folder))
        if (!folder) contents[uri] = ByteArrayOutputStream()
        return uri
    }

    override fun write(document: Uri): OutputStream {
        writes++
        onWrite()
        if (revoked) throw SecurityException()
        return contents.getValue(document).apply { reset() }
    }

    override fun read(document: Uri): InputStream {
        if (revoked) throw SecurityException()
        return readBack(contents.getValue(document).toByteArray()).inputStream()
    }

    override fun remove(document: Uri) {
        if (revoked) throw SecurityException()
        removed.add(document)
        directories.values.forEach { children -> children.removeAll { it.uri == document } }
        contents.remove(document)
        directories.remove(document)
    }
}

@RunWith(AndroidJUnit4::class)
class SpreadsheetDocumentsTest {
    private fun test(action: suspend TestSpreadsheetFolder.(List<File>) -> Unit) = runBlocking<Unit> {
        val cache = InstrumentationRegistry.getInstrumentation().targetContext.cacheDir
        val dir = File(cache, "csv-test-${UUID.randomUUID()}").apply { check(mkdir()) }
        try {
            val files = listOf("sets.csv", "cardio.csv", "bodyweight.csv").map { name ->
                File(dir, name).apply { writeText("column\r\n" + "$name,á\r\n".repeat(6000)) }
            }
            TestSpreadsheetFolder().action(files)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun repeatedExportsUseNewFoldersAndReturnTheActualName() = test { sources ->
        folderSuffix = " (1)"
        val writer = SpreadsheetDocuments(this)
        val first = writer.publish(tree, sources)
        assertTrue(first.endsWith(folderSuffix))
        val before = sources.first().readBytes()
        sources.first().appendText("new entry\r\n")
        val second = writer.publish(tree, sources)
        assertNotEquals(first, second)
        assertArrayEquals(before, files(first).getValue("sets.csv"))
        val exported = files(second)
        assertEquals(3, exported.size)
        sources.forEach { assertArrayEquals(it.readBytes(), exported.getValue(it.name)) }
        assertTrue(removed.isEmpty())
    }

    @Test fun truncatedExtendedOrCorruptedBytesFailAndRemoveOnlyThisAttempt() = test { sources ->
        val writer = SpreadsheetDocuments(this)
        val good = writer.publish(tree, sources)
        val damage = listOf<(ByteArray) -> ByteArray>(
            { it.copyOf(it.size - 1) },
            { it + 0.toByte() },
            { it.apply { this[lastIndex] = 0 } },
        )
        for (change in damage) {
            readBack = change
            assertTrue(runCatching { writer.publish(tree, sources) }.isFailure)
            assertEquals(good, children(root).single().name)
            sources.forEach { assertArrayEquals(it.readBytes(), files(good).getValue(it.name)) }
        }
        assertEquals(12, removed.size)
    }

    @Test fun folderOrFileUriReuseCannotOverwriteOrDeleteExistingDocuments() = test { sources ->
        val writer = SpreadsheetDocuments(this)
        val first = writer.publish(tree, sources)
        val oldFolder = children(root).single().uri
        val oldFile = children(oldFolder).first().uri
        for (old in listOf(root, oldFolder, oldFile)) {
            onCreate = { old }
            assertTrue(runCatching { writer.publish(tree, sources) }.isFailure)
            onCreate = { if (it == "sets.csv") old else null }
            assertTrue(runCatching { writer.publish(tree, sources) }.isFailure)
            assertFalse(old in removed)
        }
        assertEquals(3, writes)
        assertEquals(first, children(root).single().name)
        assertArrayEquals(sources.first().readBytes(), files(first).getValue("sets.csv"))
    }

    @Test fun duplicateUriWithinAnExportIsOpenedForWritingOnlyOnce() = test { sources ->
        onCreate = {
            if (it == "cardio.csv") children(children(root).single().uri).single().uri else null
        }
        assertTrue(runCatching { SpreadsheetDocuments(this).publish(tree, sources) }.isFailure)
        assertEquals(1, writes)
        assertTrue(children(root).isEmpty())
    }

    @Test fun fullStorageCleansPartialsButNeverRecursivelyDeletesAnotherFile() = test { sources ->
        onWrite = {
            if (writes == 2) {
                create(children(root).single().uri, "text/csv", "unrelated.csv")
                throw IOException("Full")
            }
        }
        val error = runCatching { SpreadsheetDocuments(this).publish(tree, sources) }.exceptionOrNull()
        assertTrue(error is IOException)
        val folder = children(root).single()
        assertFalse(folder.uri in removed)
        assertEquals("unrelated.csv", children(folder.uri).single().name)
    }

    @Test fun revocationDuringAnExportStillAllowsAFreshRetry() = test { sources ->
        val writer = SpreadsheetDocuments(this)
        onWrite = { if (writes == 2) revoked = true }
        val error = runCatching { writer.publish(tree, sources) }.exceptionOrNull()
        assertTrue(error is SecurityException)
        revoked = false
        val partial = children(root).single()
        val fresh = writer.publish(tree, sources)
        assertNotEquals(partial.name, fresh)
        assertEquals(3, files(fresh).size)
        assertTrue(removed.isEmpty())
    }

    @Test fun cancellationStopsTheCopyAndRemovesPartials() = test { sources ->
        val writer = SpreadsheetDocuments(this)
        val error = runCatching {
            coroutineScope {
                onWrite = { cancel() }
                writer.publish(tree, sources)
            }
        }.exceptionOrNull()
        assertTrue(error is CancellationException)
        assertEquals(1, writes)
        assertTrue(children(root).isEmpty())
    }
}

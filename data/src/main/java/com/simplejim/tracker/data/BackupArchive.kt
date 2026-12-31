package com.simplejim.tracker.data

import android.util.JsonReader
import android.util.JsonToken
import android.util.JsonWriter
import androidx.sqlite.db.SupportSQLiteDatabase
import java.io.File
import java.io.FilterWriter
import java.io.InputStreamReader
import java.io.OutputStream
import java.io.RandomAccessFile
import java.io.Reader
import java.io.Writer
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.DigestInputStream
import java.security.DigestOutputStream
import java.security.MessageDigest
import java.util.Base64
import java.util.zip.CRC32
import java.util.zip.CheckedInputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

internal const val MAX_ARCHIVE_BYTES = 128L * 1024 * 1024
internal const val MAX_CONTENT_BYTES = 256L * 1024 * 1024
private const val MAX_ROW_CHARS = 24 * 1024 * 1024
private const val MANIFEST = "manifest.json"
private const val FORMAT_VERSION = 1L

private data class TableSummary(val rows: Long, val sha256: String)
private data class Manifest(val createdAt: Long, val tables: Map<BackupTable, TableSummary>)

private fun digest() = MessageDigest.getInstance("SHA-256")
private fun MessageDigest.finish() = Base64.getEncoder().encodeToString(digest())

/**
 * The ZIP comment is a SHA-256 checksum of all preceding bytes, including the
 * directory and manifest. It detects accidental damage. Only the encrypted
 * envelope authenticates a file, so even a matching ZIP is untrusted input.
 */
private const val COMMENT_BYTES = 44 // Base64 of 32 bytes
private const val DIRECTORY_END_BYTES = 22

private fun File.checksum(write: Boolean) {
    require(length() in (COMMENT_BYTES + DIRECTORY_END_BYTES).toLong()..MAX_ARCHIVE_BYTES)
    RandomAccessFile(this, if (write) "rw" else "r").use { file ->
        val end = ByteBuffer.allocate(DIRECTORY_END_BYTES).order(ByteOrder.LITTLE_ENDIAN)
        file.seek(length() - COMMENT_BYTES - DIRECTORY_END_BYTES)
        file.readFully(end.array())
        require(end.getInt(0) == 0x06054b50 && end.getShort(20).toInt() == COMMENT_BYTES)
        // Bound the central directory before asking ZipFile to allocate space for it.
        require(end.getShort(10).toInt() == backupTables.size + 1 && end.getInt(12) in 1..4096)
        require(end.getInt(16).toLong() + end.getInt(12) == file.filePointer - DIRECTORY_END_BYTES)

        file.seek(0)
        val hash = digest()
        val buffer = ByteArray(65536)
        var remaining = length() - COMMENT_BYTES
        while (remaining > 0) {
            val n = minOf(buffer.size.toLong(), remaining).toInt()
            file.readFully(buffer, 0, n)
            hash.update(buffer, 0, n)
            remaining -= n
        }
        val expected = hash.finish().toByteArray()
        if (write) file.write(expected) else {
            val found = ByteArray(COMMENT_BYTES)
            file.readFully(found)
            require(expected.contentEquals(found))
        }
    }
}

private class LimitedOutput(private val out: OutputStream, private var remaining: Long) : OutputStream() {
    override fun write(b: Int) {
        require(remaining-- > 0)
        out.write(b)
    }

    override fun write(b: ByteArray, off: Int, len: Int) {
        require(len <= remaining)
        remaining -= len
        out.write(b, off, len)
    }

    override fun close() = out.close()
}

// Do not produce a line that a reader of the same format must reject.
internal class RowWriter(out: Writer) : FilterWriter(out) {
    private var remaining = MAX_ROW_CHARS

    override fun write(c: Int) {
        require(remaining-- > 0)
        super.write(c)
    }

    override fun write(s: String, off: Int, len: Int) {
        remaining -= len
        require(remaining >= 0)
        super.write(s, off, len)
    }

    override fun write(cbuf: CharArray, off: Int, len: Int) {
        remaining -= len
        require(remaining >= 0)
        super.write(cbuf, off, len)
    }

    fun endRow() {
        write('\n'.code)
        remaining = MAX_ROW_CHARS
    }
}

internal fun SupportSQLiteDatabase.writeArchive(file: File, appVersion: String, encrypted: Boolean): BackupSummary {
    val summary = backupSummary()
    require(encrypted || summary.recoveryParts == 0L)
    require(appVersion.isNotBlank() && appVersion.length <= 256)
    validatePortableRows()
    ZipOutputStream(LimitedOutput(file.outputStream().buffered(), MAX_ARCHIVE_BYTES)).use { zip ->
        zip.setComment("0".repeat(COMMENT_BYTES))
        val output = LimitedOutput(zip, MAX_CONTENT_BYTES)
        val tables = backupTables.associateWith { table ->
            zip.putNextEntry(ZipEntry(table.fileName))
            val hash = digest()
            val writer = RowWriter(DigestOutputStream(output, hash).bufferedWriter())
            val count = table.write(this, writer)
            writer.flush()
            zip.closeEntry()
            TableSummary(count, hash.finish())
        }
        zip.putNextEntry(ZipEntry(MANIFEST))
        val json = JsonWriter(output.bufferedWriter()).beginObject()
        json.name("formatVersion").value(FORMAT_VERSION)
        json.name("appVersion").value(appVersion)
        json.name("createdAt").value(summary.createdAt)
        json.name("encrypted").value(encrypted)
        json.name("tables").beginObject()
        for ((table, entry) in tables) {
            json.name(table.name).beginObject()
            json.name("rows").value(entry.rows)
            json.name("sha256").value(entry.sha256)
            json.endObject()
        }
        json.endObject().endObject().flush()
        zip.closeEntry()
    }
    file.checksum(write = true)
    return summary
}

// Never trust the uncompressed size from the directory. Check the actual
// inflated byte count, including on devices where ZipFile does not enforce it.
private fun ZipFile.checkedStream(entry: ZipEntry) = object : CheckedInputStream(getInputStream(entry), CRC32()) {
    private var remaining = entry.size

    private fun checkSize(read: Int) {
        if (read < 0) require(remaining == 0L && checksum.value == entry.crc) else {
            remaining -= read
            require(remaining >= 0)
        }
    }

    override fun read() = super.read().also { checkSize(if (it < 0) -1 else 1) }
    override fun read(b: ByteArray, off: Int, len: Int) = super.read(b, off, len).also(::checkSize)
}

private fun ZipFile.manifest(encrypted: Boolean): Manifest {
    require(size() == backupTables.size + 1)
    var remaining = MAX_CONTENT_BYTES
    for (name in backupTables.map { it.fileName } + MANIFEST) {
        val entry = requireNotNull(getEntry(name))
        require(entry.name == name && entry.size in 0..remaining)
        remaining -= entry.size
    }
    val entry = getEntry(MANIFEST)
    require(entry.size in 1..16384)
    return JsonReader(InputStreamReader(checkedStream(entry), Charsets.UTF_8.newDecoder())).use { json ->
        json.beginObject()
        require(json.nextName() == "formatVersion" && json.integer() == FORMAT_VERSION)
        require(json.nextName() == "appVersion" && json.peek() == JsonToken.STRING)
        require(json.nextString().let { it.isNotBlank() && it.length <= 256 })
        require(json.nextName() == "createdAt")
        val createdAt = json.integer()
        require(json.nextName() == "encrypted" && json.nextBoolean() == encrypted)
        require(json.nextName() == "tables")
        json.beginObject()
        val tables = backupTables.associateWith { table ->
            require(json.nextName() == table.name)
            json.beginObject()
            require(json.nextName() == "rows")
            val count = json.integer()
            require(count >= 0 && (encrypted || table.name != "legacy_unreadable" || count == 0L))
            require(json.nextName() == "sha256" && json.peek() == JsonToken.STRING)
            TableSummary(count, json.nextString()).also { json.endObject() }
        }
        json.endObject()
        json.endObject()
        require(json.peek() == JsonToken.END_DOCUMENT)
        Manifest(createdAt, tables)
    }
}

// One JSON document at a time without readLine() allocating an entire untrusted
// entry. Require a final newline, including when the line spans multiple buffers.
private class Lines(private val source: Reader) : Reader() {
    private val buffer = CharArray(8192)
    private var next = 0
    private var end = 0
    private var complete = true
    private var chars = 0

    private fun available(): Boolean {
        if (next == end) {
            next = 0
            end = source.read(buffer)
        }
        return next < end
    }

    fun nextLine(): Boolean {
        require(complete)
        complete = false
        chars = 0
        return available()
    }

    override fun read(dst: CharArray, offset: Int, length: Int): Int {
        if (complete) return -1
        require(available())
        val start = next
        while (next < end && next - start < length) {
            if (buffer[next++] == '\n') {
                complete = true
                break
            }
        }
        chars += next - start
        require(chars <= MAX_ROW_CHARS)
        buffer.copyInto(dst, offset, start, next)
        return next - start
    }

    override fun close() = source.close()
}

private fun SupportSQLiteDatabase.readTable(zip: ZipFile, table: BackupTable, expected: TableSummary) {
    val entry = zip.getEntry(table.fileName)
    val hash = digest()
    val stream = DigestInputStream(zip.checkedStream(entry), hash)
    Lines(InputStreamReader(stream, Charsets.UTF_8.newDecoder())).use { lines ->
        var count = 0L
        while (lines.nextLine()) {
            require(++count <= expected.rows)
            val row = table.parse(JsonReader(lines))
            execSQL(table.insert, row.toTypedArray())
        }
        require(count == expected.rows && hash.finish() == expected.sha256)
    }
}

/** The caller must let failures escape the transaction, including on the preview database. */
internal fun SupportSQLiteDatabase.replaceArchive(file: File, encrypted: Boolean): BackupSummary {
    requireBackupReady()
    file.checksum(write = false)
    return ZipFile(file).use { zip ->
        val manifest = zip.manifest(encrypted)
        for (table in backupTables.asReversed()) execSQL("DELETE FROM ${table.name}")
        for ((table, summary) in manifest.tables) readTable(zip, table, summary)
        validatePortableRows()
        backupSummary().copy(createdAt = manifest.createdAt)
    }
}

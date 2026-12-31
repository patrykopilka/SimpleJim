package com.simplejim.tracker.data

import java.io.EOFException
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import javax.crypto.AEADBadTagException
import kotlin.random.Random
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class BackupCipherTest {
    @get:Rule val temp = TemporaryFolder()
    private val password = (UUID.randomUUID().toString() + " 🍐 Ż ").toCharArray()

    @Test
    fun zipRoundTripsAcrossManyChunksWithFreshSaltAndNonce() {
        val zip = temp.newFile()
        ZipOutputStream(zip.outputStream()).use { output ->
            output.putNextEntry(ZipEntry("invented.jsonl"))
            output.write(Random(123).nextBytes(200_000))
            output.closeEntry()
        }
        assertFalse(BackupCipher.encrypted(zip))
        val first = temp.newFile()
        val second = temp.newFile()
        BackupCipher.encrypt(zip, first, password)
        BackupCipher.encrypt(zip, second, password)
        assertTrue(BackupCipher.encrypted(first))
        val bytes = first.readBytes()
        val other = second.readBytes()
        assertArrayEquals("SJLOCK01".toByteArray(), bytes.copyOf(8))
        assertFalse(bytes.copyOfRange(8, 24).contentEquals(other.copyOfRange(8, 24)))
        assertFalse(bytes.copyOfRange(24, 32).contentEquals(other.copyOfRange(24, 32)))
        assertEquals(zip.length(), ByteBuffer.wrap(bytes).getLong(32))
        assertEquals(zip.length() + 40 + 4 * 16, first.length())
        val restored = temp.newFile()
        BackupCipher.decrypt(first, restored, password)
        assertArrayEquals(zip.readBytes(), restored.readBytes())
    }

    @Test
    fun wrongPasswordDamagedHeaderReorderedChunksAndBadLastTagLeaveNoPlaintext() {
        val zip = temp.newFile().apply { writeBytes(Random(21).nextBytes(2 * 65536)) }
        val encrypted = temp.newFile()
        BackupCipher.encrypt(zip, encrypted, password)
        val restored = File(temp.root, "restored")
        val existing = temp.root.listFiles()!!.toSet()
        fun reject(secret: CharArray) {
            assertThrows(AEADBadTagException::class.java) { BackupCipher.decrypt(encrypted, restored, secret) }
            assertEquals(existing, temp.root.listFiles()!!.toSet())
        }
        reject(password.dropLast(1).toCharArray())
        val original = encrypted.readBytes()
        for (offset in listOf(8, 24, 40, original.lastIndex)) {
            val damaged = original.clone()
            damaged[offset] = damaged[offset].inc()
            encrypted.writeBytes(damaged)
            reject(password)
        }
        val second = 40 + 65536 + 16
        encrypted.writeBytes(original.copyOf(40) + original.copyOfRange(second, original.size) + original.copyOfRange(40, second))
        reject(password)
        encrypted.writeBytes(original)
        BackupCipher.decrypt(encrypted, restored, password)
        assertArrayEquals(zip.readBytes(), restored.readBytes())
    }

    @Test
    fun lengthChangesCannotTurnTheFirstChunkIntoACompleteBackup() {
        val zip = temp.newFile().apply { writeBytes(ByteArray(65537)) }
        val encrypted = temp.newFile()
        BackupCipher.encrypt(zip, encrypted, password)
        val firstOnly = encrypted.readBytes().copyOf(40 + 65536 + 16)
        ByteBuffer.wrap(firstOnly).putLong(32, 65536)
        encrypted.writeBytes(firstOnly)
        assertTrue(BackupCipher.encrypted(encrypted))
        val destination = temp.newFile()
        assertThrows(AEADBadTagException::class.java) { BackupCipher.decrypt(encrypted, destination, password) }
        assertEquals(0L, destination.length())
    }

    @Test
    fun malformedLengthsUnknownVersionsAndOversizedFilesAreRejectedBeforeOpening() {
        val source = temp.newFile()
        val destination = temp.newFile()
        val header = ByteBuffer.allocate(40).put("SJLOCK01".toByteArray())
        fun reject(bytes: ByteArray) {
            source.writeBytes(bytes)
            assertThrows(IllegalArgumentException::class.java) { BackupCipher.encrypted(source) }
            assertThrows(IllegalArgumentException::class.java) { BackupCipher.decrypt(source, destination, password) }
        }
        for (size in listOf(-1L, 0L, MAX_ARCHIVE_BYTES + 1, Long.MAX_VALUE)) {
            reject(header.putLong(32, size).array())
        }
        val frame = header.putLong(32, 1).array() + ByteArray(17)
        reject(frame.copyOf(frame.size - 1))
        reject(frame.copyOf(frame.size + 1))
        reject(frame.clone().apply { this[7] = '2'.code.toByte() })
        source.writeBytes(frame.copyOf(17))
        assertThrows(EOFException::class.java) { BackupCipher.encrypted(source) }
        source.writeBytes(byteArrayOf(0x50, 0x4b, 0x03, 0x04))
        RandomAccessFile(source, "rw").use { it.setLength(MAX_ARCHIVE_BYTES + 1) }
        assertThrows(IllegalArgumentException::class.java) { BackupCipher.encrypted(source) }
        assertThrows(IllegalArgumentException::class.java) { BackupCipher.encrypt(source, destination, password) }
        assertEquals(0L, destination.length())
    }

    @Test
    fun invalidPasswordsCannotSilentlyProduceAnUnprotectedBackupOrOverwriteFiles() {
        val original = Random(22).nextBytes(20)
        val source = temp.newFile().apply { writeBytes(original) }
        val destination = temp.newFile()
        for (invalid in listOf(charArrayOf(), CharArray(1025), charArrayOf('\uD800'))) {
            assertThrows(IllegalArgumentException::class.java) { BackupCipher.encrypt(source, destination, invalid) }
        }
        assertEquals(0L, destination.length())
        assertThrows(IllegalArgumentException::class.java) { BackupCipher.encrypt(source, source, password) }
        assertArrayEquals(original, source.readBytes())
    }
}

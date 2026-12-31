package com.simplejim.tracker.data

import java.io.DataInputStream
import java.io.File
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

internal const val MAX_PASSWORD_CHARS = 1024

internal fun requireBackupPassword(password: CharArray) {
    require(password.size in 1..MAX_PASSWORD_CHARS)
    require(Charsets.UTF_8.newEncoder().canEncode(CharBuffer.wrap(password)))
}

internal object BackupCipher {
    private val magic = "SJLOCK01".toByteArray(Charsets.US_ASCII)
    private val zip = byteArrayOf(0x50, 0x4b, 0x03, 0x04)
    private const val SALT = 16
    private const val NONCE_PREFIX = 8
    private const val HEADER = 8 + SALT + NONCE_PREFIX + Long.SIZE_BYTES
    private const val CHUNK = 64 * 1024
    private const val TAG = 16
    private const val ROUNDS = 600_000
    const val MAX_FILE_BYTES = HEADER + MAX_ARCHIVE_BYTES + ((MAX_ARCHIVE_BYTES + CHUNK - 1) / CHUNK) * TAG

    // Classify only the container. The caller still has to validate the ZIP and its contents.
    fun encrypted(source: File): Boolean {
        val size = source.length()
        require(size in 1..MAX_FILE_BYTES)
        DataInputStream(source.inputStream()).use { input ->
            val prefix = ByteArray(zip.size).also(input::readFully)
            if (prefix.contentEquals(zip)) {
                require(size <= MAX_ARCHIVE_BYTES)
                return false
            }
            val header = prefix.copyOf(HEADER)
            input.readFully(header, prefix.size, HEADER - prefix.size)
            checkedLength(header, size)
            return true
        }
    }

    fun encrypt(source: File, destination: File, password: CharArray) {
        val size = source.length()
        require(size in 1..MAX_ARCHIVE_BYTES)
        val random = ByteArray(SALT + NONCE_PREFIX).also(SecureRandom()::nextBytes)
        val header = ByteBuffer.allocate(HEADER).put(magic).put(random).putLong(size).array()
        DataInputStream(source.inputStream()).use { input ->
            staged(destination) { output ->
                output.write(header)
                transform(Cipher.ENCRYPT_MODE, password, header, size, input, output)
            }
        }
    }

    fun decrypt(source: File, destination: File, password: CharArray) {
        DataInputStream(source.inputStream()).use { input ->
            val header = ByteArray(HEADER).also(input::readFully)
            val size = checkedLength(header, source.length())
            staged(destination) { output ->
                transform(Cipher.DECRYPT_MODE, password, header, size, input, output)
            }
        }
    }

    private fun checkedLength(header: ByteArray, fileSize: Long): Long {
        require(header.copyOf(magic.size).contentEquals(magic))
        val size = ByteBuffer.wrap(header).getLong(HEADER - Long.SIZE_BYTES)
        require(size in 1..MAX_ARCHIVE_BYTES)
        require(fileSize == HEADER + size + ((size + CHUNK - 1) / CHUNK) * TAG)
        return size
    }

    // Android providers may buffer a complete GCM message. Each chunk authenticates
    // the total length and uses its own index in the nonce to bind it to its position.
    private fun transform(
        mode: Int,
        password: CharArray,
        header: ByteArray,
        size: Long,
        input: DataInputStream,
        output: OutputStream,
    ) {
        val key = deriveKey(password, header.copyOfRange(magic.size, magic.size + SALT))
        val nonce = ByteBuffer.allocate(NONCE_PREFIX + Int.SIZE_BYTES)
            .put(header, magic.size + SALT, NONCE_PREFIX)
        val buffer = ByteArray(CHUNK + TAG)
        try {
            var remaining = size
            var index = 0
            while (remaining > 0) {
                val count = minOf(remaining, CHUNK.toLong()).toInt()
                val inputBytes = if (mode == Cipher.DECRYPT_MODE) count + TAG else count
                input.readFully(buffer, 0, inputBytes)
                nonce.putInt(NONCE_PREFIX, index++)
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(mode, key, GCMParameterSpec(TAG * 8, nonce.array()))
                cipher.updateAAD(header)
                val result = cipher.doFinal(buffer, 0, inputBytes)
                try {
                    output.write(result)
                } finally {
                    result.fill(0)
                }
                remaining -= count
            }
            require(input.read() == -1)
        } finally {
            buffer.fill(0)
        }
    }

    private fun deriveKey(password: CharArray, salt: ByteArray): SecretKeySpec {
        requireBackupPassword(password)
        val spec = PBEKeySpec(password, salt, ROUNDS, 256)
        try {
            val key = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
            return try {
                SecretKeySpec(key, "AES")
            } finally {
                key.fill(0)
            }
        } finally {
            spec.clearPassword()
        }
    }

    // Both paths belong to the app's private staging directory. Publish only after
    // all tags, including the last, have been verified.
    private fun staged(destination: File, write: (OutputStream) -> Unit) {
        require(!destination.exists() || (destination.isFile && destination.length() == 0L))
        val temp = File.createTempFile("backup-", ".part", destination.absoluteFile.parentFile)
        try {
            temp.outputStream().use(write)
            Files.move(temp.toPath(), destination.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } finally {
            temp.delete()
        }
    }
}

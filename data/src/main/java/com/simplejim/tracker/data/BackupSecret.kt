package com.simplejim.tracker.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.nio.ByteBuffer
import java.security.KeyStore
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Device-only wrapping for automatic backups. The file password remains portable. */
internal class BackupSecret(context: Context) {
    private val alias = context.packageName + ".backup.password.v1"

    fun protect(password: CharArray): String {
        requireBackupPassword(password)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key(create = true))
        val nonce = cipher.iv
        check(nonce.size == NONCE)
        val bytes = ByteBuffer.allocate(password.size * Char.SIZE_BYTES)
        return try {
            bytes.asCharBuffer().put(password)
            Base64.getEncoder().encodeToString(nonce + cipher.doFinal(bytes.array()))
        } finally {
            bytes.array().fill(0)
        }
    }

    fun reveal(wrapped: String): CharArray {
        require(wrapped.length <= (MAX_BYTES + 2) / 3 * 4)
        val data = Base64.getDecoder().decode(wrapped)
        require(data.size in (NONCE + TAG + Char.SIZE_BYTES)..MAX_BYTES)
        require(Base64.getEncoder().encodeToString(data) == wrapped)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(create = false), GCMParameterSpec(TAG * 8, data, 0, NONCE))
        val bytes = cipher.doFinal(data, NONCE, data.size - NONCE)
        return try {
            check(bytes.size % Char.SIZE_BYTES == 0)
            val chars = ByteBuffer.wrap(bytes).asCharBuffer()
            CharArray(chars.remaining()).also { chars.get(it) }
        } finally {
            bytes.fill(0)
        }
    }

    // Never replace a missing key when reading saved settings.
    private fun key(create: Boolean): SecretKey = synchronized(keyLock) {
        val store = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        if (store.containsAlias(alias)) return@synchronized store.getKey(alias, null) as SecretKey
        check(create)
        val spec = KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setKeySize(256)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .build()
        KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE).apply { init(spec) }.generateKey()
    }

    private companion object {
        val keyLock = Any()
        const val KEYSTORE = "AndroidKeyStore"
        const val NONCE = 12
        const val TAG = 16
        const val MAX_BYTES = NONCE + TAG + MAX_PASSWORD_CHARS * Char.SIZE_BYTES
    }
}

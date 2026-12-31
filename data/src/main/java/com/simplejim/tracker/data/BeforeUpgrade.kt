package com.simplejim.tracker.data

import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteDatabaseCorruptException
import java.io.File
import java.io.RandomAccessFile
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * The single app process calls this under the first-open lock, before Room or SQLite
 * can open the original. Include every journal that might hold committed history.
 * SQLite rebuilds shared memory from the WAL when we open only the disposable copy.
 */
internal fun saveBeforeEight(source: File, preferences: File, privateFiles: File): Int? {
    if (source.length() < 100) return null
    // user_version in the closed main file is only a hint. A WAL can contain a newer
    // committed version. onUpgrade requires the actual version of the verified copy.
    val header = RandomAccessFile(source, "r").use { file ->
        file.seek(60)
        file.readInt()
    }
    if (header !in 0..7) return null

    val complete = File(privateFiles, "${source.name}.before8")
    if (complete.isDirectory) return verifyCopy(File(complete, source.name))
    val pending = File(privateFiles, "${source.name}.before8.partial")
    // A previous process may have stopped halfway through a copy. Never remove a published one.
    if (pending.exists()) check(pending.deleteRecursively())
    check(pending.mkdir())
    try {
        source.copyAndSync(File(pending, source.name))
        for (suffix in listOf("-wal", "-journal")) {
            val sidecar = File(source.path + suffix)
            if (!Files.notExists(sidecar.toPath())) sidecar.copyAndSync(File(pending, sidecar.name))
        }
        val version = verifyCopy(File(pending, source.name))
        if (version !in 1..7) return null
        val settings = File(pending, "shared_prefs")
        check(settings.mkdir())
        for (key in listOf("comparison", "appearance", "set_reviews", "run_reviews", "bench_rollout")) {
            for (suffix in listOf(".xml", ".xml.bak")) {
                val input = File(preferences, key + suffix)
                if (!Files.notExists(input.toPath())) input.copyAndSync(File(settings, input.name))
            }
        }
        Files.move(pending.toPath(), complete.toPath(), StandardCopyOption.ATOMIC_MOVE)
        return version
    } finally {
        if (pending.exists()) pending.deleteRecursively()
    }
}

private fun File.copyAndSync(destination: File) {
    check(isFile)
    inputStream().use { input ->
        destination.outputStream().use { output ->
            check(input.copyTo(output) == length())
            output.fd.sync()
        }
    }
}

private fun verifyCopy(copy: File): Int {
    val flags = SQLiteDatabase.OPEN_READWRITE or SQLiteDatabase.NO_LOCALIZED_COLLATORS
    return SQLiteDatabase.openDatabase(copy.path, null, flags) {
        throw SQLiteDatabaseCorruptException("Could not verify upgrade copy")
    }.use { db ->
        db.rawQuery("PRAGMA quick_check", null).use { rows ->
            check(rows.moveToFirst() && rows.getString(0) == "ok" && !rows.moveToNext())
        }
        db.version
    }
}

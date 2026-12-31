package com.simplejim.tracker.data

import android.content.Context
import android.content.pm.ApplicationInfo
import android.net.Uri
import androidx.room.Room
import androidx.room.withTransaction
import androidx.sqlite.db.SupportSQLiteDatabase
import java.io.Closeable
import java.io.File
import java.io.FileNotFoundException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class BackupFailure(val problem: BackupProblem) : Exception()

/** Keep the picker result private and stable across a password prompt and configuration changes. */
class BackupInput internal constructor(
    internal val file: File,
    internal val digest: String,
    val encrypted: Boolean,
    internal val fromCloud: Boolean,
) : Closeable {
    override fun close() { file.delete() }
}

class RestorePreview internal constructor(
    val incoming: BackupSummary,
    val current: BackupSummary,
    internal val revision: BackupRevision,
    internal val input: BackupInput,
    internal val password: CharArray?,
) : Closeable {
    override fun close() {
        input.close()
        password?.fill('\u0000')
    }
}

/** Serializes folder changes, rotation and restore. Provider I/O never holds the live database lock. */
class BackupRepository(
    context: Context,
    private val database: WorkoutDatabase = WorkoutDatabase.getInstance(context),
    private val documents: BackupDocuments = AndroidDocuments(context),
) {
    private val app = context.applicationContext
    private val options = BackupOptionsFile(context.noBackupFilesDir)
    private val cache = File(context.cacheDir, "backup-work")
    private val cloud = File(context.filesDir, "cloud/latest.simplejim")
    private val incomingCloud = File(context.noBackupFilesDir, "android-restore.simplejim")
    private val secrets = BackupSecret(app)
    private val appVersion by lazy {
        app.packageManager.getPackageInfo(app.packageName, 0).versionName ?: "unknown"
    }

    private suspend fun <T> locked(action: suspend () -> T): T = withContext(Dispatchers.IO) {
        lock.withLock {
            if (cleared.add(cache.absolutePath)) cache.deleteRecursively()
            check(cache.isDirectory || cache.mkdirs())
            // Reserve Android's incoming copy before any new folder or password can replace it.
            // A newer folder backup must still be eligible for encrypted system backup.
            if (cloud.isFile && !incomingCloud.exists() && !options.read().ownsCloudCopy) {
                Files.move(cloud.toPath(), incomingCloud.toPath(), StandardCopyOption.ATOMIC_MOVE)
            }
            action()
        }
    }

    private suspend fun <T> live(action: SupportSQLiteDatabase.() -> T): T = database.withTransaction {
        with(database.openHelper.writableDatabase) {
            if (!recoveryComplete()) throw BackupFailure(BackupProblem.Recovery)
            action()
        }
    }

    suspend fun status(): BackupStatus = locked {
        val device = options.read()
        val latest = device.copies.firstOrNull()
        BackupStatus(device.folder, device.automatic, device.secret != null, latest?.date,
            latest?.encrypted == true, device.problem, incomingCloud.isFile)
    }

    suspend fun observe(onChange: suspend () -> Unit) {
        database.invalidationTracker.createFlow("backup_state", "recovery_state").collect { onChange() }
    }

    suspend fun automaticIfDue() = locked {
        val device = options.read()
        if (device.folder == null || !device.automatic) return@locked
        val pending = live {
            compileStatement("SELECT generation>completed FROM backup_state WHERE id='local'").use {
                it.simpleQueryForLong() == 1L
            }
        }
        if (pending) backup(device)
    }

    suspend fun chooseFolder(folder: Uri) = locked {
        live { requireRecoveryComplete() }
        val old = options.read()
        try {
            documents.grant(folder)
        } catch (_: Exception) {
            fail(old, BackupProblem.Access)
        }
        val next = if (old.folder == folder) old else old.copy(folder = folder, copies = emptyList())
        options.save(next)
        if (old.folder != folder) old.folder?.let {
            try {
                documents.release(it)
            } catch (_: SecurityException) {
                // The old folder grant was already revoked.
            }
        }
        backup(next)
    }

    suspend fun setAutomatic(enabled: Boolean) = locked {
        live { requireRecoveryComplete() }
        val next = options.read().copy(automatic = enabled)
        options.save(next)
        if (enabled && next.folder != null) backup(next)
    }

    suspend fun setPassword(password: CharArray?) = locked {
        val retained = live { backupSummary().recoveryParts }
        if (password == null && retained > 0) throw BackupFailure(BackupProblem.PasswordRequired)
        val device = options.read()
        val sealed = try {
            password?.let { secrets.protect(it) }
        } catch (_: Exception) {
            throw BackupFailure(BackupProblem.Password)
        }
        // Never leave our previous unprotected payload eligible for platform backup.
        if (device.ownsCloudCopy && cloud.exists()) check(cloud.delete())
        val next = device.copy(secret = sealed)
        options.save(next)
        if (next.folder != null) backup(next)
    }

    suspend fun backUpNow() = locked { backup(options.read()) }

    private fun fail(device: BackupOptions, problem: BackupProblem): Nothing {
        options.save(device.copy(problem = problem))
        throw BackupFailure(problem)
    }

    private suspend fun backup(device: BackupOptions) {
        try {
            val result = export(device, safety = null)
            val copies = listOf(result.receipt) + device.copies
            // Record the new good copy before retiring anything. Keep failed deletions for retry.
            val updated = device.copy(copies = copies, problem = null, ownsCloudCopy = result.staged)
            options.save(updated)
            live { acknowledgeBackup(result.revision.generation) }
            if (copies.size > 10) prune(updated)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            fail(options.read(), (failure as? BackupFailure)?.problem ?: BackupProblem.Write)
        }
    }

    private fun prune(device: BackupOptions) {
        val pending = device.copies.drop(10).filter { old ->
            try {
                // Do not remove a replacement file, even if the provider reused its ID.
                if (documents.read(old.uri).use { it.checkedCopy() } == old.digest) documents.remove(old.uri)
                false
            } catch (_: FileNotFoundException) {
                false
            } catch (_: Exception) {
                true
            }
        }
        options.save(device.copy(
            copies = device.copies.take(10) + pending,
            problem = if (pending.isEmpty()) null else BackupProblem.Cleanup,
        ))
    }

    private data class Export(val receipt: CopyReceipt, val revision: BackupRevision, val staged: Boolean)

    private suspend fun export(device: BackupOptions, safety: BackupRevision?): Export {
        if (device.folder == null) throw BackupFailure(BackupProblem.Folder)
        database.settings.flush()
        val encrypted = device.secret != null
        val work = Files.createTempDirectory(cache.toPath(), "out").toFile()
        try {
            val zip = File(work, "archive.zip")
            val (revision, summary) = live {
                val revision = backupRevision()
                if (safety != null && revision != safety) throw BackupFailure(BackupProblem.Changed)
                if (!encrypted && backupSummary().recoveryParts > 0) throw BackupFailure(BackupProblem.PasswordRequired)
                revision to writeArchive(zip, appVersion, encrypted)
            }
            val output = if (device.secret == null) zip else {
                val secret = try {
                    secrets.reveal(device.secret)
                } catch (_: Exception) {
                    throw BackupFailure(BackupProblem.Password)
                }
                try {
                    File(work, "encrypted").also {
                        BackupCipher.encrypt(zip, it, secret)
                        if (safety != null) {
                            val checked = File(work, "check.zip")
                            BackupCipher.decrypt(it, checked, secret)
                            check(checked.fingerprint() == zip.fingerprint())
                        }
                    }
                } finally {
                    secret.fill('\u0000')
                }
            }
            // Safety copies must actually restore before any existing data can be replaced.
            if (safety != null) check(validate(zip, encrypted) == summary)
            val date = Instant.ofEpochMilli(summary.createdAt).atZone(ZoneId.systemDefault()).format(dateFormat)
            val prefix = if (safety == null) "simplejim" else "simplejim-safety"
            val name = "$prefix-$date-${UUID.randomUUID().toString().take(8)}.simplejim"
            val receipt = documents.verifiedCopy(device, output, name, summary.createdAt)
            val staged = safety == null && stageCloudCopy(output, device)
            return Export(receipt, revision, staged)
        } finally {
            work.deleteRecursively()
        }
    }

    private fun stageCloudCopy(file: File, device: BackupOptions): Boolean {
        if (app.applicationInfo.flags and ApplicationInfo.FLAG_ALLOW_BACKUP == 0) return false
        if (!device.ownsCloudCopy && cloud.exists()) return false
        check(cloud.parentFile!!.isDirectory || cloud.parentFile!!.mkdirs())
        Files.move(file.toPath(), cloud.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        return true
    }

    suspend fun shareFile(): File = locked {
        live { requireRecoveryComplete() }
        val device = options.read()
        val last = checkNotNull(device.copies.firstOrNull())
        check(last.encrypted == (device.secret != null))
        val directory = File(cache, "share")
        directory.mkdirs()
        val file = File(directory, "simplejim-${UUID.randomUUID()}.simplejim")
        try {
            val digest = documents.read(last.uri).use { source -> file.outputStream().use { source.checkedCopy(it) } }
            check(digest == last.digest)
            file
        } catch (failure: Exception) {
            file.delete()
            throw failure
        }
    }

    /** Null selects the exact logical file Android supplied on a clean installation. */
    suspend fun open(uri: Uri?): BackupInput = locked {
        live { requireRecoveryComplete() }
        val file = File.createTempFile("input", ".simplejim", cache)
        try {
            val source = if (uri == null) {
                incomingCloud.inputStream()
            } else documents.read(uri)
            val digest = source.use { stream -> file.outputStream().use { stream.checkedCopy(it) } }
            BackupInput(file, digest, BackupCipher.encrypted(file), uri == null)
        } catch (_: Exception) {
            file.delete()
            throw BackupFailure(BackupProblem.InvalidFile)
        }
    }

    private suspend fun <T> BackupInput.unpack(password: CharArray?, block: suspend (File) -> T): T {
        if (file.fingerprint() != digest) throw BackupFailure(BackupProblem.InvalidFile)
        if (!encrypted) return block(file)
        val zip = File.createTempFile("decoded", ".zip", cache)
        try {
            try {
                BackupCipher.decrypt(file, zip, requireNotNull(password))
            } catch (_: Exception) {
                throw BackupFailure(BackupProblem.InvalidFile)
            }
            return block(zip)
        } finally {
            zip.delete()
        }
    }

    private suspend fun validate(zip: File, encrypted: Boolean): BackupSummary {
        val dir = Files.createTempDirectory(cache.toPath(), "check").toFile()
        try {
            val scratch = Room.databaseBuilder(app, WorkoutDatabase::class.java, File(dir, "check.db").path)
                .addCallback(WorkoutDatabase.INITIALIZE).build()
            try {
                return scratch.withTransaction {
                    scratch.openHelper.writableDatabase.replaceArchive(zip, encrypted)
                }
            } finally {
                scratch.close()
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    suspend fun preview(input: BackupInput, password: CharArray? = null): RestorePreview = locked {
        database.settings.flush()
        val (revision, current) = live { backupRevision() to backupSummary() }
        val summary = try {
            input.unpack(password) { validate(it, input.encrypted) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            throw BackupFailure(BackupProblem.InvalidFile)
        }
        RestorePreview(summary, current, revision, input, password?.copyOf())
    }

    suspend fun restore(preview: RestorePreview) = locked {
        val device = options.read()
        if (preview.input.encrypted && device.secret == null) throw BackupFailure(BackupProblem.PasswordRequired)
        preview.input.unpack(preview.password) { zip ->
            try {
                export(device, safety = preview.revision)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                val problem = (failure as? BackupFailure)?.problem ?: BackupProblem.SafetyCopy
                if (problem == BackupProblem.Changed) throw failure
                fail(device, problem)
            }
            database.settings.flush()
            live {
                if (backupRevision() != preview.revision) throw BackupFailure(BackupProblem.Changed)
                check(replaceArchive(zip, preview.input.encrypted) == preview.incoming)
                markBackupPending()
            }
        }
        // Once committed, never offer a repeat of this operation on a refresh error.
        withContext(NonCancellable) {
            if (preview.input.fromCloud) incomingCloud.delete()
            try {
                database.settings.reload()
            } catch (_: Exception) {
                // reload invalidates the cache on failure. Startup will re-read it before enabling writes.
            }
            preview.close()
        }
        Unit
    }

    private companion object {
        val lock = Mutex()
        val cleared = mutableSetOf<String>()
        val dateFormat: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd-HHmm")
    }
}

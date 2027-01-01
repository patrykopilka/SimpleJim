package com.simplejim.tracker.data

import android.net.Uri
import android.util.AtomicFile
import java.io.File
import org.json.JSONArray
import org.json.JSONObject

enum class BackupProblem { Folder, Password, Write, SafetyCopy, Changed, InvalidFile, Recovery, PasswordRequired, Access, Cleanup }

data class BackupStatus(
    val folder: Uri? = null,
    val automatic: Boolean = true,
    val protected: Boolean = false,
    val lastBackup: Long? = null,
    val lastProtected: Boolean = false,
    val problem: BackupProblem? = null,
    val cloudAvailable: Boolean = false,
)

internal data class BackupOptions(
    val folder: Uri? = null,
    val automatic: Boolean = true,
    val secret: String? = null,
    val copies: List<CopyReceipt> = emptyList(),
    val problem: BackupProblem? = null,
    val ownsCloudCopy: Boolean = false,
    val inactiveFolders: Map<Uri, List<CopyReceipt>> = emptyMap(),
) {
    // Keep receipts, including pending deletions, when releasing a folder's permission.
    // Only the active list is eligible for sharing and cleanup.
    fun selectFolder(next: Uri): BackupOptions {
        if (next == folder) return this
        val inactive = inactiveFolders.toMutableMap()
        if (folder != null && copies.isNotEmpty()) inactive[folder] = copies
        val previous = inactive.remove(next).orEmpty()
        return copy(folder = next, copies = previous, inactiveFolders = inactive)
    }
}

private fun JSONArray.receipts() = List(length()) { index ->
    val item = getJSONObject(index)
    CopyReceipt(Uri.parse(item.getString("uri")), item.getString("digest"),
        item.getLong("date"), item.getBoolean("protected"))
}

private fun List<CopyReceipt>.toJson() = JSONArray().also { array ->
    for (receipt in this) {
        array.put(JSONObject().put("uri", receipt.uri.toString()).put("digest", receipt.digest)
            .put("date", receipt.date).put("protected", receipt.encrypted))
    }
}

/** Never included in an archive. A bad file must stop the write, never silently turn off encryption. */
internal class BackupOptionsFile(directory: File) {
    private val file = AtomicFile(File(directory, "simplejim-backup.json"))

    fun read(): BackupOptions {
        if (!file.baseFile.exists() && !File(file.baseFile.path + ".bak").exists()) return BackupOptions()
        val json = JSONObject(file.openRead().bufferedReader().use { it.readText() })
        // Build 65 stored only the active folder's "copies" array.
        val inactive = if (json.has("inactiveFolders")) {
            val folders = json.getJSONObject("inactiveFolders")
            folders.keys().asSequence().associate { key -> Uri.parse(key) to folders.getJSONArray(key).receipts() }
        } else emptyMap()
        return BackupOptions(
            if (json.isNull("folder")) null else Uri.parse(json.getString("folder")),
            json.getBoolean("automatic"),
            if (json.getBoolean("protected")) json.getString("secret").also { check(it.isNotBlank()) } else null,
            json.getJSONArray("copies").receipts(),
            if (json.isNull("problem")) null else BackupProblem.valueOf(json.getString("problem")),
            json.getBoolean("ownsCloudCopy"),
            inactive,
        )
    }

    fun save(options: BackupOptions) {
        val json = JSONObject()
            .put("folder", options.folder?.toString())
            .put("automatic", options.automatic)
            .put("protected", options.secret != null)
            .put("secret", options.secret)
            .put("copies", options.copies.toJson())
            .put("problem", options.problem?.name)
            .put("ownsCloudCopy", options.ownsCloudCopy)
        if (options.inactiveFolders.isNotEmpty()) {
            val folders = JSONObject()
            for ((uri, receipts) in options.inactiveFolders) folders.put(uri.toString(), receipts.toJson())
            json.put("inactiveFolders", folders)
        }
        val bytes = json.toString().toByteArray()
        val out = file.startWrite()
        try {
            out.write(bytes)
            file.finishWrite(out)
        } catch (failure: Exception) {
            file.failWrite(out)
            throw failure
        }
        check(read() == options)
    }
}

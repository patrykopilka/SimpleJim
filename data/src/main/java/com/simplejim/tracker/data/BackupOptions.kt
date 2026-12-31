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
)

/** Never included in an archive. A bad file must stop the write, never silently turn off encryption. */
internal class BackupOptionsFile(directory: File) {
    private val file = AtomicFile(File(directory, "simplejim-backup.json"))

    fun read(): BackupOptions {
        if (!file.baseFile.exists() && !File(file.baseFile.path + ".bak").exists()) return BackupOptions()
        val json = JSONObject(file.openRead().bufferedReader().use { it.readText() })
        val copies = json.getJSONArray("copies")
        return BackupOptions(
            if (json.isNull("folder")) null else Uri.parse(json.getString("folder")),
            json.getBoolean("automatic"),
            if (json.getBoolean("protected")) json.getString("secret").also { check(it.isNotBlank()) } else null,
            List(copies.length()) { index ->
                val item = copies.getJSONObject(index)
                CopyReceipt(Uri.parse(item.getString("uri")), item.getString("digest"),
                    item.getLong("date"), item.getBoolean("protected"))
            },
            if (json.isNull("problem")) null else BackupProblem.valueOf(json.getString("problem")),
            json.getBoolean("ownsCloudCopy"),
        )
    }

    fun save(options: BackupOptions) {
        val json = JSONObject()
            .put("folder", options.folder?.toString())
            .put("automatic", options.automatic)
            .put("protected", options.secret != null)
            .put("secret", options.secret)
            .put("copies", JSONArray().apply {
                options.copies.forEach {
                    put(JSONObject().put("uri", it.uri.toString()).put("digest", it.digest)
                        .put("date", it.date).put("protected", it.encrypted))
                }
            })
            .put("problem", options.problem?.name)
            .put("ownsCloudCopy", options.ownsCloudCopy)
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

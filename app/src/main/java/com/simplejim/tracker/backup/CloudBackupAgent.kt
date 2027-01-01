package com.simplejim.tracker.backup

import android.app.backup.BackupAgent
import android.app.backup.BackupDataInput
import android.app.backup.BackupDataOutput
import android.app.backup.FullBackupDataOutput
import android.os.Build
import android.os.ParcelFileDescriptor
import androidx.annotation.RequiresApi

// Android 9–11 XML can require encryption, but cannot reject a simultaneous transfer flag.
// Accept only the documented cloud-only combination, including on future Android versions.
@RequiresApi(Build.VERSION_CODES.P)
internal fun encryptedCloudTransport(flags: Int) = flags == BackupAgent.FLAG_CLIENT_SIDE_ENCRYPTION_ENABLED

class CloudBackupAgent : BackupAgent() {
    override fun onFullBackup(data: FullBackupDataOutput) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && encryptedCloudTransport(data.transportFlags)) {
            super.onFullBackup(data)
        }
    }

    // fullBackupOnly keeps both backup and restore on Android's XML-filtered file path.
    override fun onBackup(oldState: ParcelFileDescriptor?, data: BackupDataOutput, newState: ParcelFileDescriptor) = Unit
    override fun onRestore(data: BackupDataInput, appVersionCode: Int, newState: ParcelFileDescriptor) = Unit
}

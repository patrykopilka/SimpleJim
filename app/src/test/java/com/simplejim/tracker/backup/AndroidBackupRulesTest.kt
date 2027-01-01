package com.simplejim.tracker.backup

import android.app.backup.BackupAgent
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element

class AndroidBackupRulesTest {
    @Test
    fun encryptionIsRequiredAndSimultaneousTransfersAreBlocked() {
        val encrypted = BackupAgent.FLAG_CLIENT_SIDE_ENCRYPTION_ENABLED
        assertTrue(encryptedCloudTransport(encrypted))
        assertFalse(encryptedCloudTransport(0))
        for (flag in listOf(BackupAgent.FLAG_DEVICE_TO_DEVICE_TRANSFER, BackupAgent.FLAG_CROSS_PLATFORM_DATA_TRANSFER_IOS)) {
            assertFalse(encryptedCloudTransport(flag))
            assertFalse(encryptedCloudTransport(flag or encrypted))
        }
    }

    @Test
    fun onlyReleaseOnAndroidNineOrLaterEnablesAutoBackup() {
        val main = xml("main/AndroidManifest.xml").child("application")
        assertEquals("@bool/allow_cloud_backup", main.getAttribute("android:allowBackup"))
        assertEquals("@xml/backup_rules", main.getAttribute("android:fullBackupContent"))
        assertEquals("@xml/data_extraction_rules", main.getAttribute("android:dataExtractionRules"))
        assertEquals(".backup.CloudBackupAgent", main.getAttribute("android:backupAgent"))
        assertEquals("true", main.getAttribute("android:fullBackupOnly"))
        for (variant in listOf("debug", "preview")) {
            val app = xml("$variant/AndroidManifest.xml").child("application")
            assertEquals("false", app.getAttribute("android:allowBackup"))
        }
        for ((directory, value) in mapOf("main/res/values" to "false", "release/res/values-v28" to "true")) {
            val option = xml("$directory/backup.xml").child("bool")
            assertEquals("allow_cloud_backup", option.getAttribute("name"))
            assertEquals(value, option.textContent)
        }
    }

    @Test
    fun cloudRulesAllowOnlyThePortableCopyAndNoDeviceTransfer() {
        val legacy = xml("release/res/xml-v28/backup_rules.xml")
        assertEquals("full-backup-content", legacy.tagName)
        assertOnlyCopy(legacy)
        assertEquals("clientSideEncryption", legacy.child("include").getAttribute("requireFlags"))
        val modern = xml("release/res/xml/data_extraction_rules.xml")
        assertEquals("data-extraction-rules", modern.tagName)
        val cloud = modern.child("cloud-backup")
        assertEquals("true", cloud.getAttribute("disableIfNoEncryptionCapabilities"))
        assertOnlyCopy(cloud)
        assertExcluded(modern.child("device-transfer"))
        assertTrue(modern.elements().all { it.tagName == "cloud-backup" || it.tagName == "device-transfer" })
    }

    @Test
    fun fallbackRulesExcludeEveryStorageDomain() {
        assertExcluded(xml("main/res/xml/backup_rules.xml"))
        val modern = xml("main/res/xml/data_extraction_rules.xml")
        assertExcluded(modern.child("cloud-backup"))
        assertExcluded(modern.child("device-transfer"))
    }

    private fun assertOnlyCopy(element: Element) {
        val rule = element.elements().single()
        assertEquals("include", rule.tagName)
        assertEquals("file", rule.getAttribute("domain"))
        assertEquals("cloud/latest.simplejim", rule.getAttribute("path"))
    }

    private fun assertExcluded(element: Element) {
        val domains = element.elements().map {
            assertEquals("exclude", it.tagName)
            assertEquals(".", it.getAttribute("path"))
            it.getAttribute("domain")
        }
        assertEquals(
            setOf("root", "file", "database", "sharedpref", "external", "device_root", "device_file",
                "device_database", "device_sharedpref"),
            domains.toSet(),
        )
    }

    private fun Element.child(tag: String) = elements().single { it.tagName == tag }
    private fun Element.elements() = (0 until childNodes.length).mapNotNull { childNodes.item(it) as? Element }
    private fun xml(path: String) = DocumentBuilderFactory.newInstance().apply {
        setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
    }.newDocumentBuilder().parse(File("src", path)).documentElement
}

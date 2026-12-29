import unittest
import xml.etree.ElementTree as ET

from check_preview import ANDROID, check_manifest


class PreviewTest(unittest.TestCase):
    def setUp(self):
        self.manifest = ET.fromstring("""
            <manifest xmlns:android="http://schemas.android.com/apk/res/android"
                package="com.simplejim.tracker.preview" android:versionCode="12">
                <application android:icon="@mipmap/test" android:allowBackup="false"/>
            </manifest>""")

    def test_preview(self):
        check_manifest(self.manifest, 12)

    def test_internet_permission(self):
        for tag in ["uses-permission", "uses-permission-sdk-23", "uses-permission-sdk-m"]:
            with self.subTest(tag=tag):
                permission = ET.SubElement(self.manifest, tag, {ANDROID + "name": "android.permission.INTERNET"})
                with self.assertRaisesRegex(ValueError, "INTERNET"):
                    check_manifest(self.manifest, 12)
                self.manifest.remove(permission)

    def test_real_package(self):
        self.manifest.set("package", "com.simplejim.tracker")
        with self.assertRaisesRegex(ValueError, "package"):
            check_manifest(self.manifest, 12)

    def test_wrong_version(self):
        with self.assertRaisesRegex(ValueError, "version"):
            check_manifest(self.manifest, 13)

    def test_debuggable(self):
        self.manifest.find("application").set(ANDROID + "debuggable", "true")
        with self.assertRaisesRegex(ValueError, "debuggable"):
            check_manifest(self.manifest, 12)


if __name__ == "__main__":
    unittest.main()

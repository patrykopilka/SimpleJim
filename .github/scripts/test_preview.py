import unittest
import xml.etree.ElementTree as ET

from check_preview import ANDROID, PREVIEW, check_manifest, room_schema
from preview_source import source_run


class PreviewTest(unittest.TestCase):
    def setUp(self):
        self.manifest = ET.fromstring("""
            <manifest xmlns:android="http://schemas.android.com/apk/res/android"
                package="com.simplejim.tracker.preview" android:versionCode="12">
                <application android:icon="@mipmap/test" android:allowBackup="false"/>
            </manifest>""")

    def test_preview(self):
        ET.SubElement(self.manifest, "uses-permission", {
            ANDROID + "name": PREVIEW + ".DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION",
        })
        check_manifest(self.manifest, 12)

    def test_internet_permission(self):
        self.reject_permission("INTERNET")

    def test_unexpected_permissions(self):
        for name in ("READ_CONTACTS", "SEND_SMS"):
            with self.subTest(name=name):
                self.reject_permission(name)

    def reject_permission(self, name):
        for tag in ["uses-permission", "uses-permission-sdk-23", "uses-permission-sdk-m"]:
            with self.subTest(tag=tag):
                permission = ET.SubElement(self.manifest, tag, {ANDROID + "name": "android.permission." + name})
                with self.assertRaisesRegex(ValueError, name):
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

    def test_room_identity_includes_layout_and_version(self):
        current, legacy = "a" * 32, "b" * 32
        source = f'object : RoomOpenDelegate(3, "{current}", "{legacy}")'
        self.assertEqual(room_schema(source), "3-" + current)
        self.assertEqual(room_schema(source.replace(current, legacy)), "3-" + legacy)
        self.assertEqual(room_schema(source.replace("(3", "(4")), "4-" + current)
        for bad in ("", source * 2, source.replace(current, "invalid")):
            with self.assertRaises(ValueError):
                room_schema(bad)


class SigningSourceTest(unittest.TestCase):
    def setUp(self):
        self.run_data = {
            "id": 123, "run_number": 12, "head_sha": "a" * 40, "head_branch": "item/test",
            "event": "pull_request", "path": ".github/workflows/android-verification.yml",
            "conclusion": "success", "head_repository": {"id": 10},
        }

    def test_same_repository(self):
        self.assertEqual(source_run(self.run_data, 10, "workflow_run", None)["run_number"], 12)

    def test_fork_requires_manual_review_of_exact_commit(self):
        sha = self.run_data["head_sha"]
        for event, reviewed in (("workflow_run", None), ("workflow_run", sha),
                                ("workflow_dispatch", ""), ("workflow_dispatch", "b" * 40)):
            with self.subTest(event=event, reviewed=reviewed), self.assertRaises(ValueError):
                source_run(self.run_data, 11, event, reviewed)
        self.assertEqual(source_run(self.run_data, 11, "workflow_dispatch", sha)["head_sha"], sha)

    def test_manual_signing_still_requires_a_verified_run(self):
        for change in ({"path": "other.yml"}, {"event": "push"}, {"conclusion": "failure"}):
            with self.subTest(change=change), self.assertRaises(ValueError):
                source_run(self.run_data | change, 10, "workflow_dispatch", None)


if __name__ == "__main__":
    unittest.main()

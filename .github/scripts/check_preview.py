"""Check the actual APK before signing, even if the PR changed the Gradle checks."""

import re
import subprocess
import sys
import xml.etree.ElementTree as ET
from pathlib import Path
from zipfile import ZipFile

ANDROID = "{http://schemas.android.com/apk/res/android}"
PREVIEW = "com.simplejim.tracker.preview"


def room_schema(generated):
    # Room passes the database version, current identity and legacy identity in this order.
    matches = re.findall(r'\bRoomOpenDelegate\(\s*([1-9][0-9]*)\s*,\s*"([0-9a-f]{32})"\s*,', generated)
    if len(matches) != 1:
        raise ValueError("Expected one Room schema. Check the generated WorkoutDatabase implementation.")
    return "-".join(matches[0])


def check_manifest(manifest, build_number):
    if manifest.get("package") != PREVIEW:
        raise ValueError("Unexpected package. Only SimpleJim Test can be signed.")
    if manifest.get(ANDROID + "versionCode") != str(build_number):
        raise ValueError("The APK version must match the build number.")
    if ANDROID + "sharedUserId" in manifest.attrib:
        raise ValueError("SimpleJim Test must have its own data.")
    for element in manifest:
        if element.tag.startswith("uses-permission"):
            name = element.get(ANDROID + "name")
            if name != PREVIEW + ".DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION":
                raise ValueError(f"Unexpected permission in SimpleJim Test: {name}")
    app = manifest.find("application")
    if app is None or app.get(ANDROID + "debuggable", "false") != "false":
        raise ValueError("Expected a non-debuggable application.")
    if app.get(ANDROID + "allowBackup") != "false" or not app.get(ANDROID + "icon"):
        raise ValueError("Test builds require their own icon and disabled backup.")


def check_apk(path, build_number):
    with ZipFile(path) as apk:
        if apk.namelist().count("AndroidManifest.xml") != 1:
            raise ValueError("Expected exactly one AndroidManifest.xml.")
        if any("private-standards" in name.split("/") for name in apk.namelist()):
            raise ValueError("Private exercise tables cannot be distributed.")
    xml = subprocess.check_output(["apkanalyzer", "manifest", "print", path])
    check_manifest(ET.fromstring(xml), build_number)
    badging = subprocess.check_output(["aapt2", "dump", "badging", path], text=True)
    if "application-label:'SimpleJim Test'" not in badging.splitlines():
        raise ValueError("Unexpected launcher label.")


if __name__ == "__main__":
    check_apk(sys.argv[1], sys.argv[2])
    if len(sys.argv) == 4:
        print(room_schema(Path(sys.argv[3]).read_text()))

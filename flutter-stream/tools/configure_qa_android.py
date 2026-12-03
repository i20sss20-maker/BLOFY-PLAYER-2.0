#!/usr/bin/env python3
"""Configure a generated Android host; never replace production during QA."""
from pathlib import Path
import re
import xml.etree.ElementTree as ET

p = Path("android/app/build.gradle.kts")
s = p.read_text()
for pattern, replacement in [
    (r'applicationId\s*=\s*"[^"]+"', 'applicationId = "tv.blofy.player.v2.stream.flutterqa"'),
    (r'minSdk\s*=\s*flutter.minSdkVersion', 'minSdk = 24'),
    (r'targetSdk\s*=\s*flutter.targetSdkVersion', 'targetSdk = 36'),
    (r'compileSdk\s*=\s*flutter.compileSdkVersion', 'compileSdk = 36'),
]:
    s, n = re.subn(pattern, replacement, s)
    assert n == 1, pattern
p.write_text(s)
a = "{http://schemas.android.com/apk/res/android}"
ET.register_namespace("android", a[1:-1])
p = Path("android/app/src/main/AndroidManifest.xml")
tree = ET.parse(p)
root = tree.getroot()
ET.SubElement(root, "uses-permission", {a+"name":"android.permission.INTERNET"})
ET.SubElement(root, "uses-feature", {a+"name":"android.software.leanback", a+"required":"false"})
ET.SubElement(root, "uses-feature", {a+"name":"android.hardware.touchscreen", a+"required":"false"})
app = root.find("application")
app.set(a+"label","BLOFY STREAM 57 QA")
app.set(a+"allowBackup","false")
app.set(a+"usesCleartextTraffic","false")
activity = app.find("activity")
f = ET.SubElement(activity,"intent-filter")
ET.SubElement(f,"action",{a+"name":"android.intent.action.MAIN"})
ET.SubElement(f,"category",{a+"name":"android.intent.category.LEANBACK_LAUNCHER"})
tree.write(p,encoding="utf-8",xml_declaration=True)

#!/usr/bin/env python3
"""Configure a generated Android host; never replace production during QA."""
from pathlib import Path
import re
import shutil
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
s += """
dependencies {
    implementation("androidx.media3:media3-exoplayer:1.8.0")
    implementation("androidx.media3:media3-exoplayer-hls:1.8.0")
    implementation("androidx.media3:media3-ui:1.8.0")
    implementation("androidx.media3:media3-datasource-okhttp:1.8.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
}
"""
p.write_text(s)
src = Path("android/app/src/main/kotlin/tv/blofy/player/v2/stream")
assert (src / "MainActivity.kt").exists()
for f in Path("native/android").glob("*.kt"):
    shutil.copyfile(f, src / f.name)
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
ET.SubElement(app, "activity", {a+"name":".StreamPlaybackActivity", a+"exported":"false",
    a+"theme":"@android:style/Theme.Material.NoActionBar", a+"configChanges":"orientation|screenSize|keyboardHidden"})
activity = app.find("activity")
f = ET.SubElement(activity,"intent-filter")
ET.SubElement(f,"action",{a+"name":"android.intent.action.MAIN"})
ET.SubElement(f,"category",{a+"name":"android.intent.category.LEANBACK_LAUNCHER"})
tree.write(p,encoding="utf-8",xml_declaration=True)

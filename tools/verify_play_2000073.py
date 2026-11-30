#!/usr/bin/env python3
"""Guard official Google Play TV builds against navigation regressions."""
from pathlib import Path
import re
import os
import sys
import xml.etree.ElementTree as ET

root = Path(__file__).resolve().parent.parent
stream_qa = sys.argv[1:] == ["--stream-5605-qa"]
assert not sys.argv[1:] or stream_qa, "Unknown audit mode"
manifest_path = "app/src/main/AndroidManifest.xml" if stream_qa else "app/src/play/AndroidManifest.xml"
manifest = ET.parse(root / manifest_path).getroot()
ns = "{http://schemas.android.com/apk/res/android}"
activities = manifest.findall("application/activity")
registered = {a.attrib.get(ns + "name") for a in activities}
required = {
    ".ui.player.PlayerActivity",
    ".ui.player.VlcFallbackActivity",
    ".ui.settings.LibraryDownloadActivity",
    ".ui.search.SectionSearchActivity",
    ".ui.login.CatalogLoadingActivity",
    ".ui.home.HomeActivity",
    ".ui.login.SplashActivity",
}
if stream_qa:
    required.update({".ui.search.AiChatActivity", ".ui.library.DownloadsActivity", ".core.update.AppUpdateActivity"})
missing = sorted(required - registered)
assert not missing, f"{manifest_path} misses reachable activities: {missing}"
# TV form-factor declarations are necessary (but not sufficient) for Play TV discovery.
app = manifest.find("application")
features = {e.attrib.get(ns + "name"): e.attrib.get(ns + "required") for e in manifest.findall("uses-feature")}
assert features.get("android.software.leanback") == "false", "TV compatibility declaration missing"
assert features.get("android.hardware.touchscreen") == "false", "TV must not require touch input"
assert app is not None and app.attrib.get(ns + "banner"), "Android TV app banner missing"
splash = next(a for a in activities if a.attrib.get(ns + "name") == ".ui.login.SplashActivity")
categories = {node.attrib.get(ns + "name") for filt in splash.findall("intent-filter") for node in filt.findall("category")}
assert "android.intent.category.LEANBACK_LAUNCHER" in categories, "TV launcher entry missing"
assert all(a.attrib.get(ns + "exported") == "false" for a in activities
           if a.attrib.get(ns + "name") != ".ui.login.SplashActivity")
app = manifest.find("application")
assert app is not None and app.attrib.get(ns + "allowBackup") == "false"
play_manifest = ET.parse(root / "app/src/play/AndroidManifest.xml").getroot()
assert play_manifest.find("uses-permission[@android:name='android.permission.REQUEST_INSTALL_PACKAGES']", {"android":"http://schemas.android.com/apk/res/android"}) is None, "Play must not request sideload permissions"
gradle = (root / "app/build.gradle.kts").read_text(encoding="utf-8")
if stream_qa:
    # Website STREAM candidate is not an official Play release. Verify the
    # distinct identity and its actual distribution manifest/routes.
    expected_version_code = "2000120"
    assert re.search(r'versionName\s*=\s*"2\.0\.0-rc07\.56\.0\.5"', gradle), "Wrong STREAM release name"
    assert re.search(r'create\("streamCodeOnly"\)\s*\{[\s\S]*?applicationIdSuffix\s*=\s*"\.stream"', gradle), "Missing STREAM package suffix"
    assert re.search(r'create\("streamCodeDemo"\)\s*\{[\s\S]*?applicationIdSuffix\s*=\s*"\.stream\.qa"', gradle), "Missing isolated QA package suffix"
else:
    expected_version_code = os.environ.get("BLOFY_EXPECTED_PLAY_VERSION_CODE", "2000073")
    assert expected_version_code in {"2000073", "2000074", "2000076", "2000077", "2000084", "2000085", "2000086", "2000087", "2000088"}, "Unexpected release baseline"
assert re.search(r"versionCode\s*=\s*" + expected_version_code + r"\b", gradle), (
    f"Audit must keep {'STREAM QA' if stream_qa else 'Google Play'} {expected_version_code} baseline"
)

# Check every activity targeted by a statically typed intent, including TV fallbacks.
# The own-APK updater is deliberately absent from Google Play; it routes to Play Store.
targets = set()
for source in (root / "app/src/main/java").rglob("*.kt"):
    code = source.read_text(encoding="utf-8")
    targets.update(re.findall(r"\b([A-Z]\w*Activity)\s*::\s*class\.java\b", code))
registered_short = {name.rsplit(".", 1)[-1] for name in registered}
exempt = set() if stream_qa else {"AppUpdateActivity"}
missing_routes = sorted(targets - registered_short - exempt)
assert not missing_routes, f"{manifest_path} omits statically referenced activities: {missing_routes}"
print(f"PASS: {'STREAM QA source identity and website manifest' if stream_qa else 'Play'} {expected_version_code} identity, {len(targets)} referenced Activity routes, non-exported screens, backup and install policy")

#!/usr/bin/env python3
"""Owner-side, read-only BLOFY STREAM final release audit.

Run on a generated source tree and candidate APK, with Android SDK build-tools
on PATH (or --build-tools). It does not sign, build, publish or contact servers.
A static PASS is not a substitute for owner device/account acceptance.
"""
import argparse
import hashlib
import importlib.util
import os
from pathlib import Path
import re
import shutil
import subprocess
import sys
from zipfile import ZipFile

PACKAGE = "tv.blofy.player.v2.stream"
CERT = "C3B98CCCD2F0C86809014ACD9368BF61C7004CFD419CD867B71FEF10BFA6255E"
# The last known Infinity official-package candidate was 2000142. Pass the
# actually deployed versionCode if it is higher; never permit a downgrade.
MIN_PREVIOUS_CODE = 2000142

def run(tool, *args):
    p = subprocess.run([str(tool), *map(str,args)], stdout=subprocess.PIPE,
                       stderr=subprocess.PIPE, text=True, errors="replace", timeout=120)
    if p.returncode:
        raise RuntimeError("tool verification failed")
    return p.stdout

def tool_path(name, folder):
    if folder:
        for variant in (name, name+".exe", name+".bat"):
            p=folder/variant
            if p.is_file(): return p
    for variant in (name, name+".exe", name+".bat"):
        p=shutil.which(variant)
        if p: return Path(p)
    raise RuntimeError("required Android build tool unavailable")

def main():
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("--apk",required=True,type=Path)
    p.add_argument("--source-root",required=True,type=Path,
                   help="Generated Android project, not the patch-generator repository")
    p.add_argument("--build-tools",type=Path)
    p.add_argument("--previous-version-code",type=int,default=MIN_PREVIOUS_CODE)
    p.add_argument("--owner-qa-only",action="store_true",help="Isolated owner QA, not release approval")
    args=p.parse_args()
    checks={}
    def result(name,ok):
        checks[name]=bool(ok)
        print(name+"="+("PASS" if ok else "FAIL"))
    try:
        apk=args.apk
        assert apk.is_file()
        sha=hashlib.sha256()
        with apk.open("rb") as f:
            for part in iter(lambda:f.read(1024*1024),b""): sha.update(part)
        print("APK_SHA256="+sha.hexdigest())
        aapt=tool_path("aapt",args.build_tools)
        signer=tool_path("apksigner",args.build_tools)
        badging=run(aapt,"dump","badging",apk)
        match=re.search(r"^package: name='([^']+)' versionCode='(\d+)'",badging,re.M)
        result("ORIGINAL_PACKAGE",bool(match and match[1]==PACKAGE))
        result("UPGRADE_VERSION_CODE",bool(match and int(match[2])>max(args.previous_version_code,MIN_PREVIOUS_CODE)))
        result("ANDROID_8_MIN_SDK",bool(re.search(r"^sdkVersion:'26'$",badging,re.M)))
        result("ANDROID_TV_LEANBACK",bool(re.search(r"^leanback-launchable-activity:",badging,re.M)))
        result("NOT_DEBUGGABLE",not bool(re.search(r"^application-debuggable",badging,re.M)))
        try:
            evidence=run(signer,"verify","--verbose","--print-certs",apk)
            certs=re.findall(r"Signer #\d+ certificate SHA-256 digest: ([0-9A-Fa-f:]+)",evidence)
            result("ORIGINAL_SINGLE_SIGNER",len(certs)==1 and certs[0].replace(":","").upper()==CERT)
        except RuntimeError:
            result("ORIGINAL_SINGLE_SIGNER",False)
        with ZipFile(apk) as z:
            names=set(z.namelist())
            result("BASELINE_PROFILE", "assets/dexopt/baseline.prof" in names)
            for abi in ("armeabi-v7a","arm64-v8a"):
                libs=[n.lower() for n in names if n.startswith("lib/"+abi+"/") and n.endswith(".so")]
                result("NATIVE_"+abi,any("ffmpeg" in n for n in libs) and any("vlc" in n for n in libs))
        src=args.source_root/"app/src/main/java/com/ipvio/stream"
        gate=(src/"BlofyAccountAdapter.kt").read_text(encoding="utf-8")
        result("PRODUCTION_GATE_EXPLICITLY_APPROVED",bool(re.search(r"\bRELEASE_APPROVED\s*=\s*true\b",gate)))
        result("EXACT_RUNTIME_SIGNER_GUARD","originalSigner(c)" in gate and CERT in gate)
        result("NO_TIMESHIFT",bool(re.search(r"fun wanted\([^\n]+\): Boolean = false",(src/"LiveTimeshift.kt").read_text(encoding="utf-8"))))
        result("ORIGINAL_LICENSE_PRESENT",(args.source_root/"LICENSE").is_file())
        result("CORRESPONDING_SOURCE_NOTICE",(args.source_root/"BLOFY-NOTICE.md").is_file())
        # The adult-only migration gate is still a known release blocker.
        profiles=(src/"BlofyLegacyProfilePlan.kt").read_text(encoding="utf-8")
        result("RESTRICTED_PROFILE_MIGRATION_NOT_ADULT_ONLY","activateAdult(" not in profiles)
    except (OSError,RuntimeError,AssertionError,subprocess.TimeoutExpired,ValueError):
        print("AUDIT_INPUT_OR_TOOL_ERROR=YES")
        print("STATIC_RELEASE_GATE=FAIL")
        return 2
    ok=bool(checks) and all(checks.values())
    print("STATIC_RELEASE_GATE="+("PASS" if ok else "FAIL"))
    # Deliberately never print RELEASE_READY=YES. Only observed end-to-end
    # production and physical-device acceptance can establish readiness.
    print("PHYSICAL_DEVICE_ACCEPTANCE=NOT_EVALUATED")
    print("LIVE_SUBSCRIPTION_ACCEPTANCE=NOT_EVALUATED")
    print("LEGACY_DATA_RECONCILIATION=NOT_EVALUATED")
    print("DEPENDENCY_LICENSE_COMPLIANCE=NOT_EVALUATED")
    print("PRODUCTION_DEPLOYED=NO")
    if args.owner_qa_only:
        # Keep the normal audit FAIL and independently verify the limited
        # exception against the same exact source and fail-closed guard.
        spec=importlib.util.spec_from_file_location("source_gate",Path(__file__).with_name("blofy-final-source-gate.py"))
        source_gate=importlib.util.module_from_spec(spec)
        spec.loader.exec_module(source_gate)
        source_checks=source_gate.check(args.source_root,args.previous_version_code)
        qa_ok=({name for name,passed in checks.items() if not passed}==
               {"RESTRICTED_PROFILE_MIGRATION_NOT_ADULT_ONLY"} and
               source_gate.owner_qa_permitted(args.source_root,source_checks))
        print("ISOLATED_OWNER_QA_APK_AUDIT="+("PASS" if qa_ok else "FAIL"))
        print("PUBLIC_RELEASE_APPROVED=NO")
        print("EXISTING_INSTALLATION_UPGRADE_APPROVED=NO")
        return 0 if qa_ok else 1
    return 0 if ok else 1

if __name__=="__main__":
    sys.exit(main())

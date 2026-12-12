#!/usr/bin/env python3
"""Read-only pre-sign gate for a generated BLOFY Android source tree.

Reports known BLOCKERS independently; no changes to source, APK, secrets,
user devices, or servers. This gate is necessary but not sufficient for
owner acceptance. It intentionally refuses the current internal preview.
"""
import argparse
import hashlib
import json
from pathlib import Path
import re
import sys

CERT = "C3B98CCCD2F0C86809014ACD9368BF61C7004CFD419CD867B71FEF10BFA6255E"
PACKAGE = "tv.blofy.player.v2.stream"

def check(root, previous):
    checks={}
    def read(path):
        p=root/path
        return p.read_text(encoding="utf-8") if p.is_file() else ""
    def add(key, passed):
        checks[key] = bool(passed)
    gradle=read("app/build.gradle.kts")
    def kotlin(name): return read("app/src/main/java/com/ipvio/stream/"+name+".kt")
    adapter=kotlin("BlofyAccountAdapter")
    guard=kotlin("BlofyOriginalUpgradeGuard")
    profiles=kotlin("BlofyLegacyProfilePlan")
    legacy=kotlin("BlofyOriginalContentLock")
    m=re.search(r"(?m)^\s*versionCode\s*=\s*(\d+)\s*$",gradle)
    add("original_application_id", bool(re.search(r'(?m)^\s*applicationId\s*=\s*"'+re.escape(PACKAGE)+r'"\s*$',gradle)))
    add("upgrade_version_code",bool(m and int(m[1])>max(previous,2000142)))
    add("android_8_min_sdk",bool(re.search(r"(?m)^\s*minSdk\s*=\s*26\s*$",gradle)))
    add("approved_paid_adapter",bool(re.search(r"\bRELEASE_APPROVED\s*=\s*true\b",adapter)))
    add("owner_certificate_guard",CERT in adapter and "originalSigner(c)" in adapter)
    add("no_adult_only_migration",bool(profiles and "activateAdult(" not in profiles and "legacy_adults_v1" not in profiles))
    add("no_known_child_or_content_pin_blocker",bool(guard and "Reason.CHILD_POLICY" not in guard and "Reason.CONTENT_PIN" not in guard))
    add("legacy_media_lock_present",bool(legacy and "requireAllowed(" in legacy))
    add("legacy_lock_used_before_protected_network","BlofyOriginalContentLock.requireAllowed(context,clean)" in kotlin("BlofyScopedPlayback"))
    add("local_timeshift_disabled",bool(re.search(r"fun wanted\([^\n]+\): Boolean = false",kotlin("LiveTimeshift"))))
    add("arm_playback_dependencies","media3-ffmpeg-decoder" in gradle and "libvlc-all" in gradle)
    add("license_and_notice",all((root/p).is_file() for p in ("LICENSE","BLOFY-NOTICE.md")))
    return checks

OWNER_QA_KNOWN_BLOCKERS = {
    "no_adult_only_migration", "no_known_child_or_content_pin_blocker"
}

def owner_qa_permitted(root, checks):
    # Never authorize public release. Only permit original-signature lab QA
    # if the two acknowledged migration gaps are the ONLY failing checks
    # and the runtime guard still refuses affected legacy installations.
    blockers = {name for name, ok in checks.items() if not ok}
    if blockers != OWNER_QA_KNOWN_BLOCKERS:
        return False
    src = root / "app/src/main/java/com/ipvio/stream"
    try:
        guard = (src / "BlofyOriginalUpgradeGuard.kt").read_text(encoding="utf-8")
        activity = (src / "MainActivity.kt").read_text(encoding="utf-8")
        plan = (src / "BlofyLegacyProfilePlan.kt").read_text(encoding="utf-8")
        deferred = (src / "BlofyDeferredChildGuard.kt").read_text(encoding="utf-8")
    except OSError:
        return False
    return all(x in guard for x in (
        'if(!BlofyAccountGate.originalSigner(c))return Reason.SIGNER',
        'if(!global.isNullOrBlank())return Reason.CONTENT_PIN',
        'if(adults.isEmpty())return Reason.CHILD_POLICY',
        'if(!BlofyDeferredChildGuard.reserved(children,ids,target.all))return Reason.CHILD_POLICY',
        'if(target.getInt("legacy_deferred_kids",-1)!=children.size)return Reason.PROFILE_MAPPING',
        'val floor=BlofyDeferredChildGuard.allocationFloor(target.all)?:return Reason.PROFILE_MAPPING',
        'if(target.getInt("next_profile_id",0)<plan.rows.size)return Reason.PROFILE_MAPPING',
        'if(!BlofyMigrationIdentity.matches(adults,ids,target.all))return Reason.PROFILE_MAPPING',
        'catch(_:Exception){Reason.INVALID_RECORD}'
    )) and all(x in plan for x in (
        'if(!globalPin.isNullOrBlank())return emptyList()',
        'if(plan.rows.singleOrNull{it.slot==plan.active}?.kids!=false)return emptyList()',
        'return plan.rows.filterNot{it.kids}'
    )) and all(x in deferred for x in (
        'if(children.any{!it.kids}||children.map{it.slot}.distinct().size!=children.size)return false',
        'return children.none{r->',
        'r.slot in ids||prefs.containsKey("legacy_id_"+r.slot)||',
        'prefs.containsKey("legacy_guest_"+r.slot)||prefs.containsKey("legacy_kids_"+r.slot)',
        'if(count !in 0..8)return null',
        'return floor.takeIf{it in 1..8&&it>=count}'
    )) and bool(re.search(
        r'BlofyOriginalUpgradeGuard\.reason\(this\)\?\.let\{[^}]*setContentView\(BlofyOriginalUpgradeGuard\.screen\(this,it\)\)\s*return\s*\}',
        activity, re.S))

def main():
    ap=argparse.ArgumentParser(description=__doc__)
    ap.add_argument("source",type=Path)
    ap.add_argument("--previous-version-code",required=True,type=int,
                    help="Actual deployed versionCode, not a guessed value")
    ap.add_argument("--json",type=Path)
    ap.add_argument("--owner-qa-only",action="store_true",help="Explicit isolated lab QA; never a public release")
    args=ap.parse_args()
    if args.previous_version_code<1 or not (args.source/"app/build.gradle.kts").is_file():
        print("INVALID_INPUT=YES")
        return 2
    checks=check(args.source,args.previous_version_code)
    for name,ok in checks.items():
        print(name.upper()+"="+("PASS" if ok else "BLOCKED"))
    blockers=[name for name,ok in checks.items() if not ok]
    # A source-only audit cannot authorize a release or access a signing key.
    report={"source_static_checks":checks,"blockers":blockers,
            "source_gate":"BLOCKED" if blockers else "PASS",
            "physical_device_acceptance":"NOT_EVALUATED",
            "production_subscription_acceptance":"NOT_EVALUATED",
            "original_data_migration_acceptance":"NOT_EVALUATED",
            "release_approved":False,"signing_performed":False}
    qa_ok=bool(args.owner_qa_only and owner_qa_permitted(args.source,checks))
    report["isolated_owner_qa_permitted"]=qa_ok
    report["legacy_installation_upgrade_approved"]=False
    if args.json:
        args.json.write_text(json.dumps(report,indent=2)+"\n",encoding="utf-8")
    print("SOURCE_GATE="+report["source_gate"])
    print("OWNER_RELEASE_APPROVED=NO")
    if args.owner_qa_only:
        print("ISOLATED_OWNER_QA_GATE="+("PASS" if qa_ok else "BLOCKED"))
        return 0 if qa_ok else 1
    return 1 if blockers else 0

if __name__=="__main__":
    sys.exit(main())

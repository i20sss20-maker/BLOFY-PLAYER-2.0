#!/usr/bin/env python3
"""Compare identical suites; existing failures remain visible and not release approval."""
from pathlib import Path
import sys
import xml.etree.ElementTree as ET

def results(directory):
    cases = {}
    for p in Path(directory).rglob("TEST-*.xml"):
        for t in ET.parse(p).getroot().iter("testcase"):
            key = (t.get("classname"), t.get("name"))
            result = "failed" if t.find("failure") is not None or t.find("error") is not None else (
                "skipped" if t.find("skipped") is not None else "passed")
            cases[key] = result
    if not cases:
        raise SystemExit("No test cases in " + directory)
    return cases

base, candidate = map(results, sys.argv[1:3])
new = sorted(k for k,v in candidate.items() if v == "failed" and base.get(k) != "failed")
old = sorted(k for k,v in candidate.items() if v == "failed" and base.get(k) == "failed")
missing = sorted(k for k,v in base.items() if k not in candidate or (v != "skipped" and candidate[k] == "skipped"))
fixed = sorted(k for k,v in base.items() if v == "failed" and candidate.get(k) == "passed")
for title, cases in [("New failures",new),("Existing failures",old),("Missing or newly skipped tests",missing),("Fixed failures",fixed)]:
    print(f"## {title}: {len(cases)}")
    for cls,name in cases: print(f"- {cls} :: {name}")
print(f"Baseline cases: {len(base)}; candidate cases: {len(candidate)}")
print("This comparison is diagnostic only. Existing failures still require triage.")
if new or missing: sys.exit(1)

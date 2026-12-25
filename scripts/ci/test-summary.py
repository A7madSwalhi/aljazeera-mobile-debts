#!/usr/bin/env python3
"""ملخص نتائج الاختبارات من ملفات JUnit XML.  test-summary.py <title> <dir>..."""
import pathlib
import sys
import xml.etree.ElementTree as ET

total = failed = skipped = 0
names = []
for folder in sys.argv[2:]:
    for file in sorted(pathlib.Path(folder).glob("*.xml")):
        for case in ET.parse(file).getroot().iter("testcase"):
            total += 1
            if case.find("skipped") is not None:
                skipped += 1
            if case.find("failure") is not None or case.find("error") is not None:
                failed += 1
                names.append(f"{case.get('classname')}: {case.get('name')}")
print(f"### {sys.argv[1]}\n\n| Total | Passed | Failed | Skipped |\n| --- | --- | --- | --- |")
print(f"| {total} | {total - failed - skipped} | {failed} | {skipped} |\n")
for name in names[:30]:
    print(f"- ❌ {name}")

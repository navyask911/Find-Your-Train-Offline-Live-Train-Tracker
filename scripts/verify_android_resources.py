#!/usr/bin/env python3
"""Validate Android resource XML and the declared 22-language locale catalog."""
from __future__ import annotations

import re
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
RES = ROOT / "android/app/src/main/res"
MANIFEST = ROOT / "android/app/src/main/AndroidManifest.xml"
LOCALE_CONFIG = RES / "xml/locales_config.xml"
DEFAULT_STRINGS = RES / "values/strings.xml"
TRANSLATIONS = ROOT / "src/i18n/translations.ts"


def main() -> int:
    parsed = 0
    for xml_file in sorted(RES.rglob("*.xml")):
        ET.parse(xml_file)
        parsed += 1

    config = ET.parse(LOCALE_CONFIG).getroot()
    android_ns = "{http://schemas.android.com/apk/res/android}"
    locales = [node.attrib.get(android_ns + "name", "") for node in config.findall("locale")]
    qualifiers = re.findall(r"androidQualifier:\s*'([^']+)'", TRANSLATIONS.read_text(encoding="utf-8"))
    if len(locales) != 22 or len(set(locales)) != 22:
        raise RuntimeError(f"Expected 22 unique locales in locales_config.xml, found {len(locales)}")
    if len(qualifiers) != 22 or len(set(qualifiers)) != 22:
        raise RuntimeError(f"Expected 22 unique web locale qualifiers, found {len(qualifiers)}")
    for qualifier in qualifiers:
        strings = RES / qualifier / "strings.xml"
        if not strings.is_file():
            raise FileNotFoundError(f"Missing Android translation resource: {strings.relative_to(ROOT)}")
        ET.parse(strings)

    manifest = ET.parse(MANIFEST).getroot()
    app = manifest.find("application")
    if app is None or app.attrib.get(android_ns + "supportsRtl") != "true":
        raise RuntimeError("AndroidManifest.xml must set android:supportsRtl=\"true\"")
    strings_root = ET.parse(DEFAULT_STRINGS).getroot()
    values = {node.attrib.get("name"): (node.text or "") for node in strings_root.findall("string")}
    disclaimer = "Privately maintained app; not affiliated with Indian Railways or IRCTC"
    if disclaimer not in values.get("disclaimer", ""):
        raise RuntimeError("Mandatory non-affiliation disclaimer is missing from default strings.xml")
    print(f"[resources] Parsed {parsed} XML files; validated {len(locales)} locales including Arabic RTL.")
    return 0


if __name__ == "__main__":
    try:
        raise SystemExit(main())
    except Exception as exc:
        print(f"[resources] ERROR: {exc}", file=sys.stderr)
        raise SystemExit(1)

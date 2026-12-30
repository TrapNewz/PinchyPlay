#!/usr/bin/env python3
"""Writes feather.json, the source that Feather, AltStore and SideStore can add.

tools/feather.py <PinchyPlay.ipa> <folder> [<what is new>]

The Publish button does this by itself and puts the file into this repository.
Without words of its own it takes the first lines about this version from NEWS.md.
"""
import json
import plistlib
import sys
import zipfile
from datetime import datetime, timezone
from pathlib import Path

HOME = "https://github.com/TrapNewz/PinchyPlay"
IPA = f"{HOME}/releases/download/feather/PinchyPlay.ipa"
ICON = "https://raw.githubusercontent.com/TrapNewz/PinchyPlay/main/app/Assets.xcassets/AppIcon.appiconset/light.png"

ipa, out = Path(sys.argv[1]), Path(sys.argv[2])
with zipfile.ZipFile(ipa) as archive:
    name = next(n for n in archive.namelist() if n.count("/") == 2 and n.endswith(".app/Info.plist"))
    about = plistlib.loads(archive.read(name))

out.mkdir(parents=True, exist_ok=True)
if len(sys.argv) > 3:
    news = sys.argv[3]
else:
    parts = (Path(__file__).parent.parent / "NEWS.md").read_text(encoding="utf-8").split("\n## ")
    part = next(p for p in parts if p.split("\n", 1)[0].strip() == about["CFBundleShortVersionString"])
    lines = [line for line in part.splitlines() if line.startswith("- ")]
    news = "\n".join(lines[:8] + (["- And more"] if len(lines) > 8 else []))

version = {
    "version": about["CFBundleShortVersionString"],
    "buildVersion": about["CFBundleVersion"],
    "date": datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"),
    "localizedDescription": news,
    "downloadURL": IPA,
    "size": ipa.stat().st_size,
    "minOSVersion": about["MinimumOSVersion"],
}
source = {
    "name": "PinchyPlay",
    "identifier": "com.trapnewz.rusttube.source",
    "subtitle": "Test versions of PinchyPlay",
    "iconURL": ICON,
    "website": HOME,
    "tintColor": "#e5482d",
    "apps": [
        {
            "name": "PinchyPlay",
            "bundleIdentifier": about["CFBundleIdentifier"],
            "developerName": "TrapNewz",
            "subtitle": "A fast video app, open source",
            "localizedDescription": (
                "Watches YouTube videos without ads, with a queue, captions and background play. "
                "Free and open source. A test version, not connected to YouTube or Google."
            ),
            "iconURL": ICON,
            "tintColor": "#e5482d",
            "category": "entertainment",
            "screenshotURLs": [],
            "versions": [version],
            "appPermissions": {"entitlements": [], "privacy": {}},
            # Older readers look for these here
            "version": version["version"],
            "versionDate": version["date"],
            "versionDescription": news,
            "downloadURL": version["downloadURL"],
            "size": version["size"],
        }
    ],
    "news": [],
}
(out / "feather.json").write_text(json.dumps(source, indent=2) + "\n", encoding="utf-8")
print(version["version"], version["size"], "->", out)

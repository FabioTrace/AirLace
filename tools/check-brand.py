#!/usr/bin/env python3
"""Verify branding and continuity pins without image dependencies."""
import hashlib
from pathlib import Path
root = Path(__file__).resolve().parents[1]
src = root / "app/src/main"
master = (root/"docs/branding/airlace-icon.webp").read_bytes()
assert hashlib.sha256(master).hexdigest() == "641cfe38a664caab1d5f450c33b8a7a72d71cd44a375dad9edde3badedc57084"
assert (src/"res/drawable-nodpi/airlace_icon.webp").read_bytes() == master
assert (src/"res/mipmap-nodpi/ic_launcher.webp").read_bytes() == master
assert (src/"res/drawable-nodpi/airlace_tv.webp").read_bytes() == (root/"docs/branding/airlace-tv.webp").read_bytes()
assert 'android:label="AirLace"' in (src/"AndroidManifest.xml").read_text()
assert "applicationId 'br.app.linkkeep'" in (root/"app/build.gradle").read_text()
assert (root/"signing/android-cert.sha256").read_text().strip() == "3c58862d8dbeb614f99d8db4121d5dd9d058635dff984a80f147ccfaad404b2a"
print("AirLace branding and signing continuity verified")

# Both clients pin the same public certificate used for the release envelope.
pin = (root/"signing/android-cert.sha256").read_text().strip()
assert pin in (src/"java/br/app/wifilivresp/UpdateTrust.java").read_text()
assert pin in (root/"windows/update.go").read_text()

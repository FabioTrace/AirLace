#!/usr/bin/env python3
"""Validate the approved AirLace assets and create the multi-size Windows icon.
Android uses the checked-in WebP artwork with a native adaptive mask.
"""
import argparse
import hashlib
from pathlib import Path
from PIL import Image

ROOT = Path(__file__).resolve().parents[1]
BRAND = ROOT / "docs/branding"
RES = ROOT / "app/src/main/res"
def verify():
    master = (BRAND / "airlace-icon.webp").read_bytes()
    banner = (BRAND / "airlace-tv.webp").read_bytes()
    assert hashlib.sha256(master).hexdigest() == "641cfe38a664caab1d5f450c33b8a7a72d71cd44a375dad9edde3badedc57084"
    for path in [RES/"drawable-nodpi/airlace_icon.webp", RES/"mipmap-nodpi/ic_launcher.webp"]:
        assert path.read_bytes() == master, path
    assert (RES/"drawable-nodpi/airlace_tv.webp").read_bytes() == banner
    with Image.open(BRAND/"airlace-icon.webp") as icon:
        assert icon.size == (256,256) and icon.mode == "RGBA"
    with Image.open(BRAND/"airlace-tv.webp") as image:
        assert image.size == (320,180)
def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--windows", action="store_true")
    args = parser.parse_args()
    verify()
    if args.windows:
        with Image.open(BRAND/"airlace-icon.webp") as source:
            source.convert("RGBA").save(ROOT/"windows/app.ico",format="ICO",
                sizes=[(n,n) for n in (16,24,32,48,64,128,256)])
        with Image.open(ROOT/"windows/app.ico") as result:
            assert {(16,16),(32,32),(256,256)}.issubset(result.ico.sizes())
    print("AirLace visual assets verified")
if __name__=="__main__":
    main()

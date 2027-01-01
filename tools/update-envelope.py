#!/usr/bin/env python3
"""Sign version-bound metadata for both official binaries, using the APK identity."""
import argparse
import base64
import hashlib
import json
from pathlib import Path
import re
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[1]
MAX_FILE = 128 * 1024 * 1024

def sha256(path):
    digest = hashlib.sha256()
    with path.open("rb") as src:
        for chunk in iter(lambda: src.read(128 * 1024), b""):
            digest.update(chunk)
    return digest.hexdigest()

def sign_envelope(version, version_code, tag, apk, exe, cert, identity, output):
    if not re.fullmatch(r"(0|[1-9][0-9]{0,5})(\.(0|[1-9][0-9]{0,5})){2}", version):
        raise ValueError("invalid release version")
    if version_code <= 0 or tag not in ("airlace-v"+version, "airlace-v"+version+"-preview"):
        raise ValueError("invalid release identity")
    pin = (ROOT / "signing/android-cert.sha256").read_text().strip()
    der = cert.read_bytes()
    if hashlib.sha256(der).hexdigest() != pin:
        raise ValueError("certificate pin mismatch")
    files = {}
    for path, expected in ((apk, "AirLace-v"+version+"-release.apk"), (exe, "AirLace-Windows-x64.exe")):
        if path.name != expected or not path.is_file() or not 0 < path.stat().st_size <= MAX_FILE:
            raise ValueError("invalid release artifact")
        files[path.name] = {"sha256": sha256(path), "size": path.stat().st_size}
    notes = (ROOT / "docs/PREVIA.md").read_text(encoding="utf-8")[:6000]
    payload = json.dumps({"schema": 1, "version": version, "versionCode": version_code,
        "tag": tag, "notes": notes, "files": files}, ensure_ascii=False, sort_keys=True,
        separators=(",", ":")).encode("utf-8")
    if len(payload) > 24000:
        raise ValueError("manifest too large")
    with tempfile.TemporaryDirectory(prefix="airlace-envelope-") as work:
        directory = Path(work)
        data = directory / "payload.json"
        sig = directory / "signature.bin"
        pub = directory / "public.pem"
        data.write_bytes(payload)
        # Decrypted key is never written to a file or printed.
        key = subprocess.run(["openssl", "pkcs12", "-in", str(identity), "-nocerts",
            "-nodes", "-passin", "env:LINKKEEP_RELEASE_PASSWORD"],
            capture_output=True, check=False)
        if key.returncode != 0:
            raise RuntimeError("release key could not be opened")
        signed = subprocess.run(["openssl", "dgst", "-sha256", "-sign", "/dev/stdin", str(data)],
            input=key.stdout, capture_output=True, check=False)
        del key
        if signed.returncode != 0:
            raise RuntimeError("manifest signing failed")
        sig.write_bytes(signed.stdout)
        pub.write_bytes(subprocess.check_output(["openssl", "x509", "-inform", "DER",
            "-in", str(cert), "-pubkey", "-noout"]))
        subprocess.run(["openssl", "dgst", "-sha256", "-verify", str(pub), "-signature",
            str(sig), str(data)], check=True)
        envelope = {"payload": base64.b64encode(payload).decode("ascii"),
            "signature": base64.b64encode(signed.stdout).decode("ascii"),
            "certificate": base64.b64encode(der).decode("ascii")}
        encoded = (json.dumps(envelope, sort_keys=True, separators=(",", ":")) + "\n").encode("ascii")
        if len(encoded) > 64 * 1024:
            raise ValueError("envelope too large")
        output.write_bytes(encoded)
    print("Signed update envelope verified against the permanent certificate")

if __name__ == "__main__":
    p = argparse.ArgumentParser()
    p.add_argument("--version", required=True)
    p.add_argument("--code", type=int, required=True)
    p.add_argument("--tag", required=True)
    for name in ("apk", "exe", "cert", "identity", "output"):
        p.add_argument("--"+name, type=Path, required=True)
    a = p.parse_args()
    sign_envelope(a.version, a.code, a.tag, a.apk, a.exe, a.cert, a.identity, a.output)

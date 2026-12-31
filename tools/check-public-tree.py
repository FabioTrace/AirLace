#!/usr/bin/env python3
"""Reject obvious private material from the public source tree."""
import re
import subprocess
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
files = subprocess.check_output(
    ["git", "ls-files", "-z"], cwd=ROOT
).decode("utf-8", errors="strict").split("\0")
blocked_dir = re.compile(r"(?i)(?:^|/)(?:diagnostics|private|local|artifacts|captures|screenshots)(?:/|$)")
blocked_name = re.compile(r"(?i)(?:^|/)(?:\d{2}-[^/]+\.(?:txt|csv)|ANTES-[^/]+|DEPOIS-[^/]+|HOME_[^/]+|\.env(?:\.[^/]+)?|local\.properties)$")
blocked_ext = re.compile(r"(?i)\.(?:log|har|pcap(?:ng)?|dmp|dump|apk|aab|idsig|exe|zip|tar(?:\.gz|\.xz)?|7z|b64|conf|ovpn|mobileconfig|jks|keystore|jceks|p12|pfx|pkcs12|key|pem|kdbx)(?:$|\.)")
secret_patterns = (
    re.compile(r"-----BEGIN (?:[A-Z0-9 ]+ )?PRIVATE KEY-----"),
    re.compile(r"\bgh[pousr]_[A-Za-z0-9]{20,}\b"),
    re.compile(r"\bgithub_pat_[A-Za-z0-9_]{30,}\b"),
    re.compile(r"(?i)\b[A-Z]:\\Users\\[^\\\r\n]+\\"),
)
errors = []
for name in files:
    if not name:
        continue
    if blocked_dir.search(name) or blocked_name.search(name) or blocked_ext.search(name):
        errors.append((name, "private file pattern"))
        continue
    path = ROOT / name
    if not path.is_file() or path.is_symlink():
        continue
    data = path.read_bytes()
    if b"\0" in data:
        continue
    try:
        content = data.decode("utf-8")
    except UnicodeDecodeError:
        continue
    for pattern in secret_patterns:
        if pattern.search(content):
            errors.append((name, "possible credential or personal path"))
            break

if errors:
    for name, reason in errors:
        print(f"{name}: {reason}")
    raise SystemExit("Public-tree privacy check failed.")
print("Public-tree privacy check passed.")

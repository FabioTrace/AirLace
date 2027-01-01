#!/usr/bin/env python3
"""Mirror a verified release without copying private Git history."""
import argparse
import base64
import hashlib
import json
import os
from pathlib import Path
import re
import subprocess
import tempfile

PUBLIC = "FabioTrace/AirLace"
PIN = "3c58862d8dbeb614f99d8db4121d5dd9d058635dff984a80f147ccfaad404b2a"
NOTE = """# Publicação e código-fonte

O repositório público recebe snapshots e releases oficiais verificadas. A esteira pública apenas compila e testa, sem identidade privada de assinatura. A partir de 2.4.2, AirLace-update.json autentica o APK e o EXE. Use os artefatos da seção Releases. Apenas este documento e o workflow público são adaptações da distribuição.
"""

def require(ok, message):
    if not ok:
        raise RuntimeError(message)

def run(args, env=None, data=None):
    p = subprocess.run(args, env=env, input=data, stdout=subprocess.PIPE, stderr=subprocess.PIPE)
    require(p.returncode == 0, f"{args[0]} {args[1]} failed ({p.returncode})")
    return p.stdout

def git(repo, *args, env=None, data=None):
    return run(["git", "-C", str(repo), *args], env, data)

def gh(env, *args):
    return run(["gh", *args], env)

def api(env, path):
    return json.loads(gh(env, "api", path))

def sha(path):
    with path.open("rb") as f:
        return hashlib.file_digest(f, "sha256").hexdigest()

def assets(release, expected, complete=True):
    require(release["prerelease"], "not a preview")
    found = {}
    for item in release["assets"]:
        name = item["name"]
        require(name in expected and name not in found, "unexpected asset")
        require(re.fullmatch(r"sha256:[a-f0-9]{64}", item["digest"] or "") and item["size"] > 0, "asset digest unavailable")
        found[name] = (item["digest"], item["size"])
    require(not complete or set(found) == set(expected), "incomplete release")
    return found

def verify_manifest(dist, version, code, tag):
    envelope = json.loads((dist/"AirLace-update.json").read_bytes())
    cert = base64.b64decode(envelope["certificate"], validate=True)
    payload = base64.b64decode(envelope["payload"], validate=True)
    sig = base64.b64decode(envelope["signature"], validate=True)
    require(hashlib.sha256(cert).hexdigest() == PIN, "wrong certificate")
    with tempfile.TemporaryDirectory() as d:
        p = Path(d)
        (p/"cert").write_bytes(cert); (p/"sig").write_bytes(sig); (p/"data").write_bytes(payload)
        (p/"pub").write_bytes(run(["openssl","x509","-inform","DER","-in",str(p/"cert"),"-pubkey","-noout"]))
        run(["openssl","dgst","-sha256","-verify",str(p/"pub"),"-signature",str(p/"sig"),str(p/"data")])
    m = json.loads(payload)
    require((m["schema"],m["version"],m["versionCode"],m["tag"]) == (1,version,code,tag), "signed version mismatch")
    require(set(m["files"]) == {"AirLace-v"+version+"-release.apk","AirLace-Windows-x64.exe"}, "wrong signed file set")
    for name, entry in m["files"].items():
        require(entry["sha256"] == sha(dist/name) and entry["size"] == (dist/name).stat().st_size, "signed file mismatch")

def public_workflow(raw):
    s = raw.decode("utf-8")
    cut = s.find("\n  sign:")
    require(cut >= 0, "workflow structure changed")
    s = s[:cut] + "\n"
    s = re.sub(r"(?ms)^on:\n.*?(?=^permissions:)", "on: workflow_dispatch\n\n", s)
    s = re.sub(r"(?m)^    if: startsWith\(github\.ref, .*\)\n", "", s)
    s = s.replace(' && "$GITHUB_REF_NAME" == "airlace-v$version"', '')
    require(not re.search(r"secrets\.|LINKKEEP_RELEASE_|AIRLACE_PUBLIC_TOKEN|(?m:^  (?:sign|publish|mirror):)|GITHUB_REF_NAME",s), "private workflow leaked")
    return s.encode()

def metadata(raw):
    s = raw.decode()
    version = re.search(r"(?m)^\s*versionName '([0-9]+\.[0-9]+\.[0-9]+)'",s)
    code = re.search(r"(?m)^\s*versionCode ([0-9]+)",s)
    require(version and code and "applicationId 'br.app.linkkeep'" in s,"wrong package/version")
    return version.group(1),int(code.group(1))

def snapshot(source, commit, dest):
    git(dest,"read-tree","--empty")
    seen = set()
    for entry in git(source,"ls-tree","-r","-z","--full-tree",commit).split(b"\0"):
        if not entry: continue
        left, raw_path = entry.split(b"\t",1)
        mode, kind, old = left.decode().split()
        path = raw_path.decode("ascii")
        require(re.fullmatch(r"[A-Za-z0-9._/-]+",path) and all(x not in ("",".","..",".git") for x in path.split("/")),"unsafe path")
        require(mode in ("100644","100755") and kind=="blob" and path.lower() not in seen,"unsupported Git entry")
        require(not re.search(r"(?i)(^|/)(diagnostics|private|local|artifacts|captures|screenshots)(/|$)|\.(log|har|pcap|dmp|dump|apk|aab|exe|zip|tar|7z|b64|conf|ovpn|jks|keystore|p12|pfx|key|pem)($|\.)",path),"private file")
        seen.add(path.lower())
        raw = git(source,"cat-file","blob",old)
        if path == ".github/workflows/airlace.yml":
            raw = public_workflow(raw)
        require(path != "docs/PUBLICACAO.md","unexpected publication note in source")
        blob = git(dest,"hash-object","-w","--no-filters","--stdin",data=raw).decode().strip()
        require(path==".github/workflows/airlace.yml" or blob==old,"source blob mismatch")
        git(dest,"update-index","--add","--cacheinfo",f"{mode},{blob},{path}")
    note=git(dest,"hash-object","-w","--no-filters","--stdin",data=NOTE.encode()).decode().strip()
    git(dest,"update-index","--add","--cacheinfo",f"100644,{note},docs/PUBLICACAO.md")
    return git(dest,"write-tree").decode().strip()

def lookup_release(env, tag):
    for item in json.loads(gh(env,"api",f"repos/{PUBLIC}/releases?per_page=100")):
        if item["tag_name"]==tag: return item
    return None

def main():
    p=argparse.ArgumentParser()
    p.add_argument("--source-repo",required=True)
    p.add_argument("--commit",required=True)
    p.add_argument("--tag",required=True)
    p.add_argument("--source",type=Path,default=Path.cwd())
    a=p.parse_args()
    require(re.fullmatch(r"[a-f0-9]{40}",a.commit),"invalid commit")
    source=a.source.resolve()
    version,code=metadata(git(source,"show",a.commit+":app/build.gradle"))
    tag="airlace-v"+version+"-preview"
    require(tag==a.tag and git(source,"show",a.commit+":signing/android-cert.sha256").decode().strip()==PIN,"source mismatch")
    public_token=os.environ.pop("AIRLACE_PUBLIC_TOKEN","")
    private_env=os.environ.copy()
    public_env=private_env.copy()
    if public_token: public_env["GH_TOKEN"]=public_token
    public_env.update(GIT_AUTHOR_NAME="AirLace",GIT_AUTHOR_EMAIL="maintainer@airlace.invalid",
                      GIT_COMMITTER_NAME="AirLace",GIT_COMMITTER_EMAIL="maintainer@airlace.invalid",GIT_TERMINAL_PROMPT="0")
    rel=api(private_env,f"repos/{a.source_repo}/releases/tags/{tag}")
    require(not rel["draft"] and api(private_env,f"repos/{a.source_repo}/commits/{tag}")["sha"]==a.commit,"source release mismatch")
    expected=["AirLace-v"+version+"-release.apk","AirLace-Windows-x64.exe","AirLace-update.json","Migrar-AirLace.cmd","NOTICE-Windows.txt","SHA256SUMS.txt"]
    digests=assets(rel,expected)
    with tempfile.TemporaryDirectory(prefix="airlace-public-") as tmp:
        tmp=Path(tmp);dist=tmp/"dist";dist.mkdir()
        gh(private_env,"release","download",tag,"--repo",a.source_repo,"--dir",str(dist))
        for name,(digest,size) in digests.items():
            require("sha256:"+sha(dist/name)==digest and (dist/name).stat().st_size==size,"asset integrity failure")
        verify_manifest(dist,version,code,tag)
        dest=tmp/"public"
        run(["git","clone","--no-checkout","--single-branch","--branch","main","--depth","1","https://github.com/"+PUBLIC+".git",str(dest)],public_env)
        head=git(dest,"rev-parse","HEAD").decode().strip()
        previous=git(dest,"rev-parse","HEAD^{tree}").decode().strip()
        old_version,old_code=metadata(git(dest,"show","HEAD:app/build.gradle"))
        tree=snapshot(source,a.commit,dest)
        require(old_code<=code and (old_code!=code or previous==tree),"conflicting/newer public version")
        if tree!=previous:
            require(api(public_env,f"repos/{PUBLIC}/commits/airlace-v{old_version}-preview")["sha"]==head,"public main changed independently")
            commit=git(dest,"-c","commit.gpgsign=false","commit-tree",tree,"-p",head,"-m","AirLace "+version+" verified snapshot",env=public_env).decode().strip()
            git(dest,"-c","credential.helper=","-c","credential.helper=!gh auth git-credential","push","origin",commit+":refs/heads/main",env=public_env)
        else:
            commit=head
        require(api(public_env,f"repos/{PUBLIC}/commits/main")["sha"]==commit,"public main changed")
        current=lookup_release(public_env,tag)
        if current is None:
            notes=tmp/"notes.md";notes.write_bytes(git(source,"show",a.commit+":docs/PREVIA.md"))
            gh(public_env,"release","create",tag,"--repo",PUBLIC,"--draft","--prerelease","--target",commit,"--title","AirLace v"+version,"--notes-file",str(notes))
            current=lookup_release(public_env,tag)
        require(current is not None and current["target_commitish"]==commit,"wrong public release target")
        found=assets(current,expected,complete=not current["draft"])
        require(all(digests[n]==v for n,v in found.items()),"existing public asset differs")
        if current["draft"]:
            missing=[str(dist/n) for n in expected if n not in found]
            if missing: gh(public_env,"release","upload",tag,*missing,"--repo",PUBLIC)
            require(assets(lookup_release(public_env,tag),expected)==digests,"draft assets incomplete")
            gh(public_env,"release","edit",tag,"--repo",PUBLIC,"--draft=false")
        final=api(public_env,f"repos/{PUBLIC}/releases/tags/{tag}")
        require(not final["draft"] and assets(final,expected)==digests and api(public_env,f"repos/{PUBLIC}/commits/{tag}")["sha"]==commit,"public verification failed")
        print("Verified public release: https://github.com/"+PUBLIC+"/releases/tag/"+tag)

if __name__=="__main__":
    main()

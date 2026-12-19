"""Build the signed update transport from a packaged plugin and signed APK.

The original Android signing key is never stored in the repository. OpenSSL
reads its passphrase from a local file; no plaintext key is written to disk.
"""
import argparse, base64, hashlib, json, os, subprocess, zipfile, re
from pathlib import Path

def b64(data): return base64.b64encode(data).decode("ascii")
def digest(data): return hashlib.sha256(data).hexdigest()
def jsonbytes(obj): return json.dumps(obj, ensure_ascii=False, separators=(",", ":"), sort_keys=True).encode("utf-8")
def main():
    parser = argparse.ArgumentParser(description=__doc__)
    for name in ("plugin", "apk", "keystore", "password-file", "notes", "output"):
        parser.add_argument("--"+name, required=True, type=Path)
    parser.add_argument("--version-code", type=int, required=True)
    parser.add_argument("--channel", choices=("stable","beta"), default="stable")
    parser.add_argument("--manifest-output", type=Path)
    args = parser.parse_args()
    with zipfile.ZipFile(args.plugin) as z:
        names=z.namelist()
        if len(set(n.lower() for n in names))!=len(names) or any(n.startswith("/") or "\\" in n or ".." in n.split("/") for n in names):
            raise ValueError("Unsafe ZIP")
        files={n:b64(z.read(n)) for n in names}
        plugin=json.loads(z.read("manifest.json"))
    desktop=jsonbytes(files); apk=args.apk.read_bytes(); notes=args.notes.read_text("utf-8").strip()
    if len(notes)>4000 or len(apk)>24*1024*1024 or len(desktop)>16*1024*1024 or not re.fullmatch(r"\d+\.\d+\.\d+",plugin["version"]):
        raise ValueError("Package exceeds limits")
    manifest=jsonbytes(dict(schema=1,channel=args.channel,pluginId=plugin["id"],packageId="de.eaglemobile.viewer",version=plugin["version"],versionCode=args.version_code,notes=notes,desktopSha256=digest(desktop),desktopBytes=len(desktop),apkSha256=digest(apk),apkBytes=len(apk)))
    # OpenSSL pkey reads the key from a pipe. OpenSSL dgst reads only the
    # manifest file; a private key is never written to disk.
    key=subprocess.run(["openssl","pkcs12","-in",str(args.keystore),"-nocerts","-nodes","-passin","file:"+str(args.password_file)],check=True,stdout=subprocess.PIPE,stderr=subprocess.PIPE).stdout
    import tempfile
    with tempfile.TemporaryDirectory() as work:
        mf=Path(work)/"manifest.json";mf.write_bytes(manifest)
        signature=subprocess.run(["openssl","dgst","-sha256","-sign","/dev/stdin",str(mf)],input=key,check=True,stdout=subprocess.PIPE,stderr=subprocess.PIPE).stdout
    args.output.parent.mkdir(parents=True,exist_ok=True)
    args.output.write_bytes(jsonbytes(dict(manifest=b64(manifest),signature=b64(signature),desktop=b64(desktop),apk=b64(apk))))
    if args.manifest_output:
        args.manifest_output.parent.mkdir(parents=True,exist_ok=True)
        args.manifest_output.write_bytes(jsonbytes(dict(manifest=b64(manifest),signature=b64(signature))))
    print(f"{args.output.name}: {args.output.stat().st_size} bytes, v{plugin['version']}")
if __name__=="__main__": main()

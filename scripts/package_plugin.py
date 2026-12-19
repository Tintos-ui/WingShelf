"""Create a deterministic .eagleplugin ZIP from the current Windows plugin."""
from pathlib import Path
import json
import re
import zipfile
ROOT = Path(__file__).resolve().parents[1]
PLUGIN = ROOT / "plugins/mobile-connect"
VERSION = json.loads((PLUGIN / "manifest.json").read_text(encoding="utf-8"))["version"]
if not re.fullmatch(r"\d+\.\d+\.\d+", VERSION):
    raise ValueError("Invalid version")
files = [PLUGIN / p for p in ("index.html", "logo.png", "manifest.json", "style.css")]
files += sorted((PLUGIN / "js").glob("*.cjs")) + sorted((PLUGIN / "js").glob("*.js"))
files += [p for p in (PLUGIN / "viewer").iterdir()
          if p.is_file() and (p.suffix in {".mjs", ".cmd", ".ps1"} or p.name == "package.json")]
for dirname in ("public", "vendor"):
    files += [p for p in (PLUGIN / "viewer" / dirname).rglob("*") if p.is_file()]
allowed = {".js", ".cjs", ".mjs", ".json", ".html", ".css", ".png", ".svg", ".cmd", ".ps1", ".txt"}
for f in files:
    if f.is_symlink() or f.suffix not in allowed or f.name.lower() in {"config.json", "settings.json"}:
        raise ValueError(f"Unexpected package entry: {f.relative_to(PLUGIN)}")
OUT = ROOT / "dist" / f"Eagle-Mobile-Connect-v{VERSION}.eagleplugin"
OUT.parent.mkdir(exist_ok=True)
with zipfile.ZipFile(OUT, "w", compression=zipfile.ZIP_DEFLATED, compresslevel=9) as z:
    for f in sorted(set(files)):
        info = zipfile.ZipInfo(f.relative_to(PLUGIN).as_posix(), date_time=(1980,1,1,0,0,0))
        info.compress_type = zipfile.ZIP_DEFLATED
        info.external_attr = 0o100644 << 16
        z.writestr(info, f.read_bytes(), compresslevel=9)
print(f"{OUT} ({len(set(files))} files)")

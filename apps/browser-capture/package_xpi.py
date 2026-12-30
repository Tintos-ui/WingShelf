"""Build a reproducible unsigned developer XPI without test or build files."""
import argparse
import hashlib
import io
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parent
FILES = ("manifest.json", "popup.html", "popup.css", "popup.mjs", "capture.mjs")


def package():
    data = io.BytesIO()
    with zipfile.ZipFile(data, "w", compression=zipfile.ZIP_STORED) as archive:
        for name in FILES:
            entry = zipfile.ZipInfo(name, (1980, 1, 1, 0, 0, 0))
            entry.create_system = 3
            entry.external_attr = 0o100644 << 16
            archive.writestr(entry, (ROOT / name).read_bytes())
    return data.getvalue()


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("output", type=Path)
    output = parser.parse_args().output.resolve()
    if output.suffix != ".xpi" or output.is_relative_to(ROOT.parents[1]):
        parser.error("Choose a new .xpi path outside the checkout")
    data = package()
    with output.open("xb") as file:
        file.write(data)
    print(hashlib.sha256(data).hexdigest(), output.name)

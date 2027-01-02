"""Offline control only. No MPD fetching or Android runtime."""
from array import array
import json
from pathlib import Path
import subprocess
import tempfile


def run(*args):
    return subprocess.check_output(args, timeout=10)


def packets(path, track):
    records = json.loads(run("ffprobe", "-v", "error", "-protocol_whitelist", "file",
                             "-select_streams", track, "-show_packets", "-show_data_hash",
                             "sha256", "-of", "json", path))
    return [packet["data_hash"] for packet in records["packets"]]


def ffmpeg(*args):
    return run("ffmpeg", "-nostdin", "-v", "error", "-xerror", "-protocol_whitelist", "file", *args)


with tempfile.TemporaryDirectory() as root:
    video, audio, joined = [Path(root) / name for name in ("v.mp4", "a.mp4", "joined.mp4")]
    for track, target in enumerate((video, audio)):
        pieces = (f"init-{track}", f"part-{track}-1", f"part-{track}-2")
        target.write_bytes(b"".join(Path("fixture", p + ".m4s").read_bytes() for p in pieces))
    ffmpeg("-i", video, "-protocol_whitelist", "file", "-i", audio,
           "-map", "0:v", "-map", "1:a", "-c", "copy", joined)
    for source, track, count in ((video, "v", 24), (audio, "a", 94)):
        hashes = packets(source, track)
        if len(hashes) != count or hashes != packets(joined, track):
            raise ValueError("Packet mismatch")
    pixels = ffmpeg("-i", joined, "-map", "0:v", "-pix_fmt", "gray", "-f", "rawvideo", "-")
    pcm = array("h", ffmpeg("-i", joined, "-map", "0:a", "-ac", "1", "-ar", "48000", "-f", "s16le", "-"))
    if len(pixels) != 24 * 160 * 96 or pixels[:15360] == pixels[-15360:]:
        raise ValueError("Expected 24 moving frames")
    # Hysteresis avoids counting AAC noise in the encoder padding as extra cycles.
    armed = False
    peaks = []
    for i, sample in enumerate(pcm):
        if sample < -1000:
            armed = True
        elif sample > 1000 and armed:
            peaks.append(i)
            armed = False
    hz = (len(peaks) - 1) * 48000 / (peaks[-1] - peaks[0]) if len(peaks) > 1 else 0
    if not (1.95 <= len(pcm) / 48000 <= 2.02 and len(peaks) >= 850 and 435 <= hz <= 445):
        raise ValueError("Expected a 440 Hz tone")
    print(f"FFmpeg control: 24 AVC + 94 AAC packet hashes matched, 24 frames, {len(pcm)} samples, {hz:.1f} Hz")

"""Independent MP4 reference, or verify Android copies of these deterministic inputs."""
import argparse
import hashlib
import json
import subprocess
import tempfile
from pathlib import Path


def run(*args):
    return subprocess.check_output([str(arg) for arg in args])


def media(*args):
    return run("ffmpeg", "-v", "error", "-nostdin", "-xerror", *args)


def digest(file):
    with file.open("rb") as stream:
        return hashlib.file_digest(stream, "sha256").hexdigest()


def probe(file):
    return json.loads(run("ffprobe", "-v", "error", "-show_streams", "-of", "json", file))["streams"]


def packets(file, track):
    rows = json.loads(run("ffprobe", "-v", "error", "-select_streams", track,
                          "-show_packets", "-show_data_hash", "sha256",
                          "-show_entries", "packet=pts_time,data_hash,flags", "-of", "json", file))
    return [(round(float(p["pts_time"])*1e6), p["data_hash"], "K" in p["flags"])
            for p in rows["packets"]]


def frame(file, sec):
    return media("-ss", sec, "-i", file, "-frames:v", "1", "-pix_fmt", "rgb24", "-f", "rawvideo", "-")


def make(file, duration):
    # 16 frames per GOP. At 6.4 s both a video sync frame and AAC packet start.
    rate = "4000k" if duration == 600 else "180k"
    media("-f", "lavfi", "-i", "testsrc2=size=160x96:rate=10",
          "-f", "lavfi", "-i", "sine=frequency=440:sample_rate=48000",
          "-t", duration, "-c:v", "libx264", "-threads", 2, "-preset", "ultrafast",
          "-g", 16, "-bf", 0, "-sc_threshold", 0, "-b:v", rate, "-maxrate", rate,
          "-minrate", rate, "-bufsize", rate, "-x264-params", "nal-hrd=cbr",
          "-c:a", "aac", "-b:a", "64k", file)


def check(file, out, duration, silent=False):
    end = (duration-7)*1000000
    v = packets(file, "v")
    base = next(t for t, _, key in v if key and t >= 5200000)
    assert base == 6400000
    expect = (end-base)/1e6
    streams = probe(out)
    assert [s["codec_name"] for s in streams] == (["h264"] if silent else ["h264", "aac"])
    assert all(abs(float(s["duration"])-expect)<0.11 for s in streams)
    if duration == 600:
        assert out.stat().st_size > 256*1024**2
    for track, source in [("v", v)] + ([] if silent else [("a", packets(file, "a"))]):
        selected = [(t-base, h) for t, h, _ in source if base <= t < end]
        actual = packets(out, track)
        assert len(actual) == len(selected), (track, len(actual), len(selected))
        for (t, h, _), (wanted, data) in zip(actual, selected):
            assert abs(t-wanted)<2000 and h==data, (track, t, wanted)
        print(track, len(actual), "identical packets")
    frames = []
    for tick in [0, 101, round(expect*10)-2]:
        rgb = frame(out, tick/10)
        assert len(rgb) == 160*96*3 and max(rgb)-min(rgb)>150
        assert rgb == frame(file, (64+tick)/10)
        frames.append(hashlib.sha256(rgb).hexdigest()[:12])
    assert len(set(frames)) == 3
    if not silent:
        for sec in [0, expect/2, expect-1]:
            sound = media("-ss", sec, "-i", out, "-vn", "-t", "0.5", "-f", "s16le", "-")
            assert len(sound) >= 47000
            samples = memoryview(sound).cast("h")
            crossings = sum(a<=0<b for a,b in zip(samples,samples[1:]))
            assert max(samples)>1000 and 213<=crossings<=227, crossings
    media("-i", out, "-f", "null", "-")
    print(file.name, out.name, out.stat().st_size, [s["duration"] for s in streams], frames)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--fixtures", type=Path, help="Create inputs in a new directory for a disposable Android test")
    parser.add_argument("--android", type=Path, help="Check originals and device outputs in an existing directory")
    args = parser.parse_args()
    if not __debug__ or (args.fixtures and args.android):
        parser.error("Enable assertions and select at most one mode")
    if args.fixtures:
        args.fixtures.mkdir()
    with tempfile.TemporaryDirectory() as work:
        folder = args.fixtures or args.android or Path(work)
        for duration in [300, 600]:
            file = folder / f"source-{duration}.mp4"
            if not args.android:
                make(file, duration)
            before = digest(file)
            print(file.name, before)
            if args.fixtures:
                continue
            for silent in [False, True]:
                out = folder / (("silent-" if silent else "keep-")+str(duration)+".mp4")
                if not args.android:
                    media("-i", file, "-ss", "6.4", "-to", duration-7,
                          "-map", "0:v", *([] if silent else ["-map", "0:a"]), "-c", "copy", out)
                check(file, out, duration, silent)
            assert digest(file)==before
        print("PASS", "Android copies" if args.android else "fixtures" if args.fixtures else "FFmpeg reference only")


if __name__ == "__main__":
    main()

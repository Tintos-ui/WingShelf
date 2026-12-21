"""Cross-check Performance Lab evidence independently of the Node benchmark."""
import json
import math
from decimal import Decimal, ROUND_HALF_UP
from statistics import median

BASELINE = "fdc8e28714ea7e05ea3a59a0b59eadba439757af"
WORKLOAD = dict(rowCount=20_000, rounds=3, iterations=7, warmups=2,
                frameHash="b8ba3eddc7f9de82ab24679e35c5d64238ff75655ea96744363e309acdc5eb1d")
METRICS = ("catalog", "firstPage", "filter", "preview", "sync", "memory")


def require(ok, message):
    if not ok:
        raise ValueError(f"Performance evidence: {message}")


def fixed(value, quantum):
    # Number.toFixed rounds ties away from zero on the binary floating-point value.
    return Decimal.from_float(value).quantize(Decimal(quantum), rounding=ROUND_HALF_UP)


def audit(folder, sha):
    try:
        data = json.loads((folder / "performance.json").read_text(encoding="utf-8"))
        require(type(data["schema"]) is int and data["schema"] == 1 and data["status"] == "passed", "schema or status")
        require(data["sha"] == sha and data["baselineSha"] == BASELINE, "commit mismatch")
        require(data["workload"] == WORKLOAD, "unexpected workload or preview pixels")
        env = data["environment"]
        require(all(isinstance(env[k], str) and env[k].strip() for k in ("node", "cpu", "arch", "platform")),
                "missing runtime metadata")
        require(set(data["metrics"]) == set(METRICS), "unexpected metric set")
        warnings = []
        for name in METRICS:
            metric = data["metrics"][name]
            unit, count, limit = ("MiB", 3, 5) if name == "memory" else ("ms", 21, 1)
            require(metric["unit"] == unit, f"{name} unit")
            medians = []
            for side in ("candidate", "baseline"):
                stats = metric[side]
                samples = stats["samples"]
                require(isinstance(samples, list) and len(samples) == count and
                        all(type(x) in (float, int) and math.isfinite(x) and x > 0 for x in samples),
                        f"{name} {side} samples")
                middle = median(samples)
                p95 = sorted(samples)[math.ceil(count * .95) - 1]
                require(type(stats["median"]) in (int, float) and stats["median"] == middle and
                        type(stats["p95"]) in (int, float) and stats["p95"] == p95, f"{name} {side} summary")
                medians.append(middle)
            current, reference = medians
            change = float(fixed(100 * (current / reference - 1), ".0001"))
            require(type(metric["deltaPercent"]) in (int, float) and metric["deltaPercent"] == change, f"{name} change")
            if change > 20 and current - reference > limit:
                warnings.append(f"{name} median increased by {fixed(change, '.1')}%")
        require(data["warnings"] == warnings, "missing or unexpected warning")
        return warnings
    except (OSError, KeyError, TypeError, ArithmeticError, IndexError) as exc:
        raise ValueError(f"Invalid performance evidence: {exc}") from exc

# Reference-led local similarity

The 120-preview Insights scan starts new groups per range. Keep that operation intact. Select one image in the local gallery and compare it across ranges, including outside the current filter.

1. Reuse bounded 9 × 9 local poster sampling. Compare dominant color and centered brightness patterns. Limit each request to 240 candidates, decode sequentially, preserve the strongest 99 across explicit continuations and discard on cancellation or scope change.
2. Reuse Compare & pick. Open picks in a temporary gallery so hidden matches never enter a bulk edit in the original gallery. Preserve the reference selection on Back. No persistence, network, model calls or automatic file changes.
3. Test large synthetic collections, a resized and re-encoded image beyond 120, same-color distractors, unavailable frames, stale responses and cancellation. Review API 37 and browser evidence separately from physical acceptance.

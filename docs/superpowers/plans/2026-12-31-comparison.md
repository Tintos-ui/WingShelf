# Two-image comparison

First slice of the next cumulative Beta. Reuse the Gallery selection and existing Media Wall. Show a split overlay only for two successfully loaded JPEG or PNG originals. Use a native keyboard-accessible range, fit both images without stretching and label the left and right sources. Preserve selection, fit and columns. Back leaves comparison first. No new requests, storage or permission changes.

1. Exercise eligibility, invalid dimensions and divider bounds in the viewer tests.
2. Wire the control into Media Wall. Reset transient state on close, change or failure. Verify touch and keyboard behavior in portrait and landscape from Gallery with synthetic media.
3. Sync Android assets. Check adjacent flows and independent review. Before integration, complete the cumulative [version plan](../../../test-lab/versions/0.10.6.json) and run the full Test Lab on the resulting SHA. Keep physical checks separate.

## Tone comparison

Add an optional pair of sampled brightness histograms to the same comparison. Reuse the decoded originals. Bound each sample to 160 × 160 pixels, skip fully transparent pixels and weight partial coverage. Normalize graph heights to a shared scale. Report approximate brightness, with no color accuracy promise. Do not persist pixel data or upload it. Close charts with the comparison and leave the slider usable when sampling fails.

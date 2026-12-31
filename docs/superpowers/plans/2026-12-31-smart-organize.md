# Review and maintain dynamic searches

The library picker already separates switching from management and handles Back. Viewer and playback settings share a section. Preserve the gesture-first feed. Saved searches support pinning and replay but expose only names, offer no rule update and delete immediately.

Use the existing per-library profile store. Find by name or visible rule, inspect the filter and sort, then edit in place. Rename keeps rules by default. Require an explicit replacement choice and compare saved and current rules before committing. Keep IDs, favorites and the existing compatibility guard. Make removal a separate confirmed action. Back and Escape unwind the editor before closing the list. No new persistence or Eagle writes.

Exercise compound filters, stale actions, native dispatch, drawer replay, keyboard use and small screens. Test the two-second editor window against a longer variable-time synthetic clip. Retain all prior lab stages and independently review the final diff.

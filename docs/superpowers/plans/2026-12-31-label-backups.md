# Reviewed manual label backup

Build 932 keeps manual links in the originating device library. Add explicit
opt-in to the existing local ZIP export and review before restoring into a
separate local library. Keep format 1 readable and the default export free
of labels. Only a label-inclusive archive uses format 2. No live Eagle,
paired caches, automatic upload, examples or vectors.

Bind links to an exact media ID and verified SHA-256, including local Trash.
Skip stale source revisions with an explicit count. Reject malformed archives
and mismatched links as a unit. Check the reviewed metadata again after the
picker and before publication. Exercise Android export and review, host
round trips, cancellation, changed input and failure recovery.

Keep ownership of a new restore's directories through provider close and
registration. Register on the existing writer before delivering the UI result
so a discarded callback cannot strand a completed copy. Reject a changed
active pairing under the registry lock. A close or registration exception
discards only directories created by this restore. Do not delete registered
libraries on later UI errors. This covers handled failures, not sudden process
death or unrecoverable storage failure.

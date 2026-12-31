# Local transfer integrity

A length check accepts altered originals of the same size. Also check what happens if the source changes while a picker is open or a backup is streaming.

1. Reproduce with disposable originals and a destination spy. Bind original export to the selected library snapshot. Verify the digest before opening the stream and while copying. Retain recovery via Media health.
2. Detect stale active and Trash catalogs before marking an archive complete. Preserve the format and validate fresh restore after retry.
3. Make Stop cooperative during local import before the atomic write. Keep published items, clean partial copies, avoid counting a committed file as failed if provider close fails.
4. Test interrupted and stale transfers, retry, real Android export entry with synthetic MediaStore input, prior upgrades, paired isolation, feed and provider failure paths. Review the diff and repeat Test Lab on the exact candidate.

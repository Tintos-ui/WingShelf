# One-step undo for local metadata batches

A confirmed Edit metadata batch currently replaces fields without a way back. Retain the changed field values for just the latest successful batch in the current Android activity. Use the existing per-library catalog, immutable version IDs and atomic index commit. Never send original values to the viewer, write a history file or alter Eagle. Reject empty changes, expired versions and concurrent writers. Restore only the affected field and any newly appended tag names, with a fresh modification time.

Offer Undo from Gallery actions only while the receipt matches. Confirm the operation in Android with library, field and affected count. Cancellation keeps the receipt. Expire on another catalog change, library switch or activity recreation. Exercise revisions, invalid inputs, all supported fields, tag catalog restoration, two writers, cancel, empty and paired states. Test an actual selection through the installed viewer and verify bytes.

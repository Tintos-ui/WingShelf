# Metadata Inspector · Android development

Open **Metadata** in the detail view of a downloaded item. In the import queue, choose **Review → Inspect metadata**. The inspector reads the original stored on this device. It never fetches a source URL or automatically downloads an original. In the connected viewer it first checks current access with a paired HEAD request. A missing or restricted copy is unavailable. The displayed file may predate a desktop edit. Refresh the local copy if needed.

## Reading the result

- File and container fields can include the format, byte count, stored dimensions, duration and date. The reader recognizes JPEG, PNG, GIF, WebP, MP4, MOV, 3GP and WebM signatures. Import eligibility is a separate, narrower list.
- Supported EXIF, IPTC and XMP fields include title, description, creator, keywords, date and source. Individual format coverage varies. Each available value has a source label. The inspector deliberately omits location fields and ignores external references. A partial result can occur at a work limit. Never assume that absent fields prove the original has no other metadata.
- Reads are bounded to 1 MiB of parsed bytes, a 256 KiB packet limit and bounded traversal. The inspector does not modify the original or decode its pixels. The parser is limited to supported properties. It does not validate every media frame.

## Applying a field

Preview the file value next to its current catalog or pending value. Only a selected name, description, HTTP(S) source or keywords can enter the normal editing flow. A preview is reversible. Existing drafts and conflicted fields remain protected. Save explicitly to use the normal authorized edit journal. Creator, date, location and technical fields cannot be written here.

During import, select individual fields and choose **Apply to draft**. Nothing is selected initially. Inspecting a file or applying a field does not save, approve or transfer it. Review and save or explicitly confirm the import separately. See [Mobile media import](MOBILE_IMPORT.md).

## Verification

The [version plan](../test-lab/versions/0.9.2.json) covers file fixtures, provenance, absent and malformed values, limits, authorization and explicit field selection. The two emulator profiles use a synthetic JPEG with different catalog and XMP titles. Physical camera samples, custom content providers and TalkBack remain manual checks.

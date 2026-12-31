# Review a collection of links on Android

A shared text with several links currently retains only the first one. Reuse Web capture in an on-device library for an editable list and optional common tags. Keep the Firefox extension and single-link shares compatible. Never access the clipboard automatically.

1. Test parsing first. Accept one public HTTPS link per nonblank line, at most 12 links and 16,384 characters. Reject ambiguous or repeated links and malformed lists as a whole. Keep query strings for the explicit request only.
2. Show an editable list before opening the existing per-item workflow. Bind it to the original library. Let users skip, close or load each preview independently. Do not carry title, description or other page metadata between items.
3. Verify host parsing and the Android share intent through library selection, local review, skip and close on API 37. Test only synthetic URLs. Check that no records appear. Separate physical Android sharing, network and real Eagle checks.

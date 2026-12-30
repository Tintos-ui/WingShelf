# Web capture on Android

From a browser, share a link with **WingShelf**. Choose an on-device library or create one. You can also open a local library’s home screen and choose **Web capture** to paste a link. Sharing an actual image or video file uses the separate [media import](MOBILE_IMPORT.md) path.

1. Check the address and the destination host. **Load preview** makes a request to that address. Opening a shared link by itself does not start a download.
2. For a web page, choose a candidate link. For a redirect, review the new destination. Select **Load preview** again to fetch that specific link.
3. Review the still preview when available, file type and size. Edit the title, source, comma-separated tags and description. The source defaults to the original page or media address without query parameters and fragments. Clear the source if its path contains private information.
4. Choose **Save to** for the selected local library. A matching original is detected within that library. Closing the preview discards the temporary copy. An Eagle transfer is a separate, explicit action.

## Supported sources

- Public HTTPS URLs on the default port. The app checks the host and resolved network addresses before each request. It does not use a browser login or WingShelf pairing credentials. Paste or share only addresses you want the device to request, including their query strings.
- [Supported image and video containers](MEDIA_HEALTH.md#formats) up to 128 MB. Media signatures are checked before import. A device codec may be unable to display a preview.
- A page preview examines up to 512 KiB of HTML for public image, video, source, Open Graph and Twitter media links. It offers up to 24 choices. The app does not execute page scripts or automatically follow links.
- A page protected by a login, a dynamic site, an unsupported format or a larger video may require downloading the file in the browser first. Use **Add media → Choose files** to select a downloaded file.

## Optional browser extension

The Android share target works without an extension. [WingShelf Web Capture](../apps/browser-capture/) is a separate experimental Manifest V3 extension supplied as source. It is not included in the APK or published in a browser store. For developer testing, load the folder as an unpacked extension in a compatible browser or load its manifest as a temporary extension.

Open the extension on an HTTPS page. It reads the active tab only when invoked and lists the page and up to 80 current media links. Review the selected URL before sending it. **Open in WingShelf** uses a package-targeted Android intent. If your browser does not pass the intent to Android, use **Share link** where available or copy the address into WingShelf. Browser support for extension actions, Android intents and Web Share varies.

## Evidence and remaining checks

The host suites cover candidate extraction, address restrictions, bounded downloads, cancellation, truncated input, link encoding and extension permissions. The Android scenario opens both share intents, checks the review screen and cancels without adding media. It uses a reserved example address. Test a real public page, the extension handoff, redirects, file previews and duplicate handling on the target browser and phone before relying on site-specific behavior.

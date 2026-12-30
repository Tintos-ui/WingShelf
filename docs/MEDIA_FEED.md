# Media Feed · Android v0.10.4 development

Open **Gallery actions** and choose **Media feed**. A [Library Insights](LIBRARY_INSIGHTS.md) preview also has a direct **Media feed** shortcut. The gallery stays the default. Focus and Media Wall remain available separately.

## View without controls

- Tap the image to show or hide controls. They fade after 2.5 seconds of inactivity. This includes the caption, navigation, GIF switch and video player controls, even when playback is paused. The media keeps the same layout as the overlays fade.
- Swipe or use automatic advance to move through the feed with the controls still hidden. A tap reveals the controls again. Use the pin button to keep them visible across sessions. Unpin to restore automatic hiding.
- **Pause GIF** holds the displayed frame. **Play GIF** continues from there. **Basic** playback offers **Still image** to display the poster. The first still is generated on the device for a local GIF. The detail viewer also supports stepping, loop and speed settings.
- When using a keyboard, pressing a key reveals the controls and keeps them visible during keyboard navigation. Touching the feed again restores touch behavior.

## Browse the current selection

- The feed starts with the current library, folder, filters and display order. A feed shuffle rearranges only this session.
- Swipe vertically or use Previous and Next. Turn on snapping to align one item with the viewport. Fit shows the whole frame. Fill covers the available area and can crop edges.
- Automatic advance starts off. Choose an interval of 3, 5, 10, 15 or 30 seconds, then start it explicitly. It stops at the last item. A paused or closed feed does not continue a hidden slideshow.
- Close the feed or press Android Back to return to the gallery. The underlying order and selection are preserved.
- Choose **Continue feed** in **Gallery actions** to return to the last item in this library. This uses the current gallery order. If the ID is filtered out or unavailable, the gallery stays open. Use **Media feed** to start from the first item instead. WingShelf remembers one item ID per library in the current viewer's local storage when leaving the feed or moving the app into the background. Live and offline viewer origins have separate storage.

## Media and resources

The feed uses the same media access rules as the viewer. On-device libraries use their private originals. An offline Eagle library uses downloaded originals. You can move past a missing or unsupported file. Only the active card plays. Video uses the configured autoplay, mute, loop and speed settings. The v0.10.4 development build uses the same [Android video player](VIDEO_TOOLS.md#playback-in-v0104) in the feed and detail viewer. GIF handling follows the viewer preferences and decoder limits.

The feed keeps at most five cards and two neighboring posters. It reuses neighboring image elements while loading the selected original. Adjacent previews do not start extra video players. After a short idle period, the Android viewer can pre-read up to 192 KiB of the next offline video. A swipe cancels the read. This optimization does not contact Eagle. Leaving the view releases playback resources. The feed does not create a second download cache or save changes to Eagle.

## Acceptance

The [test plan](../test-lab/versions/0.10.4.json) maps the current release checks. During physical acceptance, pause a local GIF, wait for the controls to fade and swipe to a video. Check that the first tap reveals the controls, the pin keeps them visible and Back restores the gallery. Verify playback and scrolling comfort with typical phone media. See [project status](PROJECT_STATUS.md) for released versions.

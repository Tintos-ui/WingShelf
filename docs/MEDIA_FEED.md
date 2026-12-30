# Media Feed · development branch

The options, playlist and direct saved-search shortcut below are in development. They are absent from the published v0.10.4 Beta.

Open **Gallery actions** and choose **Media feed**. A [Library Insights](LIBRARY_INSIGHTS.md) preview also has a direct **Media feed** shortcut. The gallery stays the default. Focus and Media Wall remain available separately.

## View without controls

- Tap the image to show or hide controls. They fade after 2.5 seconds of inactivity. This includes the caption, navigation, GIF switch and video player controls, even when playback is paused. The media keeps the same layout as the overlays fade.
- Swipe or use automatic advance to move through the feed with the controls still hidden. A tap reveals the controls again. Use the pin button to keep them visible across sessions. Unpin to restore automatic hiding.
- **Pause GIF** holds the displayed frame. **Play GIF** continues from there. **Basic** playback offers **Still image** to display the poster. The first still is generated on the device for a local GIF. The detail viewer also supports stepping, loop and speed settings.
- When using a keyboard, pressing a key reveals the controls and keeps them visible during keyboard navigation. Touching the feed again restores touch behavior.

## Browse the current selection

- The feed starts with the current library, folder, filters and display order. A feed shuffle rearranges only this session.
- Swipe vertically, press Up or Down, or choose **Options → Previous / Next**. Turn on snapping to align one item with the viewport. Fit shows the whole frame. Fill covers the available area and can crop edges.
- Automatic advance starts off. Choose an interval of 3, 5, 10, 15 or 30 seconds, then start it explicitly. It stops at the last item unless you choose **Options → Repeat feed after last item**. Each pass visits unique items in order. Manual navigation and a fresh shuffle can revisit them. A paused or closed feed does not continue a hidden slideshow.
- Close the feed or press Android Back to return to the gallery. The underlying order and selection are preserved.
- Choose **Continue feed** in **Gallery actions** to return to the last item in this library. This uses the current gallery order. If the ID is filtered out or unavailable, the gallery stays open. Use **Media feed** to start from the first item instead. WingShelf remembers one item ID per library in the current viewer's local storage when leaving the feed or moving the app into the background. Live and offline viewer origins have separate storage.

## Saved feed profiles

Use **Filters → Save or load a search** to save the current folder, tags, media type, other filters and sort order for this library. In **Saved searches → Manage**, tap **Feed** next to the search. WingShelf reapplies the search and opens the current results. Back returns to those results. The profile uses the existing saved search, so renaming or deleting it applies in both places.

## Timing

**Options** pauses automatic navigation while you choose. The interval applies to stills and is the default for all media. **Wait for videos to finish** temporarily disables video looping during Auto. Start a paused video manually. **Precise GIFs** counts one to three observed frame cycles, including the final frame delay. Paused animations wait for Play. Basic playback and fallback images use the timer. Repeat, video timing and GIF cycle choices reset on a new feed.

## Android music

1. Open **Options → Music playlist → Choose audio files**. Select up to 64 local tracks in the Android document picker. MP3, AAC and FLAC support depends on the container and device. Selection replaces the device playlist. Cancel keeps the saved selection.
2. Reopen **Music playlist**, set **Shuffle** or **Loop playlist**, and choose **Play music**. Select **Done** to return to swiping. Music continues between cards. Use the same menu to pause, skip to the next track or forget the playlist.
3. Videos start muted during music. Unmuting a video gives it priority and stops music. Restart music explicitly to mute video again. Audio uses Android focus and pauses on headset disconnect. Backgrounding the activity or leaving the feed releases playback. Returning requires an explicit music restart.

Only document URIs with lasting read permission are saved in private app storage. This is a device preference shared across libraries. No track list, file contents or URIs are sent to the viewer, Eagle or a music service. **Forget playlist** releases saved permissions. For a missing file, revoked grant or unsupported format, select accessible audio again. A browser without the Android player has no music menu.

## Media and resources

The feed uses the same media access rules as the viewer. On-device libraries use their private originals. An offline Eagle library uses downloaded originals. You can move past a missing or unsupported file. Only the active card plays visual media. Video uses the configured autoplay, mute, loop and speed settings. The v0.10.4 Beta uses the same [Android video player](VIDEO_TOOLS.md#playback-in-v0104) in the feed and detail viewer. GIF handling follows the viewer preferences and decoder limits.

The feed keeps at most five cards and two neighboring posters. It reuses neighboring image elements while loading the selected original. Adjacent previews do not start extra video players. After a short idle period, the Android viewer can pre-read up to 192 KiB of the next offline video. A swipe cancels the read. This optimization does not contact Eagle. Leaving the view releases playback resources. The feed does not create a second download cache or save changes to Eagle.

## Development checks

- Start in Gallery actions and check Options, swipe, key navigation and Back in portrait and landscape. Saved searches must resolve only within the current library, both live and offline.
- With disposable media, exercise repeat off and on, paused clips, GIF cycle timing, browser fallback and unavailable originals. Ensure auto stops in the background, the gallery returns intact and library edits stay unchanged.
- On Android, pick two synthetic audio tracks. Check cancel, play, next, shuffle, loop, video priority, focus loss, headset disconnect, background and exit. Reopen after restart. Revoke or remove one test file and confirm visible recovery, then forget the playlist. Device playback and focus checks require separate evidence.

## Published Beta acceptance

The [test plan](../test-lab/versions/0.10.4.json) maps the current release checks. During physical acceptance, pause a local GIF, wait for the controls to fade and swipe to a video. Check that the first tap reveals the controls, the pin keeps them visible and Back restores the gallery. Verify playback and scrolling comfort with typical phone media. See [project status](PROJECT_STATUS.md) for released versions.

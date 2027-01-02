# Media Feed · v0.10.5 Beta

The options, playlist and saved-search shortcut below require v0.10.5 Beta or later.

Open **Gallery actions** and choose **Media feed**. A [Library Insights](LIBRARY_INSIGHTS.md) preview also has a direct **Media feed** shortcut. The gallery stays the default. Focus and Media Wall remain available separately.

## View without controls

- Tap the image to show or hide controls. They fade after 2.5 seconds of inactivity. This includes the caption, navigation, GIF switch and video player controls, even when playback is paused. The media keeps the same layout as the overlays fade.
- Swipe or use automatic advance to move through the feed with the controls still hidden. A tap reveals the controls again. Enable **Options → Keep controls visible** across sessions. Disable it to restore automatic hiding.
- **Pause GIF** holds the displayed frame. **Play GIF** continues from there. **Basic** playback offers **Still image** to display the poster. The first still is generated on the device for a local GIF. The detail viewer also supports stepping, loop and speed settings.
- When using a keyboard, pressing a key reveals the controls and keeps them visible during keyboard navigation. Touching the feed again restores touch behavior.

## Browse the current selection

Choose **Gallery actions → Organize**, select items and tap **Play selected in Media Feed**. Only the selected IDs play, in current gallery order across pages. **Auto** stops on the last item by default. Back restores the selection and scroll position in an unchanged gallery. A pending metadata refresh can return the gallery to the top and clear filtered selections to prevent actions on hidden items. This session leaves **Continue feed**, saved search positions and the music queue unchanged. If the selection changes during loading, review it before starting again. Switching libraries cancels the session.

For manual ordering, use **Open gallery** first and arrange the temporary gallery. Playing directly from the temporary gallery leaves **Continue feed** unchanged.

- The feed starts with the current library, folder, filters and display order. A feed shuffle rearranges only this session.
- Swipe vertically, press Up or Down, or choose **Options → Navigate without swiping → Previous / Next**. Turn on snapping to align one item with the viewport. Fit shows the whole frame. Fill covers the available area and can crop edges.
- Automatic advance starts off. Choose an interval of 3, 5, 10, 15 or 30 seconds, then start it explicitly. It stops at the last item unless you choose **Options → Repeat feed after last item**. Each pass visits unique items in order. Manual navigation and a fresh shuffle can revisit them. A paused or closed feed does not continue a hidden slideshow.
- Close the feed or press Android Back to return to the gallery. The feed itself does not reorder or edit the gallery.
- Choose **Continue feed** in **Gallery actions** to return to the last item in this library. This uses the current gallery order. If the ID is filtered out or unavailable, the gallery stays open. Use **Media feed** to start from the first item instead. WingShelf remembers one item ID per library in the current viewer's local storage when leaving the feed or moving the app into the background. Live and offline viewer origins have separate storage.

## Keep a temporary gallery as a saved feed

In a standalone on-device library, choose **Gallery actions → Organize**, select media and tap **Open gallery**. Arrange the temporary gallery, then choose **Gallery actions → Save gallery as feed…**. Check the item count, enter a name and tap **Save this order**. The snapshot includes the entire filtered order across pages, including offscreen items. Later imports, filter changes and playback shuffles leave this order intact.

Open **Gallery actions → Saved feeds** in the original library. **From start** plays the first available item. **Resume** returns to the last viewed item if it remains available. Each feed keeps its own position independently of **Continue feed** and saved searches. Saved feeds play outside the current gallery filters and skip unavailable or trashed items. Back returns to the gallery. **Remove → Remove feed** forgets the list and position while keeping the media.

Choose **Open gallery** to edit a working copy of the available items in their saved order. Reorder or filter the copy, then save it under a new name. The original feed and its position remain intact. Back restores the prior search and selection. Only one temporary gallery can be open at a time.

Each library can store up to 12 lists of 500 items each. Names, ordered item IDs and positions stay in local viewer storage on this device. Clearing app data removes them. Library backups and Eagle sync exclude these lists. Playback requires a ready local catalog and Trash index.

## Saved feed profiles

Use **Filters → Save or load a search** to save the current folder, tags, media type, other filters and sort order for this library. In **Saved searches → Manage**, tap **Feed** next to the search. WingShelf reapplies the search and opens the current results. Back returns to those results. The profile uses the existing saved search, so renaming or deleting it applies in both places.

On Android, **Resume** returns to the last item viewed from that search. **From start** opens the first current result. Both reapply the filters, including rolling dates. If the last item is outside the results, the gallery stays open. **Edit → Forget feed position** clears that search’s position independently of Gallery actions → Continue feed.

Positions use only search and item IDs in local viewer storage, up to 50 pairs per library. Live and offline origins have separate storage. Renaming a search keeps its ID. The position follows the item, not its old rank or video timestamp. Shuffle order, music playback and Auto do not resume. If storage is unavailable you can still start a feed normally.

## Timing

**Options** pauses automatic navigation while you choose. The interval applies to stills and is the default for all media. **Wait for videos to finish** temporarily disables video looping during Auto. Start a paused video manually. **Precise GIFs** counts one to three observed frame cycles, including the final frame delay. Paused animations wait for Play. Basic playback and fallback images use the timer. Repeat, video timing and GIF cycle choices reset on a new feed.

## Android music

To fix a missing or moved track, tap the affected row → **Choose file for this track…**. Choose one local file and tap **Play**. Its position stays the same, even in a full queue. Cancel keeps the list. A file already used in another position cannot replace this one. **Replace…** changes the entire list only if all selections are distinct and have lasting read access. Access does not guarantee that a file still exists or can be decoded.


1. Open **Options → Music playlist → Add music**. Choose up to 64 local audio files. The queue reopens after the picker. Cancel keeps saved tracks. MP3, AAC and FLAC support varies by device.
2. Tap **Play**. Pause, skip, shuffle or repeat from the same sheet. Add music appends unique documents. Replace starts a new list. Close the sheet to swipe with music playing.
3. Videos start muted during music. Unmuting a video gives it priority and stops music. Restart music explicitly to mute video again. Audio uses Android focus and pauses on headset disconnect. Backgrounding the activity or leaving the feed releases playback. Returning requires an explicit music restart.

Tap a track in the queue. **Play from here** starts that track and mutes video. **Move up**, **Move down** and **Remove from playlist** edit the saved order. Edits stop playback. Removing a track leaves its file intact. Names come from the local document provider and are shown only in the native dialog.

A row marked **Missing permission** stays in the playlist until you remove it or select the same document again. Starting playback skips these rows. A file may still be missing or unsupported even with a valid grant. If playback stops, remove that row or start from a different track.

Only document URIs with lasting read permission are saved in private app storage. This is a device preference shared across libraries. No track list, file contents or URIs are sent to the viewer, Eagle or a music service. **Clear… → Forget all** releases saved permissions. For a missing file, revoked grant or unsupported format, select accessible audio again. A browser without the Android player has no music menu.

## Media and resources

The feed uses the same media access rules as the viewer. On-device libraries use their private originals. An offline Eagle library uses downloaded originals. You can move past a missing or unsupported file. Only the active card plays visual media. Video uses the configured autoplay, mute, loop and speed settings. The v0.10.4 Beta uses the same [Android video player](VIDEO_TOOLS.md#playback-in-v0104) in the feed and detail viewer. GIF handling follows the viewer preferences and decoder limits.

The feed keeps at most five cards and two neighboring posters. It reuses neighboring image elements while loading the selected original. Adjacent previews do not start extra video players. After a short idle period, the Android viewer can pre-read up to 192 KiB of the next offline video. A swipe cancels the read. This optimization does not contact Eagle. Leaving the view releases playback resources. The feed does not create a second download cache or save changes to Eagle.

## Development checks

- Start in Gallery actions and check Options, swipe, key navigation and Back in portrait and landscape. Saved searches must resolve only within the current library, both live and offline.
- With disposable media, exercise repeat off and on, paused clips, GIF cycle timing, browser fallback and unavailable originals. Ensure auto stops in the background, the gallery returns intact and library edits stay unchanged.
- On Android, pick two synthetic audio tracks. Check cancel, play, next, shuffle, loop, video priority, focus loss, headset disconnect, background and exit. Reopen after restart. Revoke or remove one test file and confirm visible recovery, then forget the playlist. The API 37 test uses missing-grant rows in the menu and a separate, generated WAV supplied directly to the Android player. It checks playback across cards and release on feed exit. A separate DocumentsUI check cancels once, links a generated WAV, verifies its persisted grant, plays, pauses and removes it. Samsung picker behavior, audio focus interruptions, headset routing and audible quality need separate evidence.

## Published Beta acceptance

The [test plan](../test-lab/versions/0.10.5.json) maps the current release checks. During physical acceptance, pause a local GIF, wait for the controls to fade and swipe to a video. Check that the first tap reveals the controls, the visibility preference keeps them visible and Back restores the gallery. Verify playback and scrolling comfort with typical phone media. See [project status](PROJECT_STATUS.md) for released versions.

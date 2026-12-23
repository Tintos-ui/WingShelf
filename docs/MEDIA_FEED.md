# Media Feed · Android development

Open **Gallery actions** in the gallery and choose **Media feed**. The gallery stays the default. Focus and Media Wall remain available separately. No library setting needs to change.

## Browse the current selection

- The feed starts with the current library, folder, filters and display order. A feed shuffle rearranges only this session.
- Swipe vertically or use Previous and Next. Turn on snapping to align one item with the viewport. Fit shows the whole frame. Fill covers the available area and can crop edges.
- Automatic advance starts off. Choose an interval of 3, 5, 10, 15 or 30 seconds, then start it explicitly. It stops at the last item. A paused or closed feed does not continue a hidden slideshow.
- Close the feed or press Android Back to return to the gallery. The underlying order and selection are preserved.

## Media and resources

The feed uses the same media access rules as the viewer. Offline it uses downloaded originals. You can move past a missing or unsupported file. Only the active card plays. Video uses the configured autoplay, mute, loop and speed settings, subject to WebView playback policies. GIF handling follows the viewer preferences and decoder limits.

A bounded set of cards surrounds the active item. Adjacent previews do not start extra video players. Leaving the view releases playback resources. The feed does not create a second download cache or save changes to Eagle.

## Acceptance

The [test plan](../test-lab/versions/0.9.4.json) covers gallery order, playback, resource bounds, rotation, disconnected use, timer behavior and navigation. Check scrolling comfort, audio focus and sustained playback with typical phone media during physical acceptance. See [project status](PROJECT_STATUS.md) for released versions.

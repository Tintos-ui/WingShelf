# Manage libraries on Android

The v0.9.0 Beta line keeps separate pairings for each collection. Update WingShelf Connect and Android together. Install over the existing app to preserve its original pairing and downloads.

1. Open the desired library in Eagle Desktop. Start WingShelf Connect for that library and choose **Pair device**.
2. On Android, open **Manage libraries** from the connection screen, the viewer title or the library row in the navigation drawer. Select **Add library** and scan the one-time QR code. Pasting the code is also supported.
3. Choose a library to return to its connection screen. **Open library** uses the live collection when connected or the downloaded snapshot when offline. With a live connection, **Browse offline library** opens the local copy directly.
4. Use the row menu to rename a library on this device. An empty display name restores its original name. Identical names are distinguished by a connection hint.

| State | What it means |
| --- | --- |
| Live | The selected pairing matches the authorized library currently served by Connect. |
| Offline | A downloaded copy is available. The manager does not contact unselected desktops. |
| Unavailable | No active connection or usable download is known. Select the library to check its connection. |

Switching never changes what is open in Eagle. To access another library live, open it in Eagle, start its approved service, then select that library on Android. A different PC can serve a separate library. When changing networks or libraries, a long transfer can be paused in **Sync**. Wait for writes to finish before switching.

Downloads, local Trash, restored items, exclusion rules, search profiles, organization, permissions and edits belong to the original pairing. The manager shows the last known successful sync when available. A connection error leaves existing data in place.

**Disconnect** removes this device's credential for the chosen pairing after confirmation. It leaves local media and pending edits in an offline record. A new QR pairing creates a separate record and cannot send the previous edits. For a temporary switch, simply select the other library. To revoke a device on the desktop, use WingShelf Connect.

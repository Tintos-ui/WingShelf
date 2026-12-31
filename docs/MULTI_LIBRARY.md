# Manage libraries on Android

WingShelf keeps separate pairings for each collection. Update WingShelf Connect and Android together. Install over the existing app to preserve its original pairing and downloads.

1. Open the desired library in Eagle Desktop. Start WingShelf Connect for that library and choose **Pair device**.
2. On Android, open **Manage libraries** from the connection screen, the viewer title or the library row in the navigation drawer. Select **Connect Eagle** and scan the one-time QR code. Pasting the code is also supported.
3. In build 915, tap a library name to open it. A new selection waits for storage and pairing checks. It opens the authorized live gallery when available, otherwise a complete downloaded copy. Missing data, storage warnings or an invalid pairing can leave you on the status screen. From the gallery, selecting the current library returns to the existing view. **Back** leaves the picker without changing the selection.
4. Use the row menu to rename a library on this device. An empty display name restores its original name. Identical names are distinguished by a connection hint.

Back while an opening check is pending cancels automatic navigation. It does not undo the library selection. Leaving the foreground also cancels automatic opening. **Eagle connection** still leads to connection status and sync controls. **Browse offline library** opens a downloaded copy while connected.

## Settings and feedback

In **Quick controls**, show or hide library shortcuts and move them one available row at a time. App-only shortcuts keep their positions when unavailable. In Settings, press Left or Right to change tabs, Home for Quick controls or End for Privacy. Viewer controls and playback share a tab. Appearance remains separate. For feed navigation, use [swipes, the keyboard or Options](MEDIA_FEED.md).

Under **Interaction**, enable haptic feedback and tap **Test touch feedback**. Android reports whether it accepted the request. This cannot confirm that a vibration was felt. Check system touch settings and hardware support. An older app may provide no response. Media and tag selection still require a user gesture.

## Library status

| State | What it means |
| --- | --- |
| Live | The selected pairing matches the authorized library currently served by Connect. |
| Offline | A downloaded copy is available. The manager does not contact unselected desktops. |
| Unavailable | No active connection or usable download is known. Select the library to check its connection. |

Switching never changes what is open in Eagle. To access another library live, open it in Eagle, start its approved service, then select that library on Android. A different PC can serve a separate library. When changing networks or libraries, a long transfer can be paused in **Sync**. Wait for writes to finish before switching.

Downloads, local Trash, restored items, exclusion rules, search profiles, organization, permissions and edits belong to the original pairing. The manager shows the last known successful sync when available. A connection error leaves existing data in place.

**Disconnect** removes this device's credential for the chosen pairing after confirmation. It leaves local media and pending edits in an offline record. A new QR pairing creates a separate record and cannot send the previous edits. For a temporary switch, simply select the other library. To revoke a device on the desktop, use WingShelf Connect.

# WingShelf web viewer

This is the shared read-only web viewer bundled with WingShelf Connect. For the recommended desktop-plugin and Android installation see [the parent guide](../README.md). The standalone Windows entry points remain available for local development and testing.

## Windows standalone setup

Requirements: Eagle running with an open library, Node.js 22+. No npm install, Python, FFmpeg or Docker is required. The QR encoder is bundled with its license.

1. Extract the complete package to a new folder. Do not start it inside a ZIP.
2. Stop any previous viewer with Ctrl+C in its console; keep Eagle open.
3. Double-click `Start.cmd` to set an app-specific password (at least 12 characters) and start the password-protected LAN server on port 41732.
4. Keep the console window open. On the PC visit `http://localhost:41732`. On the phone use the reported local IPv4 address or scan the connection QR from the PC browser.
5. Open Settings for the per-device gallery and media options. Stop with Ctrl+C.

The first run creates a local config.json containing a salted password hash. `Reset-Password.cmd` changes the password; restart the server afterwards. Use an app-specific password, not your Eagle account password. The optional `Start-Test.cmd` starts a password-free server only after acknowledgement of its local-network warning. Never use password-free mode on an untrusted network.

## Features

- Browse and search folders, tags, names and complete descriptions; original source links, ratings and metadata remain visible.
- Filter by media type and sort by name, import/modified date, rating, size, resolution or file type. Custom order and Shuffle are local view operations.
- Responsive masonry, configurable gallery columns/spacing and metadata visibility; native animated GIFs and browser-supported videos. In detail view, use swipe, double tap focus, pinch/pan, Fit/Fill, and playback options. Video playback depends on the browser and codec.
- Organize: select items, drag from the tile to reorder (touch: hold briefly, then drag); short tap selects. Moving a selected item moves the selected block. First actual reorder switches to custom order; cancelled or no-op drags preserve the previous sort. Reordering filtered results preserves other rank positions. Arrow controls provide an alternative.
- Temporary gallery: open selected items, independently search, sort, filter, shuffle, reorder or remove. Returning to the library preserves its original order and selection.
- Media wall: shows up to eight large originals simultaneously from current results or selected items. Choose 1–8 media, Auto or 1–4 columns (up to two in narrow portrait) and Fit/Fill. Shuffle prefers new items from the source gallery; replace or remove individual tiles. If the selection alone should be the source, open it as a temporary gallery first. Fullscreen hides browser UI where supported; tap media to reveal toolbar, which hides after about four seconds. Videos retain native controls and start muted. Native GIFs and videos can be resource-intensive; start with two to four on phones. Closing/removing releases unused media sources.
- GIF decoder: native playback recommended; experimental frame controls may fail for large or unsupported GIFs and fall back to native playback. Native GIFs do not expose misleading frame pause controls.
- QR codes are generated locally. Settings and custom order use browser storage, per origin and device. Library data is never modified.

## Network and privacy

The viewer is not intended for public deployment. It binds to 0.0.0.0:41732 by default to permit LAN access. Use a trusted private network; do not forward ports, use public Wi-Fi or create a public tunnel. HTTP is not encrypted; passwords alone do not provide TLS.

Password-free test mode accepts loopback and local private IPv4 subnets of eligible network adapters (recognized VPN/virtual adapters excluded). Every reachable device in an allowed subnet can read the visible catalog and media without signing in. Stop the service when not testing. In password mode, sessions expire after 12 hours or end on sign-out/server restart. Failed sign-in attempts are IP-rate-limited. No remote fonts, CDN, tracking or analytics.

For PC-only regular mode, change config.json host to `127.0.0.1`; alternatively bind a specific local WLAN IP (must be updated after address changes).

Eagle API calls use loopback (127.0.0.1:41595) only. Arbitrary Eagle API forwarding and library write functions are not exposed. The viewer filters deleted files and folders explicitly reported as protected by library/info (including descendants). This is not a replacement for Eagle's own access control: test the actual Eagle version and its lock behavior on a separate non-sensitive library. Stop the viewer before changing Eagle access rights. The catalog is cached in memory for up to 60 seconds; Refresh rereads it.

### Troubleshooting Android LAN timeouts

Check PC localhost access, the displayed local address and that both devices are on the same trusted LAN. Check Windows Private network profile and firewall permissions; VPNs or guest-network isolation may prevent LAN access. An administrator may add a narrowly scoped Windows firewall rule for this port and private network adapter (adjust the adapter alias to match your system):

```powershell
New-NetFirewallRule -DisplayName "WingShelf LAN" -Direction Inbound -Action Allow -Protocol TCP -LocalPort 41732 -Profile Private -RemoteAddress LocalSubnet -InterfaceAlias "Wi-Fi"
```

Remove it when no longer needed:

```powershell
Remove-NetFirewallRule -DisplayName "WingShelf LAN"
```

Do not disable the firewall. For a port conflict, stop the old viewer; in regular mode another free port can be configured in config.json (update the URL and firewall rule accordingly).

## Technical implementation

Node.js standard library plus a locally bundled QR encoder, HTML/CSS/JavaScript. Documented local Eagle API:

- https://api.eagle.cool/library/info — folder tree
- https://api.eagle.cool/item/list — paginated catalog
- https://api.eagle.cool/item/info — complete metadata including annotation
- https://api.eagle.cool/item/thumbnail — local preview path

The classic API lacks a documented general original-file endpoint. The implementation uses the thumbnail path to identify the associated `<ID>.info` folder under `*.library/images`, finds only the associated file, validates type/path boundaries and streams it read-only; the interface does not receive local file paths. This compatibility assumption must be checked against the real Eagle version. If Eagle supplies no thumbnail path or an original cannot be identified unambiguously, the media may be unavailable.

Native browser formats: JPG, PNG, GIF, WebP, AVIF, BMP, ICO, MP4, WebM, M4V, MOV and OGV (browser/codec dependent). No transcoding. Formats such as MKV, AVI, PSD, SVG or RAW may have metadata and supported previews but do not play as originals. The catalog is read with pagination and retained in RAM for filtering; very large libraries can take longer and need more memory.

## Tests

Run `npm.cmd test` (Windows) or `npm test` in the viewer directory. The isolated mock server and artificial JPG/GIF/MP4 fixtures do not access personal libraries. Optional: `node test/mock.mjs --serve` starts a loopback demo and displays its URL; demo password is `Test-password-123` (not for real use). The integration and simulated DOM tests cover server access, sorting, GIF, zoom, swipe, fullscreen, custom reorder and media wall. They do not replace real browser and Android device testing.

## Directory structure

- `Start-Test.cmd`, `Start.cmd`, `Setup.ps1`, `Reset-Password.cmd`: Windows setup.
- `server.mjs`, `setup.mjs`, `connection.mjs`, `test-network.mjs`, `sort.mjs`: server, credentials, network/QR and sorting.
- `public/`: gallery, detail, gestures, zoom, experimental GIF decoder and preferences.
- `vendor/`: local QR encoder and license.
- `test/`: mock, test fixtures and integration tests.
- [Project changelog](../../../CHANGELOG.md): historical milestones.

This companion remains deliberately read-only. Compatibility with every Eagle version, browser, device and media format is not guaranteed.

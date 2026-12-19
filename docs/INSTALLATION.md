# Installation

For v0.7.4 see the [update manager and acceptance guide](UPDATES.md).

The latest privately accepted version is v0.7.4. The signed APKs and .eagleplugin files have been delivered separately; GitHub release assets will be attached after the release process is approved.

1. Windows: Install Node.js 22+. Open Eagle. Stop the service in the existing plugin and install the approved plugin package. The plugin ID is unchanged; existing pairing and settings live in `%APPDATA%\EagleMobileConnect`.
2. Start the service; optionally enable autostart for the active library. Use a Private Windows network profile on your trusted home network and allow the necessary firewall access only on private networks. Do not forward the port.
3. Android: Install the approved APK over the existing installed app, without uninstalling it. The package ID and signing certificate must match. Open the app and scan the plugin's pairing QR code if needed.
4. In Library / Sync, select folders or individual media to store locally. The offline library works without a PC connection once the sync completes.

See the [plugin guide](../plugins/mobile-connect/README.md) for additional information.

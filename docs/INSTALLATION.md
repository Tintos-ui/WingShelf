# Installation

Download approved Android and Windows packages from [GitHub Releases](https://github.com/Tintos-ui/WingShelf/releases), or use the signed package provided privately for acceptance testing. GitHub hosts software updates only, not your personal Eagle files.

## Windows and Android

1. Install Node.js 22+ on Windows and open Eagle. Install WingShelf Connect using the .eagleplugin file; for an upgrade, stop the existing service first. The plugin ID is unchanged and preferences and device credentials live in %APPDATA%\EagleMobileConnect.
2. On a new installation, **Password protected (recommended)** is selected. Enter a unique app-specific password of at least 12 characters, then Start service. Do not reuse your Eagle account password. Existing users keep their current preferences. Password-free test mode requires explicit confirmation when newly selected.
3. Use a trusted private Wi-Fi/Ethernet network with a Private Windows network profile and narrowly scoped firewall access. Local HTTP is not encrypted even in password mode; do not forward ports, use public tunnels, or host the viewer on the internet. If using the PC only, choose **This PC only**.
4. Install the approved APK on Android 8+. For an upgrade, install it over the existing app without uninstalling. Existing pairing and offline media should remain available.
5. In WingShelf Connect, select **Pair device** and scan the one-time pairing QR in Android. The app uses separate device credentials, not browser sign-in. Do not share pairing codes.
6. In Library / Sync, select folders or individual media to store locally. The offline library works without a PC connection after sync. Software updates can be checked directly from GitHub without the PC.

See the [plugin guide](../plugins/mobile-connect/README.md) and [update guide](UPDATES.md). Library editing is disabled by default. See the [metadata sync guide](METADATA-SYNC.md) before enabling writes from paired Android devices.

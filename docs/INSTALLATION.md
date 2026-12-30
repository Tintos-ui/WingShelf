# Installation

Download approved Android and Windows packages from [GitHub Releases](https://github.com/Tintos-ui/WingShelf/releases), or use the signed package provided privately for acceptance testing. GitHub hosts software updates only, not your personal Eagle files.

## Android only · v0.10.4 Beta

Install the [signed Beta APK](https://github.com/Tintos-ui/WingShelf/releases/tag/v0.10.4) over your existing installation, or use **Software updates → Beta → Check for updates**. Choose **Create library** at first launch or from **Manage libraries**, then **Create on this device → Add media**. Android stores a private copy. [Export a backup](LOCAL_LIBRARIES.md) before uninstalling or clearing app data.

## Connect to Eagle on Windows

Update both components for [manual transfers](LIBRARY_LINKS.md). Keep the selected Eagle library open on the desktop until transfers finish.

1. Install Node.js 22+ on Windows and open Eagle. Install WingShelf Connect using the .eagleplugin file; for an upgrade, stop the existing service first. The plugin ID is unchanged and preferences and device credentials live in %APPDATA%\EagleMobileConnect.
2. Open **Overview** in WingShelf Connect and start the service. No standalone browser password is needed: access requires a paired Android device. Existing autostart, network and pairing settings remain.
3. Use a trusted private Wi-Fi/Ethernet network with a Private Windows network profile and narrowly scoped firewall access. Local HTTP is not encrypted; never forward ports, use public tunnels or expose the service to the internet. **This PC only** disables phone access.
4. Install the approved APK on Android 8+. For an upgrade, install it over the existing app without uninstalling. Existing pairing and offline media should remain available.
5. In WingShelf Connect, open **Devices**, select **Pair device** and scan the one-time pairing QR in Android. The app uses separate device credentials, not browser sign-in. Do not share pairing codes.
6. In Library / Sync, select folders or individual media to store locally. The offline library works without a PC connection after sync. Software updates can be checked directly from GitHub without the PC.

See the [plugin guide](../plugins/mobile-connect/README.md) and [update guide](UPDATES.md). Library editing is disabled by default. See the [metadata sync guide](METADATA-SYNC.md) before enabling writes from paired Android devices.

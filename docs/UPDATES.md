# v0.7.4 · Private acceptance candidate

## One-time upgrade from v0.7.3

1. Stop the existing service in Eagle. Install/update **Eagle-Mobile-Connect-v0.7.4.eagleplugin** through Eagle as before (same plugin ID). Do not delete the library or `%APPDATA%\EagleMobileConnect`.
2. Start the service. On Android install **Eagle-Mobile-Viewer-v0.7.4.apk** over the installed app; do not uninstall. Android must show "Update". The original APK signature was used.
3. Check existing pairing, gallery preferences, offline media and autostart. Test on Wi-Fi and then offline.
4. Plugin: open **Software updates** and select **Eagle-Mobile-Suite-v0.7.4.emcupdate**. Import checks the signature and both SHA-256 checksums; the package-ready message appears. The same package cannot be installed again as a plugin update.
5. Android: App menu → Software updates → Check for updates. At the same version it should report that no newer update is available.

From v0.7.4 onwards, future updates need not require manual downloads of both the plugin and APK. The initial upgrade still uses the previous installation method.

## Private GitHub releases (existing transport)

- In GitHub Settings → Developer settings → Personal access tokens → Fine-grained tokens, create a token for **only** the private repository and set **Contents: Read-only**. Choose a limited lifetime.
- Enter the token only in the Eagle plugin password field. Windows DPAPI protects it under the current user. Do not send it in chats, URLs, source code, screenshots or to Android.
- The plugin checks the latest non-prerelease release at startup if a token is saved, and on demand. Download and installation do not start automatically.
- A release must have tag `vX.Y.Z` and the exact asset name `Eagle-Mobile-Suite-vX.Y.Z.emcupdate`. The APK and .eagleplugin can also be attached separately.
- The release API returns metadata; the binary is downloaded through GitHub's API using the token. Redirects to GitHub's asset hosts do not carry the token.
- If no release exists or permissions are missing, import a local package instead. Library data, media, device tokens, configuration and signing keys are not uploaded.
- Direct public GitHub downloads in the Android app are planned separately. The current Android update path still uses the paired LAN desktop.

## Installing a later update

1. Plugin: **Check for updates** → **Download**, or select a signed local file.
2. After reviewing the signed release notes, select **Install plugin update**. Exit Eagle completely, including its system tray process. The external installer waits at most five minutes and does not forcibly kill Eagle.
3. The old installation is moved unchanged to `%APPDATA%\EagleMobileConnect\updates\backups\backup-…`. Before that, the new version is staged in a separate directory. If final renaming fails, the old installation is restored.
4. Eagle restarts if possible; otherwise start it manually. Start the service if autostart is disabled.
5. Android shows an available update when connected. App menu → Software updates → Download & install. If needed, allow installation from this app in Android, return and select **Download & install** again. Before the system dialog, the APK is checked against the signed checksum, package ID, version code and installed certificate. Android requires confirmation.
6. The update package is offered only to paired devices when it matches the active desktop version. Media synchronization cannot access GitHub credentials.

## Recovery

- If the plugin fails to start after an update: exit Eagle and the connection service completely. Find the backup path in `last-install.json` in the update directory. Save or move the faulty plugin folder out of `%APPDATA%\Eagle\Plugins`, then move the backup to its **original name and location**. Alternatively reinstall the previous .eagleplugin in Eagle.
- Automatic rollback protects against file replacement failures, not every possible error after a successful start. There is no automatic Android downgrade. Android normally blocks lower version codes; do not uninstall if you want to keep offline data.
- After an interrupted installation, read the status in `last-install.json`. If an `install.lock` remains after a computer crash, remove it only once you have confirmed no update installer process is running. Keep the backup.
- The update manager expects plugins installed in Eagle's standard %APPDATA% plugin directory. Manually linked development directories require manual package installation.

## Developer build

Keep the signing key and password file outside the repository. Use the original signing key and a monotonically increasing Android version code. After verifying the APK with `apksigner verify --print-certs`:

```sh
python scripts/sync_viewer_assets.py --check
npm --prefix plugins/mobile-connect test
python scripts/package_plugin.py
python scripts/package_update.py --plugin dist/Eagle-Mobile-Connect-v0.7.4.eagleplugin --apk dist/Eagle-Mobile-Viewer-v0.7.4.apk --keystore /private/key.p12 --password-file /private/pass --notes /private/release-notes.txt --version-code 704 --output dist/Eagle-Mobile-Suite-v0.7.4.emcupdate
```

The signer is designed for Linux/OpenSSL; the private key is passed to OpenSSL through an in-memory pipe. It must never be published or bundled. The APK was built using Android SDK 35 / Build Tools and the original RSA certificate. A durable external signing-key backup is still pending.

## Acceptance checklist

- [ ] Android upgrade without uninstalling; pairing and offline storage retained.
- [ ] GIF and video focus: double tap in/out, Android Back, swipe, pinch, Fit/Fill, rotation; no black frames. Repeat offline.
- [ ] Sorting in the filter menu only; separate Shuffle (including detail and focus); normal gallery actions.
- [ ] Icon, settings and autostart.
- [ ] Import local package, reject identical installed version and tampered package.
- [ ] Save, check and remove local GitHub token. Clear status if no release exists.
- [ ] For a later approved newer version: real Windows desktop swap, actual backup, paired Android delivery, permission dialog, update without data loss.

Java/Node and package checks are automated; physical Windows/Eagle and Android behavior must be checked on real devices. The v0.7.4 usability acceptance test was successful according to the tester; a cross-version public update is not yet demonstrated.

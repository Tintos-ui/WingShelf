# Software updates

## First upgrade

Use the built-in updaters or install the latest signed APK over the existing Android app (do not uninstall). Package IDs, original signer and local data locations are unchanged. Existing configuration and offline media should remain available.

### Recovery for affected v0.7.5 or v0.7.6 desktop installs

An Eagle renderer can produce the error `The "listener" argument must be of type function. Received an instance of Object` during update checks. A checksum-guarded repair script is available under scripts/. It replaces only `js/updates.cjs` from a verified original v0.7.5 or v0.7.6 installation, saving the original outside Eagle's plugin tree. Exit Eagle fully before running the script; no administrator access, GitHub token or firewall change is needed. It is also possible to install the approved newer `.eagleplugin` manually after stopping the existing service.

After repairing the updater, select Check for updates, Download, then Install plugin update for v0.7.7 or a newer compatible release. Avoid reinstalling v0.7.6, which contains the original incompatible transport.

When testing a private candidate, unauthenticated GitHub checks cannot access unpublished or private releases. Use the signed local package or manually install the candidate. A GitHub access error during private testing is not a pairing failure. Once an approved public release exists, both components can check GitHub without credentials.

## Release channels

Stable is the default and only includes non-prerelease versions. Beta opts into previews as well as Stable. The highest eligible numeric version is selected from the latest 30 GitHub releases with the required assets; drafts are excluded. Both channels use unique, monotonically increasing numeric versions and Android version codes. A Stable channel switch never downgrades an installed Beta. Local packages with an explicit Beta channel also require Beta selection.

The update manager only checks automatically. It does not automatically download, install, restart Eagle, or prompt Android's installer without a user action.

## Android (independent of the PC)

Open **Software updates** in the app menu, pairing screen or connection screen. Select Stable or Beta and manually check if desired. Automatic checks run while the app is in the foreground, at most once per six hours per channel (even an unsuccessful check is throttled; manual checks remain available). No account, pairing, home Wi-Fi or desktop service is needed to check public releases.

After a signed release is found, review the version, channel and notes. Select **Download & install**. Android may require permission to install from this app; grant it, return and select the button again. Verify the system installer shows an update, then confirm. The APK must match the signed hash, size, version name/code, package ID and installed signing certificate.

The direct updater fetches GitHub release metadata and the signed manifest over HTTPS, using only the allowed GitHub asset hosts for redirected downloads. No library content, local address, pairing token or credential is sent to GitHub. **Check paired PC** is retained for local signed update packages; it needs the authorized LAN connection.

## Windows plugin

- **Updates** in WingShelf Connect has the same Stable/Beta selection. Check automatically at plugin startup or reopening, throttled to six hours per channel; manual checks are always available. The feedback panel shows the last check attempt (not necessarily a successful check) per channel and actionable errors. The repository link opens GitHub in the default browser.
- Public releases need no GitHub token. The optional private-repository token is stored under the Windows user context with DPAPI. Use a fine-grained read-only Contents token scoped to the repository, with a limited lifetime; never share it with Android or in an issue report.
- Select **Download** or import a signed local .emcupdate file. The signed package verifies the manifest, plugin files and APK. Review the notes, then select **Install & restart**. Starting with v0.8.3, the installer attempts a normal application quit when the verified Electron app object is available, otherwise sends a regular Windows window-close request. In v0.8.5 the installer brings Eagle's main window forward, validates the window handle, requests a normal exit and offers a visible, cancellable tray-quit fallback. It waits for full exit, installs verified files, relaunches the captured Eagle executable without inherited Node-mode flags, and checks whether Eagle remains running. The new plugin confirms its installed version when it loads. An upgrade from v0.8.4 to v0.8.5 still runs the older installer, so a manual quit may be needed once. Verification of the revised v0.8.5 installer requires a newer approved signed candidate. A staged equal-version package may be available for paired Android devices but cannot reinstall the same plugin version.
- The previous plugin is backed up unchanged in %APPDATA%\EagleMobileConnect\updates\backups. If replacement fails, the installer attempts to restore it. Restart Eagle manually if it does not restart automatically. It never forcibly terminates Eagle.

## Recovery

Exit Eagle and the connection service fully. Read last-install.json in the update directory for the backup path. Move the faulty plugin folder out of the active Plugins folder; restore the backup under its original name and location or install the previous .eagleplugin manually. This protects file replacement, not every possible runtime error. Do not uninstall Android to downgrade if you want to retain offline data. The installer expects Eagle's standard %APPDATA% plugin directory.

## Signed release artifacts

Each release uses a tag vX.Y.Z, the GitHub prerelease flag for Beta, and exact asset names:

- WingShelf-vX.Y.Z.apk
- WingShelf-Connect-vX.Y.Z.eagleplugin
- WingShelf-vX.Y.Z.emcupdate
- WingShelf-vX.Y.Z.update.json (standalone signed manifest)
- SHA256SUMS.txt

The manifest signature binds version, channel, notes, APK and desktop payload checksums and lengths. Legacy local signed manifests without a channel are treated as Stable; new GitHub releases require an explicit signed channel matching the GitHub prerelease flag. Never attach credentials, signing files or real library content. No artifacts are published from development branches.

```sh
python scripts/sync_viewer_assets.py --check
npm --prefix plugins/mobile-connect test
python scripts/package_plugin.py
python scripts/package_update.py --plugin dist/WingShelf-Connect-v0.7.7.eagleplugin --apk dist/WingShelf-v0.7.7.apk --keystore /private/key.p12 --password-file /private/pass --notes /private/release-notes.txt --version-code 707 --channel stable --output dist/WingShelf-v0.7.7.emcupdate --manifest-output dist/WingShelf-v0.7.7.update.json
```

Sign the APK first with the original key, verify its certificate and version, then create the signed package. Keep the encrypted signing key and password outside Git, including private repositories. A durable, encrypted signing-key backup has been confirmed. Keep the private key and password in controlled storage, never in the release assets.

## Acceptance

- [ ] Upgrade from a supported previous signed installation without uninstalling; verify existing pairing, offline library, pending edits, preferences and desktop settings. Use the historical v0.7.5/v0.7.6 repair instructions only if the affected installer is actually present.
- [ ] On a clean test profile, the service starts without a browser password and rejects anonymous catalog, media and frontend requests. Existing test-mode configurations also require pairing.
- [ ] Verify regular browser access is rejected while a paired Android app can still open the live library and sync.
- [ ] Open Software updates before pairing / without PC / while on mobile data. Check manually, change channels, restart and verify the selection persists. Private releases may be inaccessible.
- [ ] Import the local signed package; reject tampered bytes, downgrades and Beta packages on Stable. Current version cannot be reinstalled by the updater.
- [ ] Media wall controls: Immediately, 2/4/8 seconds, Never; tap to reveal, exit fullscreen and return with Back. Detail focus timing stays independent.
- [ ] Verify English labels, folders, tags, GIF/video, offline sync, organizing, shuffle, pinch, orientation and Windows autostart.
- [ ] Test actual direct GitHub update on mobile data with the PC off, and desktop GitHub download/backup/installation. Check Beta opt-in and Stable rejection of previews.
- [ ] For an upgrade starting from v0.8.5, verify normal exit and tray fallback/cancellation, full Eagle process exit, recovery backup, successful relaunch and loaded plugin version. Record the exact source and target versions.

Each release is signed and tested locally before publication; actual device acceptance and the live public-release download remain separate checks.

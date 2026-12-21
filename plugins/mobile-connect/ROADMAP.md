# WingShelf Connect roadmap

The central [WingShelf roadmap](../../docs/ROADMAP.md) is the authoritative proposed development scope for the Android application and Connect. The [project status](../../docs/PROJECT_STATUS.md) and [changelog](../../CHANGELOG.md) show what is already implemented and released.

Desktop-side work currently focuses on connection reliability, authorized library access, update recovery and supporting mobile workflows. Search profiles, native tag organization, metadata editing and two-way metadata sync have already shipped.

Future mobile imports and browser capture require a separately approved import architecture using documented Eagle operations, explicit permissions, input validation, duplicate handling, previews, transfer status and retry. A mobile browser integration must use supported interfaces; the existing desktop extension is not a mobile implementation.

Technical references for future exploration:

- [Firefox extensions for Android](https://extensionworkshop.com/documentation/develop/developing-extensions-for-firefox-for-android/)
- [Android receiving shared data](https://developer.android.com/training/sharing/receive)
- [Eagle API](https://api.eagle.cool/)

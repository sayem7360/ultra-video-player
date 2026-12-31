# Ultra Video Player
Offline Android 11+ video player (Kotlin, Compose Material 3, Media3).

## Features
Library scan, folders, search, sort, favorites, recent, resume, share, info, confirmed delete,
playback speed, subtitles (SRT/VTT/ASS), audio track, ratio, rotate, PiP, gestures.

## Build
- Android Studio: open this folder, use JDK 17 and Gradle 8.7, then Run.
- GitHub: push, open Actions > Build APK, download the `apk` artifact.
  The `.github` folder must be uploaded too.

Also: playlists, rename, trim/rotate/flip/audio extract, Bengali, light theme, settings, sleep timer.

## Updating
Raise versionCode, push, rebuild. app/debug.p12 keeps the signature the same so the new APK installs over the old one.
It is a test key: create a private one before publishing the app.

## Not included
Crop, background audio, Room, hide/rename folders, format/duration filters, recently deleted.

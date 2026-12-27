<p align="center">
  <a href="https://github.com/Floflorean/sift-gallery-cleaner/releases/download/latest/Sift.apk">
    <picture>
      <source media="(prefers-color-scheme: dark)" srcset="screenshots/header-dark.svg" />
      <source media="(prefers-color-scheme: light)" srcset="screenshots/header-light.svg" />
      <img src="screenshots/header-light.svg" alt="Sift — A fast, offline swipe cleaner for your Android gallery. Download APK" width="100%" />
    </picture>
  </a>
</p>

<div align="center">

[![Android](https://img.shields.io/badge/Android-10%2B-3DDC84?style=flat-square&logo=android&logoColor=white)](https://github.com/Floflorean/sift-gallery-cleaner/releases/latest)
[![Kotlin](https://img.shields.io/badge/Kotlin-Jetpack%20Compose-7F52FF?style=flat-square&logo=kotlin&logoColor=white)](https://developer.android.com/compose)
[![Offline](https://img.shields.io/badge/Network-No%20Internet%20Permission-0F1215?style=flat-square)](#privacy--permissions)
[![License: GPL v3](https://img.shields.io/badge/License-GPLv3-14B8A6?style=flat-square)](LICENSE)

<br />

<p align="center">
  <img src="screenshots/home-dark.png" alt="Sift AMOLED Dark Home" width="250" />
  &nbsp;&nbsp;
  <img src="screenshots/deck-dark.png" alt="Sift Swipe Deck" width="250" />
  &nbsp;&nbsp;
  <img src="screenshots/home-light.png" alt="Sift Light Theme" width="250" />
</p>

</div>

---

## Why Sift?

Most gallery cleaners lock basic filters (like large videos or screenshots) behind subscriptions, show ads between swipes, or bundle analytics SDKs. Sift is a lightweight, 100% offline alternative built in Kotlin and Jetpack Compose so you can clear gigabytes from your camera roll at 120Hz without any paywalls.

## Features

- **Swipe-to-clean deck**: Swipe right to keep, swipe left to stage for Trash. Includes instant Undo, pinch-to-zoom photo inspection, and share support.
- **Inline video playback**: Videos autoplay muted directly on the card via Media3 ExoPlayer, with tap-to-unmute and playback controls.
- **Organize how you want**:
  - Group **By Month**, **By Folder**, or **Random** shuffle from the floating bottom bar.
  - Filter by **All**, **Photos**, **Videos**, **Screenshots**, **> 10 MB**, or **> 50 MB**.
  - Sort by **Newest**, **Oldest**, or **Largest**.
- **Safe batch trash**: Swiping left never deletes anything immediately. Review staged items in the Trash sheet, restore anything you changed your mind about, and confirm once using Android's native Trash dialog (`MediaStore.createTrashRequest`).
- **Remembers your progress**: Keeps track of reviewed photos and videos locally, with an option in Settings to hide completed groups.
- **AMOLED & Light themes**: Borderless pure-black AMOLED mode (`#000000`) and clean Light mode with a radial theme toggle.

## Install

1. Download the latest [**Sift.apk**](https://github.com/Floflorean/sift-gallery-cleaner/releases/download/latest/Sift.apk).
2. Open the downloaded `.apk` on your Android device (Android 10 / API 29 or newer).
3. Allow installing from your browser/file manager if prompted, then grant gallery read access on first launch.

## Privacy & Permissions

- **Zero network access**: `android.permission.INTERNET` is not declared anywhere in `AndroidManifest.xml`. The app physically cannot send data off your phone.
- **Read-only media access** (`READ_MEDIA_IMAGES`, `READ_MEDIA_VIDEO`, and partial access on Android 14+): used solely to index and preview local photos and videos.
- **System-confirmed deletion**: Moving items to Trash goes through Android's built-in `MediaStore` confirmation prompt.

## Build from Source

Requires **JDK 17** and Android SDK 35 (Gradle 8.9):

```bash
git clone https://github.com/Floflorean/sift-gallery-cleaner.git
cd sift-gallery-cleaner
gradle assembleRelease
```

The optimized R8 APK will be written to `app/build/outputs/apk/release/app-release.apk`.

## Sister App

- [**Sift Files**](https://github.com/Floflorean/sift-files-cleaner) — The same swipe workflow built for PDFs, Excel spreadsheets, Word docs, audio files, and downloads.

## License

Licensed under the [GNU General Public License v3.0](LICENSE).

# Sift — Swipe Gallery Cleaner (Android)

Private, 100% offline Material Design 3 gallery cleaner inspired by Sponge, built in Kotlin + Jetpack Compose with all filters unlocked.

## Features
- **Swipe-to-clean deck**: Swipe left to stage for Trash, swipe right to Keep, with spring physics, Undo, and tap-to-fullscreen zoom/inspect.
- **Inline video playback**: Videos autoplay muted right on the swipe card (Media3 ExoPlayer) with tap-to-unmute and playback controls.
- **All filters & sorting unlocked**:
  - Filter by **All**, **Photos**, **Videos**, **Screenshots**, **Large (>10 MB)**, or **Huge (>50 MB)**.
  - Group **By Month**, **By Folder/Album**, or **Random Shuffle**.
  - Sort by **Newest**, **Oldest**, or **Largest first**.
- **Safe batch review**: Nothing is deleted on swipe—review all staged items in the Trash Tray and confirm once via Android's native Trash dialog (`MediaStore.createTrashRequest`).
- **Progress memory**: Remembers reviewed items and tracks total storage reclaimed across sessions.

## Push to a Private GitHub Repo & Build APK
Run this in PowerShell inside this folder:

```powershell
git init -b main
git add .
git commit -m "Initial scaffold"
gh repo create sift-gallery-cleaner --private --source=. --remote=origin --push
```

Then open your repo on GitHub -> **Actions** -> **Build Android APK** -> download **`Sift-debug-apk`** and install it on your phone.

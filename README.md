# MediaOpt (Media Optimizer)

[![License: GPL v3](https://img.shields.io/badge/License-GPLv3-blue.svg)](LICENSE)
![Platform](https://img.shields.io/badge/Platform-Android_8.0+_(API_26+)-3DDC84)
![Kotlin](https://img.shields.io/badge/Kotlin-2.4.21-7F52FF)
![Compose](https://img.shields.io/badge/Jetpack_Compose-Material_3-4285F4)

**MediaOpt** (`com.zaswix.mediaopt`) is a **100% offline Android image & video compressor** built with Kotlin, Jetpack Compose, and **Media3 Transformer**. Shrink large photos and videos directly on your device while preserving EXIF metadata and saving cleanly through `MediaStore`.

## Features
- **Offline Image & Video Compression**: Powered by custom `ImageCompressor` and Media3 Transformer (`1.11.1`) `VideoCompressor` — nothing is uploaded anywhere.
- **EXIF Preservation**: Keeps important image metadata intact during compression.
- **Batch Queue & Foreground Service**: Queue multiple items and run compression reliably in the background via `CompressionForegroundService` (`dataSync`).
- **Presets & Savings Stats**: Configurable compression presets plus a summary screen showing total space saved.
- **MediaStore Integration**: Writes compressed media safely to device storage with zero legacy storage hacks.
- **Automated Release CI**: Includes `.github/workflows/android-build-release.yml`.

## Project Structure
```text
Media-optimizer/
├── .github/workflows/
│   └── android-build-release.yml         # CI build & release workflow
├── app/
│   ├── build.gradle.kts                  # App config (applicationId com.zaswix.mediaopt, minSdk 26, targetSdk 35)
│   └── src/main/
│       ├── AndroidManifest.xml           # Foreground service & notification permissions
│       ├── java/com/zaswix/mediaopt/
│       │   ├── data/
│       │   │   ├── CompressionEngine.kt           # Unified compression coordinator
│       │   │   ├── CompressionForegroundService.kt# Background batch processing service
│       │   │   ├── CompressionQueueManager.kt     # Queue state & scheduling
│       │   │   ├── ImageCompressor.kt             # Image resize/compress + EXIF handling
│       │   │   ├── VideoCompressor.kt             # Media3 Transformer video compression
│       │   │   ├── MediaPickerMetadataResolver.kt # Reads picked media metadata
│       │   │   ├── MediaStoreWriter.kt            # Saves outputs to MediaStore
│       │   │   └── SettingsAndStatsRepository.kt  # Presets & space-saved persistence
│       │   ├── domain/model/MediaModels.kt        # Shared domain models
│       │   └── ui/
│       │       ├── MediaOptApp.kt                 # Navigation & app scaffold
│       │       ├── MediaOptViewModel.kt           # UI state & actions
│       │       ├── components/TactileSurfaces.kt  # Custom reusable cards/surfaces
│       │       ├── screens/                       # DashboardQueue, SettingsPresets, Summary
│       │       └── theme/                         # Color, Theme, Typography
│       └── res/                          # Fonts (Space Grotesk, Plus Jakarta Sans, JetBrains Mono), icons & XML
├── gradle/libs.versions.toml             # AGP 9.1.1, Kotlin 2.4.21, Compose BOM, Media3 1.11.1
├── build.gradle.kts
└── settings.gradle.kts
```

## Permissions Used
- `FOREGROUND_SERVICE` & `FOREGROUND_SERVICE_DATA_SYNC` — processes video/image queues without being killed by Android.
- `POST_NOTIFICATIONS` — shows live compression progress.
*(Zero `INTERNET` permission required.)*

## Build & Run
**Prerequisites:** Android Studio, JDK 11+, Android SDK 35

```bash
git clone https://github.com/iyuji9041-ops/Media-optimizer.git
cd Media-optimizer
./gradlew assembleDebug
```
Or open in Android Studio and click **Run**.

## Forking & Contributing
1. **Fork** the repository.
2. Create a feature branch: `git checkout -b feature/my-improvement`
3. Where to look first:
   - Compression algorithms → `data/ImageCompressor.kt` & `data/VideoCompressor.kt`
   - UI screens → `ui/screens/`
   - State logic → `ui/MediaOptViewModel.kt`
4. Note: Keep your fork's `applicationId` updated in `app/build.gradle.kts` if installing alongside the original app.
5. Open a Pull Request!

## License & Credit
Licensed under the [GNU General Public License v3.0](LICENSE) — © 2026 **Zaswix (iyuji9041-ops)**.  
Any modified or forked distribution must remain open-source under GPL-3.0 and preserve attribution.

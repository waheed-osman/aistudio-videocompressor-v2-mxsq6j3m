# Masar Video Compressor & Phone Cleaner — Android APK

Native Android mobile app built with **Kotlin + Jetpack Compose + Material 3 + Media3**:

- **Background Batch Video Compressor**: Compress multiple videos or entire folders simultaneously while preserving original audio, with thumbnails, duration, live notification progress, and WakeLock support when minimized or screen-locked
- **Duplicates, Similarity & Quality Sorter**: Detect exact SHA-256 duplicates, visually/name-similar files (`dHash`), and low-quality photos/videos with thumbnails and 1-tap safe move to `.MasarTrash`
- **PIN App Lock & Private Vault**: Protect the app or deletion actions with a PIN and hide sensitive media inside `.MasarVault` (`.nomedia`)
- Bilingual **Arabic (RTL)** / **English (LTR)** and **Dark / Light** theme toggle

## Building the APK on GitHub Actions

Push this repository to GitHub and open the **Actions** tab. The workflow **Build Masar Android APK** (`.github/workflows/build-android.yml`) will automatically:
1. Run `gradle testDebugUnitTest`
2. Build `app-debug.apk` with `gradle assembleDebug`
3. Upload **`MasarFileOrganizer-Android-APK`** in the workflow **Artifacts** section for direct installation on your Android phone.

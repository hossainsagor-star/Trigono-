# Trigono Native Android Application

Native Kotlin Android application (`com.trigono.app`) for installing, managing, updating, and running `.xpc` HTML-based operating systems with a symmetrical `24px` pure-black viewport, private `storage/user/` filesystem, native download & notification managers, and Firebase Realtime Database release checks.

## Prerequisites

- **Android Studio** Ladybug / Meerkat or newer (JDK 17+)
- **Android SDK** Platform 35 (`compileSdk = 35`, `minSdk = 26`)
- **`app/google-services.json`** is already configured for Firebase Realtime Database (`trigono-4758f`).

## Building an Installable APK

### Option A: GitHub Actions Workflow (Cloud APK Build)
1. Push this project to a GitHub repository.
2. Open the **Actions** tab and run **Build Trigono Android APK** (runs automatically on push to `main` / `master`).
3. Download the **`trigono-debug-apk`** artifact (`app-debug.apk`) and install it on Android.

### Option B: Android Studio (Local Build)
1. Open the `android/` directory in Android Studio.
2. Wait for Gradle Sync to download dependencies (`Gradle 8.11.1`, `Firebase BoM 35.2.0`).
3. Choose **Build -> Build Bundle(s) / APK(s) -> Build APK(s)** (or **Run** directly on a connected Android device/emulator).
4. The installable APK is written to:
   `app/build/outputs/apk/debug/app-debug.apk`

### Option C: Command Line
```bash
cd android
gradle assembleDebug
```
For a release APK:
```bash
gradle assembleRelease
```

## XPC Package Specification

An `.xpc` file is a standard ZIP archive containing:

```text
Trigono_OS.xpc
├── manifest.x
├── abc.html          (or value of `start` field)
└── res/
    ├── ic.png        (or value of `ic` field)
    ├── logo.webp
    ├── images/
    ├── audios/
    └── videos/
```

Required `manifest.x` format:

```text
name: Tor OS
version: 1.0
ic: res/ic.png
start: abc.html
orientation: A
signature: V7#q9!Lm2@R8x$4P
```

- `orientation`: `L` (Landscape), `P` (Portrait), or `A` (All)
- `signature`: Exact 16-character key (`V7#q9!Lm2@R8x$4P`) validated directly from `manifest.x` during installation.

## Documentation

- `docs/FIREBASE_SETUP.md` — Firebase Realtime Database setup
- `docs/RTDB_SCHEMA.md` — `/trigono/os/` JSON contract and Admin Panel compatibility
- `docs/JAVASCRIPT_API.md` — `Trigono.storage`, `Trigono.download`, `Trigono.notification`, `Trigono.system`

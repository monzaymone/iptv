# StreamBox IPTV Player

**StreamBox** (`com.streambox.tv`) is an Android TV, Fire TV, and touchscreen Android IPTV media player built with Kotlin, Jetpack Compose (`androidx.tv:tv-material`), Media3 ExoPlayer, and Room. It includes an optional Node.js companion web service (`companion/`) for QR-code phone pairing and Firebase Cloud Sync.

> **Player only:** StreamBox ships with **zero** bundled channels, playlists, EPG feeds, or copyrighted streams. You provide your own playlist or Xtream Codes login.

## Features

- **Xtream Codes & M3U/M3U8 Support:** Sign in with Xtream Codes server credentials, paste an M3U/M3U8 URL, or open a local playlist file (auto-detects Xtream `get.php` links).
- **Live TV & Categories:** Browse grouped live channels, search across playlists, view now/next EPG metadata, and zap smoothly between channels.
- **XMLTV EPG TV Guide:** Streaming parser with automatic gzip decompression (`.xml` and `.xml.gz`) and timezone handling for timeline guide browsing.
- **VOD Movies & Series:** Organized movie catalog and series/season/episode browser with persistent watch-progress resume.
- **Favorites & Multi-Profile Support:** Manage multiple playlists/profiles and favorite channels/items stored locally in Room.
- **Hybrid TV D-Pad & Touchscreen UI:** Custom `TvTouch` interaction layer supports both remote-control D-pad navigation and direct touch taps/long-presses.
- **Privacy-Preserving Cloud Sync (Optional):** Link devices via a 6-character code or QR code (pure-Kotlin ISO/IEC 18004 QR encoder) using the included companion service. **Xtream passwords remain strictly on-device and are never uploaded to Firestore.**

## Project Structure

```text
.
├── app/                                # Android TV / Android application (Kotlin + Compose)
│   ├── build.gradle.kts                # Build config, optional Firebase config & release signing
│   ├── proguard-rules.pro              # R8 / ProGuard rules
│   └── src/
│       ├── main/java/com/streambox/tv/ # Data layer (Room, M3U/XMLTV parsers, Xtream, CloudSync), player & UI
│       └── test/java/com/streambox/tv/ # JVM unit tests (parsers, Xtream client, sync codec, QR encoder)
├── companion/                          # Optional QR pairing & cloud-playlist web service (Express + Firebase)
│   ├── server.mjs                      # Express API (/api/pair/start, /api/pair/complete, /api/pair/poll)
│   ├── src/client.js                   # Browser client bundled via esbuild to public/app.js
│   ├── public/index.html               # Companion pairing & playlist management UI
│   ├── firebase-applet-config.example.json
│   └── package.json
├── firebase-applet-config.example.json # Root Firebase config template for Android builds
├── firebase-blueprint.json             # Firestore data model blueprint
├── firestore.rules                     # Cloud Firestore security rules
├── gradle/ & gradlew*                  # Gradle 8.11.1 wrapper
├── build.gradle.kts
├── settings.gradle.kts
└── gradle.properties
```

## Prerequisites

- **JDK 17+**
- **Android SDK** (`compileSdk = 35`, `minSdk = 23`, `targetSdk = 35`)
- **Node.js 22+** (only needed for the optional `companion/` web service)

## Build & Test (Android App)

1. Point Gradle to your Android SDK in `local.properties` (gitignored):
   ```properties
   sdk.dir=/path/to/android-sdk
   ```
2. Run unit tests and assemble the debug APK using the Gradle wrapper:
   ```bash
   ./gradlew testDebugUnitTest assembleDebug
   ```
   The debug APK is written to `app/build/outputs/apk/debug/app-debug.apk`.

### Release Signing (Optional)

Release builds read keystore credentials from environment variables or `local.properties` (never committed):

```bash
export STREAMBOX_STORE_PASSWORD="your-store-password"
export STREAMBOX_KEY_ALIAS="your-key-alias"
export STREAMBOX_KEY_PASSWORD="your-key-password"
./gradlew assembleRelease
```

Place your keystore at `streambox-release.keystore` in the repository root (already excluded by `.gitignore`).

Alternatively, add these keys to `local.properties`:
```properties
streambox.storePassword=your-store-password
streambox.keyAlias=your-key-alias
streambox.keyPassword=your-key-password
```

## Optional Firebase Cloud Sync & Companion Service

Cloud sync is completely optional—StreamBox works standalone with local storage. To enable Google Sign-In QR pairing and Firestore sync:

1. Create a Firebase project with **Google Sign-In** authentication and a **Cloud Firestore** database (named `streambox-db` or matching your config), then deploy `firestore.rules`.
2. Copy the example config templates (both live configs are gitignored):
   ```bash
   cp firebase-applet-config.example.json firebase-applet-config.json
   cp companion/firebase-applet-config.example.json companion/firebase-applet-config.json
   ```
   Fill in your Firebase web app values and set `companionUrl` in the root `firebase-applet-config.json` (or pass `STREAMBOX_COMPANION_URL` at build time).
3. Install, bundle, and start the companion service:
   ```bash
   cd companion
   npm install
   npm run build
   npm start
   ```
   The server listens on `$PORT` (default `8080`) and serves `/healthz`, `/api/pair/*`, and the bundled companion web UI. Because it verifies Firebase ID tokens via `firebase-admin`, deploy it on a Node.js host with Firebase Admin credentials (e.g., Google Cloud Run) rather than static-only hosting.

## Privacy & Security

- Xtream Codes passwords and local `M3U_FILE` URIs are stripped before any cloud sync (`CloudSyncCodec`).
- Local secrets, signing keystores, APKs, build outputs, `node_modules/`, and live Firebase configs are excluded via `.gitignore`.

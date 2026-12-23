# QuickPDF (`pdfapp`)

A **3.6 MB**, 100% offline, PDF-only Android viewer and basic editor built for privacy, speed, and minimal attack surface.

## Why It's One of the Safest, Lightest Offline PDF Viewers

Most mobile PDF apps weigh 80–200 MB and bundle ad SDKs, trackers, cloud sync, native C++ rendering engines, and broad storage permissions. QuickPDF strips all of that out:

| | Typical PDF App | QuickPDF |
| :--- | :--- | :--- |
| **APK Size** | 80–200 MB | **3.6 MB** (1.89 MB DEX) |
| **Network Permission** | `INTERNET` + analytics | **None** (physically cannot phone home) |
| **Storage Permission** | Broad file access | **None** (Android Storage Access Framework only) |
| **Native `.so` Libraries** | 15–50 MB bundled C/C++ | **None** (uses Android's built-in `PdfRenderer`) |
| **Ads / Trackers / Accounts** | Yes | **None** |
| **Cloud / ADB Backup** | Often enabled | **Disabled** (`allowBackup="false"`) |

### Security by Design
- **Strictly offline & permissionless:** Declares no `INTERNET` or storage permissions. Documents stay on your device.
- **No `file://` or self-provider IPC leaks:** Accepts external `content://` URIs only (no `file://`, no `BROWSABLE`), and rejects its own `FileProvider` authority.
- **Isolated recents & read-only access:** Uses single-use, URI-bound in-process launch tokens so external apps cannot spoof start pages or alter Recents. Opens files read-only via SAF.
- **No destructive overwrites:** Saving always uses Android's system file picker (`CreateDocument`) instead of truncating the original file in place.
- **Hardened file & memory handling:** Copies incoming streams with a **150 MB** cap, coroutine cancellation checks, `%PDF-` magic-header validation, guaranteed temp-file cleanup, and bounded memory (8 MB mixed RAM/temp) for saving and search.
- **Screen & touch privacy:** Sets `FLAG_SECURE` in the viewer (prevents Recents thumbnails and screen capture) and `filterTouchesWhenObscured` on primary action controls.
- **Minimal dependency footprint:** Excludes transitive `org.bouncycastle` (only needed for unsupported PKCS#7 public-key PDFs) and strips unused `pdfbox-android` classes with R8 (`0` BouncyCastle classes, `0` JavaScript/XML DOM action classes in the release DEX).
- **Modern release signing:** Release builds sign with **APK Signature Scheme v2 + v3** and never fall back silently to a debug key.

## Features
- **Viewing:** Continuous scroll, pinch-to-zoom (1×–4×), double-tap zoom, tap-to-hide bars, page scrubber, jump-to-page, and **Normal / Dark / Sepia** reading modes.
- **Basic Editing** *(lossless save — original selectable text stays intact)*:
  - **Draw & Highlight:** Smooth strokes, color palettes, 3 widths, translucent `MULTIPLY` highlights.
  - **Text:** Tap to add (stays upright on rotated pages), drag, edit, delete, with clamped bitmap fallback for Unicode scripts.
  - **Sign:** Vector signature pad with optional save-for-reuse (preserves aspect ratio), drag, resize, and delete.
  - **Erase & Undo/Redo:** Deduplicated per-gesture eraser and 40-step undo/redo.
  - **Page Organizer:** Jump, rotate 90°, reorder, or delete pages.
- **Search & Share:** In-document text search (respects reordered pages) and safe sharing via `FileProvider` (`share/` only, sanitized filenames, `ClipData.newUri`).

## Install
Download the latest `QuickPDF-v*.apk` from the **Releases** page, verify its SHA-256 against the release checksum, and install on Android 7.0+ (`minSdk 24`, `targetSdk 35`).

## Build from Source
Requires JDK 17+ and Android SDK 35.

Create a `keystore.properties` file in the project root (gitignored — **never commit it or your `.jks` key**):

```properties
storeFile=quickpdf-release.jks
storePassword=YOUR_PASSWORD
keyAlias=quickpdf
keyPassword=YOUR_PASSWORD
```

Run tests, lint, and build:

```bash
gradle testDebugUnitTest lintRelease assembleRelease
```

The signed APK is output to `app/build/outputs/apk/release/app-release.apk`.

### Automated Builds (GitHub Actions)
[`.github/workflows/release.yml`](.github/workflows/release.yml) runs tests, lint, builds and verifies the signed APK, and attaches `QuickPDF-<tag>.apk` + its `.sha256` file to the GitHub Release (on any pushed `v*` tag or manual **Actions → Build & Release APK → Run workflow**).

Add these four repository secrets under **Settings → Secrets and variables → Actions** before running it:
- `KEYSTORE_BASE64` — base64-encoded PKCS#12/JKS keystore (`base64 -w0 quickpdf-release.jks`)
- `KEYSTORE_PASSWORD`
- `KEY_ALIAS`
- `KEY_PASSWORD`

## Honest Scope & Limitations
- Does not open password-protected or PKCS#7 public-key-encrypted PDFs.
- Saved signatures and recent-file metadata are stored in Android `MODE_PRIVATE` `SharedPreferences` (sandboxed from other apps and excluded from cloud/ADB backup, though not Keystore-encrypted against root access).
- `FLAG_SECURE` disables screenshots inside the viewer.
- Uses `com.tom-roush:pdfbox-android:2.0.27.0` (with `org.bouncycastle` excluded); upstream Maven releases of that fork paused in 2023.

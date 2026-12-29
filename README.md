<div align="center">

# QuickPDF

**A 3.6 MB, 100% offline, permissionless Android PDF viewer and basic editor.**

[![Latest Release](https://img.shields.io/github/v/release/cyberdarwan/pdfapp?label=release)](https://github.com/cyberdarwan/pdfapp/releases/latest)
[![License: GPL-3.0](https://img.shields.io/badge/License-GPL--3.0-blue.svg)](LICENSE)
[![APK Size](https://img.shields.io/badge/APK-3.6%20MB-brightgreen)](https://github.com/cyberdarwan/pdfapp/releases/latest)
[![Permissions](https://img.shields.io/badge/permissions-0%20system%20(offline)-success)](#verifiable-privacy--security-claims)
[![Android](https://img.shields.io/badge/Android-7.0%2B%20(API%2024--35)-3DDC84?logo=android&logoColor=white)](https://github.com/cyberdarwan/pdfapp/releases/latest)
[![CI](https://github.com/cyberdarwan/pdfapp/actions/workflows/ci.yml/badge.svg)](https://github.com/cyberdarwan/pdfapp/actions/workflows/ci.yml)

*No `INTERNET` permission. No storage permission. No native `.so` libraries. No ads, trackers, or accounts.*

</div>

---

## Why QuickPDF?

Hardened, minimal FOSS viewers like **GrapheneOS PDF Viewer** are great, but they are **read-only**. Full-featured PDF suites often weigh 80–200 MB and bundle native C/C++ rendering engines, telemetry, accounts, and `INTERNET` / broad storage permissions.

QuickPDF sits in the middle: **a tiny, zero-permission viewer that also lets you losslessly annotate, sign, and organize pages.**

| Feature | Typical 80–200 MB PDF App | Read-Only FOSS Viewers *(e.g., GrapheneOS PDF Viewer)* | **QuickPDF** |
| :--- | :---: | :---: | :---: |
| **APK Size** | 80–200 MB | Small | **3.6 MB** *(3.55 MiB)* |
| **`INTERNET` Permission** | Yes | None | **None** |
| **Storage Permission** | Broad file access | None (SAF) | **None (SAF only)** |
| **Bundled Native `.so` Libs** | 15–50 MB C/C++ | None / minimal | **None** *(Android `PdfRenderer`)* |
| **Draw / Highlight / Text / Sign** | Often paywalled | No *(read-only)* | **Yes (lossless save)** |
| **Rotate / Reorder / Delete Pages** | Often paywalled | No | **Yes** |
| **In-Document Text Search** | Yes | Varies | **Yes** |
| **Ads / Trackers / Accounts** | Yes | None | **None** |

---

## Features
- **Viewing:** Continuous scroll, pinch-to-zoom (1×–4×), double-tap zoom, tap-to-hide bars, page scrubber, jump-to-page, and **Normal / Dark / Sepia** reading modes.
- **Basic Editing** *(lossless save — original selectable text stays intact)*:
  - **Draw & Highlight:** Smooth strokes, color palettes, 3 widths, translucent `MULTIPLY` highlights.
  - **Text:** Tap to add (stays upright on rotated pages), drag, edit, delete, with clamped bitmap fallback for Unicode scripts.
  - **Sign:** Vector signature pad with optional save-for-reuse (preserves aspect ratio), drag, resize, and delete.
  - **Erase & Undo/Redo:** Deduplicated per-gesture eraser and 40-step undo/redo.
  - **Page Organizer:** Jump, rotate 90°, reorder, or delete pages.
- **Search & Share:** In-document text search (respects reordered pages) and safe sharing via `FileProvider` (`share/` only, sanitized filenames, `ClipData.newUri`).

---

## Install

### Option 1: GitHub Releases *(Android 7.0+ / API 24–35)*
Download `QuickPDF-v*.apk` and its `.sha256` file from **[GitHub Releases](https://github.com/cyberdarwan/pdfapp/releases/latest)**, verify the checksum, and install:

```bash
sha256sum -c QuickPDF-v1.0.1.apk.sha256
```

### Option 2: Obtainium *(automatic updates from GitHub)*
Add `https://github.com/cyberdarwan/pdfapp` inside [Obtainium](https://github.com/ImranR98/Obtainium) (or tap the badge below):

[![Get it on Obtainium](https://img.shields.io/badge/Obtainium-Get%20from%20GitHub-purple)](https://apps.obtainium.imranr.dev/redirect?r=obtainium://add/https://github.com/cyberdarwan/pdfapp)

---

## Verifiable Privacy & Security Claims

Verify any release APK directly before installing:

<details>
<summary><strong>Verified output from <code>QuickPDF-v1.0.1.apk</code> (<code>aapt2</code> / <code>unzip</code>)</strong></summary>

```text
$ aapt2 dump permissions QuickPDF-v1.0.1.apk
package: com.quickpdf.viewer
permission: com.quickpdf.viewer.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION
uses-permission: name='com.quickpdf.viewer.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION'

$ unzip -l QuickPDF-v1.0.1.apk | grep -E '\.so$' || echo "0 native .so libraries"
0 native .so libraries
```

*Note: `DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION` is a self-scoped, signature-level permission automatically merged by AndroidX Core (`androidx.core:core-ktx`) to lock down dynamic broadcast receivers on Android 13+. QuickPDF declares **zero** Android system permissions (`INTERNET`, storage, camera, location, etc.).*

You can also verify the APK signature:
```bash
apksigner verify --verbose QuickPDF-v1.0.1.apk
```

</details>

- **Strictly offline & permissionless:** Declares no `INTERNET` or storage permissions in [`AndroidManifest.xml`](app/src/main/AndroidManifest.xml). Documents stay on your device.
- **No `file://` or self-provider IPC leaks:** Accepts external `content://` URIs only (no `file://`, no `BROWSABLE`), and rejects its own `FileProvider` authority.
- **Isolated recents & read-only access:** Uses single-use, URI-bound in-process launch tokens so external apps cannot spoof start pages or alter Recents. Opens files read-only via SAF.
- **No destructive overwrites:** Saving always uses Android's system file picker (`CreateDocument`) instead of truncating the original file in place.
- **Hardened file & memory handling:** Copies incoming streams with a **150 MB** cap, coroutine cancellation checks, `%PDF-` magic-header validation, guaranteed temp-file cleanup, and bounded memory (8 MB mixed RAM/temp) for saving and search.
- **Cloud / ADB backup disabled:** `android:allowBackup="false"`.
- **Screen & touch privacy:** Sets `FLAG_SECURE` in the viewer (prevents Recents thumbnails and screen capture; optional toggle coming in `v1.1.0`) and `filterTouchesWhenObscured` on primary action controls.
- **Minimal dependency footprint:** Excludes transitive `org.bouncycastle` (only needed for unsupported PKCS#7 public-key PDFs) and strips unused `pdfbox-android` classes with R8 (`0` BouncyCastle classes verified in release CI).
- **Modern release signing:** Release builds sign with **APK Signature Scheme v2 + v3** and never fall back silently to a debug key.

---

## Build from Source

Requires **JDK 17+** and **Android SDK 35**.

### Debug build *(no signing key required)*
```bash
git clone https://github.com/cyberdarwan/pdfapp.git
cd pdfapp
./gradlew testDebugUnitTest assembleDebug
```
Output: `app/build/outputs/apk/debug/app-debug.apk` (uses the `.debug` suffix so it installs alongside release builds).

### Signed release build
Create a `keystore.properties` file in the project root *(gitignored — **never commit it or your `.jks` key**)*:

```properties
storeFile=quickpdf-release.jks
storePassword=YOUR_PASSWORD
keyAlias=quickpdf
keyPassword=YOUR_PASSWORD
```

```bash
./gradlew testDebugUnitTest lintRelease assembleRelease
```
Output: `app/build/outputs/apk/release/app-release.apk`.

### Automated Builds (GitHub Actions)
[`.github/workflows/release.yml`](.github/workflows/release.yml) runs tests, lint, builds and verifies the signed APK, and attaches `QuickPDF-<tag>.apk` + its `.sha256` file to the GitHub Release (on any pushed `v*` tag or manual **Actions → Build & Release APK → Run workflow**).

Add these four repository secrets under **Settings → Secrets and variables → Actions** before running it:
- `KEYSTORE_BASE64` — base64-encoded PKCS#12/JKS keystore (`base64 -w0 quickpdf-release.jks`)
- `KEYSTORE_PASSWORD`
- `KEY_ALIAS`
- `KEY_PASSWORD`

---

## Honest Scope & Limitations
- Does not open password-protected or PKCS#7 public-key-encrypted PDFs yet.
- Saved signatures and recent-file metadata are stored in Android `MODE_PRIVATE` `SharedPreferences` (sandboxed from other apps and excluded from cloud/ADB backup, though not Keystore-encrypted against root access).
- `FLAG_SECURE` disables screenshots inside the viewer while enabled.
- Uses `com.tom-roush:pdfbox-android:2.0.27.0` (with `org.bouncycastle` excluded); upstream Maven releases of that fork paused in 2023.

## Roadmap
- [ ] Optional **Block screenshots** (`FLAG_SECURE`) toggle in the viewer menu (default ON)
- [ ] Unique `applicationId` (`io.github.cyberdarwan.quickpdf`) for FOSS repo distribution
- [ ] Password-protected PDF viewing support
- [ ] Text selection & copy in the viewer
- [ ] IzzyOnDroid & F-Droid listing *(add screenshots to `fastlane/metadata/android/en-US/images/`)*

## License
Licensed under the [GNU General Public License v3.0](LICENSE).

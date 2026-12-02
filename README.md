# Vellum

**Vellum** is a local-first Android EPUB reader built for **Google Pixel 11 Pro** and **Amazon Fire Max 11**, featuring $0 laptop-free cross-device sync, reading pace analytics, and full offline library management.

> **Package ID:** `com.andrei.epubsync` (kept stable for seamless in-place upgrades across devices).

---

## Features

### Reader (Readium 3.1.2)
- **Scroll & Paged modes** with single-page layout even on 11-inch landscape tablets.
- **Bundled typography:** SIL OFL **Literata** and **Atkinson Hyperlegible** fonts, plus system Serif/Sans and Publisher Default.
- **9 reading themes** (Light, Sepia, Night, Warm Parchment, Nordic Slate, AMOLED Midnight, Shire Moss, Stormlight Sapphire, Coruscant Dusk), custom brightness slider, Keep Awake, and distraction-free **Full Screen** mode.
- **Book page numbers:** Deterministic Readium synthetic book pages (consistent across font sizes and devices) in the tap-to-cycle passive footer (hidden in Full Screen), bottom overlay with live slider scrubbing, pages remaining in the current chapter, and starting page numbers in the Chapters and Bookmarks/Highlights sheets.
- **Bookmarks & Highlights:** Long-press selection highlights and one-tap bookmarks synced across devices.

### Library & Safe Organization
- **Content-addressed books (`bookHash`):** Keyed by SHA-256 of the EPUB file, never by file path—moving files to microSD or freeing storage on finished books preserves reading history.
- **Whole-device auto-consolidation:** Uses `MANAGE_EXTERNAL_STORAGE` (with SAF `DocumentsContract` fallback) + a local fingerprint cache (`file_fingerprint_cache`) to scan internal & microSD storage rapidly, move stray `.epub` files into `/Books`, and deduplicate into `/Books/.trash` (30-day automatic retention).
- **In-app Rename & Safe Delete:**
  - Rename **Title** and **Author** directly in the Organize sheet (synced across devices; never modifies the `.epub` file or its SHA-256 hash; warns on duplicate title/author collisions).
  - Single & bulk delete moves local `.epub` files to `/Books/.trash`, tombstones `bookHash` across devices, cleans up cover/fingerprint caches, and preserves all reading session history.
  - **Finished-book protection:** Deleting a finished book offers **"Remove File Only (Keep History)"** to free storage without reducing Finished Books / Yearly Read / Genre stats.
- **Genres, Year Read & Bulk Organize:** Custom and starter genres, yearly reading log, search/filter/sort, and multi-select bulk editing.

### Insights & Gamification
- **Reading analytics:** Active minutes, 7-day rolling time, streaks, device usage split, global WPM, per-font WPM experiment (splitting sessions cleanly on mid-session font changes), yearly reading log, genre breakdown, and 1-tap CSV export.
- **Optional gamification:** 100-level XP progression, 10-tier themed genre ladders, pixel-art achievements, and unlockable reader themes (toggleable in Insights).

### Cross-Device Sync & Diagnostics
- **Laptop-free HTTPS sync:** Pull → Merge → Push via a **Private GitHub Gist** (no Google Play Services required, $0 cloud cost). Protected by a `schemaVersion` gate (v4) and `deletedBookHashes` tombstones.
- **Persistent diagnostics:** In-app Diagnostics screen backed by `logcat` mirroring (`EpubSync/*`) and a rotating `files/diagnostics.log` across sessions, plus a 1-tap reset for deleted-book tombstones.

---

## Architecture & Core Invariants

- **Tech Stack:** Kotlin 2.1.21, Jetpack Compose (Material 3), Room 2.7.1 (`MIGRATION_1_2`, `MIGRATION_2_3`), Readium Kotlin Toolkit 3.1.2, JDK 21.
- **Secrets Separation:** Gist ID and GitHub token live strictly in Android private `SharedPreferences`—never committed to Git or baked into `BuildConfig`.
- **Safe Merge Rules:** Append-only UUID reading sessions (`sessionId`), last-write-wins book metadata & annotations (`updatedAtEpochMs`), and unioned `deletedBookHashes` tombstones.

---

## Quick Commands (Windows PowerShell)

```powershell
# Run unit tests + build debug APK
.\gradlew.bat testDebugUnitTest assembleDebug

# Install onto a USB-connected Pixel or Fire Max 11 (upgrades in place, preserves data)
powershell -ExecutionPolicy Bypass -File .\scripts\install_to_device.ps1

# Pull persisted app diagnostics log from a USB-connected device
& "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe" shell "run-as com.andrei.epubsync cat files/diagnostics.log"
```

### Helper Scripts (`scripts/`)
| Script | Purpose |
| :--- | :--- |
| `scripts/install_to_device.ps1` | Installs `app-debug.apk` in place (`adb install -r`) and launches Vellum on a USB-connected device. |
| `scripts/provision_device_sync.ps1` | Provisions private Gist sync credentials onto a USB-connected debug build without exposing tokens in Git. |
| `scripts/sync_books_with_phone.ps1` | Content-addressed `adb` + `sha256sum` EPUB sync between PC and Android (avoids Windows MTP truncation). |
| `scripts/fetch_reading_analytics.py` | Zero-dependency Python script to pull Gist reading analytics for Pandas / Power BI. |

> **Signing Note:** Local builds use your machine's `~/.android/debug.keystore`, while GitHub Actions runners generate a fresh ephemeral debug keystore. Always install local USB builds over local builds (or configure a shared keystore in CI secrets) to avoid Android signature mismatch errors.

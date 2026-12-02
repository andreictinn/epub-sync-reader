<p align="center">
  <img src="assets/branding/app_icon_master.png" alt="Vellum App Icon" width="110" />
</p>

<h1 align="center">Vellum</h1>

<p align="center">
  <strong>Local-first Android EPUB reader with $0 laptop-free cross-device sync, reading pace analytics, and full offline library management.</strong>
</p>

<p align="center">
  <a href="https://github.com/andreictinn/epub-sync-reader/actions/workflows/build-apk.yml">
    <img src="https://github.com/andreictinn/epub-sync-reader/actions/workflows/build-apk.yml/badge.svg" alt="Build APK & Release" />
  </a>
  <img src="https://img.shields.io/badge/Kotlin-2.1.21-7F52FF?logo=kotlin&logoColor=white" alt="Kotlin 2.1.21" />
  <img src="https://img.shields.io/badge/Jetpack%20Compose-Material%203-4285F4?logo=jetpackcompose&logoColor=white" alt="Jetpack Compose" />
  <img src="https://img.shields.io/badge/Readium-3.1.2-1B5E20" alt="Readium 3.1.2" />
  <a href="LICENSE">
    <img src="https://img.shields.io/badge/License-MIT-blue.svg" alt="MIT License" />
  </a>
</p>

Built for **Google Pixel 11 Pro** and **Amazon Fire Max 11** (no Google Play Services required).

> **Package ID:** `com.andrei.epubsync` (kept stable for seamless in-place upgrades across devices).

---

## Architecture Overview

```mermaid
flowchart LR
    subgraph DeviceA["Google Pixel 11 Pro"]
        UI1["Jetpack Compose UI\nLibrary · Reader · Insights"]
        R1["Readium 3.1.2\nEPUB Navigator + Positions"]
        DB1[("Room SQLite\nBooks · Positions · Sessions · Marks")]
        FS1["/Books + /Books/.trash\n(SHA-256 bookHash)"]
        UI1 <--> R1
        UI1 <--> DB1
        R1 --> FS1
    end

    GIST[("Private GitHub Gist\nschemaVersion v5 JSON\nPull → Merge → Push")]

    subgraph DeviceB["Amazon Fire Max 11"]
        UI2["Jetpack Compose UI\nLibrary · Reader · Insights"]
        DB2[("Room SQLite\nLocal-First State")]
        UI2 <--> DB2
    end

    DB1 <-->|"HTTPS Sync"| GIST
    GIST <-->|"HTTPS Sync"| DB2
    GIST -.->|"Python / Power BI"| PY["scripts/fetch_reading_analytics.py"]
```

### Core Design Invariants
- **Content-Addressed Books (`bookHash`):** Books are keyed by the SHA-256 hash of the `.epub` file, never by file path. Moving files to microSD or freeing storage on finished books preserves reading history and stats.
- **Pull → Merge → Push Sync:** Append-only UUID reading sessions (`sessionId`), last-write-wins book metadata & annotations (`updatedAtEpochMs`), unioned `deletedBookHashes` tombstones, and a `schemaVersion` guard so stale clients never overwrite newer schemas.
- **Secrets Separation:** Gist ID and GitHub token live strictly in Android private `SharedPreferences`—never committed to Git or baked into `BuildConfig`.
- **Explicit Room Migrations:** Versioned schema migrations (`MIGRATION_1_2`, `MIGRATION_2_3`, `MIGRATION_3_4`) with KSP schema exports ensure installed devices upgrade in place without losing reading history.

---

## Features

### Reader (Readium 3.1.2)
- **Scroll & Paged modes** with single-page layout even on 11-inch landscape tablets.
- **Bundled typography:** SIL OFL **Literata** and **Atkinson Hyperlegible** fonts, plus system Serif/Sans and Publisher Default.
- **9 reading themes** (Light, Sepia, Night, Warm Parchment, Nordic Slate, AMOLED Midnight, Shire Moss, Stormlight Sapphire, Coruscant Dusk), custom brightness slider, Keep Awake, and distraction-free **Full Screen** mode.
- **Book page numbers:** Deterministic Readium synthetic book pages (consistent across font sizes and devices) in the tap-to-cycle passive footer (hidden in Full Screen), bottom overlay with live slider scrubbing, pages remaining in the current chapter, and starting page numbers in the Chapters and Bookmarks/Highlights sheets.
- **Bookmarks & Highlights:** Long-press selection highlights and one-tap bookmarks synced across devices.

### Library & Safe Organization
- **Whole-device auto-consolidation:** Uses `MANAGE_EXTERNAL_STORAGE` (with SAF `DocumentsContract` fallback) + a local fingerprint cache (`file_fingerprint_cache`) to scan internal & microSD storage rapidly, move stray `.epub` files into `/Books`, and deduplicate into `/Books/.trash` (30-day automatic retention).
- **In-app Rename & Safe Delete:**
  - Rename **Title** and **Author** directly in the Organize sheet (synced across devices; never modifies the `.epub` file or its SHA-256 hash; warns on duplicate title/author collisions).
  - Single & bulk delete moves local `.epub` files to `/Books/.trash`, tombstones `bookHash` across devices, cleans up cover/fingerprint caches, and preserves all reading session history.
  - **Finished & DNF protection:** Deleting a finished or DNF book offers **"Remove File Only (Keep History)"** to free storage without losing Finished Books / Yearly Read / Genre stats or DNF/rating signals.
- **Book Ratings, DNF & "Why" Tags:** 1–5 star ratings, first-class **DNF ("Did Not Finish")** status, 12 curated positive/friction "Why" categories, last-page reader completion prompt, and Library rating/DNF filters, sort, and card badges.
- **Genres, Year Read & Bulk Organize:** Custom and starter genres, yearly reading log, search/filter/sort, and multi-select bulk editing.

### Insights & Gamification
- **Reading analytics:** Active minutes, 7-day rolling time, streaks, device usage split, global WPM, per-font WPM experiment (splitting sessions cleanly on mid-session font changes), yearly reading log, genre breakdown, and 1-tap CSV export.
- **Optional gamification:** 100-level XP progression, 10-tier themed genre ladders, pixel-art achievements, and unlockable reader themes (toggleable in Insights).

### Diagnostics & Observability
- **Persistent diagnostics:** In-app Diagnostics screen backed by `logcat` mirroring (`EpubSync/*`) and a rotating `files/diagnostics.log` across sessions, plus a 1-tap reset for deleted-book tombstones.

---

## Tech Stack

- **Language & UI:** Kotlin 2.1.21, Jetpack Compose (Material 3), Coroutines & Flow
- **EPUB Engine:** Readium Kotlin Toolkit 3.1.2 (`readium-shared`, `readium-streamer`, `readium-navigator`)
- **Persistence:** Room 2.7.1 + KSP, `kotlinx.serialization`
- **Build & CI:** Gradle 8.11.1, AGP 8.9.1, JDK 21, GitHub Actions (`testDebugUnitTest` + `assembleDebug` + tagged Releases)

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

---

## Engineering Log & Trade-offs

See [WORKFLOW_NOTES.md](WORKFLOW_NOTES.md) for the full architecture decision log, hardware constraints (4 GB RAM Fire Max 11 + microSD), sync merge edge cases, and lessons learned while building Vellum.

---

## License

Vellum's source code is released under the [MIT License](LICENSE). Bundled fonts (**Literata** and **Atkinson Hyperlegible**) are licensed under the SIL Open Font License 1.1 (see `app/src/main/assets/fonts/`).

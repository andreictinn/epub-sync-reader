# AI App Development — Workflow & Kaizen Log

**Owner:** andreictinn  
**Project:** Vellum — Local-First EPUB Sync Reader (Android: Pixel 11 Pro & Fire Max 11 + Private Gist Sync)  
**Started:** 2026-11-26

---

## 1. Baseline & Operating Principles
- **Developer Baseline (Start of Project):** Strong Product Ownership, data/SQL/Python logic, and Lean/Agile foundation; 2/5 hands-on familiarity with Git, app architecture layers, and local CLI builds.
- **Machine Baseline (2026-11-26):** Clean Windows installation. Git, JDK, Android SDK/`adb`, Gradle, GitHub CLI, and standalone Python are not yet installed.
- **Core Rule:** Pull prerequisites *just in time*. Prefer lean CLI tooling over multi-gigabyte IDE bloat unless visual tooling adds clear value.

---

## 2. What Works (Keep Doing)
1. **Using Chat AI for Product Discovery & Data Modelling:**
   - Exploring domain invariants in chat produced genuinely strong architectural decisions—specifically keying books by **SHA-256 content hash (`bookHash`)** rather than file path, and keeping `localUri` nullable so deleting an EPUB file never erases reading history.
2. **Defining Clear Constraints Early:**
   - Locking in "$0 cloud cost", "offline-first", and target hardware (4 GB RAM Fire Max 11 + microSD) upfront prevented cloud-SDK bloat and highlighted real hardware constraints early.
3. **Challenging Operational Friction Before Coding ("Laptop Hub" Catch):**
   - Asking *"How will this behave in daily life?"* caught that a LAN Python server would force keeping the laptop awake just to sync pages between phone and tablet. Switching to a **Private GitHub Gist JSON bundle** keeps $0 cost and Fire OS compatibility while removing the laptop from the daily loop and creating a ready-made JSON feed for future Python/Power BI analysis.
4. **Plain-Language Mental Model Checks:**
   - Translating terms like *"Native Android + Gist HTTPS + APK"* into everyday analogies (home-screen app icon vs. silent background bookmark locker vs. `.exe`-style installer) immediately cleared up ambiguity ("Am I reading in a Chrome tab?") before writing any code.
5. **Fast Compiler Feedback + Bytecode Inspection Over Guessing:**
   - When the first compile flagged a single package mismatch (`DirectionalNavigationAdapter`), inspecting the actual downloaded `.aar` in the local Gradle cache (`javap`) resolved the exact package and constructor in seconds—leading straight to a clean `testDebugUnitTest assembleDebug` pass on the second run.
6. **First-Time Android USB Deployment Mechanics:**
   - Searching *"Developer"* in Android Settings before tapping *Build number* 7 times surfaces *TalkBack Accessibility Developer Settings* instead of System Developer Options—always navigate manually via `Settings -> About phone -> Build number`.
   - Android only triggers the *"Allow USB debugging?"* RSA prompt on the first `adb` command, and Windows defaults to `Restricted` PowerShell `.ps1` execution policy—invoking `adb.exe` directly avoids script-policy friction.
7. **Why Vertical-Slice Device Testing Beats Big-Batch Coding (`No view found for id` Catch):**
   - Testing Slice 1 immediately on the Pixel 11 Pro with 17 real EPUBs proved folder scanning worked on the first try, and immediately caught a Compose <-> Android Fragment timing bug inherited from the handover (`commitNowAllowingStateLoss()` running inside `AndroidView.factory` before `FragmentContainerView` was attached to the window).
   - Pulling `adb logcat -b crash` pinpointed the exact line in 2 seconds (`doOnAttach` fixes it deterministically) instead of debugging 5 milestones of entangled code later.
8. **Code vs. Secrets Separation & Lifecycle-Safe Background Sync (Slice 2):**
   - *Security Rule:* Never hardcode API tokens in Git or bake them into `.apk` `BuildConfig` constants (GitHub automatically revokes tokens found in uploaded release artifacts). Instead, store `gistId` and `githubToken` strictly inside Android's private `SharedPreferences`, provisioned cleanly over USB (`adb`) or clipboard JSON.
   - *Coroutine Lifecycle Rule:* Triggering sync on `ReaderScreen`'s UI coroutine scope would cancel the HTTPS request the instant the user navigates back to `LibraryScreen`. Running sync on `AppContainer.appScope` (`SupervisorJob`) ensures background sync completes reliably after closing a book.
   - *Merge Ordering Rule:* Always **Pull -> Merge -> Push** (rather than Push-before-Pull) so an older offline device never overwrites newer reading progress on the remote Gist.
   - *End-to-End Verification:* Provisioned `Google Pixel 11 Pro` over USB without printing or exposing tokens in chat/Git, and verified the live Secret Gist received **16 deduplicated books** (SHA-256 hashing automatically deduplicated 2 identical EPUB files out of the 17 files moved from Downloads!), **5 reading positions**, and **1 active reading session**.
9. **Closing the Loop to Personal Data Analysis & Cloud CI (Slice 3):**
   - Cut low-signal feature fluff (`recommendFromShelf` title-word matching) in favour of clean habit KPIs (active minutes, 7-day rolling time, current streak, device usage split, recent session feed, and 1-tap CSV export) plus a zero-dependency [fetch_reading_analytics.py](scripts/fetch_reading_analytics.py) script for Power BI / Pandas.
   - *Android Signing Note for Future Over-The-Air Updates:* Android requires app updates to share the same signing certificate. Laptop USB builds use `~/.android/debug.keystore`; if switching between laptop-built APKs and GitHub Actions cloud-built APKs on the same device without uninstalling first, configure the same keystore in GitHub Repository Secrets.
10. **Blanket `*.jar` in `.gitignore` Breaks `./gradlew` in CI:**
   - *Catch:* The handover's `.gitignore` included `*.jar` without `!gradle/wrapper/gradle-wrapper.jar`. Local builds succeeded because `gradle-wrapper.jar` existed on disk, while GitHub Actions failed immediately with `ClassNotFoundException: org.gradle.wrapper.GradleWrapperMain`. Always whitelist `!gradle/wrapper/gradle-wrapper.jar` in Gradle projects.
11. **Windows Explorer MTP Truncation vs. Content-Addressed `adb` Sync:**
   - *Catch:* Copying 250+ EPUBs via Windows Explorer MTP silently stopped alphabetically around `T–Y` (due to MTP batch limits and >260-char `MAX_PATH` ebook filenames). Using `adb` + `sha256sum` pulled all missing files at 35+ MB/s while truncating overly long filenames without altering file content hashes.
12. **Normalize Metadata In-App Rather Than Mutating EPUB ZIPs + Tombstone Deletions:**
   - *Why:* Editing internal `.opf` XML inside an `.epub` changes its `SHA-256` `bookHash` and orphans synced bookmarks. Normalizing titles/authors inside `MetadataNormalizer.kt` fixes messy publisher metadata permanently while preserving hashes; adding `deletedBookHashes` tombstones prevents pruned duplicate editions from resurrecting across devices on sync.
   - *Unit Test Save:* JUnit caught a greedy case-insensitive regex eating book titles in 2 milliseconds before deploying to any device.
13. **Leveraging Sideloaded App Privileges (`MANAGE_EXTERNAL_STORAGE` Whole-Device Auto-Consolidation):**
   - Public Play Store apps are forced into clunky per-folder SAF pickers that block `/Download` and WhatsApp media. Because this is a private sideloaded app, `MANAGE_EXTERNAL_STORAGE` unlocks 10x faster direct `java.io.File` scanning across internal + microSD storage and auto-consolidates stray `.epub` downloads straight into `/Books` while pruning duplicates.
14. **Mixed App Versions + Whole-File Sync Can Silently Erase Data (found in post-release review):**
   - *Observation:* Tombstones written to the Gist (6 pruned duplicate hashes) were gone a few hours later (`deletedBookHashes` = 0), and the 6 duplicates reappeared. Likely cause (unverified): an older build still installed on one device pushed a bundle without the new field. Whole-file last-write-wins sync has no protection against stale clients.
   - *Rule:* Any sync-format change needs a `schemaVersion` gate (older clients refuse to push over a newer schema) and all devices upgraded together before the next sync.
15. **"Deduplicated" Must Mean the Same Thing in Every Tool:**
   - *Observation:* My USB clean-up de-duplicated by exact hash *and* title match, but the in-app scanner only knows exact SHA-256. The whole-device scanner then re-indexed edition duplicates (and some genuinely new books from folders my script never searched), so Gist (319) no longer matches the laptop master (299).
   - *Rule:* Define the dedupe rule once, implement it in one place, and re-run an inventory diff after any change to a scanner.
16. **Test Coverage Claims Need Checking Against the Tests (Resolved):** `SyncMergeUnitTest` originally didn't call `SyncEngine.syncNow`. It now runs full end-to-end `SyncEngine.syncNow` tests (including schema-version gating, rename propagation, and tombstone deletion).
17. **Explicit Room Schema Migrations + Readium Custom Typography Gotchas (`v0.3.0`):**
    - *Database Safety:* Never rely on `fallbackToDestructiveMigration()` once real reading sessions exist on devices. Writing explicit migrations (`MIGRATION_1_2`, `MIGRATION_2_3`) with Room KSP schema JSON export upgrades installed devices in place without losing local state.
    - *Readium `@font-face` Rule:* Bundling open SIL OFL fonts (`Literata`, `Atkinson Hyperlegible`) in `assets/fonts/*` requires both `EpubNavigatorFragment.Configuration(servedAssets = listOf("fonts/*"))` *and* setting `publisherStyles = false` on `EpubPreferences` whenever a custom `fontFamily` is active; otherwise publisher CSS overrides the user's chosen font.
    - *Individuated Font Experiment:* Because research shows ~35% WPM spread across fonts per individual with poor self-prediction, splitting reading sessions cleanly on mid-session font changes (`switchFontMidSession`) lets the app measure actual per-font WPM from normal reading rather than guessing.
18. **Vellum Rebrand, Synthetic Book Pages, Persistent Diagnostics & Safe Rename/Delete (2026-12-02):**
    - *Branding Without Data Loss:* Changed user-facing display name to **Vellum** while keeping `applicationId = "com.andrei.epubsync"` unchanged so Pixel and Fire Max 11 upgrade in place without losing Room DB or sync credentials.
    - *Deterministic Book Pages:* Built `BookPageIndex` from Readium's `positionsByReadingOrder()` (stable across font sizes, devices, and Scroll/Paged modes), surfacing pages in a tap-to-cycle passive footer (hidden in Full Screen), live slider scrubbing, chapter pages remaining, and TOC/Marks sheets.
    - *Observability:* Upgraded `DiagnosticsLogger` to mirror to Android `logcat` (`EpubSync/*`) and persist to a rotating `files/diagnostics.log` pullable via `adb run-as`.
    - *Safe Rename & Delete:* Preserved user-edited titles/authors on scanner cache misses in both whole-device and SAF scan paths, warned on title+author dedupe collisions, routed deletes through `/Books/.trash` + `deletedBookHashes` tombstones, and added **"Remove File Only (Keep History)"** for Finished books so storage cleanup never erodes reading stats.
19. **P0 Commercial Hardening — Migration Tests, Keystore Encryption & R8 Release Pipeline (2026-12-09):**
    - *Automated DB Safety:* Added Robolectric + Room `MigrationTestHelper` JVM tests (`AppDatabaseMigrationTest`) verifying `1→2`, `2→3`, `3→4`, and full `1→4` DAO preservation against exported `app/schemas/*.json` (mounted on `debug` assets only so schemas never enter release APKs), plus `lintDebug` in CI.
    - *Credential Encryption at Rest:* Replaced plaintext `github_token` storage in `SyncPrefsStore` with native Android Keystore `AES/GCM/NoPadding` (`SecretCipher` / `AndroidKeystoreCipher`) and silent one-time migration from legacy plaintext keys.
    - *R8 Release Builds & Side-by-Side Dev:* Enabled `isMinifyEnabled = true` and `isShrinkResources = true` with hardened ProGuard rules for Readium 3.1.2, Room, and `kotlinx.serialization`; added `applicationIdSuffix = ".debug"` (`Vellum Debug`) so dev builds install side-by-side with production `Vellum` (`com.andrei.epubsync`).
    - *Release Signing & CI:* Updated `.github/workflows/build-apk.yml` to gate every push/PR on `testDebugUnitTest lintDebug assembleDebug assembleRelease` and publish signed `vellum-vX.Y.Z.apk` + `.aab` on `v*` tags using `RELEASE_KEYSTORE_B64`, `RELEASE_STORE_PASSWORD`, `RELEASE_KEY_ALIAS`, and `RELEASE_KEY_PASSWORD` secrets.
    - *One-Time Release Keystore Setup Reminder (Before First Signed Release / Play Store Upload):*
      ```powershell
      # 1. Generate permanent release keystore outside the repo (back up in password manager; never commit)
      keytool -genkeypair -v -keystore "$env:USERPROFILE\vellum-release.jks" -keyalg RSA -keysize 2048 -validity 10000 -alias vellum

      # 2. Base64-encode for GitHub Secret RELEASE_KEYSTORE_B64 (copies directly to clipboard)
      [Convert]::ToBase64String([IO.File]::ReadAllBytes("$env:USERPROFILE\vellum-release.jks")) | Set-Clipboard
      ```
      Then configure GitHub Actions Secrets: `RELEASE_KEYSTORE_B64`, `RELEASE_STORE_PASSWORD`, `RELEASE_KEY_ALIAS` (`vellum`), and `RELEASE_KEY_PASSWORD`. For local signed release builds, set `VELLUM_RELEASE_KEYSTORE`, `VELLUM_RELEASE_STORE_PASSWORD`, `VELLUM_RELEASE_KEY_ALIAS`, and `VELLUM_RELEASE_KEY_PASSWORD` env vars and run `.\gradlew.bat assembleRelease`.

---

## 3. What Doesn't Work / Pitfalls Caught (Avoid or Adjust)
1. **Multi-Milestone Code Generation Without a Compiler Loop ("Big Batch WIP"):**
   - *Observation:* Generating Milestones 1–5 in chat produced ~11 files of plausible Kotlin while leaving 13 supporting files unwritten and zero lines compiled.
   - *Consequence:* Unvalidated code accumulated **API hallucinations** (e.g., non-existent `EpubNavigatorFactory.createFragmentWithBuffer` in Readium 3.4, deprecated `onTap` listener breaking page turns, calling `suspend` functions synchronously) and **lifecycle bugs** (instantiating `RoomDatabase` inside `MainActivity.onCreate`, causing duplicate DB instances on screen/theme changes; double-flushing reading sessions on pause/stop/dispose).
   - *Adjustment:* Use chat/planning for **North Star architecture**, but build in **thin, compiled vertical slices** inside the workspace (Slice 1 compiles and opens a book -> Slice 2 saves position -> Slice 3 syncs -> Slice 4 tracks analytics).
2. **Trusting Bleeding-Edge Version Numbers from Chat Models:**
   - *Observation:* The handover specified unverified/bleeding-edge version combinations (`compileSdk = 37`, Gradle `8.13.2`, Compose BOM `2026.11.01`) and bash `.sh` scripts for a Windows machine.
   - *Adjustment:* Always let the workspace agent verify real Maven Central / Google Maven compatibility matrices and write PowerShell (`.ps1`) scripts native to Windows.
   - *Concrete Catch During Build Setup:* Readium `3.4.0` requires Kotlin `2.4.20+` / `compileSdk = 37`, which conflicted with the handover's Kotlin `2.2.21` / Gradle `8.13` spec, and Readium 3.x strictly requires `isCoreLibraryDesugaringEnabled = true` (omitted in handover). Locking onto the verified LTS matrix (**Readium `3.1.2` + Kotlin `2.1.21` + AGP `8.9.1` + Room `2.7.1` + JDK 21**) avoided build-configuration rabbit holes.
3. **Naive Sync Primary Keys Across Multiple Devices:**
   - *Observation:* Auto-increment integer IDs on `reading_sessions` collide as soon as two offline devices (Pixel + Fire Max 11) sync to the same JSON store.
   - *Adjustment:* Use UUIDs (`sessionId`) for append-only session logs and `updatedAtEpochMs` on books/positions for deterministic merge.

---

## 4. Installed Lean Toolchain (As-Built Reference)
- **Git (`2.56.1`):** Installed locally on PATH (`git`)
- **JDK 21 LTS (Eclipse Temurin):** `C:\Program Files\Eclipse Adoptium\jdk-21.0.13.10002-hotspot`
- **GitHub CLI (`gh 2.106.0`):** Installed via `winget` (`gh`)
- **Android Command-Line SDK (`~1.2 GB`, no Android Studio IDE bloat):** `%LOCALAPPDATA%\Android\Sdk` (`platform-tools` / `adb.exe`, `platforms;android-36`, `build-tools;35.0.0`)
- **Gradle Wrapper (`8.11.1`):** Self-contained inside the repository (`.\gradlew.bat`)

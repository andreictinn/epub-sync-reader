# EPUB Sync Reader

Local-first Android EPUB reader built for **Google Pixel 11 Pro** and **Amazon Fire Max 11**, with $0 laptop-free cross-device reading position, history, and habit analytics sync.

## Key Design Principles
- **Content-Addressed Books (`bookHash`):** Books are identified by SHA-256 content hash, not file path. Moving an `.epub` to a microSD card or deleting a finished file never erases reading history or stats.
- **Fast microSD Scanning:** Uses `DocumentsContract` cursor queries + a local fingerprint cache (`file_fingerprint_cache`) so rescanning 100+ EPUBs on a 4 GB RAM Fire Max 11 skips unchanged files in milliseconds.
- **Offline-First + Laptop-Free Sync:** Reads 100% offline via Readium 3.x + Room SQLite; syncs lightweight JSON state via a private GitHub Gist over HTTPS (no Google Play Services required).

## Quick Commands (Windows PowerShell)
```powershell
# Run unit tests + build debug APK
$env:JAVA_HOME = "C:\Program Files\Eclipse Adoptium\jdk-21.0.13.10002-hotspot"
.\gradlew.bat testDebugUnitTest assembleDebug

# Install onto USB-connected Pixel or Fire Max 11
.\scripts\install_to_device.ps1
```

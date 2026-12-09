# Install Vellum APK onto a USB-connected Android / Fire OS device.
# Default: installs Vellum Debug (com.andrei.epubsync.debug) side-by-side with Release.
# Pass -Release to install the signed R8 production build (com.andrei.epubsync).
param(
    [switch]$Release
)

$ErrorActionPreference = "Stop"

$adb = "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe"
if (-not (Test-Path $adb)) {
    throw "adb.exe not found at $adb"
}

if ($Release) {
    $apk = Join-Path $PSScriptRoot "..\app\build\outputs\apk\release\app-release.apk"
    $component = "com.andrei.epubsync/.MainActivity"
    $label = "Vellum (Release)"
    if (-not (Test-Path $apk)) {
        throw "Signed Release APK not found at $apk. Set VELLUM_RELEASE_* env vars and run .\gradlew.bat assembleRelease"
    }
} else {
    $apk = Join-Path $PSScriptRoot "..\app\build\outputs\apk\debug\app-debug.apk"
    $component = "com.andrei.epubsync.debug/com.andrei.epubsync.MainActivity"
    $label = "Vellum Debug"
    if (-not (Test-Path $apk)) {
        throw "Debug APK not found at $apk. Build first with .\gradlew.bat assembleDebug"
    }
}

Write-Host "Checking connected USB devices..." -ForegroundColor Cyan
& $adb devices -l

Write-Host "`nInstalling $label onto connected device..." -ForegroundColor Cyan
& $adb install -r $apk

Write-Host "`nLaunching $label..." -ForegroundColor Green
& $adb shell am start -n $component

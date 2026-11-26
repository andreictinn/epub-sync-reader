# Install EPUB Sync Reader debug APK onto a USB-connected Android / Fire OS device
$ErrorActionPreference = "Stop"

$adb = "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe"
$apk = Join-Path $PSScriptRoot "..\app\build\outputs\apk\debug\app-debug.apk"

if (-not (Test-Path $adb)) {
    throw "adb.exe not found at $adb"
}
if (-not (Test-Path $apk)) {
    throw "Debug APK not found at $apk. Build first with .\gradlew.bat assembleDebug"
}

Write-Host "Checking connected USB devices..." -ForegroundColor Cyan
& $adb devices -l

Write-Host "`nInstalling APK onto connected device..." -ForegroundColor Cyan
& $adb install -r $apk

Write-Host "`nLaunching EPUB Sync Reader..." -ForegroundColor Green
& $adb shell am start -n com.andrei.epubsync/.MainActivity

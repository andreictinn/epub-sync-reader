# Install Vellum APK onto all connected Android devices (Pixel 11 Pro, Honor tablet, etc.).
# Upgrades com.andrei.epubsync in place (-r), preserving Room reading history, Gist sync, and storage permissions.
# Pass -Build to compile assembleDebug first; pass -Release to install a signed release APK instead.
param(
    [switch]$Build,
    [switch]$Release
)

$ErrorActionPreference = "Stop"

$repoRoot = Split-Path $PSScriptRoot -Parent
$adb = "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe"
if (-not (Test-Path $adb)) {
    throw "adb.exe not found at $adb"
}

if ($Build) {
    $gradlew = Join-Path $repoRoot "gradlew.bat"
    $task = if ($Release) { "assembleRelease" } else { "assembleDebug" }
    Write-Host "Building $task..." -ForegroundColor Cyan
    Push-Location $repoRoot
    try {
        & $gradlew $task --no-daemon
        if ($LASTEXITCODE -ne 0) {
            throw "Gradle build ($task) failed with exit code $LASTEXITCODE"
        }
    } finally {
        Pop-Location
    }
}

$component = "com.andrei.epubsync/.MainActivity"
if ($Release) {
    $apk = Join-Path $repoRoot "app\build\outputs\apk\release\app-release.apk"
    $label = "Vellum (Signed Release)"
    if (-not (Test-Path $apk)) {
        throw "Signed Release APK not found at $apk. Set VELLUM_RELEASE_* env vars and run .\gradlew.bat assembleRelease (or omit -Release to install Vellum debug build)."
    }
} else {
    $apk = Join-Path $repoRoot "app\build\outputs\apk\debug\app-debug.apk"
    $label = "Vellum"
    if (-not (Test-Path $apk)) {
        throw "APK not found at $apk. Run with -Build or build first via .\gradlew.bat assembleDebug"
    }
}

Write-Host "Checking connected Android devices..." -ForegroundColor Cyan
$rawDevices = & $adb devices -l
$rawDevices | ForEach-Object { Write-Host $_ }

$readySerials = @()
$pendingLines = @()
foreach ($line in $rawDevices) {
    $trimmed = $line.Trim()
    if ([string]::IsNullOrWhiteSpace($trimmed) -or $trimmed.StartsWith("List of devices") -or $trimmed.StartsWith("*")) {
        continue
    }
    $parts = $trimmed -split '\s+'
    if ($parts.Length -ge 2) {
        if ($parts[1] -eq "device") {
            $readySerials += $parts[0]
        } else {
            $pendingLines += $trimmed
        }
    }
}

if ($readySerials.Count -eq 0) {
    if ($pendingLines.Count -gt 0) {
        throw "Device(s) detected in state [$($pendingLines -join '; ')]. Unlock the screen and tap 'Allow USB debugging' on the device, then re-run."
    }
    throw "No USB or Wireless ADB devices connected. Plug in your Pixel or Honor tablet with USB debugging enabled."
}

foreach ($serial in $readySerials) {
    Write-Host "`nInstalling $label onto device [$serial]..." -ForegroundColor Cyan
    & $adb -s $serial install -r $apk
    if ($LASTEXITCODE -ne 0) {
        throw "adb install failed on device [$serial] (exit code $LASTEXITCODE). If switching signing certificates, uninstall the old build once first."
    }

    Write-Host "Launching $label on [$serial]..." -ForegroundColor Green
    & $adb -s $serial shell am start -n $component | Out-Null
}

Write-Host "`nSuccessfully updated and launched $label on $($readySerials.Count) device(s)." -ForegroundColor Green

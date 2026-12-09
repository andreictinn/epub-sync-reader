# Reads local.sync.json (gitignored) and provisions Gist Sync onto the USB-connected device
# without printing secrets to terminal logs or chat transcripts.
$ErrorActionPreference = "Stop"

$adb = "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe"
$configPath = Join-Path $PSScriptRoot "..\local.sync.json"

if (-not (Test-Path $configPath)) {
    throw "Missing $configPath. Create it first with { `"gistId`": `"...`", `"token`": `"...`" }"
}

$cfg = Get-Content $configPath -Raw | ConvertFrom-Json
if ([string]::IsNullOrWhiteSpace($cfg.gistId) -or [string]::IsNullOrWhiteSpace($cfg.token)) {
    throw "local.sync.json must contain non-empty 'gistId' and 'token' fields."
}

& $adb shell am start -n com.andrei.epubsync.debug/com.andrei.epubsync.MainActivity --es gist_id $cfg.gistId --es github_token $cfg.token | Out-Null
Write-Host "Provisioned Gist ID ($($cfg.gistId.Substring(0, [Math]::Min(8, $cfg.gistId.Length)))...) to connected device and triggered initial sync." -ForegroundColor Green

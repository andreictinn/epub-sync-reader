# Reads local.sync.json (gitignored) and provisions Gist Sync onto all USB/Wireless-connected devices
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

$readySerials = @()
foreach ($line in (& $adb devices)) {
    $trimmed = $line.Trim()
    $parts = $trimmed -split '\s+'
    if ($parts.Length -ge 2 -and $parts[1] -eq "device") {
        $readySerials += $parts[0]
    }
}

if ($readySerials.Count -eq 0) {
    throw "No authorized Android devices found via adb."
}

foreach ($serial in $readySerials) {
    & $adb -s $serial shell am start -S -n com.andrei.epubsync/.MainActivity --es gist_id $cfg.gistId --es github_token $cfg.token | Out-Null
}

Write-Host "Provisioned Gist ID ($($cfg.gistId.Substring(0, [Math]::Min(8, $cfg.gistId.Length)))...) to $($readySerials.Count) device(s) and triggered initial sync." -ForegroundColor Green

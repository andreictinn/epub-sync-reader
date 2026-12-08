# Bidirectional SHA-256 EPUB library sync between C:\Users\andre\Desktop\Books and a USB-connected Android/Fire device.
# Pulls any unique EPUBs from the phone/tablet that aren't on the laptop yet, then pushes all missing EPUBs to /storage/emulated/0/Books.
$ErrorActionPreference = "Stop"

$adb = "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe"
$localDir = "C:\Users\andre\Desktop\Books"
$remoteBooksDir = "/storage/emulated/0/Books"

if (-not (Test-Path -LiteralPath $localDir)) {
    throw "Missing local Books folder at $localDir"
}

[Console]::OutputEncoding = [System.Text.Encoding]::UTF8
& $adb shell "mkdir -p '$remoteBooksDir'" | Out-Null

$sha = [System.Security.Cryptography.SHA256]::Create()
$localByHash = @{}
Get-ChildItem -LiteralPath $localDir -Filter "*.epub" -File | ForEach-Object {
    $fs = [System.IO.File]::OpenRead($_.FullName)
    $h = ($sha.ComputeHash($fs) | ForEach-Object { $_.ToString("x2") }) -join ""
    $fs.Close()
    $localByHash[$h] = $_.FullName
}

$remoteHashLines = & $adb shell "find '$remoteBooksDir' -not -path '*/.trash/*' -not -path '*/.trash' -iname '*.epub' -exec sha256sum {} + 2>/dev/null"
$remoteByHash = @{}
foreach ($line in $remoteHashLines) {
    $trimmed = $line.Trim()
    if ($trimmed.Length -lt 66) { continue }
    $rh = $trimmed.Substring(0, 64).ToLowerInvariant()
    $rp = $trimmed.Substring(64).Trim()
    $remoteByHash[$rh] = $rp
}

# 1. Pull any unique phone-only EPUBs into Desktop\Books first
$pulled = 0
foreach ($kv in $remoteByHash.GetEnumerator()) {
    if (-not $localByHash.ContainsKey($kv.Key)) {
        $leaf = Split-Path ($kv.Value -replace '/', '\') -Leaf
        $safeLeaf = [regex]::Replace($leaf, '[<>:"/\\|?*]', '_')
        if ($safeLeaf.Length -gt 160) {
            $safeLeaf = [System.IO.Path]::GetFileNameWithoutExtension($safeLeaf).Substring(0, 145).Trim() + "_" + $kv.Key.Substring(0, 8) + ".epub"
        }
        $dest = Join-Path $localDir $safeLeaf
        & $adb pull $kv.Value $dest | Out-Null
        $localByHash[$kv.Key] = $dest
        $pulled++
        Write-Host "Pulled from device -> laptop: $safeLeaf" -ForegroundColor Yellow
    }
}

# 2. Push all missing Golden Library EPUBs from Desktop\Books -> /storage/emulated/0/Books
$pushed = 0
foreach ($kv in $localByHash.GetEnumerator()) {
    if (-not $remoteByHash.ContainsKey($kv.Key)) {
        $leaf = Split-Path $kv.Value -Leaf
        $remoteDest = "$remoteBooksDir/$leaf"
        & $adb push $kv.Value $remoteDest | Out-Null
        $pushed++
    }
}

Write-Host "Sync complete! Pulled $pulled device-only book(s), pushed $pushed book(s). Total matched library: $($localByHash.Count) EPUBs." -ForegroundColor Green

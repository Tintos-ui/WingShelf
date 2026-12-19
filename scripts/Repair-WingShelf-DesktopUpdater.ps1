# WingShelf desktop updater recovery for the original v0.7.5 and v0.7.6.
# Run only with Eagle closed. This replaces only js\updates.cjs and leaves
# the installed version, existing settings, pairing and library untouched.
[CmdletBinding()]
param([string]$ReplacementPath = (Join-Path $PSScriptRoot 'updates.cjs'))
$ErrorActionPreference = 'Stop'
$originalHash = 'fff5b7a9ebf77444c12454a333cc6a4ce870741e7a7fa20a8dafdff9ddafe188'
$repairedHash = 'c2802fc41535b28a5776044d87076fa6b020691d842ebd5bff3d8b09c1606db1'
if (Get-Process -Name Eagle -ErrorAction SilentlyContinue) {
    throw 'Exit Eagle completely, including its system tray icon, then rerun the repair.'
}
$plugins = Join-Path $env:APPDATA 'Eagle\Plugins'
$matches = @(Get-ChildItem -LiteralPath $plugins -Directory | Where-Object {
    if ($_.Attributes -band [IO.FileAttributes]::ReparsePoint) { return $false }
    $manifestPath = Join-Path $_.FullName 'manifest.json'
    if (-not (Test-Path -LiteralPath $manifestPath -PathType Leaf)) { return $false }
    try {
        $manifest = Get-Content -LiteralPath $manifestPath -Raw -Encoding UTF8 | ConvertFrom-Json
        return ($manifest.id -eq 'EMC05A9N7K2P4' -and $manifest.version -in @('0.7.5','0.7.6'))
    } catch { return $false }
})
if ($matches.Count -ne 1) { throw 'Expected exactly one installed WingShelf Connect v0.7.5 or v0.7.6 plugin. Nothing was changed.' }
$target = Join-Path $matches[0].FullName 'js\updates.cjs'
$targetItem = Get-Item -LiteralPath $target
if (($targetItem.Attributes -band [IO.FileAttributes]::ReparsePoint) -or ((Get-Item -LiteralPath $targetItem.DirectoryName).Attributes -band [IO.FileAttributes]::ReparsePoint)) {
    throw 'Unexpected linked updater path. Nothing was changed.'
}
$sourceHash = (Get-FileHash -LiteralPath $target -Algorithm SHA256).Hash.ToLowerInvariant()
if ($sourceHash -eq $repairedHash) { Write-Host 'Updater is already repaired. Open Eagle and check for updates.'; return }
if ($sourceHash -ne $originalHash) { throw 'The installed updater differs from the original release. Nothing was changed.' }
if ((Get-FileHash -LiteralPath $ReplacementPath -Algorithm SHA256).Hash.ToLowerInvariant() -ne $repairedHash) {
    throw 'The replacement file does not match the verified repair. Nothing was changed.'
}
$backupDir = Join-Path $env:APPDATA 'EagleMobileConnect\updates\repair-backups'
[IO.Directory]::CreateDirectory($backupDir) | Out-Null
$backup = Join-Path $backupDir ('updates-' + [Guid]::NewGuid().ToString('N') + '.cjs')
$temp = Join-Path $targetItem.DirectoryName ('updates-' + [Guid]::NewGuid().ToString('N') + '.tmp')
try {
    [IO.File]::Copy((Get-Item -LiteralPath $ReplacementPath).FullName, $temp, $false)
    if ((Get-FileHash -LiteralPath $temp -Algorithm SHA256).Hash.ToLowerInvariant() -ne $repairedHash) { throw 'Staged copy did not verify.' }
    if ((Get-FileHash -LiteralPath $target -Algorithm SHA256).Hash.ToLowerInvariant() -ne $originalHash) { throw 'Original updater changed while preparing the repair.' }
    if (Get-Process -Name Eagle -ErrorAction SilentlyContinue) { throw 'Eagle restarted. Exit it and retry.' }
    # Windows atomic file replacement with the previous file saved as a backup.
    [IO.File]::Replace($temp, $target, $backup)
    if ((Get-FileHash -LiteralPath $target -Algorithm SHA256).Hash.ToLowerInvariant() -ne $repairedHash) { throw ('Repair did not verify. Original backup: ' + $backup) }
    Write-Host 'WingShelf desktop updater repaired successfully.' -ForegroundColor Green
    Write-Host ('Original backup: ' + $backup)
    Write-Host 'Open Eagle, then select Software updates > Check for updates.'
    Write-Host 'Do not install v0.7.6 if you are testing the next GitHub upgrade to v0.7.7.'
} finally {
    if (Test-Path -LiteralPath $temp) { Remove-Item -LiteralPath $temp -Force }
}

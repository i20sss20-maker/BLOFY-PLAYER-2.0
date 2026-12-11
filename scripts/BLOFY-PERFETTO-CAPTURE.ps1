[CmdletBinding()]
param(
    [ValidatePattern('^[A-Za-z0-9_]+(\.[A-Za-z0-9_]+)+$')]
    [string]$Package = 'tv.blofy.player.v2.stream.test',
    [string]$Serial = '',
    [ValidateRange(5,60)][int]$Seconds = 20,
    [string]$OutputDir = (Get-Location).Path
)
$ErrorActionPreference = 'Stop'
$adb = Get-Command adb -ErrorAction SilentlyContinue
if (-not $adb -and $env:LOCALAPPDATA) {
    $candidate = Join-Path $env:LOCALAPPDATA 'Android\Sdk\platform-tools\adb.exe'
    if (Test-Path $candidate) { $adb = Get-Item $candidate }
}
if (-not $adb) { throw 'ADB not found.' }
$exe = if ($adb.Source) { $adb.Source } else { $adb.FullName }
if (-not $Serial) {
    $devices = @(& $exe devices | Where-Object { $_ -match '^\S+\s+device\s*$' } | ForEach-Object { ($_ -split '\s+')[0] })
    if ($devices.Count -ne 1) { throw 'Exactly one authorized device is required, or use -Serial.' }
    $Serial = $devices[0]
}
if ((& $exe -s $Serial get-state | Out-String).Trim() -ne 'device') { throw 'Device is not authorized.' }
$installed = @(& $exe -s $Serial shell pm path $Package)
if ($LASTEXITCODE -ne 0 -or -not ($installed -match '^package:')) { throw 'Package not installed.' }
$sdk = [int]((& $exe -s $Serial shell getprop ro.build.version.sdk | Out-String).Trim())
if ($sdk -lt 29) { throw 'This capture helper requires Android 10+; use ADB memory/frame snapshots on older devices.' }
if (-not (Test-Path -LiteralPath $OutputDir -PathType Container)) { throw 'Output directory does not exist.' }
$id = [Guid]::NewGuid().ToString('N')
$remote = '/data/misc/perfetto-traces/blofy-qa-' + $id + '.perfetto-trace'
$local = Join-Path $OutputDir ('BLOFY-QA-' + $id + '.perfetto-trace')
Write-Host "Capture for $Seconds seconds. Reproduce the issue on the device now."
Write-Host 'Trace is private and may contain system process names. No automatic upload.'
try {
    & $exe -s $Serial shell perfetto -o $remote -t ($Seconds.ToString() + 's') -b 16mb -a $Package sched freq view gfx
    if ($LASTEXITCODE -ne 0) { throw 'Perfetto failed or is not available on this device.' }
    & $exe -s $Serial pull $remote $local
    if ($LASTEXITCODE -ne 0 -or -not (Test-Path -LiteralPath $local) -or (Get-Item -LiteralPath $local).Length -eq 0) {
        throw 'Trace was not retrieved.'
    }
    Write-Output ('TRACE=' + (Resolve-Path -LiteralPath $local).Path)
    Write-Output 'Open locally with https://ui.perfetto.dev/ when ready. Do not publish the raw trace.'
} finally {
    # Only remove this tool's unique temporary capture, never app data.
    & $exe -s $Serial shell rm -f $remote | Out-Null
}

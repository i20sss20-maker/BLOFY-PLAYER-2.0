[CmdletBinding()]
param(
    [ValidatePattern('^[A-Za-z0-9_]+(\.[A-Za-z0-9_]+)+$')]
    [string]$Package = 'tv.blofy.player.v2.stream.test',
    [string]$Serial = '',
    [string]$Report = (Join-Path (Get-Location) 'BLOFY-PERFORMANCE-REPORT.txt')
)
$ErrorActionPreference = 'Stop'
$adb = Get-Command adb -ErrorAction SilentlyContinue
if (-not $adb -and $env:LOCALAPPDATA) {
    $candidate = Join-Path $env:LOCALAPPDATA 'Android\Sdk\platform-tools\adb.exe'
    if (Test-Path $candidate) { $adb = Get-Item $candidate }
}
if (-not $adb) { throw 'ADB not found. Install Android SDK Platform Tools or add adb to PATH.' }
$exe = if ($adb.Source) { $adb.Source } else { $adb.FullName }
if (-not $Serial) {
    $devices = @(& $exe devices | Where-Object { $_ -match '^\S+\s+device\s*$' } | ForEach-Object { ($_ -split '\s+')[0] })
    if ($devices.Count -ne 1) { throw 'Exactly one authorized device is required, or specify -Serial.' }
    $Serial = $devices[0]
}
function Invoke-Adb {
    param([string[]]$Arguments)
    $lines = @(& $exe -s $Serial @Arguments 2>&1)
    if ($LASTEXITCODE -ne 0) { throw 'ADB command failed; confirm device authorization.' }
    return $lines
}
if ((Invoke-Adb @('get-state') | Out-String).Trim() -ne 'device') { throw 'Device is not authorized.' }
$installed = Invoke-Adb @('shell','pm','path',$Package)
if (-not ($installed -match '^package:')) { throw 'Requested package is not installed.' }
$rows = [System.Collections.Generic.List[string]]::new()
$rows.Add('BLOFY PERFORMANCE QA | READ ONLY')
$rows.Add('UTC=' + [DateTime]::UtcNow.ToString('o'))
$rows.Add('PACKAGE=' + $Package)
$rows.Add('ANDROID_SDK=' + ((Invoke-Adb @('shell','getprop','ro.build.version.sdk') | Out-String).Trim()))
$rows.Add('=== MEMORY SUMMARY ===')
$memory = Invoke-Adb @('shell','dumpsys','meminfo',$Package)
$memory | Where-Object { $_ -match '^\s*(TOTAL PSS:|TOTAL RSS:|TOTAL SWAP PSS:|TOTAL\s+\d+|Java Heap:|Native Heap:|Graphics:|Stack:|Code:|Private Other:|System:)\s*' } | ForEach-Object { $rows.Add($_.ToString().Trim()) }
$rows.Add('=== FRAME SUMMARY ===')
$frames = Invoke-Adb @('shell','dumpsys','gfxinfo',$Package)
$frames | Where-Object { $_ -match '^\s*(Total frames rendered:|Janky frames:|Janky frames \(legacy\):|50th percentile:|90th percentile:|95th percentile:|99th percentile:|Number Missed Vsync:|Number High input latency:|Number Slow UI thread:|Number Slow bitmap uploads:|Number Slow issue draw commands:|Number Frame deadline missed:)' } | ForEach-Object { $rows.Add($_.ToString().Trim()) }
$rows.Add('=== DEBUG SESSION STATS (NUMERIC ONLY) ===')
$qa = Invoke-Adb @('logcat','-d','-s','BLOFY-QA:I','*:S')
$qa | ForEach-Object {
    if ($_ -match '(session playMs=-?\d+ joinMs=-?\d+ rebufferMs=-?\d+ rebufferCount=\d+ seekMs=-?\d+)\s*
}
$rows.Add('NO_APP_DATA_CHANGED=YES')
$rows.Add('NO_APK_BUILT=YES')
$rows.Add('NOTE=Snapshot only. Missing metrics do not prove success. QA logs require debug build and finished session.')
$rows | Set-Content -LiteralPath $Report -Encoding UTF8
Write-Output ($rows -join [Environment]::NewLine)
Write-Output ('REPORT=' + (Resolve-Path -LiteralPath $Report).Path)
) { $rows.Add($Matches[1]) }
    elseif ($_ -match '(libraryReadyMs=\d+)\s*
}
$rows.Add('NO_APP_DATA_CHANGED=YES')
$rows.Add('NO_APK_BUILT=YES')
$rows.Add('NOTE=Snapshot only. Missing metrics do not prove success. QA logs require debug build and finished session.')
$rows | Set-Content -LiteralPath $Report -Encoding UTF8
Write-Output ($rows -join [Environment]::NewLine)
Write-Output ('REPORT=' + (Resolve-Path -LiteralPath $Report).Path)
) { $rows.Add($Matches[1]) }
}
$rows.Add('NO_APP_DATA_CHANGED=YES')
$rows.Add('NO_APK_BUILT=YES')
$rows.Add('NOTE=Snapshot only. Missing metrics do not prove success. QA logs require debug build and finished session.')
$rows | Set-Content -LiteralPath $Report -Encoding UTF8
Write-Output ($rows -join [Environment]::NewLine)
Write-Output ('REPORT=' + (Resolve-Path -LiteralPath $Report).Path)

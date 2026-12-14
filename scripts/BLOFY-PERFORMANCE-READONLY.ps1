[CmdletBinding()]
param(
    [ValidatePattern('^[A-Za-z0-9_]+(\.[A-Za-z0-9_]+)+$')]
    [string]$Package = 'tv.blofy.player.v2.stream',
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
$packageInfo = Invoke-Adb @('shell','dumpsys','package',$Package)
$packageInfo | Where-Object { $_ -match '^\s*(versionName=[A-Za-z0-9._+-]+|versionCode=\d+\b)' } | Select-Object -First 4 | ForEach-Object {
    if ($_ -match '(versionName=[A-Za-z0-9._+-]+|versionCode=\d+)') { $rows.Add($Matches[1]) }
}
$rows.Add('=== MEMORY SUMMARY ===')
$memory = Invoke-Adb @('shell','dumpsys','meminfo',$Package)
$memory | Where-Object { $_ -match '^\s*(TOTAL PSS:|TOTAL RSS:|TOTAL SWAP PSS:|TOTAL\s+\d+|Java Heap:|Native Heap:|Graphics:|Stack:|Code:|Private Other:|System:)\s*' } | ForEach-Object { $rows.Add($_.ToString().Trim()) }
$rows.Add('=== FRAME SUMMARY ===')
$frames = Invoke-Adb @('shell','dumpsys','gfxinfo',$Package)
$frames | Where-Object { $_ -match '^\s*(Total frames rendered:|Janky frames:|Janky frames \(legacy\):|50th percentile:|90th percentile:|95th percentile:|99th percentile:|Number Missed Vsync:|Number High input latency:|Number Slow UI thread:|Number Slow bitmap uploads:|Number Slow issue draw commands:|Number Frame deadline missed:)' } | ForEach-Object { $rows.Add($_.ToString().Trim()) }
$rows.Add('=== DEBUG SESSION STATS (NUMERIC ONLY) ===')
$qa = Invoke-Adb @('logcat','-d','-s','BLOFY-QA:I','*:S')
$qaCount = 0
foreach ($line in $qa) {
    if ($line -match '(session playMs=-?\d+ joinMs=-?\d+ rebufferMs=-?\d+ rebufferCount=\d+ seekMs=-?\d+)\s*$') {
        $rows.Add($Matches[1])
        $qaCount++
    }
    elseif ($line -match '(libraryReadyMs=\d+)\s*$') {
        $rows.Add($Matches[1])
        $qaCount++
    }
}
$rows.Add('QA_NUMERIC_RECORDS=' + $qaCount)

$rows.Add('=== LIVE PREVIEW TIMING (NUMERIC ONLY) ===')
$previewCount = 0
foreach ($line in $qa) {
    if ($line -match '(previewFirstFrameMs=\d+ previewResolveMs=\d+ previewTotalMs=\d+)\s*

$rows.Add('=== SAVED ACCOUNT RESTORE (FIXED LABELS ONLY) ===')
$allowed = 'RESTORED|LOAD_FAILED|BUSY|SAVED_ACCOUNT|SAVED_UNAVAILABLE|SESSION_EPOCH|SESSION_INACTIVE|SESSION_UNAVAILABLE|CATALOG_LOAD|CATALOG_AUTH|CATALOG_DOWNLOAD|CATALOG_PARSE|CATALOG_STORAGE|CATALOG_MEMORY|CATALOG_PROFILE|CATALOG_SELECTION|CATALOG_SCOPE|CATALOG_EMPTY|CONNECTION'
$restoreCount = 0
$restoreLog = Invoke-Adb @('logcat','-d','-s','BLOFY-RESTORE:I','IPVIO-PL:I','BLOFY-PL:I','*:S')
foreach ($line in $restoreLog | Select-Object -Last 5000) {
    if ($line -match ('(?:result=|recovery:\s*)(' + $allowed + ')\s*$')) {
        $rows.Add('RESTORE_RESULT=' + $Matches[1])
        $restoreCount++
    } elseif ($line -match 'recovery_rows:\s*unsupported_extension=(\d+)\s*$') {
        $rows.Add('UNSUPPORTED_ROWS=' + $Matches[1])
    }
}
$rows.Add('RESTORE_RECORDS=' + $restoreCount)
if ($restoreCount -eq 0) {
    $rows.Add('RESTORE_EVIDENCE=NOT_AVAILABLE_ON_INSTALLED_BUILD_OR_NOT_REPRODUCED')
}

$rows.Add('FIELD_ACCEPTANCE=NOT_EVALUATED')
$rows.Add('NO_APP_DATA_CHANGED=YES')
$rows.Add('NO_APK_BUILT=YES')
$rows.Add('NOTE=Snapshot only. Missing metrics do not prove success. QA logs may include earlier sessions; compare controlled before/after observations.')
$rows | Set-Content -LiteralPath $Report -Encoding UTF8
Write-Output ($rows -join [Environment]::NewLine)
Write-Output ('REPORT=' + (Resolve-Path -LiteralPath $Report).Path)
) {
        $rows.Add($Matches[1])
        $previewCount++
    } elseif ($line -match '(previewFailedMs=\d+)\s*

$rows.Add('=== SAVED ACCOUNT RESTORE (FIXED LABELS ONLY) ===')
$allowed = 'RESTORED|LOAD_FAILED|BUSY|SAVED_ACCOUNT|SAVED_UNAVAILABLE|SESSION_EPOCH|SESSION_INACTIVE|SESSION_UNAVAILABLE|CATALOG_LOAD|CATALOG_AUTH|CATALOG_DOWNLOAD|CATALOG_PARSE|CATALOG_STORAGE|CATALOG_MEMORY|CATALOG_PROFILE|CATALOG_SELECTION|CATALOG_SCOPE|CATALOG_EMPTY|CONNECTION'
$restoreCount = 0
$restoreLog = Invoke-Adb @('logcat','-d','-s','BLOFY-RESTORE:I','IPVIO-PL:I','BLOFY-PL:I','*:S')
foreach ($line in $restoreLog | Select-Object -Last 5000) {
    if ($line -match ('(?:result=|recovery:\s*)(' + $allowed + ')\s*$')) {
        $rows.Add('RESTORE_RESULT=' + $Matches[1])
        $restoreCount++
    } elseif ($line -match 'recovery_rows:\s*unsupported_extension=(\d+)\s*$') {
        $rows.Add('UNSUPPORTED_ROWS=' + $Matches[1])
    }
}
$rows.Add('RESTORE_RECORDS=' + $restoreCount)
if ($restoreCount -eq 0) {
    $rows.Add('RESTORE_EVIDENCE=NOT_AVAILABLE_ON_INSTALLED_BUILD_OR_NOT_REPRODUCED')
}

$rows.Add('FIELD_ACCEPTANCE=NOT_EVALUATED')
$rows.Add('NO_APP_DATA_CHANGED=YES')
$rows.Add('NO_APK_BUILT=YES')
$rows.Add('NOTE=Snapshot only. Missing metrics do not prove success. QA logs may include earlier sessions; compare controlled before/after observations.')
$rows | Set-Content -LiteralPath $Report -Encoding UTF8
Write-Output ($rows -join [Environment]::NewLine)
Write-Output ('REPORT=' + (Resolve-Path -LiteralPath $Report).Path)
) {
        $rows.Add($Matches[1])
        $previewCount++
    }
}
$rows.Add('PREVIEW_RECORDS=' + $previewCount)
if ($previewCount -eq 0) { $rows.Add('PREVIEW_EVIDENCE=NOT_AVAILABLE_OR_NOT_REPRODUCED') }


$rows.Add('=== SAVED ACCOUNT RESTORE (FIXED LABELS ONLY) ===')
$allowed = 'RESTORED|LOAD_FAILED|BUSY|SAVED_ACCOUNT|SAVED_UNAVAILABLE|SESSION_EPOCH|SESSION_INACTIVE|SESSION_UNAVAILABLE|CATALOG_LOAD|CATALOG_AUTH|CATALOG_DOWNLOAD|CATALOG_PARSE|CATALOG_STORAGE|CATALOG_MEMORY|CATALOG_PROFILE|CATALOG_SELECTION|CATALOG_SCOPE|CATALOG_EMPTY|CONNECTION'
$restoreCount = 0
$restoreLog = Invoke-Adb @('logcat','-d','-s','BLOFY-RESTORE:I','IPVIO-PL:I','BLOFY-PL:I','*:S')
foreach ($line in $restoreLog | Select-Object -Last 5000) {
    if ($line -match ('(?:result=|recovery:\s*)(' + $allowed + ')\s*$')) {
        $rows.Add('RESTORE_RESULT=' + $Matches[1])
        $restoreCount++
    } elseif ($line -match 'recovery_rows:\s*unsupported_extension=(\d+)\s*$') {
        $rows.Add('UNSUPPORTED_ROWS=' + $Matches[1])
    }
}
$rows.Add('RESTORE_RECORDS=' + $restoreCount)
if ($restoreCount -eq 0) {
    $rows.Add('RESTORE_EVIDENCE=NOT_AVAILABLE_ON_INSTALLED_BUILD_OR_NOT_REPRODUCED')
}

$rows.Add('FIELD_ACCEPTANCE=NOT_EVALUATED')
$rows.Add('NO_APP_DATA_CHANGED=YES')
$rows.Add('NO_APK_BUILT=YES')
$rows.Add('NOTE=Snapshot only. Missing metrics do not prove success. QA logs may include earlier sessions; compare controlled before/after observations.')
$rows | Set-Content -LiteralPath $Report -Encoding UTF8
Write-Output ($rows -join [Environment]::NewLine)
Write-Output ('REPORT=' + (Resolve-Path -LiteralPath $Report).Path)

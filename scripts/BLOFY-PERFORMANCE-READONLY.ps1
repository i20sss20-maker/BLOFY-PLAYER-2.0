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
    if ($line -match '(previewFirstFrameMs=\d+ previewResolveMs=\d+ previewTotalMs=\d+)\s*$') {
        $rows.Add($Matches[1])
        $previewCount++
    } elseif ($line -match '(previewFailedMs=\d+)\s*$') {
        $rows.Add($Matches[1])
        $previewCount++
    }
}
$rows.Add('PREVIEW_RECORDS=' + $previewCount)
if ($previewCount -eq 0) { $rows.Add('PREVIEW_EVIDENCE=NOT_AVAILABLE_OR_NOT_REPRODUCED') }


$rows.Add('=== CINEMATIC PREVIEW RESOLUTION (FIXED LABELS ONLY) ===')
$missingKey = 0
$officialFallback = 0
foreach ($line in ($qa | Select-Object -Last 5000)) {
    if ($line -match 'cinemaPreviewKeyMissing=1\s*$') { $missingKey++ }
    elseif ($line -match 'cinemaPreviewOfficialFallback=1\s*$') { $officialFallback++ }
}
$rows.Add('CINEMA_MISSING_KEY_EVENTS=' + $missingKey)
$rows.Add('CINEMA_OFFICIAL_FALLBACK_EVENTS=' + $officialFallback)
$rows.Add('NOTE=These are resolution events, not proof of trailer playback. Missing events may also mean the path was not exercised.')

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

$rows.Add('=== RENDERED VIDEO DIMENSIONS (NUMERIC ONLY) ===')
$renderedCount = 0
foreach ($line in $qa) {
    if ($line -match '(renderedWidth=\d{1,5} renderedHeight=\d{1,5})\s*$') {
        $rows.Add($Matches[1])
        $renderedCount++
    }
}
$rows.Add('RENDERED_FRAME_RECORDS=' + $renderedCount)
if ($renderedCount -eq 0) { $rows.Add('RENDERED_FRAME_EVIDENCE=NOT_AVAILABLE_OR_NOT_REPRODUCED') }
$rows.Add('NOTE=Rendered dimensions are not proof of sustained playback or HDMI output resolution.')

$rows.Add('=== V60 ENGINE STARTUP (DISTINCT METRICS) ===')
$media3Times = [System.Collections.Generic.List[long]]::new()
$vlcTimes = [System.Collections.Generic.List[long]]::new()
$vlcSwTimes = [System.Collections.Generic.List[long]]::new()
foreach ($line in $qa) {
    if ($line -match 'engine=MEDIA3 firstFrameMs=(\d{1,9})\s*$') {
        $media3Times.Add([long]$Matches[1])
    } elseif ($line -match 'engine=VLC_HW_AUTO playingEventMs=(\d{1,9})\s*$') {
        $vlcTimes.Add([long]$Matches[1])
    } elseif ($line -match 'engine=VLC_SW playingEventMs=(\d{1,9})\s*$') {
        $vlcSwTimes.Add([long]$Matches[1])
    }
}
function Add-EngineSummary {
    param([string]$Label, [System.Collections.Generic.List[long]]$Values)
    $n = $Values.Count
    $rows.Add($Label + '_SAMPLES=' + $n)
    if ($n -eq 0) { return }
    $sorted = @($Values | Sort-Object)
    $p50 = [int]([Math]::Ceiling($n * 0.5) - 1)
    $p95 = [int]([Math]::Ceiling($n * 0.95) - 1)
    $rows.Add($Label + '_P50_MS=' + $sorted[$p50])
    $rows.Add($Label + '_P95_MS=' + $sorted[$p95])
    foreach ($v in $Values) { $rows.Add($Label + '_MS=' + $v) }
}
Add-EngineSummary 'MEDIA3_FIRST_FRAME' $media3Times
Add-EngineSummary 'VLC_HW_PLAYING_EVENT' $vlcTimes
Add-EngineSummary 'VLC_SW_PLAYING_EVENT' $vlcSwTimes
$rows.Add('MPV_EVIDENCE=NOT_INSTRUMENTED')
$rows.Add('NOTE=VLC playing event is not a first video frame; these metrics cannot rank engine speed against each other.')
$rows.Add('NOTE=Use a controlled single-engine trial and common visible-first-frame measurement for comparison. Existing log history may mix trials.')

$rows.Add('=== DISPLAY AND DEVICE (FIXED FIELDS ONLY) ===')
foreach ($line in (Invoke-Adb @('shell','wm','size'))) {
    if ($line -match '^(Physical|Override) size: (\d{1,5}x\d{1,5})$') {
        $rows.Add('DISPLAY_' + $Matches[1].ToUpperInvariant() + '=' + $Matches[2])
    }
}
foreach ($line in (Invoke-Adb @('shell','wm','density'))) {
    if ($line -match '^(Physical|Override) density: (\d{1,5})$') {
        $rows.Add('DENSITY_' + $Matches[1].ToUpperInvariant() + '=' + $Matches[2])
    }
}
$abis = ((Invoke-Adb @('shell','getprop','ro.product.cpu.abilist') | Out-String).Trim())
if ($abis -match '^[A-Za-z0-9_,.-]{1,100}$') { $rows.Add('ABIS=' + $abis) }

$rows.Add('=== SANITIZED PLAYBACK ERRORS (CURRENT APP PROCESS ONLY) ===')
$processId = ''
try { $processId = ((Invoke-Adb @('shell','pidof',$Package) | Out-String).Trim() -split '\s+')[0] } catch { $rows.Add('PLAYBACK_PROCESS=NOT_RUNNING_OR_UNAVAILABLE') }
$errorCount = 0
if ($processId -match '^\d+$') {
    $playbackLog = Invoke-Adb @('logcat','-d','--pid',$processId,'-s','BLOFYPlayback:W','*:S')
    foreach ($line in ($playbackLog | Select-Object -Last 1000)) {
        if ($line -match '(error=ERROR_CODE_[A-Z0-9_]+ http=-?\d{1,5} cause=[A-Za-z0-9_.$]{1,100})\s*$') {
            $rows.Add($Matches[1]); $errorCount++
        } elseif ($line -match '(previewError=ERROR_CODE_[A-Z0-9_]+)\s*$') {
            $rows.Add($Matches[1]); $errorCount++
        }
    }
}
$rows.Add('PLAYBACK_ERROR_RECORDS=' + $errorCount)
$rows.Add('NOTE=Zero errors does not establish successful playback. A real visible first frame is required.')

$rows.Add('FIELD_ACCEPTANCE=NOT_EVALUATED')
$rows.Add('NO_APP_DATA_CHANGED=YES')
$rows.Add('NO_APK_BUILT=YES')
$rows.Add('NOTE=Snapshot only. Missing metrics do not prove success. QA logs may include earlier sessions; compare controlled before/after observations.')
$rows | Set-Content -LiteralPath $Report -Encoding UTF8
Write-Output ($rows -join [Environment]::NewLine)
Write-Output ('REPORT=' + (Resolve-Path -LiteralPath $Report).Path)

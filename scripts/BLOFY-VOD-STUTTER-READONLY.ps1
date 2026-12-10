param(
    [string]$Serial = "",
    [string]$AdbPath = "",
    [ValidateRange(15,180)][int]$Seconds = 40
)
$ErrorActionPreference = "Stop"
# Read-only observation of the installed original STREAM package.
# No logcat clearing, app restart, credential inspection, network probe or server change.
if (-not $AdbPath) {
    $cmd = Get-Command adb.exe -ErrorAction SilentlyContinue
    if ($cmd) { $AdbPath = $cmd.Source }
    else {
        $candidates = @(
            "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe",
            "$env:ANDROID_HOME\platform-tools\adb.exe",
            "$env:ANDROID_SDK_ROOT\platform-tools\adb.exe"
        )
        $AdbPath = $candidates | Where-Object { Test-Path $_ -PathType Leaf } | Select-Object -First 1
    }
}
if (-not $AdbPath -or -not (Test-Path $AdbPath -PathType Leaf)) {
    Write-Output "STOPPED=ADB_NOT_FOUND"; exit 2
}
$devices = @(& $AdbPath devices | ForEach-Object {
    if ($_ -match '^(\S+)\s+device\s*$') { $Matches[1] }
})
if (-not $Serial) {
    if ($devices.Count -ne 1) {
        Write-Output "STOPPED=NEED_ONE_AUTHORIZED_DEVICE"
        Write-Output ("AUTHORIZED_DEVICE_COUNT=" + $devices.Count)
        exit 3
    }
    $Serial = $devices[0]
}
if ($Serial -notin $devices) { Write-Output "STOPPED=DEVICE_NOT_AUTHORIZED"; exit 3 }
function Invoke-Adb([string[]]$ArgsList) {
    $output = @(& $AdbPath -s $Serial @ArgsList 2>$null)
    if ($LASTEXITCODE -ne 0) { throw "ADB_READ_FAILED" }
    return $output
}
function Get-AppPid {
    $raw = (Invoke-Adb @("shell","pidof","tv.blofy.player.v2.stream") | Out-String).Trim()
    if ($raw -notmatch '^\d+$') { throw "ORIGINAL_STREAM_PROCESS_NOT_RUNNING_OR_AMBIGUOUS" }
    return $raw
}
function Count-Matches($lines,[string]$pattern) {
    return @($lines | Where-Object { $_ -match $pattern }).Count
}
try {
    $appPid = Get-AppPid
    $sdk = (Invoke-Adb @("shell","getprop","ro.build.version.sdk") | Out-String).Trim()
    if ($sdk -notmatch '^\d+$') { $sdk = "unknown" }
    $stamp = (Invoke-Adb @("shell","date '+%m-%d %H:%M:%S.000'") | Out-String).Trim()
    if ($stamp -notmatch '^\d{2}-\d{2} \d{2}:\d{2}:\d{2}\.\d{3}$') { throw "DEVICE_CLOCK_UNAVAILABLE" }
    Write-Host "Keep playing the same movie. No restart or network changes."
    Start-Sleep -Seconds $Seconds
    if ((Get-AppPid) -ne $appPid) { throw "PROCESS_CHANGED_DURING_SAMPLE" }
    # Keep source log lines only in memory. Emit counters, never URLs, raw exception text,
    # account identifiers, content titles, tokens, device serials or IP addresses.
    $logs = Invoke-Adb @("logcat","-d","-T",$stamp,"--pid=$appPid","-v","brief","-s",
        "BLOFY_DIAG:I","BlofyCodec:D","MediaCodec:W","CCodec:W","ACodec:W",
        "AudioTrack:W","ExoPlayerImplInternal:W","* :S".Replace(" ",""))
    $vodBuffer = Count-Matches $logs 'BLOFY_DIAG.*buffering kind=(movie|episode|vod|series)\b'
    $vodFirst = Count-Matches $logs 'BLOFY_DIAG.*first_frame.*kind=(movie|episode|vod|series)\b'
    $vodErrors = Count-Matches $logs 'BLOFY_DIAG.*error.*kind=(movie|episode|vod|series)\b'
    $httpErrors = Count-Matches $logs 'BLOFY_DIAG.*error.*(?:http(?:Status|_status)?[=: ]+)(?:4\d\d|5\d\d)\b'
    $decoderWarnings = Count-Matches $logs '(?:MediaCodec|CCodec|ACodec|ExoPlayerImplInternal).*(?:decoder|codec).*(?:failed|error|exception|timed out)'
    $frameWarnings = Count-Matches $logs '(?:MediaCodec|CCodec|ACodec|ExoPlayerImplInternal).*(?:dropped frames|dropping frames|frame drop|late frame)'
    $audioWarnings = Count-Matches $logs 'AudioTrack.*(?:underrun|underruns|starved)'
    Write-Output "===== BLOFY ORIGINAL STREAM VOD OBSERVATION ====="
    Write-Output "ANDROID_API=$sdk"
    Write-Output "SAMPLE_SECONDS=$Seconds"
    Write-Output "VOD_BUFFERING_EVENTS=$vodBuffer"
    Write-Output "VOD_FIRST_FRAME_EVENTS=$vodFirst"
    Write-Output "VOD_ERRORS=$vodErrors"
    Write-Output "HTTP_ERROR_MARKERS=$httpErrors"
    Write-Output "DECODER_WARNING_MARKERS=$decoderWarnings"
    Write-Output "FRAME_WARNING_MARKERS=$frameWarnings"
    Write-Output "AUDIO_UNDERRUN_WARNING_MARKERS=$audioWarnings"
    if ($vodBuffer -gt 0 -and $vodFirst -eq 0) {
        Write-Output "OBSERVATION=BUFFERING_SEEN_WITHOUT_FIRST_FRAME_EVENT_IN_WINDOW"
    } elseif ($decoderWarnings -gt 0 -or $frameWarnings -gt 0) {
        Write-Output "OBSERVATION=DECODER_OR_RENDER_WARNING_SEEN"
    } elseif ($vodBuffer -gt 0) {
        Write-Output "OBSERVATION=BUFFERING_SEEN_STARTUP_OR_REBUFFER_UNRESOLVED"
    } else {
        Write-Output "OBSERVATION=NO_MATCHED_BUFFERING_OR_RENDER_WARNING"
    }
    Write-Output "ROOT_CAUSE=UNCONFIRMED"
    Write-Output "NOTE=Missing warnings do not prove smooth playback. Buffering alone cannot identify origin, network, or decoder cause."
    Write-Output "SERVER_CHANGED=NO"
    Write-Output "APP_CHANGED=NO"
    Write-Output "RAW_LOG_EXPORTED=NO"
} catch {
    Write-Output "STOPPED=READ_ONLY_OBSERVATION_UNAVAILABLE"
    Write-Output "APP_CHANGED=NO"
    Write-Output "SERVER_CHANGED=NO"
    exit 4
}

[CmdletBinding()]
param(
    [ValidatePattern('^[A-Za-z0-9_]+(\.[A-Za-z0-9_]+)+$')]
    [string]$Package = 'tv.blofy.player.v2.stream.test',
    [string]$Serial = '',
    [ValidateRange(2,60)][int]$Samples = 12,
    [ValidateRange(3,60)][int]$IntervalSeconds = 5,
    [string]$Output = (Join-Path (Get-Location) 'BLOFY-MEMORY-TREND.csv')
)
$ErrorActionPreference = 'Stop'
$adb = Get-Command adb -ErrorAction SilentlyContinue
if (-not $adb -and $env:LOCALAPPDATA) {
    $candidate = Join-Path $env:LOCALAPPDATA 'Android\Sdk\platform-tools\adb.exe'
    if (Test-Path -LiteralPath $candidate) { $adb = Get-Item -LiteralPath $candidate }
}
if (-not $adb) { throw 'Android SDK Platform Tools (adb) required.' }
$exe = if ($adb.Source) { $adb.Source } else { $adb.FullName }
if (-not $Serial) {
    $devices = @(& $exe devices | Where-Object { $_ -match '^\S+\s+device\s*$' } | ForEach-Object { ($_ -split '\s+')[0] })
    if ($devices.Count -ne 1) { throw 'Exactly one authorized device required, or specify -Serial.' }
    $Serial = $devices[0]
}
function Read-Adb {
    param([string[]]$Arguments)
    $result = @(& $exe -s $Serial @Arguments 2>&1)
    if ($LASTEXITCODE -ne 0) { throw 'ADB command failed.' }
    return ($result -join [Environment]::NewLine)
}
function Get-Kib {
    param([string]$Text,[string]$Pattern)
    $match = [regex]::Match($Text,$Pattern,[System.Text.RegularExpressions.RegexOptions]::Multiline)
    if ($match.Success) { return [long]$match.Groups[1].Value }
    return $null
}
if ((Read-Adb @('get-state')).Trim() -ne 'device') { throw 'Device not authorized.' }
if ((Read-Adb @('shell','pm','path',$Package)) -notmatch '^package:') { throw 'Package not installed.' }
$rows = [System.Collections.Generic.List[object]]::new()
$clock = [Diagnostics.Stopwatch]::StartNew()
$previousPid = ''
$generation = 0
Write-Host 'Reproduce playback or navigation on the dedicated QA device while sampling.'
for ($i=0;$i -lt $Samples;$i++) {
    if ($i -gt 0) { Start-Sleep -Seconds $IntervalSeconds }
    $pidText = (& $exe -s $Serial shell pidof $Package | Out-String).Trim()
    if ($pidText -notmatch '^\d+$') {
        $rows.Add([pscustomobject]@{ elapsedSec=[math]::Round($clock.Elapsed.TotalSeconds,1); processGeneration=$generation; state='not_running_or_multiple'; totalPssKiB=$null; totalRssKiB=$null; nativeHeapKiB=$null; javaHeapKiB=$null; graphicsKiB=$null })
        continue
    }
    if ($pidText -ne $previousPid) { $generation++; $previousPid=$pidText }
    $mem = Read-Adb @('shell','dumpsys','meminfo',$pidText)
    $pss = Get-Kib $mem '^\s*TOTAL PSS:\s*(\d+)'
    if ($null -eq $pss) { $pss = Get-Kib $mem '^\s*TOTAL\s+(\d+)\s' }
    $rss = Get-Kib $mem 'TOTAL RSS:\s*(\d+)'
    $native = Get-Kib $mem '^\s*Native Heap:\s*(\d+)'
    $java = Get-Kib $mem '^\s*Java Heap:\s*(\d+)'
    $graphics = Get-Kib $mem '^\s*Graphics:\s*(\d+)'
    $rows.Add([pscustomobject]@{
        elapsedSec=[math]::Round($clock.Elapsed.TotalSeconds,1)
        processGeneration=$generation
        state=if($null -ne $pss){'sampled'}else{'metric_unavailable'}
        totalPssKiB=$pss
        totalRssKiB=$rss
        nativeHeapKiB=$native
        javaHeapKiB=$java
        graphicsKiB=$graphics
    })
}
$rows | Export-Csv -LiteralPath $Output -NoTypeInformation -Encoding UTF8
$rows | Format-Table -AutoSize
Write-Output ('REPORT=' + (Resolve-Path -LiteralPath $Output).Path)
Write-Output 'READ_ONLY=YES; memory trend is diagnostic evidence, not proof of a leak. Missing metrics remain blank.'

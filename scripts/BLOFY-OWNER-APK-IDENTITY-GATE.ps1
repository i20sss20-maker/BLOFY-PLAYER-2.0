[CmdletBinding()]
param(
    [string]$CandidateApk = '',
    [ValidateRange(0,2100000000)][long]$PlannedVersionCode = 0,
    [string]$Serial = '',
    [string]$SdkRoot = ''
)
$ErrorActionPreference = 'Stop'
$Package = 'tv.blofy.player.v2.stream'
$OriginalCert = 'c3b98cccd2f0c86809014acd9368bf61c7004cfd419cd867b71fef10bfa6255e'
if (-not $SdkRoot) {
    if ($env:ANDROID_SDK_ROOT) { $SdkRoot=$env:ANDROID_SDK_ROOT }
    elseif ($env:ANDROID_HOME) { $SdkRoot=$env:ANDROID_HOME }
    else { $SdkRoot=Join-Path $env:LOCALAPPDATA 'Android\Sdk' }
}
$adb=Join-Path $SdkRoot 'platform-tools\adb.exe'
if (-not (Test-Path -LiteralPath $adb -PathType Leaf)) { throw 'Android SDK Platform Tools required.' }
$buildTools=Join-Path $SdkRoot 'build-tools'
$tools=Get-ChildItem -LiteralPath $buildTools -Directory | Where-Object {
    $_.Name -match '^\d+\.\d+\.\d+$' -and
    (Test-Path -LiteralPath (Join-Path $_.FullName 'apksigner.bat')) -and
    (Test-Path -LiteralPath (Join-Path $_.FullName 'aapt.exe'))
} | Sort-Object {[version]$_.Name} -Descending | Select-Object -First 1
if (-not $tools) { throw 'Android SDK build-tools with apksigner and aapt required.' }
$signer=Join-Path $tools.FullName 'apksigner.bat'
$aapt=Join-Path $tools.FullName 'aapt.exe'
# apksigner.bat needs Java, but Android Studio's bundled runtime may not
# appear in PATH. Resolve a local runtime without installing anything.
$javaHomes=@()
if ($env:JAVA_HOME) { $javaHomes+= $env:JAVA_HOME }
if ($env:JDK_HOME) { $javaHomes+= $env:JDK_HOME }
foreach ($root in @($env:ProgramFiles,${env:ProgramFiles(x86)},$env:LOCALAPPDATA)) {
    if ($root) {
        $javaHomes+= (Join-Path $root 'Android\Android Studio\jbr')
        $javaHomes+= (Join-Path $root 'Programs\Android Studio\jbr')
    }
}
$javaHome=$javaHomes | Where-Object {
    $_ -and (Test-Path -LiteralPath (Join-Path $_ 'bin\java.exe') -PathType Leaf)
} | Select-Object -First 1
if (-not $javaHome) {
    $java=Get-Command java.exe -CommandType Application -ErrorAction SilentlyContinue | Select-Object -First 1
    if ($java) {
        $home=Split-Path (Split-Path $java.Source -Parent) -Parent
        if (Test-Path -LiteralPath (Join-Path $home 'bin\java.exe') -PathType Leaf) { $javaHome=$home }
    }
}
if (-not $javaHome) { throw 'JAVA_RUNTIME_NOT_FOUND: Android Studio JBR or an existing JDK is required for signature verification. No APK was installed.' }
$env:JAVA_HOME=$javaHome
$env:Path=(Join-Path $javaHome 'bin')+';'+$env:Path
Write-Output 'JAVA_RUNTIME=FOUND'
$candidate=''
if ($CandidateApk) {
    $candidate=(Resolve-Path -LiteralPath $CandidateApk).Path
    if (-not (Test-Path -LiteralPath $candidate -PathType Leaf)) { throw 'Candidate APK not found.' }
}
if (-not $Serial) {
    $devices=@(& $adb devices | Where-Object { $_ -match '^\S+\s+device\s*$' } | ForEach-Object { ($_ -split '\s+')[0] })
    if ($devices.Count -ne 1) { throw 'One authorized QA device required, or specify -Serial.' }
    $Serial=$devices[0]
}
if ((& $adb -s $Serial get-state | Out-String).Trim() -ne 'device') { throw 'Device is not authorized.' }
function Read-ApkIdentity {
    param([string]$File)
    $badging=@(& $aapt dump badging $File 2>&1)
    if ($LASTEXITCODE -ne 0) { throw 'APK manifest could not be read.' }
    $line=$badging | Where-Object { $_ -match "^package: name='([^']+)' versionCode='(\d+)' versionName='([^']*)'" } | Select-Object -First 1
    if (-not $line -or $line -notmatch "^package: name='([^']+)' versionCode='(\d+)' versionName='([^']*)'") { throw 'APK identity missing.' }
    $name=$Matches[1]; $code=[long]$Matches[2]; $version=$Matches[3]
    $debug=[bool]($badging -match '^application-debuggable')
    $cert=@(& $signer verify --verbose --print-certs $File 2>&1)
    if ($LASTEXITCODE -ne 0) { throw 'APK signature verification failed.' }
    $digests=@($cert | ForEach-Object {
        if ($_ -match '^Signer #\d+ certificate SHA-256 digest:\s*([0-9a-fA-F]{64})\s*$') { $Matches[1].ToLowerInvariant() }
    } | Sort-Object -Unique)
    if ($digests.Count -eq 0) { throw 'No verified signer digest.' }
    return [pscustomobject]@{ name=$name; code=$code; version=$version; debug=$debug; digests=$digests }
}
$temp=Join-Path ([IO.Path]::GetTempPath()) ('BLOFY-SIGNER-QA-'+[Guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Path $temp | Out-Null
try {
    $lines=@(& $adb -s $Serial shell pm path $Package)
    if ($LASTEXITCODE -ne 0) { throw 'Installed package lookup failed.' }
    $base=@($lines | Where-Object { $_ -match '^package:/.*\/base\.apk\s*$' })
    if ($base.Count -ne 1) { throw 'A unique installed base APK is required.' }
    $remote=$base[0].Substring(8).Trim()
    $installed=Join-Path $temp 'installed-base.apk'
    & $adb -s $Serial pull $remote $installed | Out-Null
    if ($LASTEXITCODE -ne 0 -or -not (Test-Path -LiteralPath $installed)) { throw 'Installed base APK could not be read.' }
    $old=Read-ApkIdentity $installed
    if ($old.name -ne $Package -or $old.debug) { throw 'Installed APK is not the original non-debuggable package.' }
    if ($old.digests.Count -ne 1 -or $old.digests[0] -cne $OriginalCert) { throw 'Installed APK does not match the pinned original BLOFY signer.' }
    if (-not $candidate) {
        Write-Output 'INSTALLED_ORIGINAL_IDENTITY=PASS'
        Write-Output ('INSTALLED_VERSION_CODE='+$old.code)
        Write-Output ('ANDROID_SDK='+((& $adb -s $Serial shell getprop ro.build.version.sdk | Out-String).Trim()))
        Write-Output 'INSTALL_PERFORMED=NO'
        if ($PlannedVersionCode -gt 0) {
            Write-Output ('PLANNED_VERSION_CODE='+$PlannedVersionCode)
            if ($PlannedVersionCode -le $old.code) { throw 'Planned version must exceed installed version. Update source and reverify before building.' }
            Write-Output 'PLANNED_VERSION_ORDER=PASS'
        }
        Write-Output 'CANDIDATE_APK_CHECK=NOT_RUN'
        Write-Output 'NOTE=One-device observation only; the owner must separately confirm the highest deployed versionCode.'
        return
    }
    $new=Read-ApkIdentity $candidate
    if ($old.name -ne $Package -or $new.name -ne $Package) { throw 'Production package identity mismatch.' }
    if ($old.debug -or $new.debug) { throw 'Debuggable APK is not accepted by this release gate.' }
    if (($old.digests -join ',') -cne ($new.digests -join ',')) { throw 'Signer digest mismatch. Do not install.' }
    if ($old.digests.Count -ne 1 -or $new.digests.Count -ne 1 -or $old.digests[0] -cne $OriginalCert -or $new.digests[0] -cne $OriginalCert) { throw 'Signer does not match the pinned original BLOFY certificate. Do not install.' }
    if ($new.code -le $old.code) { throw 'Candidate versionCode must exceed installed versionCode.' }
    Write-Output 'PACKAGE_ID_MATCH=PASS'
    Write-Output 'SIGNATURE_VERIFIED_AND_MATCHED=PASS'
    Write-Output 'PINNED_ORIGINAL_CERTIFICATE=PASS'
    Write-Output 'VERSION_ORDER=PASS'
    Write-Output ('INSTALLED_VERSION_CODE='+$old.code)
    Write-Output ('CANDIDATE_VERSION_CODE='+$new.code)
    Write-Output ('CANDIDATE_SHA256='+(Get-FileHash -LiteralPath $candidate -Algorithm SHA256).Hash)
    Write-Output 'APK_IDENTITY_GATE=PASS'
    Write-Output 'INSTALL_PERFORMED=NO'
    Write-Output 'NOTE=Identity gate only; migration, subscription continuity and playback still require device QA.'
} finally {
    Remove-Item -LiteralPath $temp -Recurse -Force
}

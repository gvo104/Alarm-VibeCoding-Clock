#requires -Version 7.0
[CmdletBinding()]
param(
    [switch]$InitializeKey,
    [string]$ApkDirectory = "$PSScriptRoot\..\app\build\outputs\apk\release",
    [string]$OutputDirectory = "$HOME\Downloads\JoverAlarm"
)

$ErrorActionPreference = 'Stop'
if (-not $IsWindows) { throw 'This script requires Windows DPAPI.' }
if (-not $env:JAVA_HOME -or -not $env:ANDROID_HOME) { throw 'Set JAVA_HOME and ANDROID_HOME first.' }
$tools = Join-Path $env:ANDROID_HOME 'build-tools\36.0.0'
$java = Join-Path $env:JAVA_HOME 'bin\java.exe'
$signer = Join-Path $tools 'lib\apksigner.jar'
$keyDirectory = Join-Path $env:LOCALAPPDATA 'JoverAlarm'
$store = Join-Path $keyDirectory 'release.p12'
$secret = Join-Path $keyDirectory 'release.dpapi'
$alias = 'joveralarm'

# Sign the release variant only. Keep the key and its password out of Gradle.
$unsigned = Join-Path $ApkDirectory 'app-release-unsigned.apk'
$badging = & "$tools\aapt2.exe" dump badging $unsigned
if ($LASTEXITCODE -ne 0 -or $badging -contains 'application-debuggable' -or
    $badging[0] -notmatch "^package: name='com\.jover\.alarm' versionCode='(\d+)' versionName='(\d+\.\d+\.\d+)'") {
    throw 'Expected a non-debuggable JoverAlarm release APK.'
}
$fileName = "JoverAlarm-$($Matches[2])-$($Matches[1]).apk"
& "$tools\zipalign.exe" -c -P 16 4 $unsigned
if ($LASTEXITCODE -ne 0) { throw 'APK alignment check failed.' }

if ($InitializeKey) {
    if ((Test-Path -LiteralPath $store) -or (Test-Path -LiteralPath $secret)) {
        throw 'Refusing to replace existing signing material. Run without -InitializeKey.'
    }
    New-Item -ItemType Directory -Force -Path $keyDirectory | Out-Null
    $bytes = [byte[]]::new(32)
    [Security.Cryptography.RandomNumberGenerator]::Fill($bytes)
    $password = ConvertTo-SecureString ([Convert]::ToBase64String($bytes)) -AsPlainText -Force
    [Array]::Clear($bytes, 0, $bytes.Length)
    ConvertFrom-SecureString $password | Out-File -LiteralPath $secret -NoClobber -Encoding ascii
} elseif (!(Test-Path -LiteralPath $store) -or !(Test-Path -LiteralPath $secret)) {
    throw 'Signing material missing. Restore the original key before signing an update.'
}

$password = Get-Content -LiteralPath $secret | ConvertTo-SecureString
New-Item -ItemType Directory -Force -Path $OutputDirectory | Out-Null
$output = Join-Path $OutputDirectory $fileName
$temp = Join-Path $OutputDirectory "$fileName.$([guid]::NewGuid()).tmp"
try {
    $env:JOVERALARM_SIGN_PASSWORD = [Net.NetworkCredential]::new('', $password).Password
    if ($InitializeKey) {
        & "$env:JAVA_HOME\bin\keytool.exe" -genkeypair -storetype PKCS12 -keystore $store -alias $alias -storepass:env JOVERALARM_SIGN_PASSWORD -keyalg RSA -keysize 3072 -validity 15000 -dname 'CN=JoverAlarm'
        if ($LASTEXITCODE -ne 0) { throw 'Signing key generation failed.' }
    }
    & $java -jar $signer sign --ks $store --ks-key-alias $alias --ks-pass env:JOVERALARM_SIGN_PASSWORD --v4-signing-enabled false --out $temp $unsigned
    if ($LASTEXITCODE -ne 0) { throw 'APK signing failed.' }
} finally {
    $env:JOVERALARM_SIGN_PASSWORD = $null
    $password.Dispose()
}

& $java -jar $signer verify --verbose --print-certs $temp
if ($LASTEXITCODE -ne 0) { throw 'APK signature verification failed.' }
$hash = (Get-FileHash -LiteralPath $temp -Algorithm SHA256).Hash
if (Test-Path -LiteralPath $output) {
    if ((Get-FileHash -LiteralPath $output).Hash -ne $hash) {
        throw 'Different APK already exists for this version. Increment versionCode or choose another output directory.'
    }
    Remove-Item -LiteralPath $temp
} else {
    [IO.File]::Move($temp, $output)
}
"$hash  $fileName" | Set-Content -LiteralPath "$output.sha256" -Encoding ascii
Write-Output "$output  SHA-256 $hash"

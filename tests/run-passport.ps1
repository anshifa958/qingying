# Isolated, UI-free auth checks. Run after :app:assembleLab on a selected emulator.
[CmdletBinding()]
param(
    [Parameter(Mandatory=$true)][ValidatePattern('^emulator-[0-9]+$')][string] $Serial,
    [string] $Sdk=$env:ANDROID_HOME, [string] $BuildTools='36.0.0'
)
Set-StrictMode -Version Latest
$ErrorActionPreference='Stop'
if (!$Sdk) {$Sdk=$env:ANDROID_SDK_ROOT}
if (!$Sdk) {throw 'Specify the Android SDK directory'}
$project=Split-Path -Parent $PSScriptRoot
$lab=Join-Path $project 'app\build\outputs\apk\lab\app-lab.apk'
$adb=Join-Path $Sdk 'platform-tools\adb.exe'
$aapt=Join-Path $Sdk "build-tools\$BuildTools\aapt2.exe"
if ((& $adb -s $Serial shell getprop ro.kernel.qemu|Select-Object -First 1) -ne '1'){throw 'Emulator only'}
$meta=& $aapt dump badging $lab
if($LASTEXITCODE -ne 0 -or $meta[0] -notmatch "^package: name='dev\.qingying\.viewer\.lab'"){throw 'Build :app:assembleLab without upgrade flags first'}
$permissions=& $aapt dump permissions $lab
if($LASTEXITCODE -ne 0 -or $permissions -match 'INTERNET|ACCESS_NETWORK_STATE'){throw 'This suite requires the network-disabled package'}
& $adb -s $Serial install -r $lab
if($LASTEXITCODE -ne 0){throw 'Lab install failed'}
$result=@(& $adb -s $Serial shell am instrument -w dev.qingying.viewer.lab/dev.qingying.viewer.OfflinePassportTest)
$result | Select-String "INSTRUMENTATION_RESULT: result=|INSTRUMENTATION_CODE:"
if($LASTEXITCODE -ne 0 -or !($result -match 'result=PASS \d+ offline authentication scenarios') -or !($result -match 'INSTRUMENTATION_CODE: -1')){
    throw 'Offline authentication failed'
}

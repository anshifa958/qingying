# Two versions of a separate, network-disabled package. Requires a named emulator.
[CmdletBinding()]
param(
    [Parameter(Mandatory=$true)][ValidatePattern('^emulator-[0-9]+$')][string] $Serial,
    [string] $Sdk=$env:ANDROID_HOME, [string] $Jdk=$env:JAVA_HOME,
    [string] $Gradle, [string] $BuildTools='36.0.0',
    [switch] $Offline, [switch] $SkipBuild
)
$ErrorActionPreference='Stop'
Set-StrictMode -Version Latest
$project=Split-Path -Parent $PSScriptRoot
if (!$Sdk) {$Sdk=$env:ANDROID_SDK_ROOT}
if (!$Sdk -or !$Jdk) {throw 'Provide -Sdk and -Jdk.'}
if (!$Gradle) {$Gradle=Join-Path $project 'gradlew.bat'}
$bt=Join-Path $Sdk "build-tools\$BuildTools"
$adb=Join-Path $Sdk 'platform-tools\adb.exe'
$dest=Join-Path $project 'build\upgrade-check'
$id='dev.qingying.viewer.upgradecheck'
$pkgPattern='^package:dev\.qingying\.viewer\.upgradecheck$'
function Confirm-UpgradeEmulator {
    if ((& $adb -s $Serial shell getprop ro.kernel.qemu | Select-Object -First 1) -ne '1') {throw 'Emulator only.'}
}
function Get-UpgradeApkHash {
    $location=@(& $adb -s $Serial shell pm path $id)
    if($location.Count -ne 1){throw 'Unexpected test package path'}
    $base=$location[0].Trim() -replace '^package:',''
    if($base -notmatch '^/data/app/[-a-zA-Z0-9_~=+/]*/dev\.qingying\.viewer\.upgradecheck-[-A-Za-z0-9_=+~]+/base\.apk$'){throw 'Unexpected test path'}
    return (& $adb -s $Serial shell sha256sum $base).Split(' ')[0]
}
Confirm-UpgradeEmulator
New-Item -ItemType Directory -Force -Path $dest|Out-Null
$codes=@{}
$hashes=@{}
$oldJava=$env:JAVA_HOME
$oldAndroid=$env:ANDROID_HOME
$oldRoot=$env:ANDROID_SDK_ROOT
try {
    $env:JAVA_HOME=$Jdk
    $env:ANDROID_HOME=$Sdk
    $env:ANDROID_SDK_ROOT=$Sdk
    foreach ($stage in 'seed','next') {
        $apk=Join-Path $dest "$stage.apk"
        if(!$SkipBuild){
            $opts=@('-p',$project,'--console=plain','--max-workers=2',':app:assembleLab',"-PqyUpgradeCheck=$stage")
            if ($Offline){$opts+='--offline'}
            & $Gradle @opts
            if($LASTEXITCODE -ne 0){throw 'Upgrade test build failed.'}
            Copy-Item -LiteralPath "$project\app\build\outputs\apk\lab\app-lab.apk" -Destination $apk -Force
        }
        $meta=@(& "$bt\aapt2.exe" dump badging $apk)
        if($LASTEXITCODE -ne 0 -or $meta[0] -notmatch "^package: name='dev\.qingying\.viewer\.upgradecheck' versionCode='(\d+)' versionName='[0-9.]+-lab-$stage'"){throw "Unexpected $stage package"}
        $codes[$stage]=[int]$Matches[1]
        $permissions=@(& "$bt\aapt2.exe" dump permissions $apk)
        if($LASTEXITCODE -ne 0 -or ($permissions -match 'INTERNET|ACCESS_NETWORK_STATE')){throw 'Test package cannot have network access'}
        $hashes[$stage]=(Get-FileHash -LiteralPath $apk -Algorithm SHA256).Hash
    }
    if($codes['next'] -ne $codes['seed']+1){throw 'Expected consecutive version codes'}
    Confirm-UpgradeEmulator
    $installed=@(& $adb -s $Serial shell pm list packages $id)
    if($LASTEXITCODE -ne 0 -or ($installed -match $pkgPattern)){throw 'A previous upgrade check already exists. Leaving it intact.'}
    $owned=$false
    try {
        foreach($stage in 'seed','next') {
            $apk=Join-Path $dest "$stage.apk"
            if($stage -eq 'seed'){& $adb -s $Serial install $apk}
            else {& $adb -s $Serial install -r $apk}
            if($LASTEXITCODE -ne 0 -or (Get-UpgradeApkHash) -ne $hashes[$stage]){throw "Install mismatch at $stage"}
            $owned=$true
            & $adb -s $Serial shell am start -S -W -n "$id/dev.qingying.viewer.MainActivity" | Out-Null
            if($LASTEXITCODE -ne 0){throw 'Failed to open upgrade test'}
            $proc=(& $adb -s $Serial shell pidof $id |Select-Object -First 1)
            if(!$proc -or $proc.Trim() -notmatch '^\d+$'){throw 'Upgrade test exited early'}
            $passed=$false
            for($i=0;$i -lt 25;$i++){
                $result=@(& $adb -s $Serial logcat -d --pid=$proc -s QYUpgrade:I '*:S' |Select-String "QYUpgrade\s*: PASS $stage")
                if($result.Count -gt 0){$passed=$true;break}
                if(!(& $adb -s $Serial shell pidof $id)){break}
                Start-Sleep -Milliseconds 500
            }
            if(!$passed){throw "Upgrade test failed in $stage"}
            Write-Output "PASS $stage (version $($codes[$stage]))"
        }
        Write-Output 'PASS encrypted synthetic session restored after install -r. No sign-in requests sent.'
    } finally {
        if($owned) {
            Confirm-UpgradeEmulator
            if((Get-UpgradeApkHash) -notin $hashes.Values){throw 'Test package changed. Leaving it intact.'}
            & $adb -s $Serial uninstall dev.qingying.viewer.upgradecheck
            if($LASTEXITCODE -ne 0){throw 'Test-only package cleanup failed'}
        }
    }
} finally {
    $env:JAVA_HOME=$oldJava
    $env:ANDROID_HOME=$oldAndroid
    $env:ANDROID_SDK_ROOT=$oldRoot
}

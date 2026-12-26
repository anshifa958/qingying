# Run only on a named emulator. The test package has no INTERNET permission.
[CmdletBinding()]
param(
    [Parameter(Mandatory=$true)][ValidatePattern('^emulator-[0-9]+$')][string] $Serial,
    [string] $Sdk=$env:ANDROID_HOME, [string] $Jdk=$env:JAVA_HOME,
    [string] $Gradle, [string] $BuildTools='36.0.0',
    [switch] $Offline, [switch] $SkipBuild
)
Set-StrictMode -Version Latest
$ErrorActionPreference='Stop'
$project=Split-Path -Parent $PSScriptRoot
if (!$Sdk) {$Sdk=$env:ANDROID_SDK_ROOT}
if (!$Sdk -or !$Jdk) {throw 'Provide -Sdk and -Jdk.'}
$adb=Join-Path $Sdk 'platform-tools\adb.exe'
$bt=Join-Path $Sdk "build-tools\$BuildTools"
if ((& $adb -s $Serial shell getprop ro.kernel.qemu | Select-Object -First 1) -ne '1') {throw 'Emulator only.'}
if (!$SkipBuild) {
    if (!$Gradle) {
        $local=Get-Command 'gradle.bat' -ErrorAction SilentlyContinue
        if ($local) {$Gradle=$local.Source}
        else {
            $found=Get-ChildItem -Path "$env:USERPROFILE\.gradle\wrapper\dists\gradle-9.3.1-*\*\gradle-9.3.1\bin\gradle.bat" -File -ErrorAction SilentlyContinue | Select-Object -First 1
            if ($found) {$Gradle=$found.FullName}
        }
    }
    if (!$Gradle -and (Test-Path -LiteralPath (Join-Path $project 'gradlew.bat'))) { $Gradle=Join-Path $project 'gradlew.bat' }
    if (!$Gradle) {throw 'Provide -Gradle with the path to Gradle 9.3.1.'}
    $options=@('-p',$project,'--console=plain',':app:assembleLab')
    if ($Offline) {$options+='--offline'}
    $oldJdk=$env:JAVA_HOME
    $oldSdk=$env:ANDROID_HOME
    $oldSdkRoot=$env:ANDROID_SDK_ROOT
    try {
        $env:JAVA_HOME=$Jdk
        $env:ANDROID_HOME=$Sdk
        $env:ANDROID_SDK_ROOT=$Sdk
        & $Gradle @options
        if ($LASTEXITCODE -ne 0) {throw 'Lab build failed.'}
    } finally {
        $env:JAVA_HOME=$oldJdk
        $env:ANDROID_HOME=$oldSdk
        $env:ANDROID_SDK_ROOT=$oldSdkRoot
    }
}
$lab="$project\app\build\outputs\apk\lab\app-lab.apk"
$badging=& "$bt\aapt2.exe" dump badging $lab
$permissions=& "$bt\aapt2.exe" dump permissions $lab 
if ($LASTEXITCODE -ne 0 -or $badging[0] -notmatch "package: name='dev\.qingying\.viewer\.lab'" -or ($permissions -match 'android.permission.(INTERNET|ACCESS_NETWORK_STATE)')) {throw 'Lab identity/network unsafe'}
$permissions
& $adb -s $Serial install -r $lab
if($LASTEXITCODE -ne 0){throw 'Lab install failed'}
$labPid=$null
for($start=0;$start -lt 2 -and !$labPid;$start++) {
    # A streamed update may still be removing the old task immediately after install.
    Start-Sleep -Milliseconds 500
    & $adb -s $Serial shell am start -S -W -n dev.qingying.viewer.lab/dev.qingying.viewer.MainActivity
    if ($LASTEXITCODE -ne 0) {throw 'Lab activity failed to start.'}
    $labPid = (& $adb -s $Serial shell pidof dev.qingying.viewer.lab)
}
if (!$labPid) {throw 'No lab process'}
$labPid=$labPid.Trim()
$rec=$null
for($k=0;$k -lt 105;$k++) {
    Start-Sleep -Milliseconds 900
    $rec = (& $adb -s $Serial logcat -d --pid=$labPid -s QYLab:I '*:S' | Select-String -SimpleMatch 'PASS ' |Select-Object -Last 1)
    if ($rec){$rec.Line;break}
    if (!(& $adb -s $Serial shell pidof dev.qingying.viewer.lab)){break}
}
if (!$rec){& $adb -s $Serial logcat -d --pid=$labPid -s AndroidRuntime:E '*:S'|Select-String -Pattern 'AssertionError|Exception:|at dev.qingying.viewer'|Select-Object -First 9|ForEach-Object {$_.Line}; throw 'Lab did not pass'}

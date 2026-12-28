# Compile the changed native sources against cached lab classes and SDK stubs, without Gradle.
[CmdletBinding()]
param(
    [string]$Jdk=$env:JAVA_HOME,
    [string]$Sdk=$env:ANDROID_HOME,
    [string]$OutDir,
    [string]$GradleHome=$env:GRADLE_USER_HOME
)
Set-StrictMode -Version Latest
$ErrorActionPreference='Stop'
if(!$Sdk){$Sdk=$env:ANDROID_SDK_ROOT}
if(!$Jdk -or !$Sdk){throw 'Set JAVA_HOME and ANDROID_HOME or supply -Jdk and -Sdk.'}
if(!$GradleHome){$GradleHome=Join-Path $env:USERPROFILE '.gradle'}
$project=Split-Path -Parent $PSScriptRoot
if(!$OutDir){$OutDir=Join-Path $project 'build\native-login-tests'}
$artifacts=Join-Path $project 'app\build\intermediates'
$cache=Join-Path $GradleHome 'caches\modules-2\files-2.1'
$classpath=@(
    (Join-Path $artifacts 'javac\lab\compileLabJavaWithJavac\classes'),
    (Join-Path $artifacts 'compile_r_class_jar\lab\generateLabRFile\R.jar'),
    (Join-Path $Sdk 'platforms\android-37\android.jar')
)
foreach($item in $classpath){
    if(!(Test-Path -LiteralPath $item)){throw "Missing cached lab or SDK component: $item"}
}
foreach($module in @('com.squareup.okhttp3\okhttp\4.12.0','com.squareup.okio\okio-jvm\*','org.jetbrains.kotlin\kotlin-stdlib\*','com.google.zxing\core\3.5.3')){
    $library=Get-ChildItem -Path (Join-Path $cache "$module\*\*.jar") -File |
        Where-Object {$_.BaseName -notmatch '(-sources|-javadoc)$'} |
        Sort-Object LastWriteTime -Descending | Select-Object -First 1
    if(!$library){throw "Missing cached library: $module"}
    $classpath+=$library.FullName
}
$src=Join-Path $project 'app\src\main\java\dev\qingying\viewer'
$lab=Join-Path $project 'app\src\lab\java\dev\qingying\viewer'
$files=@('LoginPolicy','LoginState','FormState','LoginFields','LoginPage','SignInPanel','SafetyCheck',
         'Constants','FeedSource','FeedBatch','FeedCards','Clip','Bili','AppSign','PiliSigner','AppPassport','PassportForms','Passport','AppGrant','Session','Account','Personal','SettingsPage','MainPage',
         'ScanCode','ScanApproval','ScanReader','ScanPage') |
    ForEach-Object {Join-Path $src "$_.java"}
$files+=@('AppGrantLab','LoginLab','PassportProtocolLab') | ForEach-Object {Join-Path $lab "$_.java"}
$files+=Join-Path $PSScriptRoot 'native\NativeLoginGuardTest.java'
$files+=Join-Path $PSScriptRoot 'native\PiliLoginProfileTest.java'
New-Item -ItemType Directory -Path $OutDir -Force | Out-Null
& "$Jdk\bin\javac.exe" -J-Xmx300m --release 17 -encoding UTF-8 -proc:none -d $OutDir -classpath ($classpath -join ';') @files
if($LASTEXITCODE -ne 0){throw 'Native login compilation failed.'}
& "$Jdk\bin\java.exe" -Xmx128m -classpath ((@($OutDir)+$classpath) -join ';') dev.qingying.viewer.NativeLoginGuardTest
if($LASTEXITCODE -ne 0){throw 'Native login preflight tests failed.'}
& "$Jdk\bin\java.exe" -Xmx128m -classpath ((@($OutDir)+$classpath) -join ';') dev.qingying.viewer.PiliLoginProfileTest
if($LASTEXITCODE -ne 0){throw 'Built-in mobile profile tests failed.'}

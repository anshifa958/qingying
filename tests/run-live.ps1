# Compile only live chat against the cached app classes; no Gradle, emulator or network required.
[CmdletBinding()]
param([string]$Jdk=$env:JAVA_HOME,[string]$Sdk=$env:ANDROID_HOME,[string]$GradleHome=$env:GRADLE_USER_HOME)
Set-StrictMode -Version Latest
$ErrorActionPreference='Stop'
if(!$Sdk){$Sdk=$env:ANDROID_SDK_ROOT}
if(!$Jdk -or !$Sdk){throw 'Supply -Jdk and -Sdk or set JAVA_HOME and ANDROID_HOME.'}
if(!$GradleHome){$GradleHome=Join-Path $env:USERPROFILE '.gradle'}
$project=Split-Path -Parent $PSScriptRoot
$output=Join-Path $project 'build\live-tests'
$src=Join-Path $project 'app\src\main\java\dev\qingying\viewer'
$classes=Join-Path $project 'app\build\intermediates\javac\lab\compileLabJavaWithJavac\classes'
if(!(Test-Path -LiteralPath $classes)){$classes=Join-Path $project 'app\build\intermediates\javac\release\compileReleaseJavaWithJavac\classes'}
if(!(Test-Path -LiteralPath $classes)){throw 'Cached app classes are required.'}
$cache=Join-Path $GradleHome 'caches\modules-2\files-2.1'
$cp=@($classes,(Join-Path $Sdk 'platforms\android-37\android.jar'))
foreach($module in @('com.squareup.okhttp3\okhttp\4.12.0','com.squareup.okio\okio-jvm\*','org.jetbrains.kotlin\kotlin-stdlib\*')){
    $jar=Get-ChildItem -Path (Join-Path $cache "$module\*\*.jar") -File |
        Where-Object {$_.BaseName -notmatch '(-sources|-javadoc)$'} |
        Sort-Object LastWriteTime -Descending | Select-Object -First 1
    if(!$jar){throw "Missing cached library: $module"}
    $cp+=$jar.FullName
}
New-Item -ItemType Directory -Force -Path $output | Out-Null
& "$Jdk\bin\javac.exe" -J-Xmx196m --release 17 -encoding UTF-8 -proc:none -d $output -classpath ($cp -join ';') "$src\LivePacket.java" "$src\LiveDanmakuAuth.java" "$src\LiveChat.java" "$PSScriptRoot\live\LivePacketTest.java"
if($LASTEXITCODE){throw 'Live chat compilation failed.'}
& "$Jdk\bin\java.exe" -Xmx128m -classpath ((@($output)+$cp) -join ';') dev.qingying.viewer.LivePacketTest
if($LASTEXITCODE){throw 'Live chat checks failed.'}

# Run the playurl transport against a slow loopback server. No phone or internet required.
[CmdletBinding()]
param([string]$Jdk=$env:JAVA_HOME,[string]$GradleHome=$env:GRADLE_USER_HOME)
Set-StrictMode -Version Latest
$ErrorActionPreference='Stop'
if(!$Jdk){throw 'Set JAVA_HOME or pass -Jdk.'}
if(!$GradleHome){$GradleHome=Join-Path $env:USERPROFILE '.gradle'}
$project=Split-Path -Parent $PSScriptRoot
$output=Join-Path $project 'build\playback-tests'
$src=Join-Path $project 'app\src\main\java\dev\qingying\viewer'
$cache=Join-Path $GradleHome 'caches\modules-2\files-2.1'
$cp=@($output)
foreach($module in @('com.squareup.okhttp3\okhttp\4.12.0','com.squareup.okio\okio-jvm\*','org.jetbrains.kotlin\kotlin-stdlib\*')){
    $jar=Get-ChildItem -Path (Join-Path $cache "$module\*\*.jar") -File |
        Where-Object {$_.BaseName -notmatch '(-sources|-javadoc)$'} |
        Sort-Object LastWriteTime -Descending | Select-Object -First 1
    if(!$jar){throw "Missing cached library: $module"}
    $cp+=$jar.FullName
}
New-Item -ItemType Directory -Force -Path $output | Out-Null
$playbackSources=@("PlaybackLookup","PlaybackStall","PlaybackRoutes","LiveQuality","Quality","CastHls","CastRelay","CastUpstream","CastLive","CastLiveTransfer","PlaybackPolicy","CacheRequest","Wbi","AppSign","Constants") | ForEach-Object {Join-Path $src "$_.java"}
& "$Jdk\bin\javac.exe" --release 17 -proc:none -encoding UTF-8 -d $output -cp ($cp -join ';') @playbackSources "$PSScriptRoot\playback\PlaybackLookupTest.java" "$PSScriptRoot\playback\CastUpstreamTest.java" "$PSScriptRoot\playback\CastLiveTest.java"
if($LASTEXITCODE){throw 'Playback test compilation failed.'}
& "$Jdk\bin\java.exe" -Xmx128m -cp ($cp -join ';') dev.qingying.viewer.PlaybackLookupTest
if($LASTEXITCODE){throw 'Playback lookup checks failed.'}
& "$Jdk\bin\java.exe" -Xmx128m -cp ($cp -join ';') dev.qingying.viewer.CastUpstreamTest
if($LASTEXITCODE){throw 'Cast transfer checks failed.'}
& "$Jdk\bin\java.exe" -Xmx128m -cp ($cp -join ';') dev.qingying.viewer.CastLiveTest
if($LASTEXITCODE){throw 'Live casting checks failed.'}

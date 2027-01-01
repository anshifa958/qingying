[CmdletBinding()]
param([string]$Jdk=$env:JAVA_HOME)
$ErrorActionPreference='Stop'
Set-StrictMode -Version Latest
if (!$Jdk) { throw 'Set JAVA_HOME or pass -Jdk.' }
$project=Split-Path -Parent $PSScriptRoot
$src=Join-Path $project 'app\src\main\java\dev\qingying\viewer'
$dest=Join-Path $project 'build\offline-tests'
New-Item -Path $dest -ItemType Directory -Force | Out-Null
$tests=@(Get-ChildItem -LiteralPath $PSScriptRoot -File -Filter '*Test.java')
$files=@('Quality','DmPacket','HistoryRules','BadgePolicy','LoginState','LoginPolicy','FormState','FeedSource','FeedNumbers','Timeline','PlaybackPolicy','PlaySequence','Renderer','Constants','AppSign','PassportSigner','PiliSigner') | ForEach-Object { Join-Path $src "$_.java" }
$files+=@('ScanCode','LiveQuality','LiveTags','PlaybackStart','PlaybackStall','PlaybackRoutes','CastRecovery','CacheRequest','CacheFile','DanmakuClock','DanmakuFile','DanmakuRules','Proto','CommentTime','FeedBatch','MobileQuery') | ForEach-Object { Join-Path $src "$_.java" }
$files+=@("$src\CastHls.java","$src\CastRelay.java","$src\Wbi.java","$src\PlaybackDiagnostics.java","$src\PlaybackBuffer.java")
& "$Jdk\bin\javac.exe" -encoding UTF-8 --release 17 -sourcepath "$project\app\src\main\java" -d $dest @files @($tests.FullName)
if ($LASTEXITCODE) { throw 'Compilation failed.' }
foreach($test in $tests) {
    & "$Jdk\bin\java.exe" -cp $dest "dev.qingying.viewer.$($test.BaseName)"
    if ($LASTEXITCODE) { throw "Failed $($test.Name)" }
}
$hits=Get-ChildItem -LiteralPath "$project\app\src\main" -File -Recurse | Where-Object { $_.Extension -in '.java','.kt','.xml' } | Select-String 'android\.webkit|androidx\.webkit|\bWebView|ACTION_VIEW|loadUrl\(|addJavascriptInterface|javascript:|<iframe|player\.bilibili\.com'
if($hits){throw "Web renderer or site redirect in app sources: $hits"}
Write-Output 'PASS native renderer check.'

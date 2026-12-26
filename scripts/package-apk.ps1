[CmdletBinding()]
param()
$ErrorActionPreference='Stop'
Set-StrictMode -Version Latest
# The Windows PowerShell launched from pwsh can inherit a module path
# that omits its own built-in utilities (including Get-FileHash).
$env:PSModulePath=(Join-Path $PSHOME 'Modules')+[IO.Path]::PathSeparator+$env:PSModulePath
Import-Module Microsoft.PowerShell.Utility -ErrorAction Stop
Import-Module Microsoft.PowerShell.Security -ErrorAction Stop
$root=Split-Path -Parent $PSScriptRoot
Set-Location -LiteralPath $root

function Read-QingYingConfig([string[]]$Names) {
    $values=@{}
    $local=Join-Path $root 'build.local.properties'
    if (Test-Path -LiteralPath $local -PathType Leaf) {
        foreach($line in (Get-Content -LiteralPath $local -Encoding UTF8)) {
            if (!$line.Trim() -or $line.TrimStart().StartsWith('#')) {continue}
            $field=$line.Split([char[]]'=',2)
            if ($field.Count -ne 2 -or $Names -notcontains $field[0].Trim()) {
                throw 'Unrecognized setting. Check build.local.properties against build.example.properties.'
            }
            $key=$field[0].Trim()
            if ($values.ContainsKey($key)) {throw "Duplicate setting: $key"}
            $values[$key]=[Environment]::ExpandEnvironmentVariables($field[1].Trim().Trim('"'))
        }
    }
    return $values
}
function Resolve-QingYingPath([string]$PathName) {
    if ([string]::IsNullOrWhiteSpace($PathName)) {return ''}
    if (![IO.Path]::IsPathRooted($PathName)) {$PathName=Join-Path $root $PathName}
    return [IO.Path]::GetFullPath($PathName)
}
function Find-QingYingTool([string]$Name,[string[]]$Paths,[string]$Marker) {
    foreach($candidate in $Paths) {
        if (!$candidate) {continue}
        $path=Resolve-QingYingPath $candidate
        if ($Marker) {$leaf=Join-Path $path $Marker} else {$leaf=$path}
        if (Test-Path -LiteralPath $leaf -PathType Leaf) {return $path}
        if ($cfg[$Name]) {break}
    }
    throw "Cannot find $Name. Set it in build.local.properties. See build.example.properties."
}
function Invoke-QingYingStep([string]$Exe,[string[]]$Params) {
    & $Exe @Params
    if($LASTEXITCODE -ne 0) {throw "Build step failed: $([IO.Path]::GetFileName($Exe)) ($LASTEXITCODE)"}
}
function Export-QingYingApk([string]$Artifact,[string]$Prefix,[string]$AppId,[string]$Arch) {
    if (!(Test-Path -LiteralPath $Artifact -PathType Leaf)) {throw "Missing APK: $Artifact"}
    Invoke-QingYingStep "$env:JAVA_HOME\bin\java.exe" @('-jar',"$bt\lib\apksigner.jar",'verify','--verbose',$Artifact)
    Invoke-QingYingStep "$bt\zipalign.exe" @('-c','-P','16','4',$Artifact)
    $badging=& "$bt\aapt.exe" dump badging $Artifact
    if($LASTEXITCODE -ne 0) {throw 'aapt could not read the APK.'}
    $line=$badging | Where-Object {$_ -like 'package:*'} | Select-Object -First 1
    if (!$line -or !$line.Contains("name='$AppId'") -or $line -notmatch "versionName='([A-Za-z0-9.+_-]+)'") {
        throw "Unexpected APK package or version. Expected $AppId."
    }
    $version=$Matches[1]
    if ($Arch) {
        $abi=$badging | Where-Object {$_ -like 'native-code:*'} | Select-Object -First 1
        if (!$abi -or $abi.Trim() -ne "native-code: '$Arch'") {throw 'The APK architecture did not match the target.'}
        $version+="-$Arch"
    }
    $output=if($cfg['OutputDir']) {Resolve-QingYingPath $cfg['OutputDir']} else {Join-Path $root 'dist'}
    [IO.Directory]::CreateDirectory($output)|Out-Null
    $file=Join-Path $output "$Prefix-$version.apk"
    Copy-Item -LiteralPath $Artifact -Destination $file -Force
    $hash=(Get-FileHash -LiteralPath $file -Algorithm SHA256).Hash.ToLowerInvariant()
    Set-Content -LiteralPath ($file+'.sha256') -Value ($hash+'  '+[IO.Path]::GetFileName($file)) -Encoding ascii
    Write-Host "[OK] $AppId"
    Write-Host "[APK] $file"
    Write-Host "[SHA256] $hash"
}

$allowed=@('AndroidSdk','Jdk','Gradle','BuildTools','Offline','OutputDir','GradleUserHome','ApplicationId','VersionCode','VersionName','Channel','Locale','PassportSdk')
$cfg=Read-QingYingConfig $allowed
$offline=$cfg['Offline'] -eq 'true'
if ($cfg['Offline'] -and $cfg['Offline'] -notin @('true','false')) {throw 'Offline must be true or false.'}
if ($cfg['GradleUserHome']) {$env:GRADLE_USER_HOME=Resolve-QingYingPath $cfg['GradleUserHome']}
$sdk=Find-QingYingTool 'AndroidSdk' @($cfg['AndroidSdk'],$env:ANDROID_HOME,$env:ANDROID_SDK_ROOT,"$env:LOCALAPPDATA\Android\Sdk") 'platforms\android-37\android.jar'
$jdk=Find-QingYingTool 'Jdk' @($cfg['Jdk'],$env:JAVA_HOME,"$env:ProgramFiles\Android\Android Studio\jbr") 'bin\javac.exe'
$env:JAVA_HOME=$jdk
$env:ANDROID_HOME=$sdk
$env:ANDROID_SDK_ROOT=$sdk
$env:Path="$jdk\bin;$sdk\platform-tools;$env:Path"
$tools=if($cfg['BuildTools']) {$cfg['BuildTools']} else {'36.0.0'}
if($tools -notmatch '^\d+\.\d+\.\d+$'){throw 'BuildTools must be a version number.'}
$bt=Join-Path $sdk "build-tools\$tools"
if(!(Test-Path -LiteralPath "$bt\lib\apksigner.jar")){throw "Missing Android Build Tools $tools"}
$gradle=Find-QingYingTool 'Gradle' @($cfg['Gradle'],'gradlew.bat') ''
$names=@{ApplicationId='qyAndroidId';VersionCode='qyVersionCode';VersionName='qyVersionName';Channel='qyChannel';Locale='qyLocale'}
foreach ($key in $names.Keys) {
    if ($cfg[$key]) {[Environment]::SetEnvironmentVariable("ORG_GRADLE_PROJECT_$($names[$key])",$cfg[$key],'Process')}
}
$androidId=if($env:ORG_GRADLE_PROJECT_qyAndroidId){$env:ORG_GRADLE_PROJECT_qyAndroidId}else{'dev.qingying.viewer'}
$publicSdk=Resolve-QingYingPath $cfg['PassportSdk']
if($publicSdk) {
    if(!(Test-Path -LiteralPath $publicSdk -PathType Leaf) -or [IO.Path]::GetExtension($publicSdk) -ne '.aar') {
        throw 'PassportSdk requires an existing authorized SDK .aar file.'
    }
    $env:ORG_GRADLE_PROJECT_qyPassportSdk=$publicSdk
    Write-Host '[Login] Local SDK selected. Login still requires a server check.'
} else {
    Write-Host '[Login] Using the built-in mobile request signer.'
}
& (Join-Path $root 'build.ps1') -Jdk $jdk -Sdk $sdk -BuildTools $tools -Gradle $gradle -Offline:$offline -Release
if($LASTEXITCODE -ne 0){throw "Native build failed ($LASTEXITCODE)"}
Export-QingYingApk (Join-Path $root 'build\QingYing-release.apk') 'QingYing-Java' $androidId ''

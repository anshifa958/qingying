# Single-APK build. The release signing key stays in the current user's Android profile.
[CmdletBinding()]
param(
    [string] $Sdk = $env:ANDROID_HOME,
    [string] $Jdk = $env:JAVA_HOME,
    [string] $BuildTools = '36.0.0',
    [int] $Api = 37,
    [string] $Gradle,
    [switch] $Offline,
    [switch] $Release
)
Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'
if (!$Sdk) { $Sdk = $env:ANDROID_SDK_ROOT }
if (!$Sdk -or !$Jdk) { throw 'Specify -Sdk and -Jdk, or set ANDROID_HOME and JAVA_HOME.' }
$bt = Join-Path $Sdk "build-tools\$BuildTools"
$android = Join-Path $Sdk "platforms\android-$Api\android.jar"
if (!(Test-Path -LiteralPath $android)) {
    # New Android releases can expose a decimal platform package (for example
    # android-37.0) while this project keeps the integer compile SDK setting.
    $platform = Get-ChildItem -LiteralPath (Join-Path $Sdk 'platforms') -Directory -ErrorAction SilentlyContinue |
        Where-Object { $_.Name -match "^android-$Api\.\d+$" } | Sort-Object Name -Descending | Select-Object -First 1
    if ($platform) { $android = Join-Path $platform.FullName 'android.jar' }
}
$main = Join-Path $PSScriptRoot 'app\src\main'
$folder = Join-Path $PSScriptRoot 'build'
$stage = Join-Path $folder ("work-" + [guid]::NewGuid().ToString('N'))
$debug = Join-Path $env:USERPROFILE '.android\debug.keystore'
$variant = if ($Release) { 'release' } else { 'debug' }
$artifact = Join-Path $folder "QingYing-$variant.apk"
$previousKeyEnv = $env:QY_LOCAL_SIGNING_PASSWORD
function Invoke-QingYingCompiler {
    param([string] $PathName,[string[]] $Arguments)
    & $PathName @Arguments
    if ($LASTEXITCODE -ne 0) { throw "Build stopped at $PathName, code $LASTEXITCODE" }
}
foreach ($required in @($android, "$bt\zipalign.exe", "$bt\lib\apksigner.jar", "$Jdk\bin\javac.exe")) {
    if (!(Test-Path -LiteralPath $required)) {throw "Missing $required"}
}
if (!$Gradle) {
    $local=Get-Command 'gradle.bat' -ErrorAction SilentlyContinue
    if ($local) { $Gradle=$local.Source }
    else {
        $found=Get-ChildItem -Path "$env:USERPROFILE\.gradle\wrapper\dists\gradle-9.3.1-*\*\gradle-9.3.1\bin\gradle.bat" -File -ErrorAction SilentlyContinue | Select-Object -First 1
        if ($found) { $Gradle=$found.FullName }
    }
}
if (!$Gradle -and (Test-Path -LiteralPath (Join-Path $PSScriptRoot 'gradlew.bat'))) { $Gradle=Join-Path $PSScriptRoot 'gradlew.bat' }
if (!$Gradle) {throw 'Install Gradle 9.3.1 or pass -Gradle path\to\gradle.bat'}
New-Item -ItemType Directory -Force -Path $stage | Out-Null
$oldJdk=$env:JAVA_HOME
$oldSdk=$env:ANDROID_HOME
$oldSdkRoot=$env:ANDROID_SDK_ROOT
try {
    $env:JAVA_HOME=$Jdk
    $env:ANDROID_HOME=$Sdk
    $env:ANDROID_SDK_ROOT=$Sdk
    $task=if ($Release) { ':app:assembleRelease' } else { ':app:assembleDebug' }
    $options=@('-p',$PSScriptRoot,'--console=plain',$task)
    if ($Offline) { $options+='--offline' }
    Invoke-QingYingCompiler $Gradle $options
    $file=if ($Release) { 'app-release-unsigned.apk' } else { 'app-debug.apk' }
    $assembled=Join-Path $PSScriptRoot "app\build\outputs\apk\$variant\$file"
    Invoke-QingYingCompiler "$bt\zipalign.exe" @('-f','-P','16','4',$assembled,"$stage\aligned.apk")
    if (!$Release -and !(Test-Path -LiteralPath $debug)) {
        New-Item -ItemType Directory -Force -Path (Split-Path -Parent $debug) | Out-Null
        Invoke-QingYingCompiler "$Jdk\bin\keytool.exe" @('-genkeypair','-keystore',$debug,'-storepass','android','-alias','androiddebugkey','-keypass','android','-keyalg','RSA','-keysize','2048','-validity','10000','-dname','CN=Android Debug,O=Android,C=US')
    }
    $signer = "$bt\lib\apksigner.jar"
    $store=$debug; $aliasName='androiddebugkey'; $passwordSource='pass:android'
    if ($Release) {
        if ($env:OS -ne 'Windows_NT') { throw 'Local release signing uses Windows user protection.' }
        $secretDir=Join-Path $env:USERPROFILE '.android\qingying'
        $store=Join-Path $secretDir 'qingying.p12'
        $protected=Join-Path $secretDir 'signing.dpapi'
        $aliasName='qingying'
        $passwordSource='env:QY_LOCAL_SIGNING_PASSWORD'
        if (!(Test-Path -LiteralPath $protected) -and !(Test-Path -LiteralPath $store)) {
            New-Item -ItemType Directory -Path $secretDir -Force | Out-Null
            $rng=[Security.Cryptography.RandomNumberGenerator]::Create()
            $random=[byte[]]::new(32)
            try { $rng.GetBytes($random) } finally { $rng.Dispose() }
            $env:QY_LOCAL_SIGNING_PASSWORD=[Convert]::ToBase64String($random)
            [Array]::Clear($random,0,$random.Length)
            $ss=ConvertTo-SecureString -AsPlainText -Force -String $env:QY_LOCAL_SIGNING_PASSWORD
            $ss | ConvertFrom-SecureString | Set-Content -Encoding ASCII -LiteralPath $protected -NoNewline
            Invoke-QingYingCompiler "$Jdk\bin\keytool.exe" @('-genkeypair','-keystore',$store,'-storetype','PKCS12','-storepass:env','QY_LOCAL_SIGNING_PASSWORD','-alias',$aliasName,'-keyalg','RSA','-keysize','3072','-validity','10000','-dname','CN=QingYing Android')
        } elseif ((Test-Path -LiteralPath $protected) -and (Test-Path -LiteralPath $store)) {
            $ss=Get-Content -LiteralPath $protected -Raw | ConvertTo-SecureString
            $env:QY_LOCAL_SIGNING_PASSWORD=[System.Net.NetworkCredential]::new('', $ss).Password
        } else { throw 'Missing one of the local signing files. Restore the original pair to keep the update identity.' }
    }
    Invoke-QingYingCompiler "$Jdk\bin\java.exe" @('-jar',$signer,'sign','--ks',$store,'--ks-key-alias',$aliasName,'--ks-pass',$passwordSource,'--key-pass',$passwordSource,'--v4-signing-enabled','false','--out',"$stage\signed.apk","$stage\aligned.apk")
    $env:QY_LOCAL_SIGNING_PASSWORD=$previousKeyEnv
    Invoke-QingYingCompiler "$Jdk\bin\java.exe" @('-jar',$signer,'verify','--verbose',"$stage\signed.apk")
    Invoke-QingYingCompiler "$bt\zipalign.exe" @('-c','-P','16','4',"$stage\signed.apk")
    Copy-Item -LiteralPath "$stage\signed.apk" -Destination $artifact -Force
    Write-Output "Built $artifact"
    Get-FileHash -Algorithm SHA256 -LiteralPath $artifact | Select-Object -ExpandProperty Hash
} finally {
    $env:JAVA_HOME=$oldJdk
    $env:ANDROID_HOME=$oldSdk
    $env:ANDROID_SDK_ROOT=$oldSdkRoot
    $env:QY_LOCAL_SIGNING_PASSWORD=$previousKeyEnv
    $safe = (Resolve-Path -LiteralPath $stage).ProviderPath
    if ((Split-Path -Parent $safe) -eq (Resolve-Path -LiteralPath $folder).ProviderPath -and (Split-Path -Leaf $safe) -match '^work-[a-f0-9]{32}$') {
        Remove-Item -LiteralPath $safe -Recurse -Force
    }
}

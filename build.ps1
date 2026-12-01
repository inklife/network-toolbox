# Mirrors build.sh. D8 preserves the names cited in assets/DESIGN.md.
Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

function Invoke-Tool {
    param([string] $Executable, [string[]] $Arguments)
    & $Executable @Arguments
    if ($LASTEXITCODE -ne 0) {
        throw "Build tool failed ($LASTEXITCODE): $Executable"
    }
}

$sdk = $env:ANDROID_HOME
if (-not $sdk) { $sdk = $env:ANDROID_SDK_ROOT }
if (-not $sdk) { throw 'Set ANDROID_HOME to the Android SDK directory.' }
if (-not $env:TOOLBOX_KEYSTORE -or -not $env:TOOLBOX_KEY_PASSWORD) {
    throw 'Set TOOLBOX_KEYSTORE and TOOLBOX_KEY_PASSWORD. The signing key alias is toolbox.'
}

$sdk = (Resolve-Path -LiteralPath $sdk).Path
$keystore = (Resolve-Path -LiteralPath $env:TOOLBOX_KEYSTORE).Path
$buildToolsVersion = $env:ANDROID_BUILD_TOOLS_VERSION
if (-not $buildToolsVersion) { $buildToolsVersion = '37.0.0' }
$tools = Join-Path $sdk "build-tools/$buildToolsVersion"
$platform = Join-Path $sdk 'platforms/android-35/android.jar'
$exe = if ($env:OS -eq 'Windows_NT') { '.exe' } else { '' }
$script = if ($env:OS -eq 'Windows_NT') { '.bat' } else { '' }
if ($env:JAVA_HOME) {
    $javac = Join-Path $env:JAVA_HOME "bin/javac$exe"
    $jar = Join-Path $env:JAVA_HOME "bin/jar$exe"
} else {
    $javac = (Get-Command javac -CommandType Application).Source
    $jar = (Get-Command jar -CommandType Application).Source
}

$build = $env:TOOLBOX_BUILD_DIR
if (-not $build) { $build = Join-Path $PSScriptRoot 'build' }
[void] (New-Item -ItemType Directory -Force -Path $build)
$build = (Resolve-Path -LiteralPath $build).Path
$stage = Join-Path $build ('.stage.' + [Guid]::NewGuid().ToString('N'))
$classes = Join-Path $stage 'classes'
$dex = Join-Path $stage 'dex'
$generated = Join-Path $stage 'generated'
$resources = Join-Path $stage 'resources.zip'
$classesJar = Join-Path $stage 'classes.jar'
$unsigned = Join-Path $stage 'unsigned.apk'
$aligned = Join-Path $stage 'aligned.apk'
$apk = Join-Path $build 'NetworkToolbox.apk'

try {
    [void] (New-Item -ItemType Directory -Force -Path $classes, $dex, $generated)
    $aapt = Join-Path $tools "aapt2$exe"
    Invoke-Tool $aapt @('compile', '--dir', (Join-Path $PSScriptRoot 'res'), '-o', $resources)
    Invoke-Tool $aapt @('link', '-I', $platform, '--manifest', (Join-Path $PSScriptRoot 'AndroidManifest.xml'),
        '--java', $generated, '-A', (Join-Path $PSScriptRoot 'assets'), '-o', $unsigned, $resources)

    $source = Join-Path $PSScriptRoot 'src/cn/local/networktoolbox'
    $sources = @(Get-ChildItem -LiteralPath $source -Filter '*.java' -File | ForEach-Object { $_.FullName })
    Invoke-Tool $javac (@('--release', '11', '-encoding', 'UTF-8', '-classpath', $platform,
        '-d', $classes, (Join-Path $generated 'cn/local/networktoolbox/R.java')) + $sources)
    Invoke-Tool $jar @('--create', '--file', $classesJar, '-C', $classes, '.')
    Invoke-Tool (Join-Path $tools "d8$script") @('--min-api', '26', '--lib', $platform, '--output', $dex, $classesJar)

    $dexArguments = @('--update', '--no-manifest', '--file', $unsigned)
    foreach ($file in Get-ChildItem -LiteralPath $dex -Filter 'classes*.dex' -File) {
        $dexArguments += @('-C', $dex, $file.Name)
    }
    Invoke-Tool $jar $dexArguments
    Invoke-Tool (Join-Path $tools "zipalign$exe") @('-f', '-p', '4', $unsigned, $aligned)
    $signer = Join-Path $tools "apksigner$script"
    Invoke-Tool $signer @('sign', '--ks', $keystore, '--ks-key-alias', 'toolbox',
        '--ks-pass', 'env:TOOLBOX_KEY_PASSWORD', '--out', $apk, $aligned)
    Invoke-Tool $signer @('verify', $apk)
    Write-Output $apk
} finally {
    if (Test-Path -LiteralPath $stage) { Remove-Item -LiteralPath $stage -Recurse -Force }
}

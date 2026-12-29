[CmdletBinding()]
param(
    [string]$Version,
    [switch]$SkipBuild,
    # The URL of the feedback Worker (B-8), for example https://<host>/v1/feedback. Without it, the feedback
    # form of the app cannot send: it offers only "Copy report" and "Write an email". Validate-AppImage.ps1
    # refuses a release build without it.
    [string]$FeedbackEndpoint,
    # The usage analytics (B-9). Give all three or none. Without them, the app cannot send analytics and does not
    # ask for consent. Validate-AppImage.ps1 refuses a release build without them.
    # The URL of the analytics Worker, for example https://<host>/v1/session.
    [string]$AnalyticsEndpoint,
    # The URL of the privacy notice on the landing site (B-10).
    [string]$AnalyticsPrivacyUrl,
    # The version of that notice. It must be AnalyticsSchema.NOTICE_VERSION of the app.
    [string]$AnalyticsNoticeVersion,
    # The folder of the Microsoft C++ runtime files (VC\Redist\MSVC\<version>\x64\Microsoft.VC14x.CRT). The default is
    # the newest such folder of the Visual Studio installations of this computer (vswhere).
    [string]$VcRedistDirectory
)

$ErrorActionPreference = "Stop"
$repoRoot = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot "..\.."))
$targetRoot = Join-Path $repoRoot "target"
$inputDirectory = Join-Path $targetRoot "distribution\input"
$nativeDirectory = Join-Path $targetRoot "native\windows-x64"
$packageRoot = Join-Path $targetRoot "package"
$appImageRoot = Join-Path $packageRoot "app-image"
$icon = Join-Path $PSScriptRoot "assets\bananashot.ico"

if (-not $IsWindows -and $PSVersionTable.PSEdition -eq "Core") {
    throw "The Windows application image must be built on Windows."
}
if (-not [Environment]::Is64BitOperatingSystem) {
    throw "Windows x64 is required."
}
if (-not (Get-Command jpackage.exe -ErrorAction SilentlyContinue)) {
    throw "jpackage.exe was not found. Install and select JDK 25."
}
$jdkRelease = Join-Path $env:JAVA_HOME "release"
if (-not (Test-Path -LiteralPath $jdkRelease)) {
    throw "JAVA_HOME must point to a JDK 25 installation."
}
$javaVersionLine = Get-Content -LiteralPath $jdkRelease | Where-Object { $_ -like "JAVA_VERSION=*" } | Select-Object -First 1
if ($javaVersionLine -notmatch 'JAVA_VERSION="25(\.|")') {
    throw "JAVA_HOME must point to JDK 25; found $javaVersionLine."
}

if (-not $Version) {
    $Version = (& mvn "-Dexpression=project.version" "-DforceStdout" -q help:evaluate | Select-Object -Last 1).Trim()
}
$packageVersion = ($Version -replace '^v', '') -replace '-.*$', ''
if ($packageVersion -notmatch '^\d+(\.\d+){0,3}$') {
    throw "jpackage requires a numeric version; got '$packageVersion'."
}
$FeedbackEndpoint = "$FeedbackEndpoint".Trim()
# The same rule as FeedbackBuildConfig.endpoint in the app.
$feedbackEndpointPattern = '^https://[^/@?#\s]+(/[^?#\s]*)?/v1/feedback$'
if ($FeedbackEndpoint -and $FeedbackEndpoint -notmatch $feedbackEndpointPattern) {
    throw "-FeedbackEndpoint must be an https URL that ends in /v1/feedback; got '$FeedbackEndpoint'."
}
$AnalyticsEndpoint = "$AnalyticsEndpoint".Trim()
$AnalyticsPrivacyUrl = "$AnalyticsPrivacyUrl".Trim()
$AnalyticsNoticeVersion = "$AnalyticsNoticeVersion".Trim()
# The same rules as AnalyticsBuildConfig.fromProperties in the app. Validate-AppImage.ps1 has the same values.
$expectedNoticeVersion = "4"
$analyticsEndpointPattern = '^https://[^/@?#\s]+/v1/session$'
$analyticsPrivacyUrlPattern = '^https://[^/@?#\s]+(/[^?#\s]*)?$'
$analyticsValues = @($AnalyticsEndpoint, $AnalyticsPrivacyUrl, $AnalyticsNoticeVersion) | Where-Object { $_ }
$withAnalytics = $analyticsValues.Count -eq 3
if ($analyticsValues.Count -ne 0 -and -not $withAnalytics) {
    throw "Give all three of -AnalyticsEndpoint, -AnalyticsPrivacyUrl, and -AnalyticsNoticeVersion, or none."
}
if ($withAnalytics) {
    if ($AnalyticsEndpoint -notmatch $analyticsEndpointPattern) {
        throw "-AnalyticsEndpoint must be an https URL with the path /v1/session; got '$AnalyticsEndpoint'."
    }
    if ($AnalyticsPrivacyUrl -notmatch $analyticsPrivacyUrlPattern) {
        throw "-AnalyticsPrivacyUrl must be an https URL with no query; got '$AnalyticsPrivacyUrl'."
    }
    if ($AnalyticsNoticeVersion -ne $expectedNoticeVersion) {
        throw "-AnalyticsNoticeVersion must be $expectedNoticeVersion, the notice version of the app; got '$AnalyticsNoticeVersion'."
    }
}

if (-not $SkipBuild) {
    $resolvedInput = [IO.Path]::GetFullPath($inputDirectory)
    $resolvedTargetForInput = [IO.Path]::GetFullPath($targetRoot).TrimEnd('\') + '\'
    if (-not $resolvedInput.StartsWith($resolvedTargetForInput, [StringComparison]::OrdinalIgnoreCase)) {
        throw "Refusing to replace distribution input outside target: $resolvedInput"
    }
    if (Test-Path -LiteralPath $inputDirectory) {
        Remove-Item -LiteralPath $inputDirectory -Recurse -Force
    }
    & mvn -B -Pdistribution -DskipTests "-Drevision=$packageVersion" package
    if ($LASTEXITCODE -ne 0) { throw "Maven distribution build failed." }
}
if (-not (Test-Path -LiteralPath (Join-Path $nativeDirectory "mpv\libmpv-2.dll"))) {
    throw "Native dependencies are missing. Run distribution/windows/Get-NativeDependencies.ps1."
}
if (-not (Test-Path -LiteralPath $icon)) {
    & (Join-Path $PSScriptRoot "New-AppIcon.ps1") -OutputPath $icon
}

# A191: ONNX Runtime. The Maven jar has the native files of 5 platforms (56 MB). The app image gets the Windows
# files in natives/windows-x64/onnxruntime (OnnxRoughRunner sets onnxruntime.native.path to this folder, so ONNX
# Runtime does not copy them to %TEMP%), and the jar in the input loses its folder ai/onnxruntime/native.
# The DLLs keep the signature of Microsoft.
Add-Type -AssemblyName System.IO.Compression
Add-Type -AssemblyName System.IO.Compression.FileSystem
$ortJar = Get-ChildItem -LiteralPath $inputDirectory -Filter "onnxruntime-*.jar" | Select-Object -First 1
if (-not $ortJar) { throw "The ONNX Runtime JAR was not found in $inputDirectory." }
$ortDirectory = Join-Path $nativeDirectory "onnxruntime"
$ortZip = [IO.Compression.ZipFile]::Open($ortJar.FullName, [IO.Compression.ZipArchiveMode]::Update)
try {
    $native = @($ortZip.Entries | Where-Object { $_.FullName -like "ai/onnxruntime/native/*" })
    if ($native.Count -gt 0) {
        New-Item -ItemType Directory -Path $ortDirectory -Force | Out-Null
        foreach ($entry in $native | Where-Object { $_.FullName -like "ai/onnxruntime/native/win-x64/*" -and $_.Name }) {
            [IO.Compression.ZipFileExtensions]::ExtractToFile($entry, (Join-Path $ortDirectory $entry.Name), $true)
        }
        $notices = $ortZip.GetEntry("ThirdPartyNotices.txt")
        if ($notices) {
            [IO.Compression.ZipFileExtensions]::ExtractToFile($notices, (Join-Path $ortDirectory "ThirdPartyNotices.txt"), $true)
        }
        $native | ForEach-Object { $_.Delete() }
    }
} finally {
    $ortZip.Dispose()
}
foreach ($dll in @("onnxruntime.dll", "onnxruntime4j_jni.dll", "onnxruntime_providers_shared.dll", "ThirdPartyNotices.txt")) {
    if (-not (Test-Path -LiteralPath (Join-Path $ortDirectory $dll))) {
        throw "The ONNX Runtime file $dll is missing in $ortDirectory."
    }
}

$mainJar = Get-ChildItem -LiteralPath $inputDirectory -Filter "bananashot-*.jar" |
    Where-Object { $_.Name -notlike "*sources*" } |
    Sort-Object LastWriteTime -Descending |
    Select-Object -First 1
if (-not $mainJar) {
    throw "Application JAR was not found in $inputDirectory."
}

$resolvedAppImageRoot = [IO.Path]::GetFullPath($appImageRoot)
$resolvedTargetRoot = [IO.Path]::GetFullPath($targetRoot).TrimEnd('\') + '\'
if (-not $resolvedAppImageRoot.StartsWith($resolvedTargetRoot, [StringComparison]::OrdinalIgnoreCase)) {
    throw "Refusing to replace app-image outside target: $resolvedAppImageRoot"
}
if (Test-Path -LiteralPath $appImageRoot) {
    Remove-Item -LiteralPath $appImageRoot -Recurse -Force
}
New-Item -ItemType Directory -Path $appImageRoot -Force | Out-Null

# The modules of the bundled runtime. --add-modules replaces the default list of jpackage, so this
# list must contain each module that the app needs. To find the list, run on the distribution input:
#   jdeps --print-module-deps --ignore-missing-deps --multi-release 25 --class-path "<input>\*" "<input>ananashot-*.jar"
# Then add the modules that jdeps cannot find because the code loads them only through a service:
# - jdk.crypto.mscapi: the Windows-ROOT key store (build-expiry-spec.md, "Trust for the HTTPS connection").
# - jdk.localedata: the date and number formats of other locales than English.
# - jdk.charsets: the code pages of Windows that java.base does not have.
# - jdk.accessibility: the Java Access Bridge for screen readers.
# - java.management and jdk.management: the RAM and the CPU load of the Detect computer check (SystemFacts) and the
#   thread dump of FreezeWatchdog. The 2.0.0 dry run (2026-12-19) had no RAM value without them.
# Validate-AppImage.ps1 checks the modules of the expiry spec in the result.
# jdeps result of 2026-12-19 (JDK 25, 2.0.0 with the detection): java.base, java.desktop, java.naming, java.net.http,
# java.prefs, java.sql, jdk.management (it brings java.management). java.logging and java.xml come with them; the list
# names them because the libraries use them. A scan of the class files found no sun.misc use: no jdk.unsupported.
$runtimeModules = @(
    "java.base",
    "java.desktop",
    "java.logging",
    "java.management",
    "java.naming",
    "java.net.http",
    "java.prefs",
    "java.sql",
    "java.xml",
    "jdk.accessibility",
    "jdk.charsets",
    "jdk.crypto.mscapi",
    "jdk.localedata",
    "jdk.management"
)

$arguments = @(
    "--type", "app-image",
    "--name", "BananaShot",
    "--dest", $appImageRoot,
    "--input", $inputDirectory,
    "--main-jar", $mainJar.Name,
    "--main-class", "org.litvin.SwingMainApp",
    "--app-version", $packageVersion,
    "--vendor", "BananaShot",
    "--description", "Turn racket sport match recordings into compact scored videos.",
    "--copyright", "Copyright (c) 2026 BananaShot",
    "--icon", $icon,
    "--add-modules", ($runtimeModules -join ","),
    "--java-options", "-Dfile.encoding=UTF-8",
    # JNA calls native code. From JDK 24, the JVM shows a warning for this without the option.
    "--java-options", "--enable-native-access=ALL-UNNAMED"
)
if ($FeedbackEndpoint) {
    $arguments += @("--java-options", "-Dbananashot.feedback.endpoint=$FeedbackEndpoint")
} else {
    Write-Warning "No -FeedbackEndpoint: the feedback form of this build cannot send reports."
}
if ($withAnalytics) {
    $arguments += @(
        "--java-options", "-Dbananashot.analytics.endpoint=$AnalyticsEndpoint",
        "--java-options", "-Dbananashot.analytics.privacyUrl=$AnalyticsPrivacyUrl",
        "--java-options", "-Dbananashot.analytics.noticeVersion=$AnalyticsNoticeVersion"
    )
} else {
    Write-Warning "No analytics parameters: this build cannot send usage analytics."
}
& jpackage @arguments
if ($LASTEXITCODE -ne 0) { throw "jpackage app-image creation failed." }

$appHome = Join-Path $appImageRoot "BananaShot"
$javaCommand = Join-Path $env:JAVA_HOME "bin\java.exe"
if (-not (Test-Path -LiteralPath $javaCommand)) {
    throw "JDK 25 java.exe was not found: $javaCommand"
}
Copy-Item -LiteralPath $javaCommand -Destination (Join-Path $appHome "runtime\bin\java.exe")

# The Microsoft C++ runtime. The JDK has only msvcp140.dll, vcruntime140.dll and vcruntime140_1.dll. ONNX Runtime also
# needs msvcp140_1.dll at load time, and the WebGPU plugin needs msvcp140_atomic_wait.dll. Without them, the detection
# works only on a PC where another program installed the C++ runtime. The launcher searches runtime\bin before
# System32, so the files go there. All files come from one redistributable folder (no mix of versions), and this
# version must be the same as or newer than the msvcp140.dll of the JDK: a newer runtime supports older programs.
# Validate-AppImage.ps1 checks that each DLL that the detection needs is in the image or is a part of Windows.
$cppFiles = @("msvcp140.dll", "msvcp140_1.dll", "msvcp140_atomic_wait.dll", "vcruntime140.dll", "vcruntime140_1.dll")
function Get-FileVersion([string]$Path) {
    $info = (Get-Item -LiteralPath $Path).VersionInfo
    return [version]::new($info.FileMajorPart, $info.FileMinorPart, $info.FileBuildPart, $info.FilePrivatePart)
}
if (-not $VcRedistDirectory) {
    $vswhere = Join-Path ${env:ProgramFiles(x86)} "Microsoft Visual Studio\Installer\vswhere.exe"
    $installations = if (Test-Path -LiteralPath $vswhere) { @(& $vswhere -all -products * -property installationPath) } else { @() }
    $candidates = @(foreach ($installation in $installations) {
        Get-ChildItem -Path (Join-Path $installation "VC\Redist\MSVC\*\x64\Microsoft.VC14*.CRT") -Directory -ErrorAction SilentlyContinue |
            Where-Object { Test-Path -LiteralPath (Join-Path $_.FullName "msvcp140.dll") }
    })
    $newest = $candidates | Sort-Object { Get-FileVersion (Join-Path $_.FullName "msvcp140.dll") } -Descending | Select-Object -First 1
    if (-not $newest) {
        throw "No Microsoft C++ redistributable folder (VC\Redist\MSVC\...\x64\Microsoft.VC14x.CRT) was found. Install the C++ tools of Visual Studio, or give -VcRedistDirectory."
    }
    $VcRedistDirectory = $newest.FullName
}
$jdkCpp = Get-FileVersion (Join-Path $appHome "runtime\bin\msvcp140.dll")
$redistCpp = Get-FileVersion (Join-Path $VcRedistDirectory "msvcp140.dll")
if ($redistCpp -lt $jdkCpp -or $redistCpp -lt [version]"14.40") {
    throw "The C++ runtime in $VcRedistDirectory is $redistCpp. It must be 14.40 or later, and not older than the msvcp140.dll of the JDK ($jdkCpp)."
}
foreach ($file in $cppFiles) {
    $source = Join-Path $VcRedistDirectory $file
    if (-not (Test-Path -LiteralPath $source)) { throw "The C++ runtime file $file is missing in $VcRedistDirectory." }
    if ((Get-FileVersion $source) -ne $redistCpp) { throw "The C++ runtime files in $VcRedistDirectory have different versions." }
    Copy-Item -LiteralPath $source -Destination (Join-Path $appHome "runtime\bin\$file") -Force
}
Write-Host "Microsoft C++ runtime $redistCpp from $VcRedistDirectory"
New-Item -ItemType Directory -Path (Join-Path $appHome "natives") -Force | Out-Null
Copy-Item -LiteralPath $nativeDirectory -Destination (Join-Path $appHome "natives") -Recurse -Force
New-Item -ItemType Directory -Path (Join-Path $appHome "legal") -Force | Out-Null
Copy-Item -LiteralPath (Join-Path $repoRoot "LICENSE") -Destination (Join-Path $appHome "legal\LICENSE.txt")
Copy-Item -LiteralPath (Join-Path $repoRoot "LICENSE-NOTICE") -Destination (Join-Path $appHome "legal\LICENSE-NOTICE.txt")
Copy-Item -LiteralPath (Join-Path $repoRoot "distribution\THIRD-PARTY-NOTICES.txt") -Destination (Join-Path $appHome "legal\THIRD-PARTY-NOTICES.txt")
Copy-Item -LiteralPath (Join-Path $PSScriptRoot "BananaShot Diagnostics.cmd") -Destination (Join-Path $appHome "BananaShot Diagnostics.cmd")

Write-Host "Application image created: $appHome"

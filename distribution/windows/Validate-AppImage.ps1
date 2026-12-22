[CmdletBinding()]
param(
    # The release version. The script changes it as Build-AppImage.ps1 does to get the jpackage --app-version.
    [Parameter(Mandatory = $true)]
    [string]$Version,
    # The app image folder. The default is the output folder of Build-AppImage.ps1.
    [string]$AppHome,
    # Only for a local build: do not require the feedback endpoint. The release workflow never uses it.
    [switch]$AllowNoFeedbackEndpoint,
    # Only for a local build: do not require the analytics properties (B-9 decision 4). The release workflow never
    # uses it.
    [switch]$AllowNoAnalytics
)

# Checks the build information and the runtime modules of the app image (see "Build expiry" in
# docs/licensing/build-expiry-spec.md). The release workflow runs this script directly after
# Build-AppImage.ps1. Do not put these checks in the packaged diagnostics: users also run the
# diagnostics, and the check of the build date fails for them 7 days after the build.

$ErrorActionPreference = "Stop"
$repoRoot = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot "..\.."))
if (-not $AppHome) {
    $AppHome = Join-Path $repoRoot "target\package\app-image\BananaShot"
}

$packageVersion = ($Version -replace '^v', '') -replace '-.*$', ''
$javaCommand = Join-Path $AppHome "runtime\bin\java.exe"
if (-not (Test-Path -LiteralPath $javaCommand)) {
    throw "The bundled java.exe was not found: $javaCommand"
}

# Windows PowerShell stops at a native stderr line when ErrorActionPreference is Stop.
# The script checks the exit codes of java.exe instead.
function Invoke-Java([string[]]$Arguments) {
    $ErrorActionPreference = "Continue"
    $lines = & $javaCommand @Arguments 2>&1 | ForEach-Object { "$_" }
    return [pscustomobject]@{ ExitCode = $LASTEXITCODE; Lines = @($lines) }
}

# Build information.
$classPath = Join-Path $AppHome "app\*"
$result = Invoke-Java @("-cp", $classPath, "org.litvin.license.BuildInfoPrinter")
$output = $result.Lines
if ($result.ExitCode -ne 0) {
    throw "BuildInfoPrinter did not run (exit code $($result.ExitCode)):`n$($output -join "`n")"
}
$values = @{}
foreach ($line in $output) {
    if ($line -match '^(buildDate|expiryDate|version)=(.*)$') {
        $values[$Matches[1]] = $Matches[2].Trim()
    }
}
foreach ($key in @("buildDate", "expiryDate", "version")) {
    if (-not $values[$key]) {
        throw "BuildInfoPrinter printed no $key. Output:`n$($output -join "`n")"
    }
}

$culture = [Globalization.CultureInfo]::InvariantCulture
function ConvertTo-Date([string]$Name, [string]$Text) {
    $date = [DateTime]::MinValue
    if (-not [DateTime]::TryParseExact($Text, "yyyy-MM-dd", $culture, [Globalization.DateTimeStyles]::None, [ref]$date)) {
        throw "The $Name '$Text' is not a yyyy-MM-dd date."
    }
    return $date
}
$buildDate = ConvertTo-Date "build date" $values["buildDate"]
$expiryDate = ConvertTo-Date "expiry date" $values["expiryDate"]

# DateTime.AddMonths and LocalDate.plusMonths both give the last day of the month when the day does not exist.
$expectedExpiry = $buildDate.AddMonths(6)
if ($expiryDate -ne $expectedExpiry) {
    throw "The expiry date $($values["expiryDate"]) is not 6 calendar months after the build date $($values["buildDate"]) (expected $($expectedExpiry.ToString("yyyy-MM-dd", $culture)))."
}

$today = [DateTime]::UtcNow.Date
if ($buildDate -lt $today.AddDays(-7)) {
    throw "The build date $($values["buildDate"]) is more than 7 days before today ($($today.ToString("yyyy-MM-dd", $culture)) UTC). Build the app again."
}
# The 1 day covers the time zones.
if ($buildDate -gt $today.AddDays(1)) {
    throw "The build date $($values["buildDate"]) is later than today ($($today.ToString("yyyy-MM-dd", $culture)) UTC) plus 1 day."
}

if ($values["version"] -ne $packageVersion) {
    throw "The app version $($values["version"]) is not the jpackage --app-version $packageVersion."
}

# Runtime modules for the request of the rules file (see "Trust for the HTTPS connection" in the spec).
$runtimeRelease = Join-Path $AppHome "runtime\release"
if (-not (Test-Path -LiteralPath $runtimeRelease)) {
    throw "The runtime release file was not found: $runtimeRelease"
}
$javaVersionLine = Get-Content -LiteralPath $runtimeRelease | Where-Object { $_ -like "JAVA_VERSION=*" } | Select-Object -First 1
if ($javaVersionLine -notmatch '^JAVA_VERSION="(\d+)') {
    throw "The runtime release file has no valid JAVA_VERSION: $javaVersionLine"
}
$javaFeature = [int]$Matches[1]

$moduleResult = Invoke-Java @("--list-modules")
$moduleOutput = $moduleResult.Lines
if ($moduleResult.ExitCode -ne 0) {
    throw "java.exe --list-modules failed (exit code $($moduleResult.ExitCode)):`n$($moduleOutput -join "`n")"
}
$modules = $moduleOutput | ForEach-Object { ($_ -split '@')[0].Trim() } | Where-Object { $_ }

# java.management and jdk.management: the RAM of the Detect computer check (SystemFacts).
$requiredModules = @("jdk.crypto.mscapi", "java.net.http", "java.management", "jdk.management")
# From JDK 22, the elliptic-curve algorithms are in java.base, and jdk.crypto.ec is deprecated for removal.
if ($javaFeature -lt 22) {
    $requiredModules += "jdk.crypto.ec"
}
$missingModules = @($requiredModules | Where-Object { $modules -notcontains $_ })
if ($missingModules.Count -gt 0) {
    throw "The bundled runtime (JDK $javaFeature) does not contain these modules: $($missingModules -join ', '). Add them with --add-modules in Build-AppImage.ps1, with the full list of modules that the app needs."
}

# The feedback endpoint (T5 of B-8). jpackage writes the --java-options to app\BananaShot.cfg.
$launcherConfig = Join-Path $AppHome "app\BananaShot.cfg"
if (-not (Test-Path -LiteralPath $launcherConfig)) {
    throw "The launcher configuration was not found: $launcherConfig"
}
$feedbackLine = Get-Content -LiteralPath $launcherConfig | Where-Object { $_ -match '-Dbananashot\.feedback\.endpoint=' } | Select-Object -First 1
$feedbackEndpoint = if ($feedbackLine) { ($feedbackLine -split '-Dbananashot\.feedback\.endpoint=', 2)[1].Trim() } else { "" }
if ($feedbackEndpoint) {
    # The same rule as FeedbackBuildConfig.endpoint in the app.
    if ($feedbackEndpoint -notmatch '^https://[^/@?#\s]+(/[^?#\s]*)?/v1/feedback$') {
        throw "The feedback endpoint '$feedbackEndpoint' is not an https URL that ends in /v1/feedback."
    }
} elseif (-not $AllowNoFeedbackEndpoint) {
    throw "The app image has no feedback endpoint. Set the GitHub variable FEEDBACK_ENDPOINT, or give -FeedbackEndpoint to Build-AppImage.ps1."
}

# The usage analytics (B-9 decision 4). The same rules as AnalyticsBuildConfig.fromProperties in the app.
$expectedNoticeVersion = "4"
function Get-LauncherProperty([string]$name) {
    $prefix = "-D$name="
    $line = Get-Content -LiteralPath $launcherConfig | Where-Object { $_.Contains($prefix) } | Select-Object -First 1
    if ($line) { ($line -split [regex]::Escape($prefix), 2)[1].Trim() } else { "" }
}
$analyticsEndpoint = Get-LauncherProperty "bananashot.analytics.endpoint"
$analyticsPrivacyUrl = Get-LauncherProperty "bananashot.analytics.privacyUrl"
$analyticsNotice = Get-LauncherProperty "bananashot.analytics.noticeVersion"
$analyticsValues = @($analyticsEndpoint, $analyticsPrivacyUrl, $analyticsNotice) | Where-Object { $_ }
if ($analyticsValues.Count -eq 0) {
    if (-not $AllowNoAnalytics) {
        throw "The app image has no analytics properties. Set the GitHub variables ANALYTICS_ENDPOINT, ANALYTICS_PRIVACY_URL, and ANALYTICS_NOTICE_VERSION, or give the -Analytics* parameters to Build-AppImage.ps1."
    }
} else {
    if ($analyticsEndpoint -notmatch '^https://[^/@?#\s]+/v1/session$') {
        throw "The analytics endpoint '$analyticsEndpoint' is not an https URL with the path /v1/session."
    }
    if ($analyticsPrivacyUrl -notmatch '^https://[^/@?#\s]+(/[^?#\s]*)?$') {
        throw "The analytics privacy URL '$analyticsPrivacyUrl' is not an https URL with no query."
    }
    if ($analyticsNotice -ne $expectedNoticeVersion) {
        throw "The analytics notice version '$analyticsNotice' is not $expectedNoticeVersion, the notice version of the app."
    }
}

# A191: the Rough level. The model files, the ONNX Runtime DLLs, and a C++ runtime that ONNX Runtime can use: ONNX
# Runtime 1.32 stops the JVM in msvcp140.dll when the runtime loaded an older msvcp140.dll than 14.40 (JDK 22 has
# 14.36). The JVM loads the msvcp140.dll of runtime\bin first.
$nativesHome = Join-Path $AppHome "natives\windows-x64"
# The model files are each file of roughModels in native-dependencies.json (the Rough level and the serve step).
$modelsManifest = Get-Content -LiteralPath (Join-Path $repoRoot "distribution\windows\native-dependencies.json") -Raw | ConvertFrom-Json
$modelFiles = @($modelsManifest.roughModels.files | ForEach-Object { "models\$($_.name)" })
if ($modelFiles.Count -eq 0) { throw "The manifest has no roughModels files." }
foreach ($file in $modelFiles + @("onnxruntime\onnxruntime.dll", "onnxruntime\onnxruntime4j_jni.dll",
        "onnxruntime\onnxruntime_providers_shared.dll")) {
    if (-not (Test-Path -LiteralPath (Join-Path $nativesHome $file))) {
        throw "The app image has no natives\windows-x64\$file (the Rough level)."
    }
}
# B-85: the WebGPU plugin (the GPU of the detection). The 2 DLLs must be the pinned files, with the 2 license files.
# The preview D3D12 folder of the wheel must not be there. The plugin needs ONNX Runtime minimumOnnxRuntime or later.
$webGpu = $modelsManifest.onnxruntimeWebGpu
if (-not $webGpu) { throw "The manifest has no onnxruntimeWebGpu entry." }
$webGpuHome = Join-Path $nativesHome "onnxruntime-webgpu"
foreach ($file in @("LICENSE", "ThirdPartyNotices.txt")) {
    if (-not (Test-Path -LiteralPath (Join-Path $webGpuHome $file))) {
        throw "The app image has no natives\windows-x64\onnxruntime-webgpu\$file."
    }
}
$webGpuFiles = @($webGpu.fileSha256.PSObject.Properties)
if ($webGpuFiles.Count -ne 2) { throw "onnxruntimeWebGpu.fileSha256 must pin the 2 DLLs of the plugin." }
foreach ($file in $webGpuFiles) {
    $path = Join-Path $webGpuHome $file.Name
    if (-not (Test-Path -LiteralPath $path)) { throw "The app image has no natives\windows-x64\onnxruntime-webgpu\$($file.Name)." }
    $actual = (Get-FileHash -Algorithm SHA256 -LiteralPath $path).Hash.ToLowerInvariant()
    if ($actual -ne $file.Value.ToLowerInvariant()) {
        throw "natives\windows-x64\onnxruntime-webgpu\$($file.Name) is not the pinned file (SHA-256 $actual)."
    }
}
if (Test-Path -LiteralPath (Join-Path $webGpuHome "D3D12")) {
    throw "The app image must not have the preview D3D12 folder of the WebGPU plugin."
}
$ortInfo = (Get-Item -LiteralPath (Join-Path $nativesHome "onnxruntime\onnxruntime.dll")).VersionInfo
$ortVersion = [version]::new($ortInfo.FileMajorPart, $ortInfo.FileMinorPart, $ortInfo.FileBuildPart)
if ($ortVersion -lt [version]$webGpu.minimumOnnxRuntime) {
    throw "ONNX Runtime $ortVersion is older than $($webGpu.minimumOnnxRuntime), the version that the WebGPU plugin needs."
}

# The DLLs that the detection loads must find each DLL that they import, in the image or in Windows itself. A DLL of
# the Microsoft C++ runtime in System32 does not count: only a program that installed that runtime put it there (the
# 2.0.0 image had no msvcp140_1.dll, and ONNX Runtime did not load on a PC without that runtime). The check reads the
# import table and the delay-load import table of each DLL. A needed DLL counts as found:
# - in the folder of the DLL, or in runtime\bin (the launcher searches it before System32);
# - as an API set (api-ms-*, ext-ms-*), or as a file of System32 with the signature of Windows (the signer
#   "CN=Microsoft Windows"). The product name is not used: Windows translates it. The C++ runtime files in System32
#   have another signer ("Microsoft Windows Software Compatibility Publisher"), and their names never count.
function Get-PeImports([string]$Path) {
    $bytes = [IO.File]::ReadAllBytes($Path)
    $pe = [BitConverter]::ToInt32($bytes, 0x3C)
    if ([BitConverter]::ToUInt32($bytes, $pe) -ne 0x4550) { throw "$Path is not a PE file." }
    $sections = [BitConverter]::ToUInt16($bytes, $pe + 6)
    $optional = $pe + 24
    if ([BitConverter]::ToUInt16($bytes, $optional) -ne 0x20B) { throw "$Path is not a 64-bit PE file." }
    $directories = $optional + 112
    $table = $optional + [BitConverter]::ToUInt16($bytes, $pe + 20)
    function Get-Offset([uint32]$Rva) {
        for ($i = 0; $i -lt $sections; $i++) {
            $s = $table + 40 * $i
            $va = [BitConverter]::ToUInt32($bytes, $s + 12)
            $size = [Math]::Max([BitConverter]::ToUInt32($bytes, $s + 8), [BitConverter]::ToUInt32($bytes, $s + 16))
            if ($Rva -ge $va -and $Rva -lt $va + $size) { return $Rva - $va + [BitConverter]::ToUInt32($bytes, $s + 20) }
        }
        throw "$Path has an import address outside its sections."
    }
    function Get-Text([uint32]$Rva) {
        $start = Get-Offset $Rva
        $end = $start
        while ($bytes[$end] -ne 0) { $end++ }
        return [Text.Encoding]::ASCII.GetString($bytes, $start, $end - $start)
    }
    $names = [Collections.Generic.List[string]]::new()
    # directory 1: the import table (20 bytes for each DLL, the name at +12); directory 13: the delay-load table
    # (32 bytes for each DLL, the name at +4)
    foreach ($entry in @(@(1, 20, 12), @(13, 32, 4))) {
        $rva = [BitConverter]::ToUInt32($bytes, $directories + 8 * $entry[0])
        if ($rva -eq 0) { continue }
        $at = Get-Offset $rva
        while ($true) {
            $nameRva = [BitConverter]::ToUInt32($bytes, $at + $entry[2])
            if ($nameRva -eq 0) { break }
            $names.Add((Get-Text $nameRva))
            $at += $entry[1]
        }
    }
    return $names
}
$system32 = [Environment]::GetFolderPath("System")
$windowsParts = @{}
function Test-WindowsPart([string]$Name) {
    if ($Name -match '^(api|ext)-ms-') { return $true }
    if ($Name -match '^(msvcp|vcruntime|concrt|vccorlib|vcomp|mfc)\d') { return $false }
    if (-not $windowsParts.ContainsKey($Name)) {
        $file = Join-Path $system32 $Name
        $signature = if (Test-Path -LiteralPath $file) { Get-AuthenticodeSignature -LiteralPath $file } else { $null }
        $windowsParts[$Name] = $null -ne $signature -and $signature.Status -eq "Valid" -and
            $signature.SignerCertificate.Subject -match '^CN=Microsoft Windows,'
    }
    return $windowsParts[$Name]
}
$runtimeBin = Join-Path $AppHome "runtime\bin"
$detectionDlls = @(Get-ChildItem -LiteralPath $nativesHome -Directory | Where-Object { $_.Name -like "onnxruntime*" } |
    ForEach-Object { Get-ChildItem -LiteralPath $_.FullName -Filter "*.dll" -File })
$detectionDlls += @(Get-ChildItem -LiteralPath $runtimeBin -File | Where-Object { $_.Name -match '^(msvcp140|vcruntime140).*\.dll$' })
$missing = [Collections.Generic.List[string]]::new()
foreach ($dll in $detectionDlls) {
    foreach ($name in Get-PeImports $dll.FullName) {
        $found = (Test-Path -LiteralPath (Join-Path $dll.DirectoryName $name)) -or
            (Test-Path -LiteralPath (Join-Path $runtimeBin $name)) -or (Test-WindowsPart $name)
        if (-not $found) { $missing.Add("$($dll.Name) needs $name") }
    }
}
if ($missing.Count -gt 0) {
    throw "DLLs of the detection need files that are not in the image and not a part of Windows:`n  $($missing -join "`n  ")"
}
Write-Host "Imports: $($detectionDlls.Count) DLLs of the detection find each DLL that they need."

$msvcp = Join-Path $AppHome "runtime\bin\msvcp140.dll"
if (Test-Path -LiteralPath $msvcp) {
    # The numeric parts: the FileVersion text of a DLL can have more words after the number.
    $msvcpInfo = (Get-Item -LiteralPath $msvcp).VersionInfo
    $msvcpVersion = [version]::new($msvcpInfo.FileMajorPart, $msvcpInfo.FileMinorPart, $msvcpInfo.FileBuildPart, $msvcpInfo.FilePrivatePart)
    if ($msvcpVersion -lt [version]"14.40") {
        throw "The bundled runtime has msvcp140.dll $msvcpVersion. ONNX Runtime needs 14.40 or later: use a newer JDK build."
    }
}

Write-Host "Build date: $($values["buildDate"]) UTC"
Write-Host "Expiry date: $($values["expiryDate"])"
Write-Host "Version: $($values["version"])"
Write-Host "Runtime: JDK $javaFeature, modules present: $($requiredModules -join ', ')"
Write-Host "Feedback endpoint: $(if ($feedbackEndpoint) { $feedbackEndpoint } else { 'none (local build)' })"
Write-Host "Analytics: $(if ($analyticsEndpoint) { "$analyticsEndpoint, notice $analyticsNotice at $analyticsPrivacyUrl" } else { 'none (local build)' })"
Write-Host "The application image is valid."

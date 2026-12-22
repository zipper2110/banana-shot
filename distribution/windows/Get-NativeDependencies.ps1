[CmdletBinding()]
param(
    [string]$ManifestPath,
    [string]$OutputDirectory,
    [string]$CacheDirectory
)

$ErrorActionPreference = "Stop"
if (-not $ManifestPath) { $ManifestPath = Join-Path $PSScriptRoot "native-dependencies.json" }
if (-not $OutputDirectory) { $OutputDirectory = Join-Path $PSScriptRoot "..\..\target\native\windows-x64" }
if (-not $CacheDirectory) { $CacheDirectory = Join-Path $PSScriptRoot "..\..\target\downloads" }

function Assert-UnderDirectory {
    param([string]$Path, [string]$Parent)
    $resolvedPath = [IO.Path]::GetFullPath($Path)
    $resolvedParent = [IO.Path]::GetFullPath($Parent).TrimEnd('\') + '\'
    if (-not $resolvedPath.StartsWith($resolvedParent, [StringComparison]::OrdinalIgnoreCase)) {
        throw "Refusing filesystem operation outside $resolvedParent`: $resolvedPath"
    }
}

function Get-VerifiedArchive {
    param($Dependency, [string]$Destination)

    if (-not (Test-Path -LiteralPath $Destination)) {
        Write-Host "Downloading $($Dependency.archiveName)"
        Invoke-WebRequest -Uri $Dependency.url -OutFile $Destination
    }

    $actual = (Get-FileHash -Algorithm SHA256 -LiteralPath $Destination).Hash.ToLowerInvariant()
    if ($actual -ne $Dependency.sha256.ToLowerInvariant()) {
        throw "SHA-256 mismatch for $Destination. Expected $($Dependency.sha256), got $actual."
    }
}

function Expand-Dependency {
    param(
        $Dependency,
        [string]$Name,
        [string]$Destination
    )

    $archive = Join-Path $CacheDirectory $Dependency.archiveName
    Get-VerifiedArchive -Dependency $Dependency -Destination $archive

    $extractRoot = Join-Path $CacheDirectory ("extract-" + $Name)
    Assert-UnderDirectory -Path $extractRoot -Parent $CacheDirectory
    if (Test-Path -LiteralPath $extractRoot) {
        Remove-Item -LiteralPath $extractRoot -Recurse -Force
    }
    New-Item -ItemType Directory -Path $extractRoot | Out-Null
    if ($Dependency.archiveName.EndsWith(".7z", [StringComparison]::OrdinalIgnoreCase)) {
        & (Get-SevenZip) x -y "-o$extractRoot" $archive | Out-Null
        if ($LASTEXITCODE -ne 0) { throw "7-Zip failed to extract $archive (exit code $LASTEXITCODE)." }
    } elseif ($Dependency.archiveName.EndsWith(".tar.gz", [StringComparison]::OrdinalIgnoreCase)) {
        & tar.exe -xzf $archive -C $extractRoot
        if ($LASTEXITCODE -ne 0) { throw "tar failed to extract $archive (exit code $LASTEXITCODE)." }
    } elseif ($Dependency.archiveName.EndsWith(".whl", [StringComparison]::OrdinalIgnoreCase)) {
        # A Python wheel is a ZIP file. Expand-Archive accepts only the .zip extension.
        Add-Type -AssemblyName System.IO.Compression.FileSystem
        [IO.Compression.ZipFile]::ExtractToDirectory($archive, $extractRoot)
    } else {
        Expand-Archive -LiteralPath $archive -DestinationPath $extractRoot
    }

    $source = Join-Path $extractRoot $Dependency.extractedDirectory
    if (-not (Test-Path -LiteralPath $source -PathType Container)) {
        throw "Expected extracted directory is missing: $source"
    }
    New-Item -ItemType Directory -Path $Destination -Force | Out-Null
    if ($Dependency.flattenDirectories -or $Dependency.directories -or $Dependency.files) {
        # The contents of a flattened directory go directly into the destination.
        foreach ($directory in $Dependency.flattenDirectories) {
            $sourceDirectory = Join-Path $source $directory
            if (-not (Test-Path -LiteralPath $sourceDirectory -PathType Container)) {
                throw "Expected directory is missing from $($Dependency.archiveName): $directory"
            }
            Copy-Item -Path (Join-Path $sourceDirectory "*") -Destination $Destination -Recurse -Force
        }
        foreach ($directory in $Dependency.directories) {
            $sourceDirectory = Join-Path $source $directory
            if (-not (Test-Path -LiteralPath $sourceDirectory -PathType Container)) {
                throw "Expected directory is missing from $($Dependency.archiveName): $directory"
            }
            $targetDirectory = Join-Path $Destination $directory
            New-Item -ItemType Directory -Path $targetDirectory -Force | Out-Null
            Copy-Item -Path (Join-Path $sourceDirectory "*") -Destination $targetDirectory -Recurse -Force
        }
        foreach ($file in $Dependency.files) {
            Copy-Item -LiteralPath (Join-Path $source $file) -Destination $Destination -Force
        }
    } else {
        Copy-Item -Path (Join-Path $source "*") -Destination $Destination -Recurse -Force
    }
}

function Get-SevenZip {
    $command = Get-Command "7z.exe" -ErrorAction SilentlyContinue
    if ($command) { return $command.Source }
    foreach ($candidate in @("$env:ProgramFiles\7-Zip\7z.exe", "${env:ProgramFiles(x86)}\7-Zip\7z.exe")) {
        if (Test-Path -LiteralPath $candidate) { return $candidate }
    }
    throw "7-Zip (7z.exe) is required to extract .7z archives. Install 7-Zip or add 7z.exe to PATH."
}

$manifest = Get-Content -LiteralPath $ManifestPath -Raw | ConvertFrom-Json
$targetRoot = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot "..\..\target"))
$OutputDirectory = [IO.Path]::GetFullPath($OutputDirectory)
$CacheDirectory = [IO.Path]::GetFullPath($CacheDirectory)
Assert-UnderDirectory -Path $OutputDirectory -Parent $targetRoot
Assert-UnderDirectory -Path $CacheDirectory -Parent $targetRoot

New-Item -ItemType Directory -Path $CacheDirectory -Force | Out-Null
if (Test-Path -LiteralPath $OutputDirectory) {
    Remove-Item -LiteralPath $OutputDirectory -Recurse -Force
}
New-Item -ItemType Directory -Path $OutputDirectory | Out-Null

Expand-Dependency -Dependency $manifest.ffmpeg -Name "ffmpeg" -Destination (Join-Path $OutputDirectory "ffmpeg")
Expand-Dependency -Dependency $manifest.mpv -Name "mpv" -Destination (Join-Path $OutputDirectory "mpv")

# B-85: the WebGPU plugin of ONNX Runtime. Only the files of the manifest go to natives/windows-x64/onnxruntime-webgpu
# (not the preview D3D12 folder of the wheel). The SHA-256 of each extracted DLL must agree with fileSha256.
# WebGpuDevice reads the plugin there; without it, the detection uses the CPU.
$webGpu = $manifest.onnxruntimeWebGpu
$webGpuDirectory = Join-Path $OutputDirectory "onnxruntime-webgpu"
Expand-Dependency -Dependency $webGpu -Name "onnxruntime-webgpu" -Destination $webGpuDirectory
foreach ($file in $webGpu.fileSha256.PSObject.Properties) {
    $path = Join-Path $webGpuDirectory $file.Name
    if (-not (Test-Path -LiteralPath $path)) { throw "The WebGPU plugin file $($file.Name) is missing in $webGpuDirectory." }
    $actual = (Get-FileHash -Algorithm SHA256 -LiteralPath $path).Hash.ToLowerInvariant()
    if ($actual -ne $file.Value.ToLowerInvariant()) {
        throw "SHA-256 mismatch for $path. Expected $($file.Value), got $actual."
    }
}

# A191: the model files of the Rough level. They are plain files in the models release (no archive): the same
# download and SHA-256 check, then a copy to natives/windows-x64/models. The app reads them there
# (OnnxRoughRunner.defaultModelDir).
$modelsDirectory = Join-Path $OutputDirectory "models"
New-Item -ItemType Directory -Path $modelsDirectory -Force | Out-Null
foreach ($model in $manifest.roughModels.files) {
    $cached = Join-Path $CacheDirectory $model.name
    Get-VerifiedArchive -Dependency ([pscustomobject]@{ archiveName = $model.name; url = $model.url; sha256 = $model.sha256 }) -Destination $cached
    Copy-Item -LiteralPath $cached -Destination (Join-Path $modelsDirectory $model.name) -Force
}

$required = @(
    (Join-Path $OutputDirectory "mpv\libmpv-2.dll"),
    (Join-Path $OutputDirectory "ffmpeg\bin\ffmpeg.exe"),
    (Join-Path $OutputDirectory "ffmpeg\bin\ffprobe.exe"),
    (Join-Path $OutputDirectory "onnxruntime-webgpu\onnxruntime_providers_webgpu.dll"),
    (Join-Path $OutputDirectory "onnxruntime-webgpu\dxcompiler.dll"),
    (Join-Path $OutputDirectory "onnxruntime-webgpu\LICENSE"),
    (Join-Path $OutputDirectory "onnxruntime-webgpu\ThirdPartyNotices.txt")
)
foreach ($model in $manifest.roughModels.files) {
    $required += (Join-Path $OutputDirectory "models\$($model.name)")
}
foreach ($path in $required) {
    if (-not (Test-Path -LiteralPath $path)) {
        throw "Native dependency assembly is incomplete: $path"
    }
}

Copy-Item -LiteralPath $ManifestPath -Destination (Join-Path $OutputDirectory "native-dependencies.json")
Write-Host "Native dependencies assembled in $OutputDirectory"

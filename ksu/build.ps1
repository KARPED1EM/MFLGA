param(
    [Parameter(Mandatory = $true)]
    [string]$OutputPath,
    [string]$Version = '0.1.0',
    [ValidateSet('debug', 'release')]
    [string]$BuildType = 'release',
    [string]$GitHash = ''
)

$ErrorActionPreference = 'Stop'
$moduleRoot = Join-Path $PSScriptRoot 'module'
$output = [IO.Path]::GetFullPath($OutputPath)
$parent = Split-Path -Parent $output
$stage = Join-Path $parent ('.mflga-ksu-stage-' + [guid]::NewGuid().ToString('N'))

if ($BuildType -eq 'debug' -and [string]::IsNullOrWhiteSpace($GitHash)) {
    throw 'GitHash is required for a debug KSU package.'
}

$packageVersion = if ($BuildType -eq 'debug') { "$Version-$GitHash" } else { $Version }

function New-KernelSuZip {
    param(
        [Parameter(Mandatory = $true)]
        [string]$SourceDirectory,
        [Parameter(Mandatory = $true)]
        [string]$Destination
    )

    Add-Type -AssemblyName System.IO.Compression
    Add-Type -AssemblyName System.IO.Compression.FileSystem
    $archive = [IO.Compression.ZipFile]::Open($Destination, [IO.Compression.ZipArchiveMode]::Create)
    try {
        Get-ChildItem -LiteralPath $SourceDirectory -Recurse -File |
            Sort-Object FullName |
            ForEach-Object {
                $relativePath = [IO.Path]::GetRelativePath($SourceDirectory, $_.FullName).Replace('\', '/')
                $entry = $archive.CreateEntry($relativePath, [IO.Compression.CompressionLevel]::Optimal)
                $unixMode = if ($_.Extension -eq '.sh') { 33261 } else { 33188 }
                $entry.ExternalAttributes = $unixMode -shl 16
                $input = [IO.File]::OpenRead($_.FullName)
                $outputStream = $entry.Open()
                try {
                    $input.CopyTo($outputStream)
                } finally {
                    $outputStream.Dispose()
                    $input.Dispose()
                }
            }
    } finally {
        $archive.Dispose()
    }
}

function Test-KernelSuZip {
    param(
        [Parameter(Mandatory = $true)]
        [string]$ArchivePath
    )

    $archive = [IO.Compression.ZipFile]::OpenRead($ArchivePath)
    try {
        $archive.Entries |
            Where-Object { $_.FullName.EndsWith('.sh', [StringComparison]::Ordinal) } |
            ForEach-Object {
                $rawAttributes = [BitConverter]::ToUInt32([BitConverter]::GetBytes($_.ExternalAttributes), 0)
                $unixMode = ($rawAttributes -shr 16) -band 0xFFFF
                if (($unixMode -band 0x1FF) -ne 0x1ED) {
                    throw "KSU shell entry is not executable: $($_.FullName)"
                }
            }
    } finally {
        $archive.Dispose()
    }
}

New-Item -ItemType Directory -Path $stage -Force | Out-Null
try {
    Copy-Item -Path (Join-Path $moduleRoot '*') -Destination $stage -Recurse -Force
    if (-not (Test-Path -LiteralPath (Join-Path $stage 'module.prop'))) {
        throw 'module.prop is missing from the KSU module root.'
    }
    $moduleProp = Join-Path $stage 'module.prop'
    $modulePropText = [IO.File]::ReadAllText($moduleProp)
    $modulePropText = [regex]::Replace($modulePropText, '(?m)^version=.*$', "version=$packageVersion")
    [IO.File]::WriteAllText($moduleProp, $modulePropText, [Text.UTF8Encoding]::new($false))
    Get-ChildItem -LiteralPath $stage -Recurse -File | ForEach-Object {
        if ($_.Extension -in '.sh', '.prop') {
            $bytes = [IO.File]::ReadAllBytes($_.FullName)
            if ($bytes -contains 13) {
                throw "CRLF is not allowed in KSU module file: $($_.FullName)"
            }
        }
    }
    if (Test-Path -LiteralPath $output) {
        Remove-Item -LiteralPath $output -Force
    }
    New-KernelSuZip -SourceDirectory $stage -Destination $output
    Test-KernelSuZip -ArchivePath $output
    Write-Output "Created $output"
} finally {
    Remove-Item -LiteralPath $stage -Recurse -Force -ErrorAction SilentlyContinue
}

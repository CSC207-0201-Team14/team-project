#!/usr/bin/env pwsh
<#
.SYNOPSIS
Imports the shared Store demo system configuration into Sentinel's data directory.

.DESCRIPTION
Copies all JSON files from demo-system/sentinel/systems/ into systems/ inside
the Sentinel data directory (default: ~/.sentinel). Existing files with the same
name are overwritten; other system configurations and history are preserved.
Close Sentinel before running this script.
#>
[CmdletBinding(SupportsShouldProcess)]
param(
    [string]$DataDir = (Join-Path $HOME '.sentinel')
)

$ErrorActionPreference = 'Stop'

$sourceDir = Join-Path $PSScriptRoot 'sentinel\systems'
if (-not (Test-Path -LiteralPath $sourceDir -PathType Container)) {
    throw "Demo system configuration directory not found: $sourceDir"
}

$files = @(Get-ChildItem -LiteralPath $sourceDir -Filter '*.json' -File)
if ($files.Count -eq 0) {
    throw "No JSON configuration files found in: $sourceDir"
}

$systemsDir = Join-Path $DataDir 'systems'
if (-not (Test-Path -LiteralPath $systemsDir -PathType Container)) {
    if ($PSCmdlet.ShouldProcess($systemsDir, 'Create directory')) {
        New-Item -ItemType Directory -Path $systemsDir -Force | Out-Null
    }
}

$importedCount = 0
foreach ($file in $files) {
    $destination = Join-Path $systemsDir $file.Name
    if ($PSCmdlet.ShouldProcess($destination, "Copy from $($file.FullName)")) {
        Copy-Item -LiteralPath $file.FullName -Destination $destination -Force
        Write-Host "Imported: $($file.Name)"
        $importedCount++
    }
}

Write-Host "Done. Imported $importedCount system configuration(s) into: $systemsDir"

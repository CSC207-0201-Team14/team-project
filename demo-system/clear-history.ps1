#!/usr/bin/env pwsh
<#
.SYNOPSIS
Clears Sentinel historical data (observations, incidents, and recovery records)
while preserving saved system configurations.

.DESCRIPTION
Removes all files under observations/, incidents/, and recovery/ inside the
Sentinel data directory (default: ~/.sentinel). The systems/ directory is never
modified. Close Sentinel before running this script.
#>
[CmdletBinding(SupportsShouldProcess)]
param(
    [string]$DataDir = (Join-Path $HOME '.sentinel')
)

$ErrorActionPreference = 'Stop'

$targets = @('observations', 'incidents', 'recovery')
$removedCount = 0

foreach ($name in $targets) {
    $dir = Join-Path $DataDir $name
    if (-not (Test-Path -LiteralPath $dir -PathType Container)) {
        Write-Host "Skip (not found): $dir"
        continue
    }

    $items = @(Get-ChildItem -LiteralPath $dir -Force)
    if ($items.Count -eq 0) {
        Write-Host "Already empty: $dir"
        continue
    }

    $removedInDir = 0
    foreach ($item in $items) {
        if ($PSCmdlet.ShouldProcess($item.FullName, 'Remove')) {
            Remove-Item -LiteralPath $item.FullName -Recurse -Force
            $removedInDir++
            $removedCount++
        }
    }

    if ($removedInDir -gt 0) {
        Write-Host "Cleared ($removedInDir item(s)): $dir"
    }
}

$systemsDir = Join-Path $DataDir 'systems'
Write-Host "Done. Removed $removedCount item(s). System configurations preserved at: $systemsDir"

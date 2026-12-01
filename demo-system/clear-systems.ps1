#!/usr/bin/env pwsh
<#
.SYNOPSIS
Clears all saved Sentinel system configurations while preserving historical data.

.DESCRIPTION
Removes all files under systems/ inside the Sentinel data directory
(default: ~/.sentinel). The observations/, incidents/, and recovery/
directories are not modified. Close Sentinel before running this script.
#>
[CmdletBinding(SupportsShouldProcess)]
param(
    [string]$DataDir = (Join-Path $HOME '.sentinel')
)

$ErrorActionPreference = 'Stop'

$systemsDir = Join-Path $DataDir 'systems'
if (-not (Test-Path -LiteralPath $systemsDir -PathType Container)) {
    Write-Host "Skip (not found): $systemsDir"
    return
}

$items = @(Get-ChildItem -LiteralPath $systemsDir -Force)
if ($items.Count -eq 0) {
    Write-Host "Already empty: $systemsDir"
    return
}

$removedCount = 0
foreach ($item in $items) {
    if ($PSCmdlet.ShouldProcess($item.FullName, 'Remove')) {
        Remove-Item -LiteralPath $item.FullName -Recurse -Force
        $removedCount++
    }
}

Write-Host "Done. Removed $removedCount item(s) from: $systemsDir"

param([switch]$SkipBuild)

# Run from any folder. Only target/ receives downloaded tools, execution data and reports.
$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path -Parent $PSScriptRoot
Push-Location $projectRoot
try {
    if (-not $SkipBuild) {
        & mvn test-compile dependency:copy-dependencies
        if ($LASTEXITCODE -ne 0) { throw 'Compilation or dependency copying failed' }
    }

    $toolsDirectory = Join-Path $projectRoot 'target/coverage-tools'
    $reportDirectory = Join-Path $projectRoot 'target/coverage/uc2'
    New-Item -ItemType Directory -Force $toolsDirectory, $reportDirectory | Out-Null
    $version = '0.8.13'
    $agent = Join-Path $toolsDirectory 'jacocoagent.jar'
    $cli = Join-Path $toolsDirectory 'jacococli.jar'
    if (-not (Test-Path -LiteralPath $agent)) {
        Invoke-WebRequest -UseBasicParsing -Uri "https://repo.maven.apache.org/maven2/org/jacoco/org.jacoco.agent/$version/org.jacoco.agent-$version-runtime.jar" -OutFile $agent
    }
    if (-not (Test-Path -LiteralPath $cli)) {
        Invoke-WebRequest -UseBasicParsing -Uri "https://repo.maven.apache.org/maven2/org/jacoco/org.jacoco.cli/$version/org.jacoco.cli-$version-nodeps.jar" -OutFile $cli
    }

    $dataFile = Join-Path $reportDirectory 'checks.exec'
    if (Test-Path -LiteralPath $dataFile) { Remove-Item -LiteralPath $dataFile }
    $checks = @(
        'use_case.monitor_service_health.HealthStateEvaluatorChecks',
        'use_case.monitor_service_health.MonitoringInteractorChecks',
        'use_case.monitor_service_health.MonitoringSessionChecks',
        'use_case.monitor_service_health.FailureDeliveryChecks',
        'use_case.monitor_service_health.IncrementalMonitoringChecks',
        'use_case.monitor_service_health.MonitoringValueChecks',
        'interface_adapter.monitor_service_health.MonitoringErrorRoutingChecks',
        'interface_adapter.monitor_service_health.MonitoringStartPresentationChecks',
        'interface_adapter.monitor_service_health.MonitoringUiChecks'
    )
    foreach ($check in $checks) {
        & java "-javaagent:${agent}=destfile=$dataFile,append=true,includes=use_case.monitor_service_health.*:entity.FailureEvent" `
            '-Djava.awt.headless=true' -cp 'target/classes;target/test-classes;target/dependency/*' $check
        if ($LASTEXITCODE -ne 0) { throw "$check failed" }
    }

    $xmlFile = Join-Path $reportDirectory 'report.xml'
    & java -jar $cli report $dataFile --classfiles 'target/classes/use_case/monitor_service_health' `
        --classfiles 'target/classes/entity/FailureEvent.class' `
        --sourcefiles 'src/main/java' --html (Join-Path $reportDirectory 'html') --xml $xmlFile
    if ($LASTEXITCODE -ne 0) { throw 'Coverage report generation failed' }
    [xml]$report = Get-Content -LiteralPath $xmlFile -Raw
    $uc2 = $report.report.package | Where-Object { $_.name -eq 'use_case/monitor_service_health' }
    $counter = $uc2.counter | Where-Object { $_.type -eq 'LINE' }
    $covered = [int]$counter.covered
    $total = $covered + [int]$counter.missed
    $percent = [math]::Round(100.0 * $covered / $total, 2)
    Write-Output "UC2 use-case line coverage: $covered/$total ($percent%)."
    $eventPackage = $report.report.package | Where-Object { $_.name -eq 'entity' }
    $eventCounter = $eventPackage.counter | Where-Object { $_.type -eq 'LINE' }
    $eventCovered = [int]$eventCounter.covered
    $eventTotal = $eventCovered + [int]$eventCounter.missed
    Write-Output "FailureEvent line coverage: $eventCovered/$eventTotal."
    Write-Output "HTML report: $(Join-Path $reportDirectory 'html/index.html')"
    Write-Output 'This reports raw coverage without exclusions or a 100% pass claim; inspect every remaining missed line.'
} finally {
    Pop-Location
}

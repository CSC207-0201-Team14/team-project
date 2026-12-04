# Optional observation history benchmark

`ObservationHistoryBenchmark` measures real JSON storage at simulated three-minute and one-hour history
sizes (270 and 5,400 initial observations across three services). It is an optional measurement tool,
separate from the executable regression checks under `src/test/java`. Normal Maven test compilation and
regression runs do not compile or execute it.

Run these commands from the repository root in PowerShell, with JDK 11 or later available:

```powershell
mvn compile dependency:copy-dependencies
New-Item -ItemType Directory -Force target/benchmark-classes | Out-Null
javac --release 11 -encoding UTF-8 -cp "target/classes;target/dependency/*" -d target/benchmark-classes benchmarks/src/main/java/data_access/persistence/ObservationHistoryBenchmark.java
java -cp "target/classes;target/benchmark-classes;target/dependency/*" data_access.persistence.ObservationHistoryBenchmark
```

Stop if compilation fails. The benchmark requires no running HTTP server or Docker daemon. It creates
thousands of temporary observation files under an isolated directory in `target`, and removes that
directory in a `finally` block. It does not modify normal Sentinel data.

Output reports first index loading separately from median/p95 timings for warmed inclusive 60-second
queries and incremental UC2 checks, including JSON saves. Initial service replay and JVM warm-up are
excluded from steady check measurements. The second dataset can be faster because of JIT compilation
and filesystem caching. Timings are informational; no wall-clock pass/fail threshold is asserted.

Small correctness checks inside the workload ensure that the timed queries return the expected records
and that old evidence remains readable after reopening. Deterministic behaviour is tested separately by
`ObservationHistoryIndexChecks`, `IncrementalMonitoringChecks`, and the existing storage/monitoring checks.

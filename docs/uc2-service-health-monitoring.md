# UC2: Monitor Service Health — Architecture

This document explains the complete structure of Use Case 2, from health-state evaluation to HTTP,
Docker, persistence and the monitoring UI. The user story is in the [README](../README.md#use-case-2).
Its structure follows the [UC4 architecture document](uc4-recover-service.md), with UC2-specific rules
and diagrams reflecting the current implementation.

## Scope

UC2 lets a developer monitor saved services and inspect the evidence behind their health status:

1. Select a configured system and service supplied by UC1.
2. Run a single check or start periodic checks using that service's target, interval and timeout.
3. Save each observation before presenting it or evaluating its history.
4. Apply consecutive-failure and consecutive-recovery thresholds to derive service health.
5. Deliver threshold-crossing failure events to UC3, retaining unconfirmed events for retry.
6. Show observations and evaluated health, and allow the developer to stop monitoring.

The Monitor tab can start one selected service or start all saved services in the selected system.
Multiple service sessions can coexist. **Stop all** stops active sessions across every system.
Monitoring does not automatically restart when the application opens. UC1 remains the source of saved
configuration. UC3 owns incident investigation and correlation; UC4 owns recovery operations and
resolution verification. UC2 provides observations to those use cases without executing recovery.

## Layer map

| Layer | Types | Responsibility |
| --- | --- | --- |
| Entities (`entity`) | `Service`, `MonitoringTarget`, `MonitoringPolicy` | Immutable configured service identity, target and monitoring thresholds. |
| Entities (`entity`) | `HealthCheckResult`, `ServiceHealth`, `HealthStatus`, `FailureEvent` | Recorded observations, evaluated state and threshold-crossing evidence. |
| Use case (`use_case.monitor_service_health`) | `MonitoringInputBoundary`, `MonitoringInteractor`, `MonitoringOutputBoundary` | Coordinate one check, storage, evaluation, event delivery and presentation. |
| Use case | `HealthStateEvaluator`, `MonitoringHistory`, `HealthEvaluation` | Pure threshold evaluation, per-service incremental checkpoints and deterministic failure-event generation. |
| Use case | `MonitoringSessionInputBoundary`, `MonitoringSessionInteractor` | Manage active sessions, prevent duplicate starts and cancel future checks. |
| Use-case ports | `HealthChecker`, `ObservationStore`, `ObservationLookup`, `FailureEventListener`, `MonitoringScheduler`, `MonitoringTask` | Define checking, storage, evidence lookup, delivery and scheduling capabilities. |
| Interface adapters | `MonitoringController`, `MonitoringPresenter`, `MonitoringViewModel` | Translate UI actions, dispatch checks off the EDT and maintain per-service display state on the EDT. |
| Checking adapters (`data_access`) | `TargetHealthChecker`, `HttpHealthChecker`, `DockerHealthChecker` | Select the configured checking method and translate observations into UC2 outcomes. |
| Docker transport (`data_access.docker`) | `DockerInspector`, `DockerInspection`, `DockerEngineInspector` | Read and decode the stable subset of an Engine inspect response. The inspector seam permits fake-based tests. |
| Persistence (`data_access.persistence`) | `JsonObservationStore`, shared `JsonCodec` | Store immutable JSON observations and implement history/scoped lookup. `InMemoryObservationStore` remains an alternative implementation. |
| Infrastructure and view | `ExecutorMonitoringScheduler`, `MonitoringView` | Fixed-delay scheduling and the Swing Monitor panel. |
| Composition root (`app`) | `Sentinel`, its `MonitoringApplication` and `MonitoringExecution` helpers | Construct concrete adapters, share the clock/store and coordinate shutdown. |
| UC3 adapters used | `IncidentFailureConnector`, `ObservationLookupReader` | Translate UC2 events and stored evidence into UC3 contracts. |

The inner layers import no Swing, Docker SDK, HTTP-client or JSON implementation. Concrete outer
components implement the inner ports and are selected in `Sentinel`.

## Class diagrams

### Single checks, evaluation and evidence

```mermaid
classDiagram
    direction LR
    class MonitoringInputBoundary {
        <<interface>>
        +checkOnce(Service)
    }
    class MonitoringOutputBoundary {
        <<interface>>
        +presentCheckResult(HealthCheckResult)
        +presentHealth(ServiceHealth)
        +presentError(String)
    }
    class HealthChecker {
        <<interface>>
        +check(Service) HealthCheckResult
    }
    class ObservationStore {
        <<interface>>
        +save(HealthCheckResult)
        +findByServiceId(UUID) List~HealthCheckResult~
        +findByServiceIdBetween(UUID, earliest, latest) List~HealthCheckResult~
    }
    class ObservationLookup {
        <<interface>>
        +findByIds(serviceIds, observationIds) Map
    }
    class FailureEventListener {
        <<interface>>
        +deliver(FailureEvent) boolean
    }
    class MonitoringInteractor
    class MonitoringHistory
    class HealthStateEvaluator {
        +evaluate(Service, history) HealthEvaluation
    }
    class HealthEvaluation {
        +getHealth() ServiceHealth
        +getFailureEvent() Optional~FailureEvent~
        +getFailureEvents() List~FailureEvent~
    }
    class ServiceHealth
    class FailureEvent
    class JsonObservationStore

    MonitoringInteractor ..|> MonitoringInputBoundary
    MonitoringInteractor --> HealthChecker
    MonitoringInteractor --> ObservationStore
    MonitoringInteractor --> MonitoringOutputBoundary
    MonitoringInteractor --> FailureEventListener
    MonitoringInteractor --> MonitoringHistory
    MonitoringHistory --> ObservationStore
    MonitoringHistory --> HealthStateEvaluator
    HealthStateEvaluator --> HealthEvaluation
    HealthEvaluation --> ServiceHealth
    HealthEvaluation --> FailureEvent
    JsonObservationStore ..|> ObservationStore
    JsonObservationStore ..|> ObservationLookup
```

`getFailureEvent()` describes the current unhealthy episode, if any. `getFailureEvents()` returns all
threshold crossings in the supplied history, including episodes followed by recovery. The interactor
uses the latter so that an earlier history-read failure does not permanently lose a threshold crossing.

### Sessions and outer components

```mermaid
classDiagram
    direction LR
    class MonitoringSessionInputBoundary {
        <<interface>>
        +startMonitoring(Service)
        +stopMonitoring(UUID)
        +startAll(List~Service~) MonitoringStartResult
        +stopAll()
        +isMonitoring(UUID) boolean
    }
    class MonitoringScheduler {
        <<interface>>
        +schedule(check, interval) MonitoringTask
    }
    class MonitoringTask {
        <<interface>>
        +cancel()
    }
    class MonitoringSessionInteractor
    class MonitoringInputBoundary {
        <<interface>>
    }
    class HealthChecker {
        <<interface>>
    }
    class ExecutorMonitoringScheduler
    class TargetHealthChecker
    class HttpHealthChecker
    class DockerHealthChecker
    class DockerInspector {
        <<interface>>
        +inspect(containerId, timeout) DockerInspection
    }
    class DockerEngineInspector
    class MonitoringController
    class MonitoringPresenter
    class MonitoringOutputBoundary {
        <<interface>>
    }
    class MonitoringViewModel
    class MonitoringView

    MonitoringSessionInteractor ..|> MonitoringSessionInputBoundary
    MonitoringSessionInteractor --> MonitoringInputBoundary
    MonitoringSessionInteractor --> MonitoringScheduler
    MonitoringSessionInteractor --> MonitoringTask
    MonitoringSessionInteractor --> MonitoringOutputBoundary
    ExecutorMonitoringScheduler ..|> MonitoringScheduler
    TargetHealthChecker ..|> HealthChecker
    TargetHealthChecker --> HttpHealthChecker
    TargetHealthChecker --> DockerHealthChecker
    HttpHealthChecker ..|> HealthChecker
    DockerHealthChecker ..|> HealthChecker
    DockerHealthChecker --> DockerInspector
    DockerEngineInspector ..|> DockerInspector
    MonitoringController --> MonitoringInputBoundary
    MonitoringController --> MonitoringSessionInputBoundary
    MonitoringPresenter ..|> MonitoringOutputBoundary
    MonitoringPresenter --> MonitoringViewModel
    MonitoringView --> MonitoringController
    MonitoringView --> MonitoringViewModel
```

The clock, HTTP client and application composition are omitted from the diagrams for readability.
They are outer-layer dependencies; the evaluator itself needs only a service and its recorded history.

## Execution sequences

### Check once and deliver a failure

```mermaid
sequenceDiagram
    actor Developer
    participant View as MonitoringView
    participant Controller as MonitoringController
    participant UC2 as MonitoringInteractor
    participant Checker as HealthChecker
    participant Store as ObservationStore
    participant Evaluator as HealthStateEvaluator
    participant Listener as IncidentFailureConnector
    participant UC3 as Serialized incident boundary
    participant Presenter as MonitoringPresenter

    Developer->>View: Check once
    View->>Controller: checkOnce(selected service)
    Note over Controller,UC2: SwingWorker runs the check off the EDT
    Controller->>UC2: checkOnce(service)
    opt Previously pending events
        UC2->>Listener: deliver(original event)
        Listener->>UC3: processFailure(input) when readable
        UC3-->>Listener: processing result
        Listener-->>UC2: confirmation or retry
        Note over UC2: Remove and remember only confirmed IDs
    end
    UC2->>Checker: check(service)
    Checker-->>UC2: PASS, FAIL or MONITORING_ERROR observation
    UC2->>Store: save(observation)
    alt Save fails
        UC2->>Presenter: presentError(message)
    else Save succeeds
        UC2->>Presenter: presentCheckResult(observation)
        UC2->>Store: Read full history for replay, otherwise timestamp range
        alt History read fails
            UC2->>Presenter: presentError(message)
        else History is readable
            Store-->>UC2: full history or new observations
            UC2->>Evaluator: Replay or append using MonitoringHistory
            Evaluator-->>UC2: health and threshold events from this batch
            loop Each event not pending or confirmed
                Note over UC2: Enqueue the event before attempting delivery
                UC2->>Listener: deliver(event)
                Listener->>UC3: processFailure(input) when readable
                UC3-->>Listener: processing result
                Listener-->>UC2: true or false
                Note over UC2: Keep unconfirmed events for a later check
            end
            UC2->>Presenter: presentHealth(evaluated health)
        end
    end
    Note over Presenter,View: Presenter posts updates to the EDT through the view model
```

The listener can acknowledge a removed service without calling UC3, but only when a complete
configuration listing confirms its absence. A service ID found in multiple systems is reported as a
configuration conflict and acknowledged. Configuration/history access failures retain the event for
retry. For a readable owner, UC3's `PROCESSED` and `REJECTED` are terminal; `RETRYABLE` is not.

### Start and stop monitoring

```mermaid
sequenceDiagram
    actor Developer
    participant Controller as MonitoringController
    participant Sessions as MonitoringSessionInteractor
    participant Scheduler as ExecutorMonitoringScheduler
    participant Input as Application monitoring input

    Developer->>Controller: Start selected service
    Controller->>Sessions: startMonitoring(service)
    alt Session already exists for the service ID
        Sessions-->>Controller: no additional schedule
    else New session
        Sessions->>Scheduler: schedule(check, configured interval)
        Scheduler-->>Sessions: cancellation handle
        Note over Scheduler,Input: First check immediately, fixed delay after each check finishes
        loop While active
            Scheduler->>Input: guarded checkOnce(service snapshot)
        end
    end
    Developer->>Controller: Stop selected service
    Controller->>Sessions: stopMonitoring(service ID)
    Sessions->>Sessions: mark session inactive and remove it
    Sessions->>Scheduler: cancel future executions
    Note over Scheduler,Input: An already running check is allowed to finish
```

### Start all in a selected system

**Start all** passes the selected system's saved service list to `MonitoringController`. The
`MonitoringSessionInteractor` walks that list, skipping service IDs with active tasks. Each stopped
service gets a scheduling attempt. A rejected attempt leaves that service stopped and the interactor
continues with the remaining services.

The batch result contains the services successfully started, an existing-session count, and an immutable
list of failed services with their scheduling error explanations. The interactor calls
`MonitoringOutputBoundary.presentStartResult` once for the complete batch. `MonitoringPresenter` formats
the three counts and the service-name/reason lines, then publishes them through the ViewModel's named
`START_RESULT` event using its UI executor. The view reads only that display state; it does not import or
format `MonitoringStartResult`. Failed service details wrap in a read-only text area, and a later batch
clears obsolete details. `presentStartResult` is a required output-port method, so the compiler catches
an adapter that omits batch-start handling. Check-only test fakes and the optional benchmark explicitly
implement an empty handler because those workloads do not display session summaries.

The controller returns no batch output data to the view. It records the exact snapshots that started
so configuration reconciliation continues to work. The button is available if the selected system has
at least one stopped service.
Changing or removing one of those snapshots later stops its affected session through the same
configuration reconciliation as an individually started service.

The scheduler uses one thread. Starting several services queues their initial checks back to back,
and a slow check delays the other checks on that thread. **Start all** applies to the selected system.
The **Stop all** tooltip explains that stopping applies across all systems.

## Health rules and event identity

History is copied, checked for distinct observation IDs belonging to the requested service, then sorted
by timestamp and UUID. Empty history produces `UNKNOWN`. The public evaluator can replay full history
using the service's current policy. During polling, `MonitoringHistory` retains per-service threshold
state and the latest evaluated observation. After an initial replay, it queries from that timestamp
and processes only later timestamp/UUID pairs. The accumulator keeps failure evidence up to the failure
threshold and caps the pass counter at the recovery threshold; it does not retain all observations.

Threshold changes, older timestamps or earlier/equal UUIDs at the latest timestamp trigger full replay.
A failed incremental read leaves the checkpoint unchanged, so the next read covers the missed interval.
A required rebuild invalidates the old checkpoint before reading, so a failed rebuild cannot resume
from a checkpoint that no longer represents the stored history. Checkpoints are not persisted.

| Observation | Counters | Evaluated state |
| --- | --- | --- |
| PASS | Clear failures; increment consecutive passes. | Set HEALTHY at the recovery threshold; otherwise retain the previous state. |
| FAIL | Clear passes; append to the consecutive failure evidence. | At the failure threshold, set UNHEALTHY and create an event if not already UNHEALTHY. Otherwise retain the previous state. |
| MONITORING_ERROR | Clear both streaks. | Set UNKNOWN and clear the current-episode event. Historical events remain in the evaluation result. |

A negative observation and an unhealthy service are different concepts. With failure threshold 2 and
recovery threshold 3, `PASS PASS PASS FAIL` leaves the evaluated service HEALTHY until the failure
threshold is reached. UC4's fresh trailing-pass verification is intentionally stricter; its verifier
and UC2's evaluator are not interchangeable.

An event's ID is derived from `"monitoring-failure:" + crossingObservationId` using `UUID.nameUUIDFromBytes`
and UTF-8. Replaying the same ordered history under the same policy reproduces the crossing ID.
The event contains the consecutive FAIL observations through that crossing and uses its timestamp.
Further FAILs in the same unhealthy episode do not generate another crossing event.

For threshold 2, `FAIL FAIL ERROR FAIL FAIL` produces two events. The error means unknown health and
resets detection; UC3 can correlate the two events into one continuing incident when no PASS intervenes.
That is separate from UC2's detection rule.

## Delivery, retries and persistence

`MonitoringInteractor` keeps a `LinkedHashMap<UUID, FailureEvent>` of pending events and a set of
confirmed IDs. Before each check it retries pending events, preserving the original object and ID.
New events enter the map before delivery. `false` or a runtime exception leaves them pending; `true`
removes them and records their IDs so replayed history cannot repeatedly deliver them in that process.
There is no separate retry timer: a later check, including one for another service, triggers retry.

Initial replay considers historical crossings; incremental reads consider every new crossing since
the checkpoint. This handles a read failure on the exact crossing check, including a service that
recovers before its history becomes readable.
The observation is saved before presentation; failed saves stop that check's presentation/evaluation.

`JsonObservationStore` implements both `ObservationStore` and `ObservationLookup`. It stores schema
version 1 at `<application-data>/observations/<observation-id>.json`, using shared `JsonCodec` operations.
All outcomes, original IDs, nanosecond timestamps, optional response times and messages survive restart.
An identical repeated save is idempotent; conflicting contents for an existing ID are rejected.

Writes use temporary files followed by atomic moves. Unsupported atomic moves fail. The first history
read validates existing JSON files and builds a service/timestamp/UUID index. The index is published
only after a complete successful scan. Successful writes update an already loaded index. Later history
reads open only the requested service's records inside the inclusive time range. Corrupt or disappearing
selected records fail reads instead of silently shortening a threshold streak; a requested record whose
service, timestamp or ID no longer matches the index also fails. There is no supported external writer
or file editor while a store instance is open. The initial index build validates all services once.
Lookup omits missing and out-of-scope IDs; malformed requested records raise `ObservationStoreException`.
Returned collections are independent, unmodifiable snapshots. Calls on the shared store are synchronized.

UC3 requests its clock-based evidence window through `findByServiceIdBetween`. UC4 recommendation
assessment queries from incident opening to the current instant; resolution verification queries from
verification start to that instant. Its existing verifier still excludes observations before a service's
latest incident failure. The interface provides a filtering default for existing/fake stores; the JSON
implementation overrides it with indexed range selection. Initial loading, policy changes and clock
rollback can still require a full service replay.

The storage policy remains non-destructive: time-range queries omit old records from the returned list
but never delete them. Incident evidence remains available through scoped `findByIds`, including after
restart. Automatic disk retention/compaction has not been implemented; a future cleanup policy must pin
incident evidence and preserve enough information for threshold replay and pending-event recovery.

The pending map and confirmed set are not persisted. On subsequent checks after restart, the evaluator
reconstructs crossings from durable history and UC3 acknowledges previously processed failure IDs.
This is replay with acknowledgement, not an exactly-once delivery guarantee. Old observations that
existed only in memory before JSON storage was introduced cannot be recovered.

## Check adapters

### HTTP

`HttpHealthChecker` performs a GET against the saved endpoint with its configured request timeout.
HTTP 2xx produces PASS; other received HTTP status codes produce FAIL. Connection/I/O failures,
timeouts and interruption produce MONITORING_ERROR. Interruption restores the thread's interrupt flag.
Elapsed response time uses `System.nanoTime`; observation timestamps use the injected application clock.

### Docker

`DockerHealthChecker` translates `DockerInspector` results. `DockerEngineInspector` uses `docker-java-core`
and `docker-java-transport-httpclient5`, pinned to 3.7.1, for host/context/TLS configuration and transport.
It makes only `GET /containers/{encoded-id-or-name}/json` requests; the target occupies one encoded
path segment. It reads stable inspect fields through the existing JSON codec and caps responses at 1 MiB.
Unversioned requests use the daemon's current API. No CLI subprocess or recovery operation is invoked.

| Docker observation | UC2 outcome |
| --- | --- |
| Running with healthy HEALTHCHECK | PASS |
| Running without HEALTHCHECK or with health `none` | PASS, explicitly labelled **runtime state only** |
| Running with unhealthy HEALTHCHECK or OOMKilled reported | FAIL |
| Created, paused, restarting, exited, dead, removing | FAIL |
| Engine returns 404 for the target | FAIL: container missing |
| Running with health `starting` | MONITORING_ERROR: health is not known yet |
| Connection failure, timeout, denied permission, server error or uninterpretable response | MONITORING_ERROR |

A running container without HEALTHCHECK is not proof of application readiness. The message identifies
that this observation checks only runtime state. Every result uses the same application clock as UC3.

Each inspect opens and closes its client so services do not share mutable timeout settings. The policy
timeout bounds the connection and response phases individually; it is not a hard deadline for their sum.
Positive sub-millisecond values round up to one millisecond to avoid becoming an unlimited timeout.

Docker Desktop/Engine must be running for real checks. The client reads its standard host/context/TLS
configuration. Defaults are the Windows `docker_engine` named pipe and `unix:///var/run/docker.sock`
on Unix. The Java property `sentinel.docker.host` can override the host without changing Engine settings:

```powershell
java "-Dsentinel.docker.host=npipe:////./pipe/docker_engine" -cp "target/classes;target/dependency/*" app.Sentinel
```

Use the local socket/pipe or a properly configured TLS connection; monitoring does not require enabling
an unauthenticated TCP listener.

## Integration, UI and lifecycle

`Sentinel.wireMonitoring` constructs the target router, checkers, single-check interactor and session
interactor, then returns their input boundaries together with UC3's investigation inputs.
`wireInvestigateIncident` uses the same observation store for history and lookup, and returns the
`IncidentFailureConnector` passed into UC2. UC3 processes incident work on its shared serialized worker.
`ObservationLookupReader` translates `ObservationStoreException` into UC3's `IncidentDataException`.
UC4 reads bounded service history through `ObservationStore` for its own verification window.

UC1's presenter output refreshes the saved-system list in the Monitor tab and upserts saved systems.
`MonitoringController.reconcileServices` compares active service snapshots with the updated roster.
Changed or removed services stop their old schedules; unchanged services continue. Restarting an
updated service is an explicit developer action. A check already running may still complete.

The controller depends only on the monitoring and session input boundaries; it does not depend on
`MonitoringOutputBoundary` or report application failures from `SwingWorker.done()`. `MonitoringInteractor`
reports unexpected runtime failures from the check pipeline through its output boundary. The existing
specific messages for observation-storage failures and failure-delivery errors remain in place. A checker
that throws does not create an observation or a health update. Both manual and scheduled checks use this
error path, and `MonitoringPresenter` dispatches the resulting ViewModel error event onto the EDT.
Null or blank exception messages fall back to the exception class name. `MonitoringSessionInteractor`'s
outer catch is a last-resort guard for alternative input-boundary implementations or a failing output
adapter, not a second normal error path. Tests confirm ordinary failed checks publish exactly one error.

Manual checks use `SwingWorker`. Periodic checks use one `ScheduledThreadPoolExecutor` with fixed delay,
and session cancellation marks callbacks inactive and cancels future executions without interruption.
Unexpected runtime errors in a periodic check are presented so later scheduled checks can still run.
`MonitoringPresenter` publishes result, error and health updates through an injected executor. The default
uses Swing’s EDT and a unit test can provide its own executor. `MonitoringViewModel` keeps
observations and health by service ID, so another service's callback does not replace the selection.
Errors are application-wide because the output boundary supplies no service ID for error messages.

On shutdown, `Sentinel` rejects new checks, stops sessions and shuts down the scheduler. A separate
shutdown thread waits for an accepted check to finish before closing UC3's worker, keeping the EDT
responsive and allowing the check's event submission to complete. Closing is idempotent.

## Design decisions and patterns

- **Dependency Inversion and interface segregation.** Checking, scheduling, storage, scoped lookup and
  failure delivery use small ports. Fake implementations exercise inner logic independently of Docker,
  the filesystem and Swing. `ObservationLookup` separates evidence lookup from the polling write path.
- **Strategy.** HTTP and Docker checking implement `HealthChecker`; `TargetHealthChecker` selects the
  strategy from configuration. Transport choice stays out of `MonitoringInteractor`.
- **Adapter.** The Docker inspector maps Engine JSON into a small inspection value, while the checker
  maps it into domain observations. UC3's connector and lookup reader translate between use-case ports.
- **Observer.** `MonitoringViewModel` publishes named selection, result, health, filter, and error events
  through `addPropertyChangeListener` and `removePropertyChangeListener`. It owns the selected outcome
  filter and provides matching results. The Monitor view scrolls the table to the newest visible check
  when selected history changes and when the tab becomes visible.
  The explicit failure listener is a synchronous acknowledgement boundary, with retry managed by UC2.
- **Pure evaluation and stable event identity.** Initial replay and incremental appends use the same
  threshold rules and deterministic IDs. Missed intervals are processed after transient read failures.
  Full replay remains necessary after restart or threshold changes; policy changes can change which
  historical observation qualifies as a crossing.
- **Indexed reads with durable evidence.** A service/time index avoids repeated scans of unrelated
  observations. Normal polling reads the checkpoint boundary and appended records. The tradeoffs are
  index memory proportional to the stored records and a startup scan; disk files remain intact.
- **Conservative serialization.** Synchronization protects evaluation and retry state. Together with a
  single scheduler thread, it preserves simple ordering but allows a slow service to delay other checks.

## Testing and manual verification

Build and prepare dependencies:

```powershell
mvn clean test-compile dependency:copy-dependencies
```

Checks follow the repository's executable-`main` convention; compilation alone does not execute them.

| Check program | Focus |
| --- | --- |
| `MonitoringInteractorChecks` | Save-before-presentation and storage errors. |
| `FailureDeliveryChecks` | Pending retry, stable identity, confirmation, duplicate suppression during history replay and missed crossings after history-read failures. |
| `HealthStateEvaluatorChecks` | Failure/recovery thresholds, monitoring errors, historical event counts, invalid histories and rejected appends that preserve the checkpoint. |
| `MonitoringSessionChecks` | Duplicate starts, partial batch failures, single-start rejection and retry, scheduled check failures, cancellation and restart. |
| `MonitoringValueChecks` | Evaluation event consistency, immutable result snapshots, negative batch counts and inclusive/invalid history ranges. |
| `HttpHealthCheckerChecks` | Local HTTP success/failure, timeout and fixed-clock timestamps. |
| `ObservationStoreChecks`, `ObservationLookupChecks` | In-memory history and scoped lookup contracts. |
| `JsonObservationStoreChecks` | Restart round-trips, ordering, scoped snapshots, corruption, identity conflicts and concurrent access. |
| `ObservationHistoryIndexChecks` | Inclusive ranges, service isolation, late writes, missing/corrupt selected records and old evidence lookup. |
| `IncrementalMonitoringChecks` | Replay equivalence across 16 threshold pairs, failed reads, restarts, equal timestamps, policy changes and clock rollback. |
| `MonitoringSchedulerChecks` | Scheduling and cancellation behaviour. |
| `MonitoringUiChecks` | Per-service display, configuration reconciliation, selection and EDT presentation. |
| `MonitoringErrorRoutingChecks` | One-off and scheduled checker/history failures reach the ViewModel on the EDT exactly once, preserve saved observations, and allow later checks to continue. |
| `MonitoringStartPresentationChecks` | Batch counts and all failed service names/reasons pass through the presenter to a named ViewModel event, clear on successful retry, respect the UI executor and preserve reconciliation. |
| `HttpMonitoringWiringChecks` | Real local HTTP to UC3/JSON, cross-restart history and evidence, and shutdown during a check. |
| `DockerHealthCheckerChecks` | Fake inspector outcome mapping, injected time/timeout and target routing. |
| `DockerEngineInspectorChecks` | Real transport against a local simulated Engine API, including encoded targets, denied access, malformed data and timeout. |

### Reproduce UC2 use-case coverage

On Windows PowerShell 5.1 or later, run from the repository root:

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File scripts/check-uc2-coverage.ps1
```

The script compiles the project, copies dependencies, and runs nine executable checks with JaCoCo
0.8.13. Its first run downloads the agent and report CLI from Maven Central into `target/coverage-tools`.
It generates HTML and XML reports under `target/coverage/uc2`; these files are build outputs, not
committed dependencies. `-SkipBuild` is available when the current source has already been compiled.
The report includes production classes in `use_case.monitor_service_health` and the `FailureEvent`
entity owned by UC2. Their line totals are printed separately; test classes, adapters and other use
cases are not included. This is a coverage report, not a replacement for Checkstyle.

The added checks raise raw line coverage from 236/248 (95.16%, measured with the prior full check run)
to 243/245 (99.18%) with the nine checks above. The unused two-argument `HealthEvaluation` constructor
was removed as requested in [issue #36](https://github.com/CSC207-0201-Team14/team-project/issues/36),
reducing the denominator by three lines. `FailureEvent` covers 18/18 lines. There are no coverage
exclusions. The two remaining
missed lines are the `IllegalStateException` in `HealthStateEvaluator.Accumulator`'s `default` branch.
All currently valid `HealthCheckResult.Outcome` values have explicit cases. Null outcomes are rejected
by the entity, so this guard only handles a future enum value. It remains in production; the checks do
not fabricate enum values, remove defensive code or claim raw 100% coverage. This limitation must be
reported when comparing the result with the course's 100% line-coverage target. Issue #36 explicitly
accepts this guard as an exception: every other UC2 use-case line is covered.

### Run individual checks

Use the complete package name when running a check, for example:

```powershell
java "-Djava.awt.headless=true" -cp "target/classes;target/test-classes;target/dependency/*" use_case.monitor_service_health.FailureDeliveryChecks
java -cp "target/classes;target/test-classes;target/dependency/*" data_access.persistence.JsonObservationStoreChecks
java -cp "target/classes;target/test-classes;target/dependency/*" data_access.docker.DockerHealthCheckerChecks
java -cp "target/classes;target/test-classes;target/dependency/*" data_access.docker.DockerEngineInspectorChecks
```

The full cross-use-case regression run passed 31 check programs, counting the 11 programs invoked by
`InvestigateIncidentCheckSuite`. Fake/simulated tests do not prove a real daemon is reachable, so the
following manual flows were also verified:

- Configure an HTTP target, observe connection failure as UNKNOWN, then HTTP 200 as PASS and HTTP 503
  as FAIL. Threshold failures create an incident with the original observations; fresh passes restore health.
- With Docker Desktop running, inspect an Alpine test container with HEALTHCHECK. Observe
  healthy → unhealthy → healthy, threshold-based incident creation and the three failing observations.
- Close and reopen Sentinel using the same data directory. The Docker incident and its historical
  observation evidence remain readable.

### Observation history performance (#19)

The optional [observation history benchmark](../benchmarks/README.md) is separate from regression tests.
It is stored outside `src/test` and is neither compiled nor run by the normal test workflow. To run it
explicitly from the repository root:

```powershell
mvn compile dependency:copy-dependencies
New-Item -ItemType Directory -Force target/benchmark-classes | Out-Null
javac --release 11 -encoding UTF-8 -cp "target/classes;target/dependency/*" -d target/benchmark-classes benchmarks/src/main/java/data_access/persistence/ObservationHistoryBenchmark.java
java -cp "target/classes;target/benchmark-classes;target/dependency/*" data_access.persistence.ObservationHistoryBenchmark
```

The workload seeds three services at two-second intervals, queries the same inclusive 60-second window
(31 observations), then measures UC2 checks including JSON saves and incremental evaluation. Each steady
measurement reports the median and p95 of 90 samples after warm-up. It does not sleep for an hour or make
HTTP/Docker requests. First index loading is measured separately; service replay and JVM warm-up are excluded
from steady check timings. It also checks that the oldest evidence is readable by ID after reopening.

Measured locally on Windows, November 29, 2026; milliseconds:

| Simulated history | Initial records | First range read | Warm range median / p95 | UC2 check median / p95 |
| --- | ---: | ---: | ---: | ---: |
| 3 minutes | 270 | 65.822 | 2.375 / 2.900 | 1.365 / 1.644 |
| 1 hour | 5,400 | 610.640 | 1.518 / 2.042 | 1.181 / 1.441 |

The larger dataset did not increase steady read/check time in this run. JVM warm-up and filesystem caching
can make the second dataset faster; these results are a comparison, not a latency guarantee. Initial scan
time still grows with stored data. This workload does not claim to validate deletion-based retention.

## Current limits

- Global single-check serialization and one scheduler thread can delay unrelated services.
- Initial index construction and service replay scale with retained history. Threshold changes and clock
  rollback can trigger another full service replay; ordinary polling uses incremental evaluation.
- The in-memory index and disk usage grow with stored records. Automatic disk retention is not implemented;
  all original evidence files are retained. Long incident/verification windows can still return many records.
- The shared store supports one application process, not concurrent processes writing the same directory.
- Pending/confirmed delivery state is in memory, with history replay on later checks after restart.
- The Monitor table shows results presented during the current process; it does not automatically hydrate
  all old observations on startup. Durable history is available to evaluation and incident evidence lookup.
- Docker timeout phases are bounded separately and clients are created per inspect.
- The current dependency setup emits an Immutables annotation warning and an SLF4J no-binding notice;
  the checked flows pass. There is no configured SLF4J logging backend.
- Temporary demo data stored under `target` is removed by `mvn clean`. Normal application data uses
  the configured application directory (by default `<user.home>/.sentinel`).

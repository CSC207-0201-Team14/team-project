# Sentinel

## Team Information

### Team Members

- Corey Keyu Dai
- Brian Jeen
- Jiaming Zhang
- Chelsea Wu

---

## Project Description

### Domain

Software Diagnostics

### Description

Sentinel is a desktop application that helps developers monitor the health of services in a software system, understand their dependencies, and investigate failures.
Users can register HTTP services and Docker containers, view their health and dependency relationships, and investigate incidents with supporting evidence and suspected causes.
For supported services, users can confirm recovery actions and verify that the affected services have recovered.

---

## User Stories

### User Story 1

As a developer, I want to register my services and their dependencies, so that I can centralize configuration and visualize dependencies.

### User Story 2

As a developer, I want to see current and recent service health, so that I can identify availability problems.

### User Story 3

As a developer, I want related failures grouped into an incident with supporting evidence, so that I can understand the suspected cause and potential impact.

### User Story 4

As a developer, I want to perform a supported recovery action and verify its result, so that I know whether the incident is resolved.

---

## Use Cases

### Use Case 1

**Name:** Configure a Monitored System

**Primary actor:** Developer.

**Preconditions:** Sentinel is open, and the developer knows which services and dependencies to register.

**Trigger:** The developer selects the option to create a monitored system.

**Main success scenario:**

1. The developer enters a system name and description.
2. The developer adds services, choosing an HTTP health endpoint or Docker container as each monitoring target.
3. The developer defines dependencies, such as Order Service depending on Order Database.
4. The developer submits the configuration.
5. Sentinel validates and saves the configuration.
6. Sentinel displays the saved services and dependencies in **Configure**.

**Extensions:**

- **5a. Invalid configuration:** Sentinel identifies invalid endpoint formats, duplicate services, or dependencies referencing nonexistent services. The developer corrects the configuration and resubmits it at step 4.
- **5b. Save fails:** Sentinel reports that the configuration could not be saved and allows the developer to retry without re-entering it.

**Success outcome:** A valid monitored system, its services, and their dependencies are saved and available for monitoring.


### Use Case 2

**Name:** Monitor Service Health

**Primary actor:** Developer.

**Preconditions:** A monitored system with at least one service and a valid monitoring configuration has been saved.

**Trigger:** The developer selects a configured system and starts monitoring.

**Main success scenario:**

1. Sentinel starts periodic health checks for the system's registered services.
2. Sentinel checks each service using its configured monitoring method.
3. Sentinel records the check results and updates each service's health status.
4. The developer opens **Monitor** to view current service health.
5. The developer selects a service.
6. Sentinel displays its recent checks, response times where available, and failure messages.
7. Sentinel repeats checks at the configured interval while monitoring remains active.

**Extensions:**

- **2a. Service check fails:** Sentinel records the failure and updates health according to the configured failure threshold. Monitoring continues.
- **2b. Monitoring source is inaccessible:** Sentinel records a monitoring error and displays the service's current health as unknown rather than treating the access problem as a confirmed service failure.
- **7a. Developer stops monitoring:** Sentinel stops scheduling checks and retains recorded results for inspection.

**Success outcome:** The developer can inspect current service health and recorded observations, with updates continuing while monitoring is active.

### Use Case 3

**Name:** Investigate an Incident

**Primary actor:** Developer.

**Preconditions:** Monitoring has detected a failure that satisfies an incident rule, and Sentinel has created or updated an incident using recent observations and service dependencies.

**Trigger:** The developer selects an incident in **Incidents & Recovery**.

**Main success scenario:**

1. Sentinel marks an open incident as investigating and displays its status, suspected cause, observed failing services, and potentially affected services.
2. The developer selects supporting evidence.
3. Sentinel displays the relevant health check results and dependency relationships supporting its diagnosis.
4. The developer inspects how the failure may affect dependent services.
5. Sentinel presents troubleshooting steps from its findings and, when the most upstream failing service is a Docker container, recommends recovering that container.
6. The developer reviews the recommendations to determine the next action.

**Extensions:**

- **1a. Cause is uncertain:** Sentinel states that the cause is unknown and displays the available evidence without presenting a confirmed diagnosis.
- **3a. No dependencies are configured:** Sentinel displays recorded failures and explains that dependency-based impact analysis is not possible.
- **5a. No recovery action is supported:** Sentinel provides manual troubleshooting guidance.

**Success outcome:** The developer can identify the recorded failures, inspect the evidence behind any suspected cause, and review available next steps. Investigation alone does not resolve the incident.

### Use Case 4

**Name:** Recover a Service and Verify Resolution

**Primary actor:** Developer.

**Preconditions:** An unresolved incident with findings from Use Case 3 exists, a recovery recommendation is available, and monitoring is active to verify recovery.

**Trigger:** The developer selects a recovery recommendation for the incident.

**Main success scenario:**

1. Sentinel displays the recommended target container and how its current state determines the operation.
2. The developer confirms recovery of the container.
3. Sentinel rechecks the approved target and operation, then starts a stopped container, unpauses a paused container, or restarts an eligible running container. Sentinel records the attempt's outcome.
4. Monitoring records fresh checks, and Sentinel evaluates them for the target and other services the incident requires for resolution.
5. Sentinel confirms that the configured recovery criteria are satisfied.
6. Sentinel marks the incident as resolved and retains it in the incident history.
7. Sentinel displays the recovery result to the developer.

**Extensions:**

- **1a. Execution is unsupported:** Sentinel shows the manual next steps from the incident's findings. After the developer performs the action externally, monitoring continues verification at step 4.
- **2a. Developer cancels:** Sentinel performs no recovery action, and the incident remains unresolved.
- **3a. Action fails or permission is denied:** Sentinel records and displays the failure. The incident remains unresolved, and the developer may retry or follow manual instructions.
- **3b. Container state is unsuitable for automatic recovery:** If the container is restarting, was killed for exceeding memory, or is missing, Sentinel performs no operation and shows the manual next steps. The incident remains unresolved.
- **3c. The target or operation changes after preview:** If the action still applies, Sentinel shows an updated preview for the developer to confirm.
- **4a. Recovery cannot be verified:** Sentinel reports the monitoring error and keeps the incident unresolved until verification succeeds.
- **5a. Recovery criteria are not satisfied:** Sentinel keeps the incident unresolved, displays the remaining failures, and continues monitoring.

**Success outcome:** The target service and affected dependent services satisfy the configured recovery criteria, and the incident is recorded as resolved with the recovery attempt retained.

---

## Minimal Viable Product (MVP)

| Team Member | MVP Use Case                                               |
| ----------- | ---------------------------------------------------------- |
| Brian Jeen         | Use Case 1: Configure systems, services, and dependencies  |
| Chelsea Wu         | Use Case 2: Run health checks and display health history   |
| Jiaming Zhang | Use Case 3: Detect incidents and explain suspected causes  |
| Corey Dai  | Use Case 4: Execute recovery actions and verify resolution |

---

## Entities

| Type | Responsibility |
| --- | --- |
| `MonitoredSystem` | Owns the service roster and directed dependency graph. Service IDs and case-insensitive names are unique within the system. Dependency IDs and edges are unique, and both endpoints must belong to the system. |
| `Service` | Stores its ID, system ID, name, monitoring target, and monitoring policy. |
| `Dependency` | Identifies a directed relationship from the dependent service to the required service. Self-dependencies are invalid. Multi-service cycles are allowed, so graph traversal must track visited services. |
| `HealthCheckResult` | Records a timestamped `PASS`, `FAIL`, or `MONITORING_ERROR`, with optional response time and a message. |
| `FailureEvent` | Records a transition into unhealthy status with the failed checks that support it. The monitoring use case determines when the failure threshold is crossed. |
| `DiagnosticFinding` | Records the rule, affected service, optional suspected cause, observation IDs, dependency evidence, explanation, and next steps. Dependency evidence retains the edges used in the diagnosis. |
| `Incident` | Tracks observed failures, potential impact, current and historical findings, and the `OPEN`, `INVESTIGATING`, and `RESOLVED` lifecycle. |
| `RecoveryAction` | Describes a supported operation and its target within an incident. Every executable action requires explicit confirmation. |
| `RecoveryAttempt` | Records when an action ran and whether it succeeded, failed, or was denied. |

`MonitoringTarget` represents either an HTTP(S) endpoint or a Docker container ID. `MonitoringPolicy` supplies the check interval, timeout, failure threshold, and recovery threshold. `ServiceHealth` keeps evaluated health separate from service configuration. A service starts at `UNKNOWN`, and a monitoring error yields `UNKNOWN`.

An incident can be investigated with an unknown cause. Diagnostic rules can replace the active assessment with findings using fresh IDs while the incident preserves past findings for review. Manual troubleshooting instructions belong in a finding's next steps.

The recovery use case must confirm the action before execution, verify the selected target, and evaluate follow-up checks against the configured recovery threshold. The incident requires fresh passing observations for services with recorded failures, services flagged as potentially affected in the current assessment, and active suspected causes. It retains the passing checks used to resolve it.

---


### Running the domain checks

Compile the main and test classes with `mvn test-compile`. Run the dependency-free checks from the project root.

- PowerShell or Command Prompt: `java -cp "target/classes;target/test-classes" entity.DomainChecks`
- macOS or Linux: `java -cp "target/classes:target/test-classes" entity.DomainChecks`


---

## API Usage

| Integration | Request | How Sentinel uses it |
| --- | --- | --- |
| HTTP(S) health endpoint | `GET` on the service URL configured by the developer | A 2xx response records a passing check. Other HTTP status codes record a failed check. A timeout or transport failure records a monitoring error. |
| Docker Engine API | `GET /containers/{id}/json` | Reads a container's running state, out-of-memory flag, and Docker health status when available. A missing container is a check failure. A transport or permissions problem is reported as a monitoring error. |
| Docker Engine API | `POST /containers/{id}/start`, `/restart`, or `/unpause` | Performs a supported recovery operation after the developer previews and confirms it. Sentinel checks the current target and operation again before dispatch. |

The HTTP checker uses Java's `HttpClient` and the timeout saved for the service. It records the response
code and elapsed time for completed requests. The response body is discarded. See the [Java HTTP client reference](https://docs.oracle.com/en/java/javase/11/docs/api/java.net.http/java/net/http/HttpClient.html).

The Docker adapter uses the Engine connection available to the local Docker client. Docker Desktop
or Engine must be running and accessible to Sentinel for Docker checks and recovery. See the
[Docker Engine API reference](https://docs.docker.com/reference/api/engine/).

## Design Diagrams

### UML class overview

```mermaid
classDiagram
    direction LR
    class ConfigurationInteractor
    class MonitoringInteractor
    class IncidentInteractor
    class RecoveryInteractor
    class MonitoredSystem
    class Service
    class Dependency
    class FailureEvent
    class Incident
    class RecoveryAttempt
    MonitoredSystem "1" *-- "0..*" Service
    MonitoredSystem "1" *-- "0..*" Dependency
    ConfigurationInteractor --> MonitoredSystem : saves
    MonitoringInteractor --> Service : checks
    MonitoringInteractor --> FailureEvent : delivers
    IncidentInteractor --> FailureEvent : investigates
    IncidentInteractor --> Incident : records
    RecoveryInteractor --> Incident : verifies resolution
    RecoveryInteractor --> RecoveryAttempt : records
```

Each interactor works through interfaces for the I/O it needs. `Sentinel` wires the concrete adapters
at application startup. The [architecture guides](#architecture-guides) show the ports and dependencies for each use case.

### From configuration to verified recovery

```mermaid
sequenceDiagram
    actor Developer
    participant Configure
    participant Monitor
    participant Incidents
    participant Recovery
    Developer->>Configure: Save a system and its services
    Configure-->>Monitor: Update the selectable services
    Configure-->>Incidents: Update the system picker
    Developer->>Monitor: Start a service check session
    Monitor->>Incidents: Deliver a threshold-crossing failure
    Developer->>Incidents: Review recorded evidence and suspected cause
    Developer->>Recovery: Preview and confirm a supported operation
    Monitor-->>Recovery: Make fresh observations available
    Developer->>Recovery: Check recovery progress
    Recovery-->>Incidents: Show resolved status when verification passes
```

### Detailed execution sequences

These diagrams from the use-case architecture guides expand the monitoring, investigation, and recovery steps above.

<details>
<summary>UC2 — Persist a check and deliver failures</summary>

Shows where checks are written and how failures cross from monitoring to investigation.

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

[Source diagram in the architecture guide](docs/uc2-service-health-monitoring.md#check-once-and-deliver-a-failure)

</details>

<details>
<summary>UC3 — Correlate and diagnose an incident</summary>

Shows how failure evidence and dependency rules are used to select and update an incident.

```mermaid
sequenceDiagram
    participant A as RuleBasedIncidentAssessment
    participant P as DependencyIncidentCorrelationPolicy
    participant R as DiagnosticRules
    participant N as Incident

    A->>P: select(input, snapshot of all unresolved failures, unresolved)
    P-->>A: the single related incident, or none
    alt related incident found
        A->>N: recordFailure(failure)
    else none, or more than one candidate
        A->>N: Incident.open(failure)
    end
    loop each rule
        A->>R: evaluate(snapshot of the incident's failures)
        R-->>A: findings
    end
    A->>N: updateAssessment(potentially affected, findings)
```

[Source diagram in the architecture guide](docs/uc3-investigate-incident.md#correlate-and-diagnose)

</details>

<details>
<summary>UC4 — Execute a confirmed recovery</summary>

Shows the target recheck, worker handoff, and recovery records that surround a confirmed Docker operation.

```mermaid
sequenceDiagram
    actor Dev as Developer
    participant UI as RecoveryPanel / RecoveryController
    participant I as RecoveryInteractor (incident worker)
    participant Q as VerifiedRecoveryRecommendations
    participant CS as ContainerStateReader (Docker worker)
    participant P as ContainerRecoveryPolicy
    participant CO as ContainerOperator (Docker worker)
    participant RR as RecoveryRecordRepository
    participant O as RecoveryPresenter

    Dev->>UI: Confirm the displayed target and operation
    UI->>I: executeRecovery(RecoveryRequest with approved preview)
    Note over I: Reject an obsolete or already consumed preview
    I->>Q: Recalculate recommendations after loading incident and configuration
    I->>RR: findByIncidentId(incidentId) to check history is readable
    I-)CS: inspect(configuredTarget)
    CS--)I: Current container state or inspection error
    I->>Q: Recheck eligibility after reloading incident and configuration
    alt Configured target changed during inspection
        I->>I: Build a new preview for the latest target
    else Inspection failed for the current target
        I->>RR: Save failed or denied attempt without an operation
        I->>O: presentAttempt(RecoveryAttemptResult)
    else Current state is available
        I->>Q: Assess current target health
        I->>P: select(state, targetHealth)
        P-->>I: RecoveryDecision
        alt No operation applies
            I->>O: presentManualSteps(ManualRecoveryGuidance)
        else Target, canonical identity, or operation differs from approved preview
            I->>O: presentPreview(RecoveryProposal)
            Note over UI,I: Developer must confirm the updated preview
        else Approved preview still matches
            I->>RR: Persist confirmed intent with unknown outcome
            Note over I,CO: Dispatch only after this write succeeds
            I-)CO: start / unpause / restart(canonicalContainerId)
            CO--)I: Command outcome
            I->>RR: Replace the intent with its result using the same attempt ID
            I->>O: presentAttempt(RecoveryAttemptResult)
            opt Successful attempt saved
                I->>I: Verify against the current incident
            end
        end
    end
    O--)UI: Publish the completed response on the EDT
```

[Source diagram in the architecture guide](docs/uc4-recover-service.md#execute-a-confirmed-recovery)

</details>

## Architecture trade-offs

- **Entity references.** UC1's output boundary, presenter, and ViewModel use immutable
  `MonitoredSystem` snapshots. The draft copies the saved service map before editing it.
  These dependencies point inward, and keeping the saved snapshots avoids parallel models
  for the same data.
- **Configure form inputs.** `ServiceEditor` packages the service fields into `ServiceInput`,
  and `ConfigurationView` packages the system fields and draft map into `ConfigurationInput`.
  These classes carry the raw form values across the input boundary. The controller submits
  the request through that boundary, and `ConfigurationInteractor` owns parsing, validation,
  and saving. Reusing the request types avoids a duplicate form model and a second mapping step.
- **CAVE limitations.** CAVE 1.1.3 matches package names to use cases, so UC1's adapter package
  matches `configure_monitored_system`. Its class-name matching can conflate names such
  as `IncidentSummary`, `RecoveryAttemptResult`, or `ServiceVerification` with entities.
  It also skips imports from views. Review those dependencies in code when interpreting
  the report.
- **CAVE role names.** `cave start` can mark `inputData`, `outputData`, `dataAccessInterface`,
  and `dataAccess` as missing when the filenames differ from its conventions. In UC1,
  `ConfigurationInput`, `ConfigurationLoadResult`, `ConfigurationRepository`, and
  `JsonConfigurationRepository` fill those roles.

## UI Design Choices

The three tabs follow the developer's workflow. **Configure** defines the targets and dependencies,
**Monitor** shows live check history, and **Incidents & Recovery** keeps diagnosis and the next action
together. Recovery stays beside the selected incident so the developer can see the evidence and the
suggested target before confirming an operation.

| Choice | Reason |
| --- | --- |
| UC1's teal palette, white cards, and rounded buttons across the tabs | Shared colors and controls give the four use cases a consistent appearance. Teal emphasizes common actions such as saving, starting monitoring, and checking recovery progress. |
| Plain-text health and outcome labels | Labels such as `UNHEALTHY` and `FAIL` carry meaning directly. Color reinforces the text. |
| Monitor controls above the check history | System and service selection, session status, and the target stay together while the results table has room to grow. The outcome filter narrows the table without changing the saved results. The table follows the newest visible check, and long values can be read in tooltips. |
| Incident list beside scrollable detail cards | The selected incident remains visible while the developer reads evidence, suspected causes, next steps, or recovery history. **Go to recovery** scrolls to the controls for the current incident. |
| Separate preview, confirmation, and verification controls | A recommendation can be inspected before any operation. Verification and recovery history have their own controls. |
| Labelled pickers, focus outlines, and a shared minimum window size | These keep form relationships and keyboard focus visible and give the controls room when the window is resized. |

[SentinelStyle](src/main/java/view/SentinelStyle.java) supplies the shared Swing presentation.
Controllers and use cases still own feature behavior and recovery authorization.

All four ViewModels use Java's `PropertyChangeSupport` with named events and the same
`addPropertyChangeListener` and `removePropertyChangeListener` methods. The Swing panels subscribe
to those events, which is how Sentinel applies the Observer pattern. Configure, Monitor, and
Incidents allow presenters to publish through a test executor while the desktop uses the Swing
event thread. Recovery's presenter publishes each completed request on the EDT through its injected UI executor.

---


## How to Run

Requires JDK 11 or later and Maven. Run every command from the project root.

**Start the desktop app:**

```
mvn compile exec:java "-Dexec.mainClass=app.Sentinel"
```

The window has **Configure**, **Monitor**, and **Incidents & Recovery** tabs. Monitor supports single and periodic
HTTP and Docker checks for selected saved services. Docker checks require a running Docker Desktop or
Engine. HTTP checks can run independently. See the
[UC2 architecture document](docs/uc2-service-health-monitoring.md) for outcomes, persistence, and setup.

Open **Incidents & Recovery**, select a monitored system and an unresolved incident, then choose a recovery
recommendation and click **Preview**. Review the container and proposed operation before confirming.
If Docker or configuration reports a changed target or operation, Sentinel offers an updated preview for
confirmation. Recommendations refresh with incident details and omit services whose recent checks meet
their recovery threshold.

Keep monitoring the affected services, then click **Check recovery progress** to evaluate the fresh checks.
After an external fix, click **I applied a manual fix** before collecting fresh checks.
**Recovery history** shows the recorded attempts and verification start, including after restart.
Sentinel stores its local data in `~/.sentinel` and recovery records in `~/.sentinel/recovery`.

### Try a complete workflow

1. In **Configure**, save a system with an HTTP service, a Docker service, and a dependency between them.
   Use the [demo system](demo-system/README.md) for a matching set of runnable services and sample configuration.
2. In **Monitor**, select a system and click **Start all**. Check that each service has its own result history.
   **Start all** reports how many services started, were already running, or failed to start. Use **Start**
   for just the selected service.
   **Stop all** stops monitoring across every system. Use **Check once** for a service with no active
   session, and **Filter results** to inspect passed checks, failed responses, or monitoring errors.
3. Trigger one of the demo faults. Wait until the failed checks reach the configured failure threshold,
   then open the incident. Check which services actually failed and which are only potentially affected.
4. Use **Go to recovery** to find the recovery controls. Preview and confirm a supported operation,
   or record a fix you made outside Sentinel. Keep monitoring and check recovery progress once
   enough fresh results are available.
5. Open **Recovery history** to review what was recorded. The system configuration, check history,
   incidents, and recovery records persist across application restarts.

### Troubleshoot a demo run

| What you see | What to check |
| --- | --- |
| **Start all** is disabled | Select a saved system with at least one service that is currently stopped. |
| **Monitor** has no services | Save at least one service in **Configure**, then select its system in **Monitor**. Unsaved drafts do not populate the picker. |
| The table looks empty while checks are running | Set **Filter results** to **All outcomes** and verify the selected service. The footer distinguishes a filter with no matches from a service with no recorded checks. |
| A Docker result shows `MONITORING_ERROR` | Confirm that Docker Desktop or Engine is running and that Sentinel can access it. A response such as HTTP 503 is a failed check. A transport error means the check could not determine health. |
| No incident appears after one failed check | Keep monitoring until the configured failure threshold is reached. Review the selected service's results and confirm that **Incidents & Recovery** is showing its system. |
| **Check recovery progress** has not resolved the incident | Keep monitoring the affected services. Verification uses fresh checks after the recovery action or manual fix, and it reports which services still need passing evidence. |

### Local data

| Folder under `~/.sentinel` | Contents |
| --- | --- |
| `systems` | Saved configurations and directed dependencies |
| `observations` | Timestamped health-check results |
| `incidents` | Incident state, evidence references, and findings |
| `recovery` | Recovery attempts and verification checkpoints |

### Run the checks

The checks are executable Java classes. Build them and copy the dependencies first.

```sh
mvn test-compile dependency:copy-dependencies
```

Run a class through Maven with the test classpath. This works with the Java runtime Maven is already using.

```sh
mvn exec:java "-Dexec.mainClass=use_case.configure_monitored_system.ConfigurationCheckSuite" "-Dexec.classpathScope=test"
```

To run a different check, replace `use_case.configure_monitored_system.ConfigurationCheckSuite` with the class name in this table.

| Coverage | Check class |
| --- | --- |
| Domain invariants | `entity.DomainChecks` |
| All UC1 headless checks | `use_case.configure_monitored_system.ConfigurationCheckSuite` |
| UC1 configuration validation | `use_case.configure_monitored_system.ConfigurationInteractorChecks` |
| UC1 numeric and URI boundaries | `use_case.configure_monitored_system.ConfigurationBoundaryChecks` |
| UC1 JSON storage | `data_access.configuration.JsonConfigurationRepositoryChecks` |
| UC1 strict JSON validation and repair | `data_access.configuration.JsonConfigurationFormatChecks` |
| UC1 presenter and Observer notifications | `interface_adapter.configure_monitored_system.ConfigurationPresenterChecks` |
| UC1 Configure editor behavior | `view.ConfigurationEditorChecks` |
| Configure updates to Monitor and Incidents | `app.ConfigurationSharingChecks` |
| Checked-in demo configuration imports correctly | `app.DemoConfigurationChecks` |
| UC2 Monitor controls, outcome filters, history and view model | `interface_adapter.monitor_service_health.MonitoringUiChecks` |
| UC3 diagnosis, repositories and adapters | `use_case.investigate_incident.InvestigateIncidentCheckSuite` |
| UC3 incident selection, refresh, evidence, and recovery shortcut | `view.IncidentUiChecks` |
| UC4 recovery and verification behavior | `use_case.recover_service.RecoveryInteractorChecks`, `use_case.recover_service.RecoveryVerificationChecks` |
| UC4 recovery panel and confirmation guards | `view.RecoveryUiChecks` |
| Configure minimum size, toolbar alignment, and Monitor auto-scroll | `view.SentinelWindowLayoutChecks` |
| Docker Engine adapter over simulated HTTP | `data_access.docker.DockerEngineInspectorChecks` |

The Swing checks can run headlessly, apart from `SentinelWindowLayoutChecks`, which opens a real
window to test minimum-size layout and scrolling. The sample Docker workload is used
for the [manual end-to-end demo](demo-system/README.md).

### Check code style

Checkstyle checks the main and test sources against [`config/checkstyle/checkstyle.xml`](config/checkstyle/checkstyle.xml).
The rules follow Google Java Style, adapted to this repository's 4-space indentation and snake_case
package segments. Every rule reports a warning, so the build never fails.

```sh
mvn checkstyle:check
```

These Google Java Style rules are turned off or relaxed:

| Rule | Change | Reason |
| --- | --- | --- |
| `LineLength` | Off | Cosmetic; long lines are left to reviewers. |
| `NewlineAtEndOfFile` | Off | Cosmetic; it does not affect readability. |
| `LeftCurly` | Not applied to method and constructor bodies | One-line accessors such as `public String getName() { return name; }` are the project's style. |
| `VisibilityModifier` | Package-private and protected fields allowed | Request data is read inside its own package, and test fakes expose recorded calls. |
| `PackageName` | Underscores allowed | Package names spell layers and use cases, such as `use_case.recover_service`. |

The command prints each violation with its file, line, and rule, then the total count. The same
configuration works in IntelliJ through the CheckStyle-IDEA plugin.

### Test coverage

With [#37](https://github.com/CSC207-0201-Team14/team-project/pull/37), [#38](https://github.com/CSC207-0201-Team14/team-project/pull/38) and [#39](https://github.com/CSC207-0201-Team14/team-project/pull/39) merged, the checks cover
**1655 of 1659 lines (99.8%)** in `entity` and `use_case`, measured with the JaCoCo agent
([#36](https://github.com/CSC207-0201-Team14/team-project/issues/36)). Every package is at 100% except UC2 (243/245) and UC4 (517/519).

The 4 uncovered lines are `default` branches of switches that already handle every enum value, in
`HealthStateEvaluator`, `RecoveryInteractor` and `ContainerRecoveryPolicy`. Java 11 can't reach them, but we
keep them so that an unhandled new enum value fails loudly instead of being ignored.

To reproduce the result, run this from the project root with JDK 11 or later and Maven on the `PATH`:

```sh
java scripts/Coverage.java
```

It does a clean build, fetches JaCoCo through Maven, runs every check program under the agent, then prints
the line coverage of each package and every uncovered line. Logs and an HTML report go to `target/coverage`.

## Architecture Guides

- [UC1 — Configure a Monitored System](docs/uc1-configure-monitored-system.md)
- [UC2 — Monitor Service Health](docs/uc2-service-health-monitoring.md)
- [UC3 — Investigate an Incident](docs/uc3-investigate-incident.md)
- [UC4 — Recover a Service and Verify Resolution](docs/uc4-recover-service.md)

# UC1 Configure a Monitored System — Architecture

UC1 defines what Sentinel should monitor. This document follows a configuration from the Swing editor
through validation and JSON persistence to the Monitor and Incidents & Recovery tabs. The
[UC1 user story](../README.md#use-case-1) describes the workflow from the developer's perspective.

## Scope

A developer can create or open a monitored system, set its name and description, add and edit HTTP or Docker
services, and define which services depend on others. Each service has a check interval, timeout, and
thresholds for failure and recovery. The Configure tab stores those choices together as a system.

For example, a developer might register an Orders API with an HTTP health endpoint and an Inventory service
with a Docker target. If Orders requires Inventory, the Configure tab displays **Orders API depends on
Inventory**. After saving, Monitor can check both services and Incidents & Recovery can use that relationship
when investigating a failure.

1. Open **Configure** and select a saved system or create a new draft.
2. Enter the system name and description, then set up each service and its monitoring policy.
3. Add the directed dependencies and review the Services and Dependencies lists.
4. Click **Save configuration**. Correct validation errors or retry failed writes from the same draft.
5. Switch to **Monitor** or **Incidents & Recovery** to use the saved configuration.

UC1 owns the saved roster and dependency map. UC2 evaluates health from observations, UC3 investigates
failures, and UC4 performs and verifies recovery.

## Layer map

| Layer | Types | Responsibility |
| --- | --- | --- |
| Entities (`entity`) | `MonitoredSystem`, `Service`, `Dependency` | Hold the saved system, its services, and its directed relationships. Enforce rules within that system. |
| Entities | `MonitoringTarget`, `MonitoringPolicy` | Represent a single check target and its timing and thresholds. |
| Use case (`use_case.configure_monitored_system`) | `ConfigurationInteractor`, `ConfigurationInputBoundary`, `ConfigurationOutputBoundary` | Coordinate load and save, validate the draft, and report results or errors. |
| Use-case data | `ConfigurationInput`, `ServiceInput`, `ConfigurationLoadResult` | Carry draft fields into the use case and return loaded systems alongside skipped filenames. |
| Use-case repository port | `ConfigurationRepository`, `ConfigurationStoreException` | Define how callers list, look up and replace saved configurations and how failures are reported. |
| Interface adapters (`interface_adapter.configure_monitored_system`) | `ConfigurationController`, `ConfigurationPresenter`, `ConfigurationViewModel`, `ConfigurationDraft` | Dispatch requests to the worker, publish results on the EDT, and manage the unsaved service map. |
| Swing views (`view`) | `ConfigurationView`, `ServiceEditor`, `SentinelStyle` | Manage the form, show the draft lists and dialogs, and style the editor. |
| Data access (`data_access.configuration`) | `JsonConfigurationRepository` | Convert systems to and from JSON, write replacements, and handle unreadable files. |
| Shared read adapter | `ConfigurationReader`, `ConfigurationSnapshot`, `ConfigurationRepositoryReader` | Let investigation and recovery read the saved configuration through their shared read interface. |
| Composition root (`app`) | `Sentinel` | Construct the concrete components, connect the tabs, and manage the workers. |
| Application window (`view`) | `SentinelWindow` | Host the tabs and consult Configure before closing. |

The entities and use case depend on Java types and inner contracts. `Sentinel` supplies the concrete JSON
repository and presenter. This lets the interactor run with a fake repository and a recording output
boundary in tests.

## Class diagrams

### Boundaries and ports

```mermaid
classDiagram
    direction LR
    class ConfigurationInputBoundary {
        <<interface>>
        +loadSystems()
        +save(ConfigurationInput)
    }
    class ConfigurationOutputBoundary {
        <<interface>>
        +presentSystems(ConfigurationLoadResult)
        +presentSaved(MonitoredSystem)
        +presentError(String)
    }
    class ConfigurationRepository {
        <<interface>>
        +findAll() ConfigurationLoadResult
        +findById(UUID) Optional~MonitoredSystem~
        +save(MonitoredSystem)
    }
    class ConfigurationInteractor
    class ConfigurationInput
    class ServiceInput
    class ConfigurationLoadResult
    class ConfigurationController
    class ConfigurationPresenter
    class ConfigurationViewModel
    class JsonConfigurationRepository

    ConfigurationController --> ConfigurationInputBoundary
    ConfigurationInteractor ..|> ConfigurationInputBoundary
    ConfigurationInteractor --> ConfigurationRepository
    ConfigurationInteractor --> ConfigurationOutputBoundary
    ConfigurationInteractor --> ConfigurationInput
    ConfigurationInput --> ServiceInput
    ConfigurationRepository --> ConfigurationLoadResult
    ConfigurationPresenter ..|> ConfigurationOutputBoundary
    ConfigurationPresenter --> ConfigurationViewModel : publishes results
    JsonConfigurationRepository ..|> ConfigurationRepository
```

`ConfigurationInput` copies the service and dependency lists when the view submits the draft, giving
the worker a snapshot of the form. `ServiceInput` keeps numeric fields as text so the interactor can
parse them and report which field or service needs correction.

### Domain model

```mermaid
classDiagram
    direction LR
    class MonitoredSystem {
        +getId() UUID
        +getName() String
        +getServices() List~Service~
        +getDependencies() List~Dependency~
    }
    class Service {
        +getId() UUID
        +getSystemId() UUID
        +getName() String
    }
    class MonitoringTarget {
        +getMethod() Method
        +getEndpoint() Optional~URI~
        +getContainerId() Optional~String~
    }
    class MonitoringPolicy {
        +getCheckInterval() Duration
        +getTimeout() Duration
        +getFailureThreshold() int
        +getRecoveryThreshold() int
    }
    class Dependency {
        +getId() UUID
        +getDependentServiceId() UUID
        +getRequiredServiceId() UUID
    }

    MonitoredSystem "1" *-- "0..*" Service
    MonitoredSystem "1" *-- "0..*" Dependency
    Service "1" *-- "1" MonitoringTarget
    Service "1" *-- "1" MonitoringPolicy
    Dependency ..> Service : refers to two service IDs
```

A system owns its service and dependency lists. Each service records its owning system ID, and each
dependency stores the IDs of the dependent and required services. Names are display values. Editing
a service name leaves its relationships intact because the links refer to IDs.

### Swing components and shared configuration

```mermaid
classDiagram
    direction LR
    class Sentinel
    class ConfigurationView
    class ServiceEditor
    class SentinelStyle
    class ConfigurationController
    class ConfigurationPresenter
    class ConfigurationViewModel
    class ConfigurationDraft
    class ConfigurationRepository
    class ConfigurationReader {
        <<interface>>
        +findBySystemId(UUID) Optional~ConfigurationSnapshot~
    }
    class ConfigurationRepositoryReader
    class MonitoringView
    class IncidentView

    Sentinel --> ConfigurationPresenter : wires presenter
    Sentinel --> ConfigurationViewModel : observes saved roster
    ConfigurationPresenter --> ConfigurationViewModel : publishes results
    ConfigurationView --> ConfigurationViewModel : observes results
    ConfigurationView --> ConfigurationDraft : edits the unsaved service map
    Sentinel --> MonitoringView : supplies saved systems
    Sentinel --> IncidentView : supplies system IDs and names
    ConfigurationView --> ConfigurationController : submits draft
    ConfigurationView --> ServiceEditor : opens service dialog
    ConfigurationView --> SentinelStyle : uses UI styles
    ConfigurationRepositoryReader ..|> ConfigurationReader
    ConfigurationRepositoryReader --> ConfigurationRepository
```

There are two paths out of UC1. The Swing callback keeps the system pickers current. The shared read
adapter retrieves a saved configuration by ID when a use case needs the system's current services
or dependencies.

## Sequence diagrams

### Load saved systems

```mermaid
sequenceDiagram
    participant Editor as ConfigurationView
    participant Controller as ConfigurationController
    participant UC1 as ConfigurationInteractor
    participant Store as ConfigurationRepository
    participant Presenter as ConfigurationPresenter
    participant Model as ConfigurationViewModel
    participant Tabs as Sentinel shareConfiguration

    Editor->>Controller: Load on connect or Reload
    Controller->>UC1: Run loadSystems on the configuration worker
    UC1->>Store: findAll
    alt Directory can be listed or has not been created
        Store-->>UC1: Valid systems and skipped filenames
        UC1->>Presenter: presentSystems
        Presenter->>Model: Publish SYSTEMS on the Swing EDT
        Model-->>Editor: Load the selected system and show any skip warning
        Model-->>Tabs: Notify the roster observer
        Tabs->>Tabs: Refresh Monitor and Incidents system pickers
    else Repository cannot list the directory
        Store-->>UC1: ConfigurationStoreException
        UC1->>Presenter: presentError
        Presenter->>Model: Publish ERROR on the Swing EDT
        Model-->>Editor: Show the load error
    end
```

The Configure tab keeps the previously selected system if that ID is still present after a reload.
Otherwise it selects the first saved system or opens a blank draft. A new installation without a
systems directory starts with an empty roster.

### Validate and save a draft

```mermaid
sequenceDiagram
    actor Developer
    participant Editor as ConfigurationView
    participant Controller as ConfigurationController
    participant UC1 as ConfigurationInteractor
    participant Store as ConfigurationRepository
    participant Presenter as ConfigurationPresenter
    participant Model as ConfigurationViewModel
    participant Tabs as Sentinel shareConfiguration

    Developer->>Editor: Save configuration
    Editor->>Controller: Submit the complete ConfigurationInput
    Controller->>UC1: Run save on the configuration worker
    UC1->>UC1: Parse service settings and construct domain objects
    alt Validation fails
        UC1->>Presenter: presentError
        Presenter->>Model: Publish ERROR on the Swing EDT
        Model-->>Editor: Show validation error and keep the draft
    else Draft is valid
        UC1->>Store: Replace the saved system by ID
        alt Save succeeds
            Store-->>UC1: Write completed
            UC1->>Presenter: presentSaved
            Presenter->>Model: Publish SAVED on the Swing EDT
            Model-->>Editor: Reopen the saved version
            Model-->>Tabs: Notify the roster observer
            Tabs->>Tabs: Update Monitor and Incidents
        else Save fails
            Store-->>UC1: ConfigurationStoreException
            UC1->>Presenter: presentError
            Presenter->>Model: Publish ERROR on the Swing EDT
            Model-->>Editor: Show write error and keep the draft
        end
    end
```

The repository returns before the interactor publishes success. This ordering means the other tabs
receive configurations that have been saved. When either validation or storage fails, the editor
reenables its controls so the developer can correct the draft or retry the save.

### Pass a saved update to Monitor and Incidents

```mermaid
sequenceDiagram
    participant App as Sentinel shareConfiguration
    participant Incidents as IncidentView
    participant Monitor as MonitoringView
    participant Sessions as MonitoringController
    App->>Incidents: showSavedSystem with system ID and name
    Incidents->>Incidents: Update the picker and keep the selected ID
    App->>Monitor: showSavedSystem with the complete system
    Monitor->>Monitor: Replace one roster entry by system ID
    Monitor->>Sessions: Reconcile active services with the saved roster
    Sessions-->>Monitor: Report how many sessions stopped
    Monitor->>Monitor: Restore available system and service selections by ID
```

The editor has already reopened the saved draft when these two notifications run. Each callback
runs on the EDT.

## Drafts, validation and identity

### Editing the draft

`ConfigurationView` holds the last saved version and the editable name and description fields.
The interface adapter `ConfigurationDraft` holds the editable service map and removes the dependencies
of a deleted service. The view delegates the removal and redraws the map. Selecting a different
system, creating a new draft, reloading, or closing the window can discard an unsaved draft.
The view asks before it discards changes. If the developer declines, it keeps the existing draft.
The panel delegates its dialogs to `ConfigurationDialogs`. The desktop uses `SwingConfigurationDialogs`,
and the headless checks can record warnings and errors and provide answers to confirmation prompts.

`ServiceEditor` returns an optional `ServiceInput`. Cancelling leaves the draft alone. The add dialog
uses a new UUID and the edit dialog reuses the current service's UUID. The target label changes with the
selected monitoring method. The Services and Dependencies panels use the current draft names, so a
rename appears in both places before the configuration is saved. The README explains why the form
assembles the request data directly. [Architecture trade-offs](../README.md#architecture-trade-offs)

A new service defaults to HTTP with a 10,000 ms interval, a 2,000 ms timeout, a failure threshold of
three, and a recovery threshold of two. Editing an existing service opens its saved or draft values.

For the dependency `Orders API → Inventory`, the API is the dependent and Inventory is required.
Removing either service from the draft removes that edge before save. Opposite edges represent
different directions. The model permits cycles of two or more services, which the later use cases
must account for when traversing the graph.

### Validation rules

| Input | Where it is checked | Rule |
| --- | --- | --- |
| System and service names | `MonitoredSystem`, `Service` | Names are trimmed and must contain text. Service names are unique within a system, ignoring case. |
| Service IDs | `MonitoredSystem` | Each ID is unique within the system, and each service belongs to that system. |
| HTTP target | `ConfigurationInteractor`, `MonitoringTarget` | Use HTTP or HTTPS with a host. An explicit port must be valid. Credentials and fragments are rejected. |
| Docker target | `MonitoringTarget` | The container ID or name must contain text. |
| Interval and timeout | `ConfigurationInteractor`, `MonitoringPolicy` | Positive milliseconds that convert exactly to a supported whole number of nanoseconds. |
| Failure and recovery thresholds | `ConfigurationInteractor`, `MonitoringPolicy` | Positive whole numbers. UC2 applies these thresholds to observations. |
| Dependency endpoints | `Dependency`, `MonitoredSystem` | A service cannot point to itself. Both endpoint IDs must belong to the current system. |
| Dependency identity | `MonitoredSystem` | Dependency IDs and ordered endpoint pairs are unique within the system. |

The view catches self-dependencies when an edge is added. On save, the entity constructors apply the
same invariants used when loading a file. They also catch whole-system problems such as duplicate
service names or duplicate edges. A valid system may contain zero services while it is being set up.

## JSON persistence

### How a file represents a system

Each file lives at `~/.sentinel/systems/<system-id>.json`. The UUID inside the file must match the
filename. A saved record contains the system's `id`, `name`, `description`, `services`, and
`dependencies`. Service entries store `method`, `target`, `interval`, `timeout`,
`failureThreshold`, and `recoveryThreshold` alongside the service ID and name.

For example, this saved system has one HTTP service. The form shows 500 ms and 100 ms. JSON stores
the corresponding durations as `PT0.5S` and `PT0.1S`.

```json
{
  "id": "18a60d50-23ba-49f8-951f-4e7a50f77c94",
  "name": "Orders",
  "description": "Local development",
  "services": [
    {
      "id": "2fa5b893-f4bc-410c-9cbe-bd42dc10bd73",
      "name": "Orders API",
      "method": "HTTP",
      "target": "http://localhost:8080/health",
      "interval": "PT0.5S",
      "timeout": "PT0.1S",
      "failureThreshold": 2,
      "recoveryThreshold": 2
    }
  ],
  "dependencies": []
}
```

A dependency entry has its own ID, `dependentServiceId`, and `requiredServiceId`. When the repository
reads a service entry, it reconstructs the service's owning system ID from the containing file.

### Replacement and read failures

`JsonConfigurationRepository.save` writes the complete JSON to a temporary file in the same directory
and uses an atomic move to replace the original. It attempts to delete the temporary file if the
write or move fails. The same system ID keeps the filename stable through edits.

| Situation | Result |
| --- | --- |
| The systems directory has not been created | Loading returns an empty roster. The first save creates the directory. |
| A configuration file is malformed or its ID conflicts with its filename | Loading the roster skips the invalid file and reports its filename. |
| The repository cannot list the directory | Configure shows a load error. |
| A system ID has no file | A direct lookup returns an empty result. |
| A directly requested file is unreadable | A direct lookup raises `ConfigurationStoreException` so the caller can distinguish missing from unreadable. |
| A save fails | Configure reports the write error and leaves the draft available for retry. |

Roster loads sort systems by name and then ID. When a single file is bad, listing the remaining
systems lets developers keep working while the warning identifies the file that needs attention.

## Cross-use-case integration

On startup or reload, `Sentinel.shareConfiguration` distributes the complete roster. After a save, it
distributes the one system that changed by ID. The other systems stay in each tab's picker.

### Monitor

`MonitoringView` receives the full `MonitoredSystem` and its `Service` values. The selected service
provides the check target and monitoring policy when a developer starts monitoring or requests a
one-off check. The view tries to preserve the selected system and service by ID as the roster changes.

`MonitoringController.reconcileServices` compares active sessions against the new roster. A removed
service or a change to its name, target, or policy stops the old session. The view tells the developer
to start monitoring again with the saved settings. See the [UC2 architecture guide](uc2-service-health-monitoring.md)
for its scheduling and health rules.

### Incidents & Recovery

`IncidentView` receives system IDs and display names for the picker. Selecting a system passes its ID
to the incident controller. A rename therefore appears in the picker while the same ID still identifies
the associated incident history.

For diagnosis or recovery, `ConfigurationRepositoryReader` adapts the UC1 repository to the shared
`ConfigurationReader` port. It returns a configuration snapshot for the requested ID and translates
repository failures into `IncidentDataException`. This keeps JSON and the Configure editor outside the
investigation and recovery use cases. See the [UC3 architecture guide](uc3-investigate-incident.md)
and [UC4 architecture guide](uc4-recover-service.md).

## Design decisions and tradeoffs

### Separate form input from saved state

The view keeps editable text and draft lists. The interactor turns those into validated domain values.
This gives the developer a chance to correct incomplete fields and keeps file writes downstream of
validation. The mapping is explicit in both directions, which also means a new configuration field
must be updated in the form, input, domain and persistence code that needs it.

### Keep one repository contract

`ConfigurationInteractor` works through `ConfigurationRepository` and reports through
`ConfigurationOutputBoundary`. The JSON repository and presenter implement those contracts at the
edges. This applies dependency inversion and gives tests small interfaces to replace. The shared read
adapter exposes the narrower lookup capability used by investigation and recovery.

### Keep I/O off the Swing event thread

`Sentinel` creates a single-thread configuration worker. The controller submits requests there, which
serializes those operations within the application. The presenter uses `SwingUtilities.invokeLater`
to update Swing on the EDT. Configure disables conflicting actions while work is in progress, and
the window asks Configure whether it can close before shutting down the worker.

### Publish state through the Observer pattern

`ConfigurationPresenter` calls `ConfigurationViewModel` through an injected `Executor`. The default
queues publication on the Swing EDT. A unit test can supply a queue or a direct executor and verify
the published state without starting Swing. The model exposes `SYSTEMS`, `SAVED`, and `ERROR` events
through `addPropertyChangeListener` and `removePropertyChangeListener`. Configure observes all three.
`Sentinel` listens for roster updates and forwards them to the other tabs.

The Swing panel still owns the editable draft and confirmation dialogs. The model publishes the
results of completed requests so the presenter can be tested independently of any Swing widget.

### Share saved results at the composition root

`Sentinel` knows about the three concrete views and forwards the configuration presenter result to them.
This keeps one source for the roster and means the panels can present different parts of the same saved
system. The tradeoff is that adding another consumer requires a wiring change in `Sentinel`.

## Testing and manual verification

| Check | What it verifies |
| --- | --- |
| [`ConfigurationInteractorChecks`](../src/test/java/use_case/configure_monitored_system/ConfigurationInteractorChecks.java) | Successful edits, draft validation, skipped-file output, and retry after a storage error. |
| [`JsonConfigurationRepositoryChecks`](../src/test/java/data_access/configuration/JsonConfigurationRepositoryChecks.java) | JSON round trips and replacements, directory and file errors, and loading good files alongside invalid ones. |
| [`ConfigurationPresenterChecks`](../src/test/java/interface_adapter/configure_monitored_system/ConfigurationPresenterChecks.java) | Named notifications, listener removal, retries with identical errors, and presenter delivery through a test executor. |
| [`ConfigurationSharingChecks`](../src/test/java/app/ConfigurationSharingChecks.java) | Loading, adding, and editing a system updates Monitor and Incidents. It checks that a rename preserves the system ID, service updates reach Monitor, and Incidents requests the same ID after a rename. |

The sharing check exercises the real Swing panels, controller, interactor, presenter and JSON storage
in headless mode. It uses a temporary data directory and records which system the incident tab
requests. It starts no checks against HTTP endpoints and requires no Docker daemon.

Compile the checks from the repository root.

```sh
mvn test-compile dependency:copy-dependencies
```

On Windows, use a semicolon-separated classpath. Quoting the classpath keeps it together in PowerShell
and Command Prompt.

```powershell
java -Djava.awt.headless=true -cp "target/classes;target/test-classes;target/dependency/*" app.ConfigurationSharingChecks
```

On macOS and Linux, use a colon-separated classpath.

```sh
java -Djava.awt.headless=true -cp "target/classes:target/test-classes:target/dependency/*" app.ConfigurationSharingChecks
```

Use the same classpath with `use_case.configure_monitored_system.ConfigurationInteractorChecks` or
`data_access.configuration.JsonConfigurationRepositoryChecks` to run the other UC1 checks.

Run all UC1 checks from the repository root with Maven's test classpath.

```sh
mvn test-compile exec:java "-Dexec.mainClass=use_case.configure_monitored_system.ConfigurationCheckSuite" "-Dexec.classpathScope=test"
```

The suite includes domain invariants, exact input boundaries, strict JSON import and repair,
worker and UI dispatch ordering, editor interactions, and the demo configuration. The
[README test table](../README.md#run-the-checks) lists the individual entry points.

### Walk through it in Sentinel

1. Add an HTTP service and a Docker service and create a directed dependency between them.
2. Try to save with an invalid HTTP URL. Confirm that the form shows an error and keeps the draft.
3. Correct the URL and save. Check that Monitor offers the two services and Incidents & Recovery offers
   the saved system.
4. Rename the system and one service, then save again. Check that the pickers show the new names and
   the dependency label uses the renamed service.
5. Close and reopen Sentinel. Confirm that the system, both targets, and the dependency are restored.

## Current limits

- Saving validates the form and domain rules. UC2 checks whether an HTTP service is reachable or a
  Docker container exists when monitoring runs.
- The System Map displays service and dependency lists. Dependency arrows are conveyed through text
  such as **Orders API depends on Inventory**.
- The Configure tab supports removing services and dependencies from a system. There is no action to
  delete an entire saved system from the tab.
- The repository stores local JSON and the configuration worker serializes operations within one app
  instance. There is no coordination for simultaneous edits from separate Sentinel processes.

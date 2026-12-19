# Detector

## Role

Detector is an independent Android observer. It runs outside the MFLGA Xposed scope and records signal changes in a local timeline.

Entry points:

```text
detector/src/main/java/com/mflga/detector/DetectorActivity.java
detector/src/main/java/com/mflga/detector/MonitorService.java
detector/src/main/java/com/mflga/detector/Signal.java
detector/src/main/java/com/mflga/detector/Timeline.java
```

## Signals

Detector evaluates these signals:

| Group | Signals |
| --- | --- |
| Binder | `service_fl_ml`, `service_fl_mw`, `service_fl_na`, `service_fl_xp` |
| System | `fl.xposed.status`, `/data/fl` |
| Location | `Location.isMock()` |
| Package | Fake Location and FL-XP installation and version |

Binder checks call `ServiceManager.checkService` through reflection. The settings check reads `Settings.Global`. The directory check uses `Os.stat`. The location check requests fresh location updates and tracks marked samples inside a short elapsed time window.

Each signal returns a typed result with a status, reason, and optional detail. `SignalPanel` groups results for the current view. `Timeline` persists the latest snapshot and records changes between snapshots in an SQLite database. History pagination and clear operations run independently from current signal collection.

## Monitoring

`MonitorService` runs as a location foreground service after the user grants location access. It samples location providers, evaluates the full signal set, and stores changes through `Timeline`. The activity reads current results and recent events from the same local store.

The app requests location permission and checks the Android location switch before monitoring. Notification permission controls the foreground notification on Android versions that require it. Coordinates stay in the local observation store.

## Storage

`Timeline` stores `timeline.db` in Detector's private application directory through `SQLiteOpenHelper`. The app uses no shared storage, external files, or diagnostic dumps. The Clear history action deletes event rows and leaves current readings and monitoring state intact.

## Build and checks

Build and run the domain checks:

```powershell
\.\gradlew.bat --console=plain --offline --no-daemon --max-workers=4 `
  :detector:check :detector:assembleDebug
```

The `check` task runs:

```text
checkHistoryPeriods
checkSignals
lint
```

The domain checks compile `HistoryPeriods.java` and `Signal.java` with their tests in `detector/src/domainTest/java/`. These are standalone Java programs, not JUnit tests or Android instrumentation tests.

## Device use

Install Detector as a standalone APK, launch it, and grant location access. Run the baseline before enabling Xposed or KernelSU. Repeat the same observation after each component change.

Record these values for each run:

- device build and kernel
- Vector and KernelSU versions
- Fake Location and FL-XP versions
- Detector APK SHA-256
- boot identity
- current signal result and reason
- recent timeline events

Detector reports evidence for each signal. A denied query, unavailable provider, missing timestamp, and observed absence have separate result reasons. Review the reason before drawing a conclusion from the summary.

# MFLGA Documentation

MFLGA contains three components and one reverse engineering record. This page is the entry point for maintainers and testers.

## Documents

| Document | Scope |
| --- | --- |
| [Xposed integration](xposed.md) | Runtime hooks, Binder bridge, logging, and acceptance checks |
| [KernelSU module](ksu.md) | Process scoped `/data/fl` view and module lifecycle |
| [Detector](detector.md) | Signal collection, history, background monitoring, and test model |
| [Fake Location reverse engineering](fake-location.md) | FL and FL-XP package, Binder, settings, and payload findings |

## Repository layout

```text
detector/              Android application
  src/main/            Application sources and resources
  src/domainTest/      Standalone Java checks
xposed/                Android application for LibXposed
ksu/                   KernelSU module (not a Gradle subproject)
docs/                  Technical documentation and README assets
gradle/                Version catalog and Gradle wrapper
```

## Prerequisites

- JDK 17
- Android SDK platform 36
- Android build tools 36.0.0
- A local Gradle wrapper and dependency cache
- `adb` for device work
- Vector or another LibXposed-compatible framework for Xposed acceptance
- KernelSU for KernelSU acceptance

The repository targets arm64 Android devices. The build uses the Gradle wrapper. The commands below use PowerShell and the local cache.

## Local build

Run the checks and build both Debug APKs:

```powershell
\.\gradlew.bat --console=plain --offline --no-daemon --max-workers=4 `
  :xposed:testDebugUnitTest :detector:testDebugUnitTest :detector:check `
  :xposed:assembleDebug :detector:assembleDebug
```

Build unsigned Release APKs:

```powershell
\.\gradlew.bat --console=plain --offline --no-daemon --max-workers=4 `
  :xposed:assembleRelease :detector:assembleRelease
```

Build a Debug KernelSU package:

```powershell
$hash = (git rev-parse --short=7 HEAD).Trim()
\.\ksu\build.ps1 `
  -OutputPath ".\mflga-ksu-debug-0.1.0-$hash.zip" `
  -Version 0.1.0 `
  -BuildType debug `
  -GitHash $hash
```

Build a Release KernelSU package:

```powershell
\.\ksu\build.ps1 `
  -OutputPath .\mflga-ksu-release-0.1.0.zip `
  -Version 0.1.0 `
  -BuildType release
```

Outputs:

```text
xposed/build/outputs/apk/debug/xposed-debug.apk
xposed/build/outputs/apk/release/xposed-release-unsigned.apk
detector/build/outputs/apk/debug/detector-debug.apk
detector/build/outputs/apk/release/detector-release-unsigned.apk
```

Debug Android packages append the seven character Git revision to `versionName`. Detector shows the revision in its header. Release APKs use the component version. KernelSU follows the same version rule in `module.prop`.

## Signing

Generate four long lived JKS files. Keep one Debug key and one Release key for each APK:

```text
mflga-xposed-debug.jks
mflga-xposed-release.jks
mflga-detector-debug.jks
mflga-detector-release.jks
```

Create each file with `keytool` and enter the store and key passwords interactively:

```powershell
keytool -genkeypair -v -storetype JKS `
  -keystore mflga-xposed-release.jks `
  -alias mflga-xposed-release `
  -keyalg RSA -keysize 4096 -validity 10000
```

Use a distinct alias and password for each key. Keep the JKS files offline and store Base64 encoded copies plus their passwords in GitHub Actions secrets. The Release workflow reads them from the `release` environment. The Debug workflow reads its keys only for pushes to `main`. Pull request jobs use the runner's default Android Debug key.

Release environment secrets:

```text
MFLGA_XPOSED_RELEASE_KEYSTORE_B64
MFLGA_XPOSED_RELEASE_STORE_PASSWORD
MFLGA_XPOSED_RELEASE_KEY_ALIAS
MFLGA_XPOSED_RELEASE_KEY_PASSWORD
MFLGA_DETECTOR_RELEASE_KEYSTORE_B64
MFLGA_DETECTOR_RELEASE_STORE_PASSWORD
MFLGA_DETECTOR_RELEASE_KEY_ALIAS
MFLGA_DETECTOR_RELEASE_KEY_PASSWORD
```

Debug repository secrets use the same names with `RELEASE` replaced by `DEBUG`.

The workflow aligns each APK, signs it with `apksigner`, verifies the certificate, and calculates the final SHA-256. The published APK names omit `unsigned`. KernelSU ZIPs use archive permissions and SHA-256 checksums; APK signing does not apply to them.

## Local deployment

Check the device, then install the APKs:

```powershell
adb devices
adb install -r .\xposed\build\outputs\apk\debug\xposed-debug.apk
adb install -r .\detector\build\outputs\apk\debug\detector-debug.apk
adb push .\mflga-ksu-debug-<sha>.zip /sdcard/Download/
```

Enable MFLGA in the Xposed manager, select the documented scope, and reboot. Import the KernelSU ZIP from KernelSU Manager, enable the module, and reboot. Open Detector after the reboot and grant location access when prompted.

## Tests

Run the complete local verification set:

```powershell
\.\gradlew.bat --console=plain --offline --no-daemon --max-workers=4 `
  :xposed:testDebugUnitTest :detector:testDebugUnitTest :detector:check `
  :xposed:assembleDebug :detector:assembleDebug `
  :xposed:assembleRelease :detector:assembleRelease
```

`detector:check` runs `checkHistoryPeriods`, `checkSignals`, and Android lint. Use `aapt2 dump badging` to inspect package names and version metadata.

For a device run, clear the log, start Fake Location, and capture the module trace:

```powershell
adb logcat -c
adb shell monkey -p com.lerist.fakelocation 1
adb shell service list
adb logcat -d -v threadtime -s MFLGA MFLGA-BROKER
```

Use the component documents for the full acceptance matrix. Record the device build, kernel, framework, component versions, boot identity, and APK hashes for every run.

## CI and delivery

Pushes to `main` and pull requests targeting `main` run the Debug workflow. It builds Xposed, Detector, and KernelSU, then uploads one artifact containing the three packages and `SHA256SUMS`.

The Release workflow uses manual dispatch on `main`. It builds the three Release packages, signs both APKs with the `release` environment secrets, verifies each signature with `apksigner`, and creates a GitHub Release with the three files as separate assets. The main branch Debug workflow signs its APKs with stable Debug keys. Pull request builds use the Android Debug signing path and do not access signing secrets.

Routine development uses CI artifacts. Local deployment remains the direct device acceptance path described above.

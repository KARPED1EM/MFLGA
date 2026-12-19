# Xposed Integration

## Role

The Xposed module applies the MFLGA runtime policy inside selected Android processes. It uses the LibXposed API and keeps all state in process memory.

Entry point: `xposed/src/main/java/com/mflga/xposed/MflgaModule.java`

## Scope

The module declares this LibXposed scope:

```text
system
com.lerist.fakelocation
com.lerist.fakelocation.common.xposed
com.android.providers.settings
com.android.phone
```

The Xposed scope covers the framework, FL, FL-XP, SettingsProvider, and the phone process. Detector and ordinary client applications run outside that scope. The current Android floor is API 31.

## Runtime paths

### Package policy

The module observes the obfuscated FL policy class during class loading. After the class resolves, it hooks `isAllowMockPackage(String, String)`. A non null package name returns `true`. A null package name returns `false`. The temporary class loading hooks are removed after installation.

This path bypasses the FL package deny decision. It leaves the FL package, its local data, and its remote configuration unchanged.

### Location provenance

In `system_server`, the module hooks `Location.writeToParcel(Parcel, int)` and clears the mock marker on the live `Location` object immediately before parceling. Coordinates and timestamps travel through the original framework path.

### FL-XP status view

The SettingsProvider hook watches `fl.xposed.status`. System UIDs, FL, and FL-XP read the regular setting. Other callers receive an absent setting through the affected `SettingsState$Setting` read path. The stored value and the FL-XP writer remain under FL-XP control.

### Binder bridge

The bridge covers these service names:

```text
service_fl_ml
service_fl_mw
service_fl_na
service_fl_xp
```

`ServiceBrokerHooks` installs hooks for `ServiceManager.addService`, `getService`, `checkService`, and `getServiceOrThrow` in `system_server`, FL, FL-XP, and the phone process.

`BinderBrokerClient` binds to the explicit `BinderBrokerService` component with `BIND_AUTO_CREATE`. The client sends the original Binder handle to the broker during publication. The broker stores the handle, links it to death, and returns it to authorized consumers.

Publisher identities:

```text
com.lerist.fakelocation
com.lerist.fakelocation.common.xposed
```

Consumer identities:

```text
com.lerist.fakelocation
com.lerist.fakelocation.common.xposed
com.android.phone
```

Authorization uses Binder caller UID, package ownership, and Android user identity. System UID participates in the system path. A missing broker connection, failed authorization, dead handle, or transport error continues through the original ServiceManager path. The client keeps live handles in process memory and retries broker connection five times with increasing delays.

## Logging

The module logs general events with `MFLGA` and Binder events with `MFLGA-BROKER`:

```powershell
adb logcat -v threadtime -s MFLGA MFLGA-BROKER
```

Useful Binder records include hook installation, caller identity, authorization, registration, lookup, cache hits, Binder death, reconnect, and public path recovery.

The module writes no persistent files. Runtime state stays in memory and diagnostics use Android's system log.

## Build and acceptance

Build the Debug APK with:

```powershell
\.\gradlew.bat --console=plain --offline --no-daemon --max-workers=4 `
  :xposed:testDebugUnitTest :xposed:assembleDebug
```

Acceptance requires these observations on one boot:

1. FL and FL-XP register the four services through the broker.
2. Public service enumeration omits the private FL service names.
3. FL and the phone process fetch the original handles and complete their normal transactions.
4. Broker restart triggers reconnect and publisher re-registration.
5. FL process restart and phone process restart preserve normal operation.
6. Module disable and uninstall followed by reboot restore the baseline path.

Record public service output, Binder logs, FL behavior, phone process behavior, and the exact component hashes. A build result supplies package evidence. Device acceptance supplies runtime evidence.

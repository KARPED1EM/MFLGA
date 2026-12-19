# KernelSU Module

## Role

The KernelSU module gives ordinary application processes a private mount namespace view of `/data`. The view hides `/data/fl` while the source directory remains available to trusted FL processes and the system.

The module uses `skip_mount`. KernelSU loads the service while system files retain their original state. The entry points are:

```text
ksu/module/service.sh
ksu/module/bin/mflga-daemon.sh
ksu/module/bin/mflga-mount.sh
ksu/module/bin/mflga-unmount.sh
```

## Namespace policy

The daemon scans the process table once per second. It applies the private view to application UIDs at or above `10000`, skips system packages from PackageManager, and skips these trusted process names:

```text
system_server
com.android.phone
com.lerist.fakelocation
com.lerist.fakelocation:*
com.lerist.fakelocation.common.xposed
com.mflga.xposed
```

The daemon also skips namespaces already using an OverlayFS `/data` mount, limits four concurrent setup operations, and keeps at most 32 active namespaces.

## Mount construction

For each eligible mount namespace, `mflga-mount.sh`:

1. Creates a private mount root under the protected workspace.
2. Bind mounts `/data` as the lower tree.
3. Creates a protected workspace under `/data/adb/mflga_ksu/workspaces/<namespace>`.
4. Builds an OverlayFS merged tree with per namespace upper and work directories on the data filesystem, preserving `/data` capacity reporting.
5. Reattaches existing `/data` directory mountpoints outside `/data/fl`.
6. Reattaches `/data/user` and `/data/user_de` from the lower tree so application writes retain their normal persistence.
7. Creates an OverlayFS whiteout for `fl`.
8. Bind mounts the merged tree over `/data` inside the target namespace.
9. Verifies that `/data/fl` is absent from the target namespace.

The source directory and its bytes remain unchanged. Namespace state lives under `/dev/mflga-ksu`; mount storage lives in the protected workspace. The daemon keeps one upper layer below 256 MB, caps the aggregate at 512 MB, requires 1 GB of free `/data` space before creating a namespace, removes stale workspaces, and unmounts a namespace when its upper layer exceeds the per namespace cap. The module log remains under the module directory.

## Lifecycle

`service.sh` starts the daemon after KernelSU service initialization. The daemon records start, skip, apply, failure, and stale namespace cleanup events in `log/mflga-ksu.log`.

The uninstaller uses `mflga-unmount.sh` to detach owned namespace mounts and removes MFLGA metadata. A process restart creates a fresh decision for its mount namespace.

## Build

Build a Debug ZIP:

```powershell
$hash = (git rev-parse --short=7 HEAD).Trim()
\.\ksu\build.ps1 `
  -OutputPath ".\mflga-ksu-debug-$hash.zip" `
  -Version 0.1.0 `
  -BuildType debug `
  -GitHash $hash
```

Build a Release ZIP:

```powershell
\.\ksu\build.ps1 `
  -OutputPath .\mflga-ksu-release-0.1.0.zip `
  -Version 0.1.0 `
  -BuildType release
```

The build validates `module.prop`, keeps shell entries executable, rejects CRLF in shell and property files, and verifies the archive after creation.

## Acceptance

Install the ZIP through KernelSU Manager, enable it, and reboot. Verify the following with the same boot identity:

1. An ordinary application sees `/data/fl` as absent through `stat`, `lstat`, `access`, and `readlink`.
2. FL, FL-XP, `system_server`, and the phone process retain access to their required payload paths.
3. Detector application data remains readable.
4. FL simulation, Binder transactions, and process restarts complete normally.
5. Disable, uninstall, and reboot restore the original `/data` view.
6. The source `/data/fl` tree remains byte-identical after the run.

The module is a separate product. Xposed remains usable when KernelSU is absent.

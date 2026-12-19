#!/system/bin/sh

set -u

MODDIR=${0%/*}
BB=/data/adb/ksu/bin/busybox
MODULE_ROOT=${MODDIR%/bin}
LOG_DIR="$MODULE_ROOT/log"
LOG_FILE="$LOG_DIR/mflga-ksu.log"
STATE_ROOT=/dev/mflga-ksu
STATE_DIR="$STATE_ROOT/namespaces"
INFLIGHT_DIR="$STATE_ROOT/inflight"
PROCESS_LIST="$STATE_ROOT/processes"
SYSTEM_PACKAGES="$STATE_ROOT/system-packages"
LOCK_FILE="$STATE_ROOT/daemon.lock"
WORK_ROOT=/data/adb/mflga_ksu/workspaces
SCAN_INTERVAL=1
MAX_INFLIGHT=4
MAX_ACTIVE=32
MAX_UPPER_KB=262144
MAX_TOTAL_UPPER_KB=524288
MIN_DATA_AVAILABLE_KB=1048576
LOG_LIMIT=262144
PACKAGE_READY_ATTEMPTS=60
PACKAGE_READY_INTERVAL=1

log() {
    if [ -f "$LOG_FILE" ]; then
        log_size=$($BB wc -c < "$LOG_FILE")
        [ "$log_size" -lt "$LOG_LIMIT" ] || $BB mv "$LOG_FILE" "$LOG_FILE.1"
    fi
    $BB printf '%s daemon %s\n' "$($BB date '+%Y-%m-%dT%H:%M:%S%z')" "$*" >> "$LOG_FILE"
}

is_number() {
    case "$1" in
        ''|*[!0-9]*) return 1 ;;
        *) return 0 ;;
    esac
}

is_trusted_process() {
    case "$1" in
        system_server|zygote*|usap*|'<pre-initialized>'|android.process.*|com.android.launcher|com.android.systemui|com.android.settings|com.android.permissioncontroller|com.android.packageinstaller|com.android.phone|com.lerist.fakelocation|com.lerist.fakelocation.common.xposed|com.mflga.xposed)
            return 0
            ;;
        *)
            return 1
            ;;
    esac
}

is_system_package() {
    [ -s "$SYSTEM_PACKAGES" ] && $BB grep -qx "$1" "$SYSTEM_PACKAGES"
}

remove_namespace_state() {
    namespace=$1
    "$BB" rm -rf "$STATE_DIR/$namespace" "$INFLIGHT_DIR/$namespace" "$WORK_ROOT/$namespace"
}

workspace_in_use() {
    workspace=$1
    for proc in /proc/[0-9]*; do
        "$BB" grep -q "upperdir=$workspace/upper" "$proc/mountinfo" 2>/dev/null && return 0
    done
    return 1
}

workspace_total_kb() {
    total=0
    for upper in "$WORK_ROOT"/*/upper; do
        [ -d "$upper" ] || continue
        size=$($BB du -sk "$upper" 2>/dev/null | $BB awk 'NR == 1 { print $1 }')
        is_number "$size" || continue
        total=$((total + size))
    done
    echo "$total"
}

has_workspace_headroom() {
    available=$($BB df -k /data 2>/dev/null | $BB awk 'NR == 2 { print $4 }')
    total=$(workspace_total_kb)
    is_number "$available" && is_number "$total" \
        && [ "$available" -ge "$MIN_DATA_AVAILABLE_KB" ] \
        && [ "$total" -lt "$MAX_TOTAL_UPPER_KB" ]
}

prepare_workspace_root() {
    "$BB" mkdir -p "$WORK_ROOT"
    "$BB" chmod 700 "$WORK_ROOT"
    [ -d "$WORK_ROOT" ] && [ ! -L "$WORK_ROOT" ]
}

cleanup_unclaimed_workspaces() {
    for workspace in "$WORK_ROOT"/*; do
        [ -d "$workspace" ] || continue
        namespace=${workspace##*/}
        is_number "$namespace" || continue
        [ -e "$STATE_DIR/$namespace" ] && continue
        workspace_in_use "$workspace" && continue
        "$BB" rm -rf "$workspace"
        log "namespace=$namespace cleanup=unclaimed-workspace"
    done
}

refresh_system_packages() {
    temporary="$SYSTEM_PACKAGES.tmp"
    if /system/bin/pm list packages -s 2>/dev/null | $BB sed 's/^package://' > "$temporary" \
            && [ -s "$temporary" ]; then
        $BB mv "$temporary" "$SYSTEM_PACKAGES"
        return 0
    fi
    $BB rm -f "$temporary"
    return 1
}

wait_for_system_packages() {
    attempt=1
    while ! refresh_system_packages; do
        [ "$attempt" -lt "$PACKAGE_READY_ATTEMPTS" ] || return 1
        log "system package list not ready attempt=$attempt/$PACKAGE_READY_ATTEMPTS"
        "$BB" sleep "$PACKAGE_READY_INTERVAL"
        attempt=$((attempt + 1))
    done
    log "system package list ready attempt=$attempt"
    return 0
}

namespace_alive() {
    target_namespace="mnt:[$1]"
    for proc in /proc/[0-9]*; do
        [ "$(readlink "$proc/ns/mnt" 2>/dev/null)" = "$target_namespace" ] && return 0
    done
    return 1
}

namespace_has_overlay() {
    proc=$1
    namespace=$2
    workspace="$WORK_ROOT/$namespace"
    "$BB" grep " /data " "$proc/mountinfo" 2>/dev/null \
        | "$BB" grep -q " - overlay overlay .*upperdir=$workspace/upper"
}

reap_stale() {
    for state in "$STATE_DIR"/*; do
        [ -d "$state" ] || continue
        namespace=${state##*/}
        [ -d "$INFLIGHT_DIR/$namespace" ] && continue
        if ! namespace_alive "$namespace"; then
            remove_namespace_state "$namespace"
            log "namespace=$namespace cleanup=stale"
        fi
    done
}

enforce_workspace_limits() {
    for state in "$STATE_DIR"/*; do
        [ -d "$state" ] || continue
        namespace=${state##*/}
        workspace="$WORK_ROOT/$namespace"
        [ -d "$workspace/upper" ] || continue
        size=$($BB du -sk "$workspace/upper" 2>/dev/null | $BB awk 'NR == 1 { print $1 }')
        is_number "$size" || continue
        [ "$size" -le "$MAX_UPPER_KB" ] || {
            result=stale
            owner_pid=$(sed -n 's/^pid=\([^ ]*\).*/\1/p' "$state/owner" 2>/dev/null)
            if is_number "$owner_pid" && [ "$(readlink "/proc/$owner_pid/ns/mnt" 2>/dev/null)" = "mnt:[$namespace]" ]; then
                result=$(cat "$MODDIR/mflga-unmount.sh" | "$BB" nsenter -t "$owner_pid" -m -- /system/bin/sh -s "$namespace" "$namespace" 2>&1) || true
                log "pid=$owner_pid namespace=$namespace cleanup=workspace-limit size_kb=$size result=$result"
            fi
            case "$result" in
                removed\ namespace=*|not-owned-mount|stale) remove_namespace_state "$namespace" ;;
            esac
        }
    done
}

apply_to_namespace() {
    pid=$1
    namespace=$2

    result=$(cat "$MODDIR/mflga-mount.sh" | "$BB" nsenter -t "$pid" -m -- /system/bin/sh -s "$namespace" "$namespace" 2>&1) || {
        remove_namespace_state "$namespace"
        log "pid=$pid uid=$uid process=$process_name namespace=$namespace result=failed detail=$result"
        return 0
    }

    printf 'pid=%s uid=%s process=%s namespace=%s\n' "$pid" "$uid" "$process_name" "$namespace" > "$STATE_DIR/$namespace/owner"
    "$BB" rm -rf "$INFLIGHT_DIR/$namespace"
    log "pid=$pid uid=$uid process=$process_name namespace=$namespace result=$result"
}

if [ ! -x "$BB" ]; then
    exit 0
fi

if [ -L "$STATE_ROOT" ] || [ -L "${WORK_ROOT%/*}" ]; then
    exit 0
fi

"$BB" mkdir -p "$STATE_DIR" "$INFLIGHT_DIR" "$LOG_DIR"
if [ -L "$STATE_ROOT" ] || [ -L "$STATE_DIR" ] || [ -L "$INFLIGHT_DIR" ]; then
    exit 0
fi
exec 9>"$LOCK_FILE"
"$BB" flock -n 9 || exit 0
"$BB" chmod 700 "$STATE_ROOT" "$STATE_DIR" "$INFLIGHT_DIR" "$LOG_DIR"
if ! prepare_workspace_root; then
    log 'result=disabled reason=workspace-root-unavailable'
    exit 0
fi
cleanup_unclaimed_workspaces
log "start version=$(sed -n 's/^version=//p' "$MODULE_ROOT/module.prop") overlay=$(grep -w overlay /proc/filesystems 2>/dev/null || echo unavailable) selinux=$(getenforce 2>/dev/null || echo unavailable)"
if ! wait_for_system_packages; then
    log 'result=disabled reason=system-package-list-unavailable'
    exit 0
fi

loop=0
while :; do
    /system/bin/ps -A -o pid,uid,args > "$PROCESS_LIST"
    [ $((loop % 60)) -ne 0 ] || refresh_system_packages || log 'system package list refresh failed; retaining previous list'
    inflight_count=$($BB find "$INFLIGHT_DIR" -mindepth 1 -maxdepth 1 -type d 2>/dev/null | $BB wc -l)
    active_count=$($BB find "$STATE_DIR" -mindepth 1 -maxdepth 1 -type d 2>/dev/null | $BB wc -l)
    while IFS=' ' read -r pid uid process_args; do
        is_number "$pid" || continue
        is_number "$uid" || continue
        [ "$uid" -ge 10000 ] || continue
        process_name=${process_args%% *}
        [ -n "$process_name" ] || continue
        package_name=${process_name%%:*}
        is_trusted_process "$package_name" && continue
        is_system_package "$package_name" && continue
        proc="/proc/$pid"
        [ -r "$proc/mountinfo" ] || continue
        namespace_link=$(readlink "$proc/ns/mnt" 2>/dev/null)
        case "$namespace_link" in
            mnt:\[*\]) namespace=${namespace_link#mnt:\[}; namespace=${namespace%\]} ;;
            *) continue ;;
        esac
        [ -d "$INFLIGHT_DIR/$namespace" ] && continue
        if [ -d "$STATE_DIR/$namespace" ]; then
            namespace_has_overlay "$proc" "$namespace" && continue
            remove_namespace_state "$namespace"
            active_count=$((active_count - 1))
        fi
        [ "$active_count" -lt "$MAX_ACTIVE" ] || continue
        has_workspace_headroom || continue
        if "$BB" grep ' /data ' "$proc/mountinfo" 2>/dev/null | "$BB" grep -q ' - overlay overlay '; then
            log "pid=$pid uid=$uid process=$process_name namespace=$namespace result=skipped reason=existing-overlay"
            continue
        fi
        [ "$inflight_count" -lt "$MAX_INFLIGHT" ] || continue
        if "$BB" mkdir "$STATE_DIR/$namespace" 2>/dev/null && "$BB" mkdir "$INFLIGHT_DIR/$namespace" 2>/dev/null; then
            apply_to_namespace "$pid" "$namespace" &
            inflight_count=$((inflight_count + 1))
            active_count=$((active_count + 1))
        else
            "$BB" rm -rf "$STATE_DIR/$namespace" "$INFLIGHT_DIR/$namespace"
        fi
    done < "$PROCESS_LIST"

    loop=$((loop + 1))
    [ $((loop % 5)) -eq 0 ] && enforce_workspace_limits
    if [ $((loop % 30)) -eq 0 ]; then
        reap_stale
        cleanup_unclaimed_workspaces
    fi
    "$BB" sleep "$SCAN_INTERVAL"
done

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
SCAN_INTERVAL=1
MAX_INFLIGHT=4
MAX_ACTIVE=32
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

reap_stale() {
    for state in "$STATE_DIR"/*; do
        [ -d "$state" ] || continue
        namespace=${state##*/}
        if ! namespace_alive "$namespace"; then
            "$BB" rm -rf "$state" "$INFLIGHT_DIR/$namespace"
            log "namespace=$namespace cleanup=stale"
        fi
    done
}

apply_to_namespace() {
    pid=$1
    namespace=$2

    result=$(cat "$MODDIR/mflga-mount.sh" | "$BB" nsenter -t "$pid" -m -- /system/bin/sh -s "$namespace" 2>&1) || {
        "$BB" rm -rf "$STATE_DIR/$namespace" "$INFLIGHT_DIR/$namespace"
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

"$BB" mkdir -p "$STATE_DIR" "$INFLIGHT_DIR" "$LOG_DIR"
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
        [ -d "$STATE_DIR/$namespace" ] && continue
        [ "$active_count" -lt "$MAX_ACTIVE" ] || continue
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
    [ $((loop % 30)) -eq 0 ] && reap_stale
    "$BB" sleep "$SCAN_INTERVAL"
done

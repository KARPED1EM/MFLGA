#!/system/bin/sh

set -u

MODDIR=${0%/*}
BB=/data/adb/ksu/bin/busybox
MODULE_ROOT=${MODDIR%/bin}
LOG_FILE="$MODULE_ROOT/log/mflga-ksu.log"
STATE_ROOT=/metadata/mflga-ksu
STATE_DIR="$STATE_ROOT/namespaces"
STORE_DIR="$STATE_ROOT/stores"
INFLIGHT_DIR="$STATE_ROOT/inflight"
PROCESS_LIST="$STATE_ROOT/processes"
TRUSTED_NS_FILE="$STATE_ROOT/trusted-namespaces"
SCAN_INTERVAL=1
MAX_INFLIGHT=4

log() {
    printf '%s daemon %s\n' "$(date '+%Y-%m-%dT%H:%M:%S%z')" "$*" >> "$LOG_FILE"
}

is_number() {
    case "$1" in
        ''|*[!0-9]*) return 1 ;;
        *) return 0 ;;
    esac
}

is_trusted_process() {
    case "$1" in
        system_server|com.android.phone|com.lerist.fakelocation|com.lerist.fakelocation:*|com.lerist.fakelocation.common.xposed|com.mflga.xposed)
            return 0
            ;;
        *)
            return 1
            ;;
    esac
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
            "$BB" rm -rf "$state" "$STORE_DIR/$namespace" "$INFLIGHT_DIR/$namespace"
            log "namespace=$namespace cleanup=stale"
        fi
    done
}

apply_to_namespace() {
    pid=$1
    namespace=$2
    store="$STORE_DIR/$namespace"

    result=$(cat "$MODDIR/mflga-mount.sh" | "$BB" nsenter -t "$pid" -m -- /system/bin/sh -s "$namespace" "$store" 2>&1) || {
        "$BB" rm -rf "$STATE_DIR/$namespace" "$INFLIGHT_DIR/$namespace" "$store"
        log "pid=$pid uid=$uid process=$process_name namespace=$namespace result=failed detail=$result"
        return 0
    }

    printf 'pid=%s uid=%s process=%s namespace=%s\n' "$pid" "$uid" "$process_name" "$namespace" > "$STATE_DIR/$namespace/owner"
    "$BB" rm -rf "$INFLIGHT_DIR/$namespace"
    log "pid=$pid uid=$uid process=$process_name namespace=$namespace result=$result"
}

if [ ! -x "$BB" ]; then
    log 'result=disabled reason=KernelSU-BusyBox-missing'
    exit 0
fi

"$BB" mkdir -p "$STATE_DIR" "$STORE_DIR" "$INFLIGHT_DIR" "$MODULE_ROOT/log"
log "start version=$(sed -n 's/^version=//p' "$MODULE_ROOT/module.prop") overlay=$(grep -w overlay /proc/filesystems 2>/dev/null || echo unavailable) selinux=$(getenforce 2>/dev/null || echo unavailable)"

loop=0
while :; do
    /system/bin/ps -A -o pid,uid,args > "$PROCESS_LIST"
    : > "$TRUSTED_NS_FILE"
    while IFS=' ' read -r trusted_pid trusted_uid trusted_args; do
        is_number "$trusted_pid" || continue
        trusted_name=${trusted_args%% *}
        is_trusted_process "$trusted_name" || continue
        trusted_link=$(readlink "/proc/$trusted_pid/ns/mnt" 2>/dev/null)
        case "$trusted_link" in
            mnt:\[*\]) trusted_namespace=${trusted_link#mnt:\[}; trusted_namespace=${trusted_namespace%\]} ;;
            *) continue ;;
        esac
        printf '%s\n' "$trusted_namespace" >> "$TRUSTED_NS_FILE"
    done < "$PROCESS_LIST"
    inflight_count=$("$BB" find "$INFLIGHT_DIR" -mindepth 1 -maxdepth 1 -type d 2>/dev/null | "$BB" wc -l)
    while IFS=' ' read -r pid uid process_args; do
        is_number "$pid" || continue
        is_number "$uid" || continue
        [ "$uid" -ge 10000 ] || continue
        process_name=${process_args%% *}
        [ -n "$process_name" ] || continue
        is_trusted_process "$process_name" && continue
        proc="/proc/$pid"
        [ -r "$proc/mountinfo" ] || continue
        namespace_link=$(readlink "$proc/ns/mnt" 2>/dev/null)
        case "$namespace_link" in
            mnt:\[*\]) namespace=${namespace_link#mnt:\[}; namespace=${namespace%\]} ;;
            *) continue ;;
        esac
        [ -d "$STATE_DIR/$namespace" ] && continue
        "$BB" grep -qx "$namespace" "$TRUSTED_NS_FILE" && continue
        if "$BB" grep ' /data ' "$proc/mountinfo" 2>/dev/null | "$BB" grep -q ' - overlay overlay '; then
            log "pid=$pid uid=$uid process=$process_name namespace=$namespace result=skipped reason=existing-overlay"
            continue
        fi
        [ "$inflight_count" -lt "$MAX_INFLIGHT" ] || continue
        if "$BB" mkdir "$STATE_DIR/$namespace" 2>/dev/null && "$BB" mkdir "$INFLIGHT_DIR/$namespace" 2>/dev/null; then
            apply_to_namespace "$pid" "$namespace" &
            inflight_count=$((inflight_count + 1))
        else
            "$BB" rm -rf "$STATE_DIR/$namespace" "$INFLIGHT_DIR/$namespace"
        fi
    done < "$PROCESS_LIST"

    loop=$((loop + 1))
    [ $((loop % 30)) -eq 0 ] && reap_stale
    "$BB" sleep "$SCAN_INTERVAL"
done

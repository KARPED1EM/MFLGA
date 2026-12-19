#!/system/bin/sh

MODDIR=${0%/*}
BB=/data/adb/ksu/bin/busybox
STATE_ROOT=/dev/mflga-ksu
STATE_DIR="$STATE_ROOT/namespaces"
WORK_ROOT=/data/adb/mflga_ksu/workspaces
LOG_FILE="$MODDIR/log/mflga-ksu.log"

umask 077

log() {
    $BB printf '%s uninstall %s\n' "$($BB date '+%Y-%m-%dT%H:%M:%S%z')" "$*" >> "$LOG_FILE"
}

if [ ! -x "$BB" ]; then
    exit 0
fi

if [ -d "$STATE_DIR" ]; then
    for state in "$STATE_DIR"/*; do
        [ -d "$state" ] || continue
        namespace=${state##*/}
        pid=''

        for proc in /proc/[0-9]*; do
            candidate=${proc##*/}
            [ "$(readlink "$proc/ns/mnt" 2>/dev/null)" = "mnt:[$namespace]" ] || continue
            pid=$candidate
            break
        done

        if [ -n "$pid" ]; then
            result=$(cat "$MODDIR/bin/mflga-unmount.sh" | "$BB" nsenter -t "$pid" -m -- /system/bin/sh -s "$namespace" "$namespace" 2>&1) || true
            log "namespace=$namespace pid=$pid cleanup=$result"
        else
            log "namespace=$namespace cleanup=stale"
        fi

        "$BB" rm -rf "$state" "$WORK_ROOT/$namespace"
    done
fi

"$BB" rmdir "$STATE_DIR" "$STATE_ROOT" 2>/dev/null || true
"$BB" rm -rf "$WORK_ROOT"

#!/system/bin/sh

MODDIR=${0%/*}
BB=/data/adb/ksu/bin/busybox
STATE_ROOT=/metadata/mflga-ksu
STATE_DIR="$STATE_ROOT/namespaces"
STORE_DIR="$STATE_ROOT/stores"
LOG_FILE="$MODDIR/log/mflga-ksu.log"

log() {
    printf '%s uninstall %s\n' "$(date '+%Y-%m-%dT%H:%M:%S%z')" "$*" >> "$LOG_FILE"
}

if [ ! -x "$BB" ] || [ ! -d "$STATE_DIR" ]; then
    exit 0
fi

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
        result=$(cat "$MODDIR/bin/mflga-unmount.sh" | "$BB" nsenter -t "$pid" -m -- /system/bin/sh -s "$namespace" "$STORE_DIR/$namespace" 2>&1) || {
            log "namespace=$namespace pid=$pid cleanup=failed detail=$result"
            continue
        }
        log "namespace=$namespace pid=$pid cleanup=$result"
    else
        log "namespace=$namespace cleanup=stale"
    fi

    "$BB" rm -rf "$state" "$STORE_DIR/$namespace"
done

"$BB" rmdir "$STATE_DIR" "$STORE_DIR" "$STATE_ROOT" 2>/dev/null || true

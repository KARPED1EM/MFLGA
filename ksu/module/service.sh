#!/system/bin/sh

umask 077

MODDIR=${0%/*}
BB=/data/adb/ksu/bin/busybox
STATE_ROOT=/dev/mflga-ksu
LOCK_FILE="$STATE_ROOT/daemon.lock"
LOG_DIR="$MODDIR/log"
LOG_FILE="$LOG_DIR/mflga-ksu.log"

if [ -L "$LOG_DIR" ] || [ -L "$LOG_FILE" ]; then
    exit 0
fi

"$BB" mkdir -p "$LOG_DIR"
if [ -L "$STATE_ROOT" ]; then
    exit 0
fi
"$BB" mkdir -p "$STATE_ROOT"
"$BB" chmod 700 "$STATE_ROOT"
"$BB" nohup "$BB" flock -n "$LOCK_FILE" -c "/system/bin/sh $MODDIR/bin/mflga-daemon.sh" \
    >> "$LOG_FILE" 2>&1 &

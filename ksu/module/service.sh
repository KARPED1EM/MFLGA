#!/system/bin/sh

umask 077

MODDIR=${0%/*}
BB=/data/adb/ksu/bin/busybox
LOG_DIR="$MODDIR/log"
LOG_FILE="$LOG_DIR/mflga-ksu.log"

if [ -L "$LOG_DIR" ] || [ -L "$LOG_FILE" ]; then
    exit 0
fi

"$BB" mkdir -p "$LOG_DIR"
"$BB" nohup /system/bin/sh "$MODDIR/bin/mflga-daemon.sh" >> "$LOG_FILE" 2>&1 &
"$BB" nohup /system/bin/sh "$MODDIR/bin/mflga-daemon.sh" >> "$LOG_FILE" 2>&1 &

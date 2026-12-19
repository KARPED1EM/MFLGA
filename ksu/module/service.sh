#!/system/bin/sh

MODDIR=${0%/*}
BB=/data/adb/ksu/bin/busybox
LOG_DIR="$MODDIR/log"
LOG_FILE="$LOG_DIR/mflga-ksu.log"

"$BB" mkdir -p "$LOG_DIR"
"$BB" nohup /system/bin/sh "$MODDIR/bin/mflga-daemon.sh" >> "$LOG_FILE" 2>&1 &

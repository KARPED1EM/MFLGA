#!/system/bin/sh

set -eu

BB=/data/adb/ksu/bin/busybox
TOYBOX=/system/bin/toybox
namespace=$1
store=$2
mount_root="/mnt/mflga-data-$namespace"
data_bound=0

cleanup() {
    if [ "$data_bound" -eq 1 ]; then
        "$TOYBOX" umount -l /data 2>/dev/null || true
    fi
    "$TOYBOX" umount -l "$mount_root/merged" 2>/dev/null || true
    "$TOYBOX" umount -l "$mount_root/lower" 2>/dev/null || true
    "$TOYBOX" umount "$mount_root" 2>/dev/null || true
    "$TOYBOX" rm -rf "$mount_root" "$store"
}

trap cleanup EXIT HUP INT TERM

if "$BB" grep ' /data ' /proc/self/mountinfo | "$BB" grep -q ' - overlay overlay '; then
    echo 'existing-overlay'
    exit 1
fi

"$TOYBOX" rm -rf "$mount_root" "$store"
"$BB" mkdir -p "$store"
"$BB" awk '$5 ~ "^/data/" { print $5 }' /proc/self/mountinfo | "$BB" sort > "$store/mountpoints"
"$TOYBOX" rm -rf "$mount_root"
"$BB" mkdir -p "$mount_root" "$store/upper" "$store/work"
"$BB" mount -t tmpfs -o size=16m mflga_data "$mount_root"
"$BB" mkdir -p "$mount_root/lower" "$mount_root/merged"
"$BB" mount --rbind /data "$mount_root/lower"
"$BB" mount --make-rslave "$mount_root/lower"
"$BB" mount -t overlay overlay -o "lowerdir=$mount_root/lower,upperdir=$store/upper,workdir=$store/work,userxattr" "$mount_root/merged"

selected_mountpoints=''
while IFS= read -r mountpoint; do
    [ -n "$mountpoint" ] || continue
    case "$mountpoint" in
        /data/fl|/data/fl/*) continue ;;
    esac
    skip_mountpoint=0
    for selected in $selected_mountpoints; do
        case "$mountpoint" in
            "$selected"/*) skip_mountpoint=1 ;;
        esac
    done
    [ "$skip_mountpoint" -eq 0 ] || continue
    selected_mountpoints="$selected_mountpoints $mountpoint"
    relative=${mountpoint#/data}
    source="$mount_root/lower$relative"
    target="$mount_root/merged$relative"
    [ -d "$source" ] || continue
    "$BB" mkdir -p "$target"
    "$BB" mount --rbind "$source" "$target"
    "$BB" mount --make-rslave "$target"
done < "$store/mountpoints"

if [ -e "$mount_root/merged/fl" ] || [ -L "$mount_root/merged/fl" ]; then
    "$BB" rm -rf "$mount_root/merged/fl"
fi

if [ ! -e "$store/upper/fl" ] && [ ! -L "$store/upper/fl" ]; then
    "$BB" mknod "$store/upper/fl" c 0 0
fi

if [ -e "$mount_root/merged/fl" ] || [ -L "$mount_root/merged/fl" ]; then
    echo 'whiteout-verification-failed'
    exit 1
fi

"$BB" mount --rbind "$mount_root/merged" /data
data_bound=1

if [ -e /data/fl ] || [ -L /data/fl ]; then
    echo 'data-bind-verification-failed'
    exit 1
fi

trap - EXIT HUP INT TERM
echo "applied namespace=$namespace store=$store"

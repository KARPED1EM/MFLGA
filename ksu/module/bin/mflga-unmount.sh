#!/system/bin/sh

set -eu

BB=/system/bin/toybox
namespace=$1
mount_root="/data/adb/mflga_ksu/workspaces/$namespace"

case "$namespace" in
    ''|*[!0-9]*)
        echo 'invalid-namespace'
        exit 1
        ;;
esac

[ -x "$BB" ] || {
    echo 'runtime-unavailable'
    exit 1
}

if ! "$BB" grep -q "upperdir=$mount_root/upper" /proc/self/mountinfo; then
    echo 'not-owned-mount'
    exit 1
fi

"$BB" umount -l /data
"$BB" umount -l "$mount_root/merged"
"$BB" umount -l "$mount_root/lower"
"$BB" rm -rf "$mount_root"
echo "removed namespace=$namespace"

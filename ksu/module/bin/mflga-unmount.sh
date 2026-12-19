#!/system/bin/sh

set -eu

BB=/system/bin/toybox
namespace=$1
store=$2
mount_root="/mnt/mflga-data-$namespace"

if ! "$BB" grep -q "upperdir=$store/upper" /proc/self/mountinfo; then
    echo 'not-owned-mount'
    exit 1
fi

"$BB" umount -l /data
"$BB" umount -l "$mount_root/merged"
"$BB" umount -l "$mount_root/lower"
"$BB" umount "$mount_root"
"$BB" rm -rf "$mount_root" "$store"
echo "removed namespace=$namespace"

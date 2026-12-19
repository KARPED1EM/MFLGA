#!/system/bin/sh

set -eu

BB=/data/adb/ksu/bin/busybox
TOYBOX=/system/bin/toybox
namespace=$1
WORK_ROOT=/data/adb/mflga_ksu/workspaces
mount_root="$WORK_ROOT/$namespace"
data_bound=0
data_mode=''
data_uid=''
data_gid=''
data_context=''

case "$namespace" in
    ''|*[!0-9]*)
        echo 'invalid-namespace'
        exit 1
        ;;
esac

cleanup() {
    if [ "$data_bound" -eq 1 ]; then
        "$TOYBOX" umount -l /data 2>/dev/null || true
    fi
    "$TOYBOX" umount -l "$mount_root/merged" 2>/dev/null || true
    "$TOYBOX" umount -l "$mount_root/lower" 2>/dev/null || true
    "$TOYBOX" rm -rf "$mount_root"
}

if [ ! -x "$BB" ] || [ ! -x "$TOYBOX" ]; then
    echo 'runtime-unavailable'
    exit 1
fi

trap cleanup EXIT HUP INT TERM

if "$BB" grep ' /data ' /proc/self/mountinfo | "$BB" grep -q ' - overlay overlay '; then
    echo 'existing-overlay'
    exit 1
fi

if [ -L "${WORK_ROOT%/*}" ] || [ ! -d "$WORK_ROOT" ] || [ -L "$WORK_ROOT" ]; then
    echo 'workspace-root-unavailable'
    exit 1
fi

data_mode=$("$TOYBOX" stat -c '%a' /data)
data_uid=$("$TOYBOX" stat -c '%u' /data)
data_gid=$("$TOYBOX" stat -c '%g' /data)
data_context=$("$TOYBOX" ls -Zd /data | "$BB" awk '{ print $1 }')

case "$data_mode:$data_uid:$data_gid:$data_context" in
    *[!0-9:u_abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ,.-]*|'')
        echo 'data-root-metadata-unavailable'
        exit 1
        ;;
esac

"$TOYBOX" rm -rf "$mount_root"
"$BB" mkdir -p "$mount_root" "$mount_root/lower" "$mount_root/merged" \
    "$mount_root/upper" "$mount_root/work"
"$BB" chmod 700 "$mount_root" "$mount_root/work"
"$BB" chmod "$data_mode" "$mount_root/upper"
"$BB" chown "$data_uid:$data_gid" "$mount_root/upper"
"$TOYBOX" chcon "$data_context" "$mount_root/upper"
"$BB" awk '$5 ~ "^/data/" { print $5 }' /proc/self/mountinfo | "$BB" sort > "$mount_root/mountpoints"
"$BB" chmod 600 "$mount_root/mountpoints"
"$BB" mount --rbind /data "$mount_root/lower"
"$BB" mount --make-rslave "$mount_root/lower"
"$BB" mount -t overlay overlay -o "lowerdir=$mount_root/lower,upperdir=$mount_root/upper,workdir=$mount_root/work,userxattr" "$mount_root/merged"

actual_mode=$("$TOYBOX" stat -c '%a' "$mount_root/merged")
actual_uid=$("$TOYBOX" stat -c '%u' "$mount_root/merged")
actual_gid=$("$TOYBOX" stat -c '%g' "$mount_root/merged")
actual_context=$("$TOYBOX" ls -Zd "$mount_root/merged" | "$BB" awk '{ print $1 }')
if [ "$actual_mode:$actual_uid:$actual_gid:$actual_context" != "$data_mode:$data_uid:$data_gid:$data_context" ]; then
    echo "data-root-metadata-verification-failed expected=$data_mode:$data_uid:$data_gid:$data_context actual=$actual_mode:$actual_uid:$actual_gid:$actual_context"
    exit 1
fi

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
done < "$mount_root/mountpoints"

for relative in /user /user_de; do
    source="$mount_root/lower$relative"
    target="$mount_root/merged$relative"
    [ -d "$source" ] || continue
    "$BB" grep -q " $target " /proc/self/mountinfo 2>/dev/null && continue
    "$BB" mkdir -p "$target"
    "$BB" mount --rbind "$source" "$target"
    "$BB" mount --make-rslave "$target"
done

if [ ! -e "$mount_root/upper/fl" ] && [ ! -L "$mount_root/upper/fl" ]; then
    "$BB" mknod "$mount_root/upper/fl" c 0 0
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

actual_mode=$("$TOYBOX" stat -c '%a' /data)
actual_uid=$("$TOYBOX" stat -c '%u' /data)
actual_gid=$("$TOYBOX" stat -c '%g' /data)
actual_context=$("$TOYBOX" ls -Zd /data | "$BB" awk '{ print $1 }')
if [ "$actual_mode:$actual_uid:$actual_gid:$actual_context" != "$data_mode:$data_uid:$data_gid:$data_context" ]; then
    echo "data-bind-metadata-verification-failed expected=$data_mode:$data_uid:$data_gid:$data_context actual=$actual_mode:$actual_uid:$actual_gid:$actual_context"
    exit 1
fi

trap - EXIT HUP INT TERM
echo "applied namespace=$namespace"

#!/bin/sh
# Use only on a disposable Linux Docker daemon with an existing trusted BusyBox image ID.
set -eu
image=${1:?Supply a local BusyBox image ID}
printf '%s\n' "$image" | grep -Eq '^sha256:[0-9a-f]{64}$' || exit 2
docker image inspect "$image" >/dev/null
volume="mc037-$(cat /proc/sys/kernel/random/uuid)"
docker volume create --driver local --opt size=67108864 --label "mc037=$volume" "$volume" >/dev/null
cleanup() {
    test "$(docker volume inspect --format '{{index .Labels "mc037"}}' "$volume")" = "$volume" || exit 1
    docker volume rm "$volume" >/dev/null
}
trap cleanup EXIT
trap 'exit 1' HUP INT TERM
test "$(docker volume inspect --format '{{index .Options "size"}}' "$volume")" = 67108864
run() {
    docker run --rm --pull=never --network none --read-only --cap-drop ALL --security-opt no-new-privileges \
        --user 0:0 --mount "type=volume,source=$volume,target=/probe,volume-nocopy" \
        --entrypoint /bin/sh "$image" -ec "$1"
}
run '
    echo retained >/probe/id
    dd if=/dev/zero of=/probe/base bs=1048576 count=60 conv=fsync
    test "$(wc -c </probe/base)" -eq 62914560
    if result=$(dd if=/dev/zero of=/probe/overflow bs=65536 count=128 conv=fsync 2>&1); then
        echo "Exceeded the 64 MiB limit" >&2
        exit 1
    fi
    echo "$result" | grep -Ei "quota exceeded|no space left on device"
'
run '
    test "$(cat /probe/id)" = retained
    test "$(wc -c </probe/base)" -eq 62914560
    test "$(wc -c </probe/overflow)" -le 4194304
    if result=$(dd if=/dev/zero of=/probe/retry bs=1048576 count=8 conv=fsync 2>&1); then exit 1; fi
    echo "$result" | grep -Ei "quota exceeded|no space left on device"
'
# XFS project exhaustion can return ENOSPC. Exclude a full backing device and verify the exact project.
root=$(docker info -f '{{.DockerRootDir}}')
path=$(docker volume inspect -f '{{.Mountpoint}}' "$volume")
test "$(findmnt -no FSTYPE -T "$path")" = xfs
project=$(xfs_io -c stat "$path" | awk '/fsxattr.projid/ {print $NF}')
test "$project" -gt 0
free=$(df -B1 --output=avail "$root" | tail -1)
echo "project=$project backing-free=$free"
test "$free" -gt 1073741824
report=$(xfs_quota -x -c 'report -p -b -n' "$root")
echo "$report"
echo "$report" | awk -v id="#$project" '$1 == id && $4 == 65536 && $2 >= 61440 && $2 <= 65536 { ok=1 } END {exit !ok}'
echo "64 MiB local volume write refusal and remount passed"

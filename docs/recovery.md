# Offline recovery on one synthetic host

Use a disposable Linux amd64 host with the [qualified XFS profile](storage-quotas.md). Keep both switches off on ordinary installs. Only on a host containing synthetic data, set the control JVM flags `-Dminicloud.storage.qualified=true -Dminicloud.recovery.synthetic=true`. Pre-pull and allow this exact helper and image source through the installer.

```
busybox@sha256:47e8a8e752c64dd4f9135800f970f5a666ad53e2d3fea8e2fba8eea4ebe6fb1a
```

Never use credentials or private files in these fixtures. The controller restricts source configuration but cannot identify secrets inside arbitrary file bytes. This is a local copy on the same disk. Losing the host loses all copies.

## Restore a volume

Use an authenticated account owner on the instance API. The owner-only action is `storage:ManageRecovery`. Neither delegated users nor workload credentials can create or launch captures. Restored volumes follow the existing account's normal volume permissions. No cross-account sharing.

1. Finish writes, flush the application, then delete the writer instance. Stopping alone leaves its attachment active. Only detached bounded volumes can be copied. A copy reserves the source exclusively while it runs.
2. POST an empty body to `/v1/snapshots/{volumeId}/{token}`. Save the returned snapshot ID. List with GET `/v1/snapshots`. A snapshot stores an independent tree of ordinary directories and files including dotfiles. Links and special files are unsupported. The helper mounts the source read-only, copies to a new volume and compares file contents. Extended attributes, ACLs and sparse layout are outside this contract.
3. POST an empty body to `/v1/restores/{snapshotId}/{token}` with a fresh token. Launch via POST `/v1/instances` using the returned volume ID and a mount path such as `/data`. Verify the application checksum before removing any source.
4. DELETE `/v1/snapshots/{id}` when no longer needed. The restored volume survives. Remove unused volumes explicitly through DELETE `/v1/volumes/{id}`.

## Capture a synthetic instance

Create an instance with the explicit pinned BusyBox image above, command `/bin/sleep` and arguments `["900"]`. Leave environment, ports, tags, network, volume and key pair unset. Use only synthetic filesystem changes. Stop it and wait for STOPPED. POST an empty body to `/v1/images/{instanceId}/{token}`. Capture checks Docker identity, configuration and stopped state. Both inspected root filesystem and committed image must be at most 64 MiB. This is an admission limit on the captured image, not a writable-layer limit on running containers.

GET `/v1/images` lists captures. Use `"image":"mc://img-..."` with the actual returned ID in a normal launch. The stored local image ID must match Docker. No registry distribution. DELETE `/v1/images/{id}` after deleting its dependents.

## Retries and capacity

Each snapshot, image and restored volume reserves 64 MiB against the existing 512 MiB account allowance shown by GET `/v1/storage`. Removing a source releases only its own reservation. Use distinct non-secret tokens of 1–64 ASCII letters, digits, underscores or hyphens. Retry the identical POST after a lost response. Tokens remain bound until destination deletion. A competing or changed request can conflict. Inspect the collection before retrying.

A failed or interrupted copy stays unavailable and charged. If it was copying a volume or snapshot, the source stays locked. Inspect the destination ID and delete the incomplete destination to release its reservation and the source lock, then retry. A failed delete retains its charge until cleanup succeeds. Run one controller, stop old writers before upgrade and do not roll back to a writer unaware of recovery references.

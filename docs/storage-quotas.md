# Persistent storage quotas

Each new volume reserves 64 MiB (67,108,864 bytes). The account ceiling is 512 MiB, or eight such volumes. The limit applies to allocated filesystem blocks. Sparse logical lengths, metadata overhead and measured free space can differ. These fixed defaults keep the empty POST body compatible.

Use `GET /v1/storage` with `storage:ManageVolumes` for the caller's `limitBytes`, `reservedBytes` and `legacyVolumes`. Reservations measure committed capacity, not file contents. GET /v1/volumes includes capacityBytes for bounded entries. Retained volumes, stopped workloads and pending creates or deletes keep their full charge. Only successful volume removal and metadata commit release it. HTTP 409 may indicate contention. Inspect the list before retrying. For stranded CREATING or DELETING records, verify the ID and delete the unused volume to finish cleanup. Deletion destroys its data.

## Host qualification required

Creation and new mounts are disabled by default. Ordinary Docker local volumes on rootless vfs rejected the size option in testing. Positive enforcement was demonstrated only on the isolated profile below. The required profile is a trusted Linux Docker daemon supporting the local driver's size option with active XFS project quotas on its volume root. Do not enable storage based on labels, filesystem type or Docker inspect alone.

On a disposable candidate host with xfsprogs, local access to the Docker volume path and a trusted local BusyBox image, run `scripts/check-volume-limit.sh sha256:FULL_LOCAL_IMAGE_ID`. It creates a fresh 64 MiB volume, requires actual quota refusal after a successful 60 MiB write, remounts and checks persistence and repeated refusal. No pulls or public ports. Any failure blocks qualification. Also verify the same behavior on a MiniCloud-created test volume through instance deletion, replacement and daemon restart before qualifying a profile. Use only isolated synthetic data.

Only after qualification set `-Dminicloud.storage.qualified=true` on the controller JVM. This flag records operator attestation. Docker must accept size=67108864 and return that exact option at creation and mount. No unlimited fallback. Requalify before allowing workloads after a daemon, filesystem or quota configuration change. Existing Docker containers can restart without a new mount check. The controller cannot detect external quota removal.

## Upgrade boundary

Stop previous writers first. Do not run mixed versions. A reservation counter shares the attachment table and transaction with each bounded volume insert or final removal. Existing unbounded rows are reported separately. They block new allocations in that account and cannot be newly attached. Existing workloads and their data are untouched and remain outside hard-limit coverage. Back up and migrate legacy data before explicitly removing old volumes. No automatic conversion, host changes or rollback to non-accounting writers.

The [Docker local volume driver](https://github.com/moby/moby/blob/master/daemon/volume/local/local_unix.go) validates the size option and applies the quota at mount. Its [project quota implementation](https://github.com/moby/moby/blob/master/daemon/internal/quota/projectquota.go) checks the backing filesystem. Successful volume creation alone is insufficient evidence of enforcement.

## Isolated qualification on 31 December 2026

[Run 52982097547, job 164043528478](https://github.com/jc121F1/MiniCloud/actions/runs/52982097547/job/164043528478) used a fresh Ubuntu Noble amd64 KVM guest, Docker 29.1.3 classic overlay2 and a guest-local 16 GiB XFS filesystem with project quotas at /var/lib/docker. The [harness](https://github.com/jc121F1/MiniCloud/blob/ee3e9478698cf13555a3f891920a8ebe5c1b3239/.github/workflows/mc037-guest.yml) tested product d34f89b with the JVM qualification flag in guest Compose only. It instrumented the direct Docker probe to check XFS project limits and free space. The checked-in probe incorporates those checks. Production Java sources are unchanged.

- A direct Docker volume retained its marker and 60 MiB file after remount and refused further writes.
- MiniCloud refused in-use removal. The test wrote 60 MiB of random data, then only 4 MiB of an 8 MiB overflow attempt. XFS reported ENOSPC with project 3 at 65,536 of 65,536 KiB and over 15 billion backing bytes free.
- Instance deletion kept 67,108,864 bytes reserved. After stopping control and metadata, restarting Docker and resuming the installer, a replacement instance verified the same SHA-256 and hit the same ceiling. Volume deletion cleared the reservation, API inventory and named Docker volume.
- This covers a daemon restart with a retained volume. A host reboot, live workload recovery, legacy conversion and other filesystems remain untested. The concurrent account boundary was tested separately with DynamoDB Local and a mocked volume backend.

The first guest attempt timed out before its first marker. The second confirmed project enforcement but stopped when the original probe expected only the text “quota exceeded”. ENOSPC alone is insufficient. The successful probe required a nonzero project, the expected hard limit, at least 60 MiB charged, and over 1 GiB backing space free.

# Persistent storage quotas

Each new volume reserves 64 MiB (67,108,864 bytes). The account ceiling is 512 MiB, or eight such volumes. The limit applies to allocated filesystem blocks. Sparse logical lengths, metadata overhead and measured free space can differ. These fixed defaults keep the empty POST body compatible.

Use `GET /v1/storage` with `storage:ManageVolumes` for the caller's `limitBytes`, `reservedBytes` and `legacyVolumes`. Reservations measure committed capacity, not file contents. GET /v1/volumes includes capacityBytes for bounded entries. Retained volumes, stopped workloads and pending creates or deletes keep their full charge. Only successful volume removal and metadata commit release it. HTTP 409 may indicate contention. Inspect the list before retrying. For stranded CREATING or DELETING records, verify the ID and delete the unused volume to finish cleanup. Deletion destroys its data.

## Host qualification required

Creation and new mounts are disabled by default. Ordinary Docker local volumes on rootless vfs rejected the size option in testing. Positive enforcement remains unqualified. The candidate profile is a trusted Linux Docker daemon supporting the local driver's size option with active XFS project quotas on its volume root. Do not enable storage based on labels, filesystem type or Docker inspect alone.

On a disposable candidate host with a trusted local BusyBox image, run `scripts/check-volume-limit.sh sha256:FULL_LOCAL_IMAGE_ID`. It creates a fresh 64 MiB volume, requires actual quota refusal after a successful 60 MiB write, remounts and checks persistence and repeated refusal. No pulls or public ports. Any failure blocks qualification. Also verify the same behavior on a MiniCloud-created test volume through instance deletion, replacement and daemon restart before qualifying a profile. Use only isolated synthetic data.

Only after qualification set `-Dminicloud.storage.qualified=true` on the controller JVM. This flag records operator attestation. Docker must accept size=67108864 and return that exact option at creation and mount. No unlimited fallback. Requalify before allowing workloads after a daemon, filesystem or quota configuration change. Existing Docker containers can restart without a new mount check. The controller cannot detect external quota removal.

## Upgrade boundary

Stop previous writers first. Do not run mixed versions. A reservation counter shares the attachment table and transaction with each bounded volume insert or final removal. Existing unbounded rows are reported separately. They block new allocations in that account and cannot be newly attached. Existing workloads and their data are untouched and remain outside hard-limit coverage. Back up and migrate legacy data before explicitly removing old volumes. No automatic conversion, host changes or rollback to non-accounting writers.

The [Docker local volume driver](https://github.com/moby/moby/blob/master/daemon/volume/local/local_unix.go) validates the size option and applies the quota at mount. Its [project quota implementation](https://github.com/moby/moby/blob/master/daemon/internal/quota/projectquota.go) checks the backing filesystem. Successful volume creation alone is insufficient evidence of enforcement.

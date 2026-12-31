# Single-host instance extensions

Use the [client](../client/README.md) or [local console](../console/README.md) and the generated OpenAPI specification. The following paths are on the instance API (7070) unless noted. Authenticate each request. A successful create may still be starting. Inspect the instance before using it.

## Launch

Use positive whole `cpu` and `memory` (MiB), or omit both and set `instanceType` to `small` (1 CPU, 256 MiB), `medium` (2, 512) or `large` (4, 1024). Docker must support resource controls to enforce these limits. Check host cgroup support. A reported Docker configuration alone cannot prove enforcement.

`tags` accepts up to 32 public string pairs. Keys match `[A-Za-z0-9][A-Za-z0-9_.-]{0,62}`. Values are at most 256 UTF-8 bytes. Docker labels use the prefix `minicloud.tag.`. Never include secrets. Reuse the same launch fields and token on retry. Changing a type, tag, attachment or key ID conflicts with an existing token.

## Volumes and networks

POST an empty body to `/v1/volumes` or `/v1/networks`. GET the same collection for IDs, phase and attachment count. DELETE the collection path plus `/{id}` when unused. These operations require the account actions `storage:ManageVolumes` or `network:ManageNetworks`. The IDs belong to the caller's account.

- Add `volumeId` and `mountPath` to launch. Require `storage:AttachVolume` on `mc:storage:ACCOUNT:volume/ID`. Use /data, /mnt or /srv with up to four optional alphanumeric, dash or underscore components. Only generated Docker local volumes are mounted. A stopped instance retains its exclusive claim. Delete the instance to release the claim after backend removal, then attach to its replacement. A failed detach retains the reservation. Retry deletion. Inspect a failed creation via the list and delete its unused record. New volumes require [qualified storage](storage-quotas.md) and reserve 64 MiB each. Live remount remains unsupported.
- Add `networkId` to launch with `network:JoinNetwork` on `mc:network:ACCOUNT:network/ID`. Omit published ports. A private network is a logical group of isolated Docker internal bridge subnets, one per endpoint. Get the current private address at `/v1/networks/{id}/addresses/{source}`. Docker assigns addresses, which can change across restarts.
- Private peers have no shared bridge. With ManageNetworks, POST an empty body to `/v1/networks/{id}/tcp/{source}/{target}/{port}` for a directed grant between two running members. Connect from the source to the returned DNS host at that port. DELETE the same URL to revoke, including active connections. The trusted local eclipse-temurin:25-jdk image must exist for the relay. A missing relay denies access. Repeat POST to restore a lost relay. Deleting either instance removes associated relays.
- This single-controller model trusts the Docker host and daemon. It provides no arbitrary CIDRs, UDP grants, Internet gateways, public addresses, route tables or transparent routing. Workloads without a network ID retain the legacy Docker network and optional loopback publishing. They receive no private-group guarantees.

## Identities and visibility

On Auth (7071), `POST /credentials/generate` returns a secret once. Use a separate key per workload. An owner grants only necessary actions to its credential principal. The creator's current permissions bound each decision. Rotate by issuing a replacement, attaching the required policies and invalidating the original at `POST /credentials/invalidate`. Revoked sessions fail subsequent protected checks. `GET /credentials` requires auth:ListCredentials and never returns verifiers.

`POST /key-pairs` accepts an empty JSON object for one-time Ed25519 generation or a bare OpenSSH Ed25519 public key in `publicKey`. Only users with auth:CreateKeyPair can create. GET lists public records with auth:ListKeyPairs. DELETE /key-pairs/{id} requires auth:DeleteKeyPair. Launch with `keyPairId` and auth:UseKeyPair on `mc:auth:ACCOUNT:keypair/ID`. The image must consume the public value from MINICLOUD_PUBLIC_KEY. Deleting the record prevents new use and leaves existing instances unchanged. Keep private keys and access secrets outside workload configuration.

`GET /v1/instances/{instanceId}/metrics` requires instance:Describe. CPU percentage uses Docker deltas, where 100 means one CPU. Memory is raw Docker usage in bytes including cache. Missing or ambiguous readings are null. Four concurrent samples maximum, three seconds per request after authorization. Missing cgroup isolation disables sampling.

`GET /v1/audit` requires the owner-only authz:ReadAudit action. Optional `from` and `through` are inclusive UTC timestamps. Returns up to 100 newest events from the caller's account. There is no HTTP update or delete. Events describe decisions and selected operations. Audit delivery is best effort and preserves the existing logger. Set JVM property `minicloud.audit.retention-days` on every service (1–3650, default 30). Reads enforce retention. Physical expiry depends on DynamoDB TTL support and can lag, especially in local development. Configure log retention separately.

## Account quotas

Use authenticated `GET /v1/quotas` with account-level `instance:List` to see `limits` and `usage` for your own account. Defaults are 8 instances, 8 whole CPUs and 8192 MiB. The usage fields are `instances`, `cpu` and `memoryMiB`. These are reservations, separate from measured utilization.

Creation charges the resolved size and one instance in the metadata transaction. A confirmed stop releases CPU and memory. Restart reserves them again. A pending or uncertain operation retains its reservation. Completed deletion releases the remaining reservation, including the instance slot. HTTP 409 with a quota message means admission failed. Stop another instance to free compute or delete one to free a slot.

On single-host upgrade, stop the old writer before starting the new version. Startup counts existing instances before opening the API and seeds missing account counters. Existing counters survive restart. Mixed writers, rollback to a writer without accounting, and manual metadata edits are unsupported.

## Explicit private replacement

On one trusted Docker host with one controller, an account owner can hand off an existing directed grant. The owner-only action is `network:ReplaceEndpoint`. Use empty requests on port 7070. Workload credentials and delegated network managers cannot transfer rules. The ordinary grant and revoke operations remain available to network managers.

1. Save each original relay host and grant path `/v1/networks/{network}/tcp/{client}/{old}/{port}`. POST that path plus `/suspend` for each incoming rule to preserve. Check the returned host matches the original. This stops traffic. Deletion without suspension still removes a grant. Outbound access never transfers.
2. Delete the old instance through MiniCloud. Retain its volume or use [offline recovery](recovery.md). Launch a new instance in the same account and network, allowing for normal quota checks. Matching the display name grants nothing.
3. With the original client and the replacement running, POST the original path plus `/replace/{new}`. Use exact instance IDs. A Docker health check, if present, must be healthy. The replacement relay must connect to the requested TCP port before it listens. This verifies TCP availability, not application data or protocol health. Verify the application checksum through the original host. Each client and port is an independent handoff. Repeat only for authorized rules.
4. DELETE the **current** grant path with the new ID to revoke. DELETE the original path plus `/suspend` to discard an unused suspension. Deleting the client removes its pending and active rules.

Suspension preserves the stopped, renamed relay and its immutable Docker labels. Keep stopped containers. Pruning them discards pending handoffs. After an interruption retry the same POST with the same IDs. A new relay occupies the original unique Docker name and records its predecessor before the suspended relay is removed. A retry finishes that cleanup. A failed TCP check leaves traffic closed. Verify a successful response before proceeding to the next step. After a Docker restart, start the workloads first and repeat the exact replacement POST to resume a stopped transferred relay. Do not mix controller versions or restore these grants on a different host. Metadata backup alone does not contain Docker grants.

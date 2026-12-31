---
type: task
id: MC-016
status: done
priority: P2
owner: coordinator
assigned_to: coordinator
ecosystem: Codex
approval_record: "2026-12-31 Jack approved MC-016 development at 09:45 ET for single-host snapshots, restore and custom images."
depends_on: [MC-007, MC-013]
files: [src/main/java/jc121f1/services/volume/**, src/main/java/jc121f1/services/instance/**, src/main/java/jc121f1/services/authz/AuthorizationRules.java, src/main/java/jc121f1/wbs/services/**, src/test/java/jc121f1/mc016/**, src/test/java/jc121f1/service/authz/ActionRegistryTest.java, docs/recovery.md]
branch: codex/mc016
base_commit: bba2f929fb43622a5dc59d739b69afc0b21c19d3
worktree: /workspace/mc016
handoff_commit: fb10e7580ade6d921b153a91d8c2e2fec287db97
handoff_record: "2026-12-31 Integrated offline recovery. 39 focused passes and 685 local build passes with 31 skips. Checkstyle and SpotBugs main passed."
integration_commit: 83a8542db56c3657e245a604f247d285e822ad5c
verification_record: "2026-12-31 Isolated XFS guest 52986074909 job 164056817360 passed source removal, restart, restored hashes and image marker, denial, replay and cleanup on fb10e758."
acceptance_record: "2026-12-31 Jack accepted at 10:20 ET only for owner-only detached volume snapshots and stopped synthetic BusyBox image capture on Docker 29.1.3 classic overlay2 with XFS project quotas. No live workloads or unsupported profiles."
worktree_cleanup_record: "2026-12-31 Removed clean mc016, mc016-copy, mc016-image and mc016-guest checkouts. Retained branches. Verified integration ancestry, worker patch equivalence and remote harness."
blocker: ""
blocker_owner: ""
next_action: ""
verification_owner: coordinator
infrastructure_slot: coordinator
created: 2026-12-11
updated: 2026-12-31
---
# Add snapshots and custom images

## Objective
A volume or instance can be captured and used to launch new instances.

## Scope
- Snapshot resource for volumes.
- Image creation from an instance (Docker commit or equivalent).
- Launch from a custom image or snapshot, with ownership and sharing rules.

## Out of scope
- Cross-host image distribution (MC-022).

## Dependencies and contracts
Requires MC-007, MC-013 to be done.
State persistence changes; follow [the authorization design](../authz-design.md) for new actions.

## Acceptance criteria
- [x] A snapshot restores identical data into a new volume.
- [x] A custom image launches an instance with the captured filesystem.
- [x] Deleting a source does not break dependent snapshots or images.
- [x] Verification requested/required by the assignment, with evidence reported.

## Assignment
Coordinator owns integration, metadata, API and disposable test infrastructure. Codex workers based on bba2f92 use codex/mc016-copy at /workspace/mc016-copy for DockerVolumes.java and VolumeBackend.java plus mc016/CopyTest.java, and codex/mc016-image at /workspace/mc016-image for services/volume/DockerImages.java and mc016/ImageTest.java. No shared service slots for workers.

## Blocker
None.

## Handoff
2026-12-31 · Copy worker d7c1c18 and image worker 1e43624 returned ownership to the coordinator. Integrated as 2c3db9d and 36e3f73 with account reservations, lifecycle and instance store references, owner authorization, resource routes and tests. See [offline recovery](../recovery.md) for the API, failure cleanup, size limits and synthetic-only scope.

Java 25 offline Gradle ran MC-016, MC-013, MC-037, MC-012, ActionRegistryTest and PolicyValidatorTest with disposable DynamoDB Local, unsupported rootless storage and synthetic Docker image capture enabled. All 39 passed including foreign lookup during owner capture. Full build passed with 685 passes and 31 skips. Local Docker verified image launch after source removal. Local rootless storage cannot demonstrate bounded restoration.

## Integration and acceptance
2026-12-31 · #97 merged at 83a8542d with reviewed tree 9cb12cad and seven successful checks. Jack accepted only the scoped profile above at 10:20 ET. Removed clean worktrees and retained branches. The 0.2 trial remains separate.

2026-12-31 · [Isolated guest](https://github.com/jc121F1/MiniCloud/actions/runs/52986074909/job/164056817360) on [test harness 6907ac69](https://github.com/jc121F1/MiniCloud/blob/6907ac69b0592f661b093f9ed0c8ce748532ed0c/.github/workflows/mc016-guest.yml) installed fb10e758 with both opt-ins on Docker 29.1.3 classic overlay2 with XFS project quotas. Deleted the source volume and instance, restarted Docker, metadata and controller, replayed requests and restored to a new volume. Deleted the snapshot before launching the replacement from the captured image. The image marker and SHA-256 of a 4 MiB synthetic payload and hidden file matched. Reservations survived restart, reached 192 MiB and returned to zero. The guest verified owner isolation, live capture refusal, deletion protection, rejection of a symlink and cleanup of the failed copy. No general-purpose or cross-host image qualification.

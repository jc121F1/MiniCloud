---
type: task
id: MC-037
status: in_progress
priority: P1
owner: coordinator
assigned_to: coordinator
ecosystem: Codex
approval_record: "2026-12-31 Jack approved MC-037 and implementation at 08:46 ET for hard per-volume limits, account limits including retained storage, visible usage and concurrent allocation and recovery checks."
depends_on: [MC-013]
files: [src/main/java/jc121f1/services/volume/**, src/main/java/jc121f1/wbs/services/ResourceHandlers.java, src/main/java/jc121f1/wbs/services/InstanceWebService.java, src/test/java/jc121f1/mc037/**, docs/storage-quotas.md, docs/instance-extensions.md, scripts/check-volume-limit.sh]
branch: codex/mc037
base_commit: a9fd5bcb5a26d82d728c05f19fd526dc1a417624
worktree: /workspace/mc037
handoff_commit: ""
handoff_record: ""
integration_commit: ""
verification_record: ""
acceptance_record: ""
worktree_cleanup_record: ""
blocker: ""
blocker_owner: ""
next_action: "Verify safe Docker rejection and qualify actual write ceilings where supported."
verification_owner: coordinator
infrastructure_slot: coordinator
created: 2026-12-31
updated: 2026-12-31
---
# Bound persistent storage per volume and account

## Objective
Enforce hard volume capacity and show account reservations, including retained volumes.

## Scope
Single-controller Docker local storage. No host reconfiguration, data migration, compute quota or production changes.

## Dependencies and contracts
Requires accepted MC-013. Preserve exclusive attachment and account isolation.

## Acceptance criteria
- Demonstrate actual write refusal at the volume ceiling and persistent data after remount on a supported profile. Reject unsupported profiles.
- Concurrent allocation cannot overcommit. Retention, restart and failed removal keep reservations until confirmed deletion.
- Expose authorized account capacity and usage, including retained reservations.

## Assignment
Coordinator owns the paths above and disposable local test resources.

## Blocker
Positive disk qualification needs a Docker volume root with project quotas.

## Handoff
Pending.

## Integration and acceptance
Pending.

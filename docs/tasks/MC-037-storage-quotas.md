---
type: task
id: MC-037
status: review
priority: P1
owner: coordinator
assigned_to: coordinator
ecosystem: Codex
approval_record: "2026-12-31 Jack approved MC-037 and implementation at 08:46 ET for hard per-volume limits, account limits including retained storage, visible usage and concurrent allocation and recovery checks."
depends_on: [MC-013]
files: [src/main/java/jc121f1/services/volume/**, src/test/java/jc121f1/mc037/**, docs/storage-quotas.md, scripts/check-volume-limit.sh]
branch: codex/mc037
base_commit: a9fd5bcb5a26d82d728c05f19fd526dc1a417624
worktree: /workspace/mc037
handoff_commit: c540ffe7ca5fd80531603c8ec883fcc78517428b
handoff_record: "2026-12-31 Four focused tests passed with DynamoDB Local and rootless Docker. Positive volume enforcement remains unqualified."
integration_commit: ""
verification_record: ""
acceptance_record: ""
worktree_cleanup_record: ""
blocker: ""
blocker_owner: ""
next_action: "Review the isolated XFS result and hosted checks. Owner acceptance remains pending."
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
2026-12-31 · Shared integration closed at 3894c95 after #94 merged. The coordinator reconciled src/main/java/jc121f1/wbs/services/ResourceHandlers.java, src/main/java/jc121f1/wbs/services/InstanceWebService.java and docs/instance-extensions.md serially. These three paths are returned and excluded from ongoing exclusive edits. MC-012 remains in owner review.

## Blocker
No current blocker for the tested profile. Other hosts require independent qualification.

## Handoff
Java 25 offline Gradle test with jc121f1.mc037.* and jc121f1.mc013.*, checkstyleMain and checkstyleTest passed. Disposable DynamoDB Local covered concurrent admission, retained reservations, restart, lost removal and legacy rows. Loopback GET /v1/storage verified usage and denial with synthetic authentication and mocked storage. Real rootless Docker rejected size=67108864 even with the test qualification flag. The [qualification script](../../scripts/check-volume-limit.sh) stopped at volume creation. No positive hard-byte claim. See [upgrade limits](../storage-quotas.md). Full build tracked in the draft.

## Integration and acceptance
2026-12-31 · [Isolated XFS evidence](../storage-quotas.md#isolated-qualification-on-31-december-2026) followed the initial unsupported-host handoff. Run 52982097547 verified write refusal, retained accounting, daemon restart, replacement checksum and cleanup. The probe now checks the XFS hard limit and backing headroom alongside the error. During CI triage the coordinator corrected the diagnostics denial assertion in src/test/java/jc121f1/integration/InstanceAuthzIntegrationTest.java after reproducing a false failure from digits in a random request ID. All 25 authorization tests passed. No authorization behavior changed. Source merge and owner acceptance pending.

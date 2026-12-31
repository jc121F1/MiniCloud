---
type: task
id: MC-013
status: in_progress
priority: P2
owner: coordinator
assigned_to: coordinator
ecosystem: Codex
approval_record: "2026-12-31 Jack approved MC-013 as written for persistent volumes at 01:17:42 ET. Cloud only. No production deployment or acceptance."
depends_on: [MC-004]
files: [src/main/java/jc121f1/services/volume/**, src/test/java/jc121f1/mc013/**]
branch: codex/approved-lanes
base_commit: 35cd030ae31f5119285039c37bcd387265a86cd9
worktree: /workspace/mcb
handoff_commit: ""
handoff_record: ""
integration_commit: ""
verification_record: ""
acceptance_record: ""
worktree_cleanup_record: ""
blocker: ""
blocker_owner: ""
next_action: "Implement and return evidence for coordinator integration."
verification_owner: coordinator
infrastructure_slot: coordinator
created: 2026-12-11
updated: 2026-12-31
---
# Add persistent volumes

## Objective
Volumes can be created, attached, detached and deleted independently of instances.

## Scope
- Volume resource, persistence and lifecycle states.
- Attach and detach on create or while stopped.
- Docker volume implementation behind a storage abstraction.
- Authorization actions and ownership.

## Out of scope
- Snapshots (MC-016).
- Object storage (MC-023).

## Dependencies and contracts
Requires MC-004 to be done.
[the authorization design](../authz-design.md) for actions and ownership; [the lifecycle reliability design](../lifecycle-reliability-design.md) for failure handling.

## Acceptance criteria
- [ ] Data written to a volume survives instance delete and re-attach.
- [ ] A volume in use cannot be deleted.
- [ ] Lifecycle failure cases are tested.
- [ ] Verification requested/required by the assignment, with evidence reported.

## Assignment
See the exclusive paths and checkout above. Coordinator stages shared wiring and infrastructure tests.

## Blocker
None.

## Handoff
Pending.

## Integration and acceptance
Pending.

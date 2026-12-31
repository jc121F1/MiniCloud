---
type: task
id: MC-013
status: done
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
handoff_commit: 267bdfca470228427b975c5839ceda5d2a8cd86f
handoff_record: "2026-12-31 The live Docker trial wrote to /data, refused a second writer and in-use deletion, then recovered the same bytes on a replacement instance. Attachment is at create and detach is on delete."
integration_commit: 8ae5682ca3830c086330d79a06831cb7e857edf5
verification_record: "2026-12-31 Retained data survived replacement. In-use deletion and a second writer were refused. Attach at launch and release on instance deletion only. No byte ceiling, storage quota or live remount."
acceptance_record: "2026-12-31 Jack accepted the verified scope and limits below only at 08:31 ET."
worktree_cleanup_record: "2026-12-31 Removed clean checkout and retained branch."
blocker: ""
blocker_owner: ""
next_action: ""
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

Checks apply only within the limits recorded under Integration and acceptance.

- [x] Data written to a volume survives instance delete and re-attach.
- [x] A volume in use cannot be deleted.
- [x] Lifecycle failure cases are tested.
- [x] Verification requested/required by the assignment, with evidence reported.

## Assignment
See the exclusive paths and checkout above. Coordinator stages shared wiring and infrastructure tests.

## Blocker
None.

## Handoff
The live Docker trial wrote to /data, refused a second writer and in-use deletion, then recovered the same bytes on a replacement instance. Attachment is at create and detach is on delete. See [instance extensions](../instance-extensions.md) and the integrated branch codex/approved-lanes.

## Integration and acceptance
2026-12-31 · Jack accepted the verified scope and limits below only at 08:31 ET. Source integrated in #89. Retained data survived replacement. In-use deletion and a second writer were refused. Attach at launch and release on instance deletion only. No byte ceiling, storage quota or live remount.

Removed clean checkout and retained branch.

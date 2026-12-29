---
type: task
id: MC-013
status: backlog
priority: P2
owner: unassigned
assigned_to: unassigned
ecosystem: unassigned
approval_record: ""
depends_on: [MC-004]
files: []
branch: ""
base_commit: ""
worktree: ""
handoff_commit: ""
handoff_record: ""
integration_commit: ""
verification_record: ""
acceptance_record: ""
worktree_cleanup_record: ""
blocker: ""
blocker_owner: ""
next_action: "Human reviews and approves scope; coordinator records approval_record."
verification_owner: coordinator
infrastructure_slot: coordinator
created: 2026-12-11
updated: 2026-12-11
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
Not assigned. Proposed from the prioritised feature list on 2026-12-11; the coordinator fills exclusive edit paths, worktree, branch and base commit after approval. See [the agent workflow](../AGENT_WORKFLOW.md).

## Blocker
None.

## Handoff
Pending.

## Integration and acceptance
Pending.

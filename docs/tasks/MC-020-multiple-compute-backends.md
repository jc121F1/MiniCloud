---
type: task
id: MC-020
status: backlog
priority: P3
owner: unassigned
assigned_to: unassigned
ecosystem: unassigned
approval_record: ""
depends_on: [MC-003]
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
# Add a second compute backend

## Objective
A second `ComputeBackend` implementation (for example Firecracker or QEMU) proves the abstraction and offers stronger isolation.

## Scope
- Backend selection per instance or by configuration.
- One non-Docker implementation with its own lifecycle events.
- Abstraction changes found necessary, documented.

## Out of scope
- Production hardening of the new backend.

## Dependencies and contracts
Requires MC-003 to be done.
Keep backend specifics out of the service layer; align with [the runtime lifecycle notes](../runtime-lifecycle.md). Needs reconciliation (MC-003) to be backend-aware.

## Acceptance criteria
- [ ] The same instance lifecycle tests pass against both backends.
- [ ] Backend choice is persisted and reported on describe.
- [ ] Limitations of the new backend are documented.
- [ ] Verification requested/required by the assignment, with evidence reported.

## Assignment
Not assigned. Proposed from the prioritised feature list on 2026-12-11; the coordinator fills exclusive edit paths, worktree, branch and base commit after approval. See [the agent workflow](../AGENT_WORKFLOW.md).

## Blocker
None.

## Handoff
Pending.

## Integration and acceptance
Pending.

---
type: task
id: MC-022
status: backlog
priority: P3
owner: unassigned
assigned_to: unassigned
ecosystem: unassigned
approval_record: ""
depends_on: [MC-020]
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
# Schedule instances across multiple hosts

## Objective
The control plane places instances on one of several compute hosts.

## Scope
- Host registry, health and capacity tracking.
- Placement policy with resource fit.
- Remote Docker or agent connectivity.

## Out of scope
- Live migration.
- Autoscaling (MC-025).

## Dependencies and contracts
Requires MC-020 to be done.
Reconciliation and lifecycle design must become host-aware; see [the lifecycle reliability design](../lifecycle-reliability-design.md).

## Acceptance criteria
- [ ] Instances are placed on a host with capacity and fail clearly when none exists.
- [ ] Loss of a host marks its instances correctly.
- [ ] Single-host behaviour remains the default.
- [ ] Verification requested/required by the assignment, with evidence reported.

## Assignment
Not assigned. Proposed from the prioritised feature list on 2026-12-11; the coordinator fills exclusive edit paths, worktree, branch and base commit after approval. See [the agent workflow](../AGENT_WORKFLOW.md).

## Blocker
None.

## Handoff
Pending.

## Integration and acceptance
Pending.

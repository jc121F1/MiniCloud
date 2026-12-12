---
type: task
id: MC-025
status: backlog
priority: P4
owner: unassigned
assigned_to: unassigned
ecosystem: unassigned
approval_record: ""
depends_on: [MC-008, MC-022, MC-024]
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
# Add autoscaling groups

## Objective
A group keeps a desired number of instances running and scales on metrics.

## Scope
- Group resource with launch configuration and min/max/desired size.
- Scaling policy based on instance metrics.
- Replacement of failed instances.

## Out of scope
- Predictive scaling.

## Dependencies and contracts
Requires MC-008, MC-022, MC-024 to be done.
Needs instance types, scheduling and load balancing; write a design note first.

## Acceptance criteria
- [ ] Group converges to the desired size after instance loss.
- [ ] Scale-out and scale-in follow policy with cooldowns.
- [ ] Design note recorded.
- [ ] Verification requested/required by the assignment, with evidence reported.

## Assignment
Not assigned. Proposed from the prioritised feature list on 2026-12-11; the coordinator fills exclusive edit paths, worktree, branch and base commit after approval. See [the agent workflow](../AGENT_WORKFLOW.md).

## Blocker
None.

## Handoff
Pending.

## Integration and acceptance
Pending.

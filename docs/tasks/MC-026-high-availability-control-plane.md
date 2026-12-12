---
type: task
id: MC-026
status: backlog
priority: P4
owner: unassigned
assigned_to: unassigned
ecosystem: unassigned
approval_record: ""
depends_on: [MC-022]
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
# Make the control plane highly available

## Objective
More than one control-plane node can serve the API without conflicting lifecycle actions.

## Scope
- Leader election or per-resource coordination for lifecycle and reconciler work.
- Stateless API nodes behind a load balancer.
- Failure-injection tests.

## Out of scope
- Multi-region deployment.

## Dependencies and contracts
Requires MC-022 to be done.
This realises the future service decomposition in [the authorization design](../authz-design.md); see also [the lifecycle reliability design](../lifecycle-reliability-design.md) for the coordination guarantee.

## Acceptance criteria
- [ ] Killing a node does not lose or duplicate in-flight operations.
- [ ] Two nodes never reconcile or mutate the same instance at once.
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

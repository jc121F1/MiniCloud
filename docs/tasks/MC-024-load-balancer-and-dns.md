---
type: task
id: MC-024
status: backlog
priority: P4
owner: unassigned
assigned_to: unassigned
ecosystem: unassigned
approval_record: ""
depends_on: [MC-014]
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
# Add load balancing and internal DNS

## Objective
Traffic can be balanced across instances and instances resolve each other by name.

## Scope
- Simple L4 or L7 load balancer resource with health-based targets.
- Internal DNS for instances inside a network.

## Out of scope
- Public DNS management.
- TLS certificate management.

## Dependencies and contracts
Requires MC-014 to be done.
Depends on the network model from MC-014; write a design note first.

## Acceptance criteria
- [ ] Requests spread across healthy targets and skip unhealthy ones.
- [ ] Instances in a network resolve peers by name.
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

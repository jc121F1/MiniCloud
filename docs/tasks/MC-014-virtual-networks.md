---
type: task
id: MC-014
status: backlog
priority: P2
owner: unassigned
assigned_to: unassigned
ecosystem: unassigned
approval_record: ""
depends_on: [MC-009]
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
# Add virtual networks and security groups

## Objective
Users can define private networks, subnets and security groups that control instance connectivity.

## Scope
- Network and subnet resources mapped to Docker networks.
- Security group rules enforced where Docker allows, with documented limits.
- Public and private addressing.

## Out of scope
- Route tables and internet gateways beyond what Docker can represent; propose a follow-up if needed.

## Dependencies and contracts
Requires MC-009 to be done.
State authorization actions per [the authorization design](../authz-design.md) and be explicit about what is enforced versus advisory.

## Acceptance criteria
- [ ] Instances in one network can reach each other; instances in separate networks cannot.
- [ ] Deleting a network with attached instances is refused.
- [ ] Design notes list unsupported VPC concepts.
- [ ] Verification requested/required by the assignment, with evidence reported.

## Assignment
Not assigned. Proposed from the prioritised feature list on 2026-12-11; the coordinator fills exclusive edit paths, worktree, branch and base commit after approval. See [the agent workflow](../AGENT_WORKFLOW.md).

## Blocker
None.

## Handoff
Pending.

## Integration and acceptance
Pending.

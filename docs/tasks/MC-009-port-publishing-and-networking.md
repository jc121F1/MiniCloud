---
type: task
id: MC-009
status: backlog
priority: P1
owner: unassigned
assigned_to: unassigned
ecosystem: unassigned
approval_record: ""
depends_on: [MC-007]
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
updated: 2026-12-29
---
# Publish ports and report instance addresses

## Objective
Instances can expose ports and callers can discover how to reach them.

## Scope
- Publish requested ports on loopback only for 0.1. Persist requested mappings separately from assigned host ports and compare intent on replay. See C01-05 and C01-06 in the [release plan](../release-0.1.md).
- Port mappings on create with host-port allocation and conflict handling.
- Address and port information on describe.
- Docker network attachment kept behind the compute abstraction.

## Out of scope
- VPC, subnet and security group primitives (MC-014).

## Dependencies and contracts
Requires MC-007 to be done for launch intent comparison.
Keep Docker specifics inside the backend. State API compatibility.

## Acceptance criteria
- [ ] No listener is published by default. Verify the actual loopback binding for fixed and automatically assigned ports.
- [ ] A changed port request conflicts on token replay. An identical retry returns the existing allocation.
- [ ] An occupied port leaves the original listener reachable.
- [ ] A published port is reachable from the host in the Docker E2E.
- [ ] Host-port conflicts return a conflict error and leave no orphan container.
- [ ] Ports are released on delete.
- [ ] Verification requested/required by the assignment, with evidence reported.

## Assignment
Not assigned. Proposed from the prioritised feature list on 2026-12-11; the coordinator fills exclusive edit paths, worktree, branch and base commit after approval. See [the agent workflow](../AGENT_WORKFLOW.md).

## Blocker
None.

## Handoff
Pending.

## Integration and acceptance
Pending.

---
type: task
id: MC-009
status: done
priority: P1
owner: unassigned
assigned_to: unassigned
ecosystem: unassigned
approval_record: "2026-12-30 Jack accepted the completed card as written. No earlier scope approval was recorded here."
depends_on: [MC-007]
files: []
branch: not_required
base_commit: not_required
worktree: not_required
handoff_commit: not_required
handoff_record: "2026-12-30 Evidence review of work already on main. No files were edited for this closeout except this card."
integration_commit: not_required
verification_record: "2026-12-30 Port tests ran against real Docker with 0 skipped."
acceptance_record: "2026-12-30 Jack accepted this card in chat."
worktree_cleanup_record: not_required
blocker: ""
blocker_owner: ""
next_action: "Closed."
verification_owner: coordinator
infrastructure_slot: coordinator
created: 2026-12-11
updated: 2026-12-30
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
- [x] No listener is published by default. Verify the actual loopback binding for fixed and automatically assigned ports.
- [x] A changed port request conflicts on token replay. An identical retry returns the existing allocation.
- [x] An occupied port leaves the original listener reachable.
- [x] A published port is reachable from the host in the Docker E2E.
- [x] Host-port conflicts return a conflict error and leave no orphan container.
- [x] Ports are released on delete.
- [x] Verification requested/required by the assignment, with evidence reported.

## Assignment
Not assigned. Proposed from the prioritised feature list on 2026-12-11; the coordinator fills exclusive edit paths, worktree, branch and base commit after approval. See [the agent workflow](../AGENT_WORKFLOW.md).

## Blocker
None.

## Handoff
See the merged pull requests below.

## Integration and acceptance
2026-12-30 Jack accepted this card in chat. The coordinator then checked each criterion against the evidence below.

Merged in PR 78, branch `codex/mc029-launch`, head `b2dfec0`.

- **Loopback binding, replay, conflicts, byte exchange and release:** `InstanceServiceEndToEndTest.LoopbackPublishingBlock`, for fixed and automatic ports.
- **Occupied port:** the same block, plus the packaged run in PR 78. The original listener stayed reachable and no container was left behind.
- **Nothing published by default:** `DockerComputeBackend` adds a binding only when a container port is set. This was checked by reading the code. No test asserts it.

Java CI passed on main at `81f3e42` with real Docker and DynamoDB Local ([run](https://github.com/jc121F1/MiniCloud/actions/runs/52811427911)).

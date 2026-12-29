---
type: task
id: MC-003
status: in_progress
priority: P0
owner: coordinator
assigned_to: coordinator
ecosystem: Codex
approval_record: "2026-12-11 Jack approved written P0 scope. 2026-12-29 Jack accepted MC-002 and explicitly requested MC-003."
depends_on: [MC-002]
files: [src/main/java/jc121f1/services/instance/**, src/test/java/jc121f1/service/instance/**, docs/instance-lifecycle.md]
branch: codex/mc003-reconciliation
base_commit: e18c85d01e6189fcb22783526d11ec7be9226924
worktree: /tmp/mc003
handoff_commit: ""
handoff_record: ""
integration_commit: ""
verification_record: ""
acceptance_record: ""
worktree_cleanup_record: ""
blocker: ""
blocker_owner: ""
next_action: "Implement and verify periodic reconciliation."
verification_owner: coordinator
infrastructure_slot: coordinator
created: 2026-12-11
updated: 2026-12-29
---
# Add instance state reconciliation loop

## Objective
A periodic reconciler detects and repairs drift between DynamoDB instance records and actual Docker containers.

## Scope
- Reconciler component with a configurable interval and a safe shutdown path.
- Repair rules for orphaned containers, missing containers and instances stuck in transitional states.
- Events and logs describing each repair.

## Out of scope
- Multi-host scheduling (MC-022).
- New compute backends (MC-020).

## Dependencies and contracts
Requires MC-002 to be done.
Builds on [the lifecycle reliability design](../lifecycle-reliability-design.md); coordinate with [the runtime lifecycle notes](../runtime-lifecycle.md). A repair must never delete a container the control plane does not own.

## Acceptance criteria
- [ ] Each drift case has a test that proves the repair.
- [ ] Containers not labelled as MiniCloud-owned are never touched.
- [ ] Reconciler is disabled cleanly on shutdown and tolerant of Docker or DynamoDB outages.
- [ ] Verification requested/required by the assignment, with evidence reported.

## Assignment
2026-12-29 Coordinator owns implementation and isolated infrastructure verification on the branch and paths above.

Originally proposed from the prioritised feature list on 2026-12-11; the coordinator fills exclusive edit paths, worktree, branch and base commit after approval. See [the agent workflow](../AGENT_WORKFLOW.md).

## Blocker
None.

## Handoff
Pending.

## Integration and acceptance
Pending.

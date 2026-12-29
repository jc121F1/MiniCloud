---
type: task
id: MC-002
status: in_progress
priority: P0
owner: coordinator
assigned_to: recovery
ecosystem: Codex
approval_record: "2026-12-11 Human approved the written objective, scope and acceptance criteria in chat (P0 batch). 2026-12-29 Jack approved the recovery and API groundwork wave in chat."
depends_on: []
files: [src/main/java/jc121f1/services/instance/**, src/test/java/jc121f1/service/instance/**, src/test/java/jc121f1/service/compute/**, docs/instance-lifecycle.md]
branch: codex/mc002-recovery
base_commit: 6b95837216640d1de04537c135e7d5d4d69a17dc
worktree: /tmp/mc002
handoff_commit: ""
handoff_record: ""
integration_commit: ""
verification_record: ""
acceptance_record: ""
worktree_cleanup_record: ""
blocker: ""
blocker_owner: ""
next_action: "Verify existing checkpoints and repair proven event loss, uncertain completion or shutdown gaps. No periodic reconciliation."
verification_owner: coordinator
infrastructure_slot: coordinator
created: 2026-12-11
updated: 2026-12-29
---
# Implement lifecycle reliability checkpoints

## Objective
Instance lifecycle operations stay correct when the Docker event stream drops, a command's outcome is uncertain, or the service starts and stops.

## Scope
- Docker event stream failure detection and reconnection with backoff.
- Handling of uncertain commands and their late completion.
- Startup and shutdown deadlines.
- Deletion reservation checkpoint from the instance lifecycle notes.
- Work through the implementation checkpoints listed in the lifecycle design, one reviewable commit per checkpoint.

## Out of scope
- Periodic drift repair (MC-003).
- New instance features.

## Dependencies and contracts
No prerequisite cards.
Follow [the lifecycle reliability design](../lifecycle-reliability-design.md), [the instance lifecycle notes](../instance-lifecycle.md) and [the runtime lifecycle notes](../runtime-lifecycle.md). Identify compatibility impact on instance states and the Dagger or runtime wiring.

## Acceptance criteria
- [ ] Each checkpoint in the lifecycle design is implemented or explicitly deferred with a reason.
- [ ] Tests simulate event-stream loss, late completion and shutdown mid-operation without leaving instances in a wrong state.
- [ ] `.\gradlew.bat build` passes; infrastructure test results (or their absence) are reported.
- [ ] Verification requested/required by the assignment, with evidence reported.

## Assignment
2026-12-29 Cloud coordinator assigned recovery. Verify existing checkpoints and repair proven event loss, uncertain completion or shutdown gaps. No periodic reconciliation.

Originally proposed from the prioritised feature list on 2026-12-11; the coordinator fills exclusive edit paths, worktree, branch and base commit after approval. See [the agent workflow](../AGENT_WORKFLOW.md).

## Blocker
None.

## Handoff
Pending.

## Integration and acceptance
Pending.

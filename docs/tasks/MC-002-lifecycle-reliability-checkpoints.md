---
type: task
id: MC-002
status: done
priority: P0
owner: coordinator
assigned_to: recovery
ecosystem: Codex
approval_record: "2026-12-11 Human approved the written objective, scope and acceptance criteria in chat (P0 batch). 2026-12-29 Jack approved the recovery and API groundwork wave in chat."
depends_on: []
files: [src/main/java/jc121f1/services/instance/**, src/test/java/jc121f1/service/instance/**, src/test/java/jc121f1/services/instance/compute/docker/DockerEventDeadlineTest.java]
branch: codex/mc002-recovery
base_commit: 6b95837216640d1de04537c135e7d5d4d69a17dc
worktree: /tmp/mc002
handoff_commit: 67035a39b4d4808834cc7771522f91cdd708cfee
handoff_record: "2026-12-29 Worker returned exclusive source and tests. Scoped diff check passed. Coordinator verified the integrated revision."
integration_commit: fddc29a64a5a6bbfe16ea14a34f18e4ec7cd390b
verification_record: "2026-12-29 194 focused tests and 569 full build tests passed. Packaged Main recovered the original Docker container after an offline stop and preserved STOPPED across restart."
acceptance_record: "2026-12-29 Jack explicitly accepted MC-002 in chat and approved continuing MC-003."
worktree_cleanup_record: "2026-12-29 Clean /tmp/mc002 removed after ancestry verification. Local branch, bundle and test evidence retained."
blocker: ""
blocker_owner: ""
next_action: "Closed. MC-003 can proceed."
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
- [x] Each checkpoint in the lifecycle design is implemented or explicitly deferred with a reason.
- [x] Tests simulate event-stream loss, late completion and shutdown mid-operation without leaving instances in a wrong state.
- [x] `.\gradlew.bat build` passes; infrastructure test results (or their absence) are reported.
- [x] Verification requested/required by the assignment, with evidence reported.

## Assignment
2026-12-29 Cloud coordinator assigned recovery. Verify existing checkpoints and repair proven event loss, uncertain completion or shutdown gaps. No periodic reconciliation.

Originally proposed from the prioritised feature list on 2026-12-11; the coordinator fills exclusive edit paths, worktree, branch and base commit after approval. See [the agent workflow](../AGENT_WORKFLOW.md).

## Blocker
None.

## Handoff
2026-12-29 Worker commit `67035a39b4d4808834cc7771522f91cdd708cfee`, locally integrated through `1a958faa28011d0810934aadedf0a3f69bd77563`.

Existing foundations include stream reconnection (bc6df47), uncertain command inspection (136cb97 and e9460ab), startup and drain deadlines (9cd223e and bf47055), and deletion reservation (4d542ab). The recovery changes retain the existing state model and revision guards.

- Event stream checkpoints dad401d, 4c77f84, 69a1ba3 and 1a958fa isolate retries, failed generations and blocked subscriptions.
- Command checkpoints 0909a32, 2bb85ef, d67bbed and 3ebfe0e preserve unconfirmed outcomes, dispatch pending inspections and verify current health.
- Startup checkpoints bd0aa03 and 67035a3 cover inline scans and late follow-up work.
- Shutdown checkpoint 9a57e25 tracks operations before dispatch and suppresses follow-up work after closure.

No public API, schema or Dagger changes. The single-controller assumption remains. Already issued Docker requests and store writes can finish after shutdown. Stream failure and ordering tests use controlled callbacks. The packaged application checks real disposable Docker workloads. Periodic reconciliation stays on MC-003.

## Integration and acceptance
2026-12-29 194 focused tests and 569 full build tests passed. Packaged Main recovered the original Docker container after an offline stop and preserved STOPPED across restart. Verification used Corretto 25 and the repository wrapper with Docker and in-memory DynamoDB Local enabled for the full build. The board checker still reports the pre-existing MC-001 branch and Windows path on Linux. Jack accepted MC-002 on 2026-12-29. PR #70 merged as fddc29a. Verified all commits through 1231aad are ancestors of main and removed the clean worker checkout on 2026-12-29. Retained codex/mc002-recovery, the verified bundle and test evidence.

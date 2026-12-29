---
type: task
id: MC-003
status: done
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
handoff_commit: ba0d16f22756cf8f29d7c2f9af509d5c3c94d23b
handoff_record: "2026-12-29 Coordinator integrated the scoped lifecycle, inventory, test and documentation changes locally and checked the diff."
integration_commit: 9390149ea2d41045447ffeae65bbd81d4f34027f
verification_record: "2026-12-29 20 focused and 595 full-build tests passed plus packaged Main drift and shutdown checks with disposable infrastructure."
acceptance_record: "2026-12-29 Jack explicitly accepted MC-003 in chat after PR #73 merged."
worktree_cleanup_record: "2026-12-29 Removed clean /tmp/mc003 after ancestry and evidence checks. Retained codex/mc003-reconciliation and verified bundle."
blocker: ""
blocker_owner: ""
next_action: "Closed."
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
- [x] Each drift case has a test that proves the repair.
- [x] Containers not labelled as MiniCloud-owned are never touched.
- [x] Reconciler is disabled cleanly on shutdown and tolerant of Docker or DynamoDB outages.
- [x] Verification requested/required by the assignment, with evidence reported.

## Assignment
2026-12-29 Coordinator owns implementation and isolated infrastructure verification on the branch and paths above.

Originally proposed from the prioritised feature list on 2026-12-11; the coordinator fills exclusive edit paths, worktree, branch and base commit after approval. See [the agent workflow](../AGENT_WORKFLOW.md).

## Blocker
None.

## Handoff
2026-12-29 Coordinator implemented the periodic loop, activity tracking, Docker inventory and mapping refresh, repair events and lifecycle tests under the assigned service and test paths. Updated the lifecycle notes. No public API, persistence, authorization or Dagger changes. Review identified a shutdown dispatch gap. Added pre-dispatch checks and close-during-refresh regression coverage.

The loop assumes a single active controller. It skips ambiguous ownership, detaches and reports orphaned mappings without deleting workloads, and retries after failed observations. SDK operations already issued may finish during teardown. Outage and stale-revision scenarios use controlled test doubles.

## Integration and acceptance
2026-12-29 Verified the local branch using Corretto 25 and the repository wrapper with DynamoDbLocalAvailable=True and DockerE2EAvailable=True. Ran bash gradlew --offline --max-workers=3 test --tests '*ReconcilerTest' (20 passed) and bash gradlew --offline --max-workers=3 build --continue (595 passed, none skipped or failed). Checkstyle and SpotBugs main passed. The build disables SpotBugs test.

The packaged Main process ran at a one-second interval against disposable Docker and DynamoDB Local. It restarted the same stopped workload, recreated a removed running workload, reversed an unwanted start, resumed synthetic STOPPING, STARTING and DELETING reservations, preserved an orphan and an unmanaged container, and stopped reconciling on shutdown. The board checker retains the pre-existing MC-001 branch and Windows checkout errors on Linux. Jack accepted MC-003 on 2026-12-29 after PR #73 merged as 9390149. The merge contains the full reviewed history through 0f4c949 and matches its tree. On the same date the coordinator removed the clean worker checkout and retained the local branch, verified bundle and evidence.

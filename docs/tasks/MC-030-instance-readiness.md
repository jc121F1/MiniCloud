---
type: task
id: MC-030
status: done
priority: P1
owner: unassigned
assigned_to: unassigned
ecosystem: unassigned
approval_record: "2026-12-30 Jack accepted the completed card as written. No earlier scope approval was recorded here."
depends_on: [MC-002]
files: []
branch: not_required
base_commit: not_required
worktree: not_required
handoff_commit: not_required
handoff_record: "2026-12-30 Evidence review of work already on main. No files were edited for this closeout except this card."
integration_commit: not_required
verification_record: "2026-12-30 Readiness tests passed with 0 skipped. PR 79 records the packaged outage run."
acceptance_record: "2026-12-30 Jack accepted this card in chat."
worktree_cleanup_record: not_required
blocker: ""
blocker_owner: ""
next_action: "Closed."
verification_owner: coordinator
infrastructure_slot: coordinator
created: 2026-12-29
updated: 2026-12-30
---
# Report application readiness separately from lifecycle

## Objective
A caller can distinguish a running container from a ready application.

## Scope
- Expose health and failure reason through authorized list and describe responses using Docker observations and InstanceHealthEvent.
- Keep lifecycle state separate. Add platform liveness and dependency readiness to /health with bounded checks.

## Out of scope
- Resource usage metrics remain in MC-011. Automatic restart policy is separate.

## Dependencies and contracts
Requires MC-002 to be done. Covers C01-07 in the [customer requirements](../MiniCloud-customer-requirements-0.1-0.3.md). See the [release plan](../release-0.1.md).

## Acceptance criteria
- [x] Exercise starting, running but unhealthy, ready, stopped and failed workloads. An absent check reports unknown readiness.
- [x] Delayed observations cannot mark a stopped instance ready. A failing check never reports ready.
- [x] Docker or metadata outage makes the platform unready. Recovery restores readiness without a controller restart.
- [x] Record commands, results, skipped checks and any API or schema compatibility changes.

## Assignment
Unassigned. Follow the [agent workflow](../AGENT_WORKFLOW.md) after scope approval.

## Blocker
None.

## Handoff
See the merged pull requests below.

## Integration and acceptance
2026-12-30 Jack accepted this card in chat. The coordinator then checked each criterion against the evidence below.

Merged in PR 79, branch `codex/mc030-readiness`, head `4ca0e4e`.

- **Workload states:** the packaged run in PR 79 distinguished unhealthy, healthy, stopped, failed and unchecked workloads. `ReadinessReaderTest` covers the mapping.
- **Delayed observations:** `ReadinessReaderTest.overlappingHealthEventInvalidatesDelayedObservation` and `DockerBackendEventLifecycleTest.delayedHealthEventsCannotOverrideContradictoryDockerHealth`.
- **Outages:** PR 79 cut Docker and then metadata from a running controller. Readiness became false and recovered without a restart. That run was not repeated here. `PlatformHealthTest` covers the bounded probe.

Java CI passed on main at `81f3e42` with real Docker and DynamoDB Local ([run](https://github.com/jc121F1/MiniCloud/actions/runs/52811427911)).

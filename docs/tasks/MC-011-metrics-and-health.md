---
type: task
id: MC-011
status: review
priority: P1
owner: coordinator
assigned_to: coordinator
ecosystem: Codex
approval_record: "2026-12-31 Jack approved MC-011 as written for bounded CPU and memory metrics at 01:17:42 ET. Cloud only. No production deployment or acceptance."
depends_on: [MC-030]
files: [src/main/java/jc121f1/services/instance/metrics/**, src/test/java/jc121f1/mc011/**]
branch: codex/approved-lanes
base_commit: 35cd030ae31f5119285039c37bcd387265a86cd9
worktree: /workspace/mcb
handoff_commit: 267bdfca470228427b975c5839ceda5d2a8cd86f
handoff_record: "2026-12-31 CPU delta, memory units and authorization tests passed. Docker stats showed a shared 16 GiB cgroup and no cgroup driver. Live metrics correctly returned null. Positive comparison on an isolated cgroup host remains open."
integration_commit: ""
verification_record: ""
acceptance_record: ""
worktree_cleanup_record: ""
blocker: ""
blocker_owner: ""
next_action: "Review integrated source and verification limits before human acceptance."
verification_owner: coordinator
infrastructure_slot: coordinator
created: 2026-12-11
updated: 2026-12-31
---
# Expose instance CPU and memory usage

## Objective
Expose instance CPU and memory usage after the [0.1 scope](../release-0.1.md) in MC-030.

## Scope
- Collect bounded backend statistics and expose authorized usage alongside existing health reporting.
- Document units and unavailable readings.

## Out of scope
- Prometheus export and dashboards (MC-021).

## Dependencies and contracts
Requires [MC-030](MC-030-instance-readiness.md) to be done. Preserve the existing API and authorization behaviour.

## Acceptance criteria
- [ ] Docker E2E compares usage with real container statistics.
- [ ] Slow metrics calls do not block lifecycle actions.
- [ ] Record verification commands and results.

## Assignment
See the exclusive paths and checkout above. Coordinator stages shared wiring and infrastructure tests.

## Blocker
None.

## Handoff
CPU delta, memory units and authorization tests passed. Docker stats showed a shared 16 GiB cgroup and no cgroup driver. Live metrics correctly returned null. Positive comparison on an isolated cgroup host remains open. See [instance extensions](../instance-extensions.md) and the integrated branch codex/approved-lanes.

## Integration and acceptance
Pending.

---
type: task
id: MC-011
status: done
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
handoff_record: "2026-12-31 CPU delta, memory units and authorization tests passed. Docker stats showed a shared 16 GiB cgroup and no cgroup driver. Live metrics correctly returned null. Positive comparison followed in #90."
integration_commit: 4c1a583d831bc5545852af005a20dbe053a478f1
verification_record: "2026-12-31 Hosted build 52917969588 (#90) compared positive CPU and memory with Docker. #91 passed three focused tests, including deletion within two seconds with four mocked reads blocked. Shared cgroups return null."
acceptance_record: "2026-12-31 Jack accepted the verified scope and limits below only at 08:31 ET."
worktree_cleanup_record: "2026-12-31 Removed clean checkout and retained branch. Removed clean /workspace/mc011 after #91 and retained codex/mc011-slow-stats."
blocker: ""
blocker_owner: ""
next_action: ""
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

Checks apply only within the limits recorded under Integration and acceptance.

- [x] Docker E2E compares usage with real container statistics.
- [x] Slow metrics calls do not block lifecycle actions.
- [x] Record verification commands and results.

## Assignment
See the exclusive paths and checkout above. Coordinator stages shared wiring and infrastructure tests.

## Blocker
None.

## Handoff
CPU delta, memory units and authorization tests passed. Docker stats showed a shared 16 GiB cgroup and no cgroup driver. Live metrics correctly returned null. Positive comparison followed in #90. See [instance extensions](../instance-extensions.md) and the integrated branch codex/approved-lanes.

## Integration and acceptance
2026-12-31 · Jack accepted the verified scope and limits below only at 08:31 ET. Source integrated in #89. Hosted build 52917969588 (#90) compared positive CPU and memory with Docker. #91 passed three focused tests, including deletion within two seconds with four mocked reads blocked. Shared cgroups return null.

Removed clean checkout and retained branch. Removed clean /workspace/mc011 after #91 and retained codex/mc011-slow-stats.

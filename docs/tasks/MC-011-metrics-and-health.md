---
type: task
id: MC-011
status: backlog
priority: P1
owner: unassigned
assigned_to: unassigned
ecosystem: unassigned
approval_record: ""
depends_on: [MC-030]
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
Not assigned. Proposed from the prioritised feature list on 2026-12-11; the coordinator fills exclusive edit paths, worktree, branch and base commit after approval. See [the agent workflow](../AGENT_WORKFLOW.md).

## Blocker
None.

## Handoff
Pending.

## Integration and acceptance
Pending.

---
type: task
id: MC-011
status: backlog
priority: P1
owner: unassigned
assigned_to: unassigned
ecosystem: unassigned
approval_record: ""
depends_on: [MC-002]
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
updated: 2026-12-11
---
# Report instance metrics and health

## Objective
Describe and a metrics endpoint show per-instance CPU and memory use and health status, and the service exposes `/health`.

## Scope
- Stats collection from the compute backend.
- Health status derived from the existing health event and optional container health checks.
- Service `/health` endpoint (liveness and readiness).

## Out of scope
- Prometheus export and dashboards (MC-021).

## Dependencies and contracts
Requires MC-002 to be done.
Build on `InstanceHealthEvent` and the event bus.

## Acceptance criteria
- [ ] Metrics reflect real container usage in the Docker E2E.
- [ ] `/health` reports not-ready when DynamoDB or Docker is unreachable.
- [ ] Metrics calls do not block lifecycle operations.
- [ ] Verification requested/required by the assignment, with evidence reported.

## Assignment
Not assigned. Proposed from the prioritised feature list on 2026-12-11; the coordinator fills exclusive edit paths, worktree, branch and base commit after approval. See [the agent workflow](../AGENT_WORKFLOW.md).

## Blocker
None.

## Handoff
Pending.

## Integration and acceptance
Pending.

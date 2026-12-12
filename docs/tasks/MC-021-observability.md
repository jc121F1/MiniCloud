---
type: task
id: MC-021
status: backlog
priority: P3
owner: unassigned
assigned_to: unassigned
ecosystem: unassigned
approval_record: ""
depends_on: [MC-011]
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
# Add observability

## Objective
Operators can monitor MiniCloud with metrics, structured logs and traces.

## Scope
- Prometheus metrics endpoint for API, lifecycle and reconciler activity.
- Structured JSON logging with request and instance correlation IDs.
- Optional OpenTelemetry tracing.

## Out of scope
- Hosting dashboards or alerting.

## Dependencies and contracts
Requires MC-011 to be done.
Do not log secrets or personal data.

## Acceptance criteria
- [ ] Key counters and latency histograms are exported.
- [ ] A request can be followed across logs by correlation ID.
- [ ] Observability can be disabled by configuration.
- [ ] Verification requested/required by the assignment, with evidence reported.

## Assignment
Not assigned. Proposed from the prioritised feature list on 2026-12-11; the coordinator fills exclusive edit paths, worktree, branch and base commit after approval. See [the agent workflow](../AGENT_WORKFLOW.md).

## Blocker
None.

## Handoff
Pending.

## Integration and acceptance
Pending.

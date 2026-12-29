---
type: task
id: MC-030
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
created: 2026-12-29
updated: 2026-12-29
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
- [ ] Exercise starting, running but unhealthy, ready, stopped and failed workloads. An absent check reports unknown readiness.
- [ ] Delayed observations cannot mark a stopped instance ready. A failing check never reports ready.
- [ ] Docker or metadata outage makes the platform unready. Recovery restores readiness without a controller restart.
- [ ] Record commands, results, skipped checks and any API or schema compatibility changes.

## Assignment
Unassigned. Follow the [agent workflow](../AGENT_WORKFLOW.md) after scope approval.

## Blocker
None.

## Handoff
Pending.

## Integration and acceptance
Pending.

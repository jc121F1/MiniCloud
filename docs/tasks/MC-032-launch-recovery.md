---
type: task
id: MC-032
status: backlog
priority: P1
owner: unassigned
assigned_to: unassigned
ecosystem: unassigned
approval_record: ""
depends_on: [MC-002, MC-005, MC-009, MC-029]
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
# Verify full launch replay and restart recovery

## Objective
Preserve the original launch intent across concurrent retries, lost responses and controller restarts.

## Scope
- Exercise InstanceServiceImpl, DynamoDbInstanceStore and Docker recovery together. Close integration gaps using existing revision guards and lifecycle reservations.
- Compare requested fields independently of allocated ports and resolved digests. Reuse startup recovery and coordinate overlapping edits with MC-003.

## Out of scope
- Periodic drift reconciliation belongs to MC-003. Multi-host fencing is deferred.

## Dependencies and contracts
Requires MC-002, MC-005, MC-009, MC-029 to be done. Covers C01-05, C01-09 in the [customer requirements](../MiniCloud-customer-requirements-0.1-0.3.md). See the [release plan](../release-0.1.md).

## Acceptance criteria
- [ ] Race two identical requests and drop a create response. Retry after restart with a moved tag. Observe one record, one container, the original build and one endpoint.
- [ ] Vary each requested field independently and expect conflict with no backend mutation. Verify account-scoped token separation.
- [ ] Restart with running, deliberately stopped and deleting instances. Verify no duplicates, no unwanted start, completed cleanup and an untouched unrelated container. Run with real DynamoDB Local and Docker.
- [ ] Record commands, results, skipped checks and any API or schema compatibility changes.

## Assignment
Unassigned. Follow the [agent workflow](../AGENT_WORKFLOW.md) after scope approval.

## Blocker
None.

## Handoff
Pending.

## Integration and acceptance
Pending.

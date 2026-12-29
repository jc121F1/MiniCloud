---
type: task
id: MC-033
status: backlog
priority: P1
owner: unassigned
assigned_to: unassigned
ecosystem: unassigned
approval_record: ""
depends_on: [MC-004, MC-005, MC-031]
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
# Verify scoped operator access end to end

## Objective
Demonstrate delegated lifecycle access with real policies and persisted users.

## Scope
- Extend existing authorization lifecycle coverage only where needed. Provide a repeatable example granting account list and selected instance describe, start and stop.
- Use two accounts and two instances in the first account. Verify direct access, filtered pages and grant revocation.

## Out of scope
- New policy syntax, roles and changes to the MC-004 ownership contract.

## Dependencies and contracts
Requires MC-004, MC-005, MC-031 to be done. Covers C01-10 in the [customer requirements](../MiniCloud-customer-requirements-0.1-0.3.md). See the [release plan](../release-0.1.md).

## Acceptance criteria
- [ ] The restricted user sees only the allowed instance and can stop and start it. Delete and log access fail without effects.
- [ ] A foreign account cannot use known IDs. Revoking the grant blocks the next request with the same session.
- [ ] Record real HTTP and DynamoDB Local evidence and link existing passing tests for cases already covered.
- [ ] Record commands, results, skipped checks and any API or schema compatibility changes.

## Assignment
Unassigned. Follow the [agent workflow](../AGENT_WORKFLOW.md) after scope approval.

## Blocker
None.

## Handoff
Pending.

## Integration and acceptance
Pending.

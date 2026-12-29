---
type: task
id: MC-034
status: backlog
priority: P1
owner: unassigned
assigned_to: unassigned
ecosystem: unassigned
approval_record: ""
depends_on: [MC-005, MC-009, MC-028, MC-029, MC-030, MC-031]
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
# Deploy and clean up through a resumable client

## Objective
An operator can automate the application journey with a small client and documented native API calls.

## Scope
- Provide an executable script, example input and matching API documentation. Use v1 where available and document remaining lifecycle routes.
- Authenticate, create, wait with a deadline, describe, fetch logs, stop, start and delete. Preserve the token and resource ID across interruption without recording credentials.

## Out of scope
- Generated SDKs, full CLI and browser console remain separate from the release example.

## Dependencies and contracts
Requires MC-005, MC-009, MC-028, MC-029, MC-030, MC-031 to be done. Covers C01-11 in the [customer requirements](../MiniCloud-customer-requirements-0.1-0.3.md). See the [release plan](../release-0.1.md).

## Acceptance criteria
- [ ] Produce machine-readable output and nonzero exits for denial, timeout and failed launch. Include request IDs and safe next steps.
- [ ] Resume after losing the create response without duplicate resources. Repeating cleanup leaves unrelated workloads intact.
- [ ] Run against a real deployment using only documented interfaces after installation.
- [ ] Record commands, results, skipped checks and any API or schema compatibility changes.

## Assignment
Unassigned. Follow the [agent workflow](../AGENT_WORKFLOW.md) after scope approval.

## Blocker
None.

## Handoff
Pending.

## Integration and acceptance
Pending.

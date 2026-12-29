---
type: task
id: MC-031
status: backlog
priority: P1
owner: unassigned
assigned_to: unassigned
ecosystem: unassigned
approval_record: ""
depends_on: [MC-004]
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
# Read bounded logs and startup errors

## Objective
Diagnose failed launches and exited applications without host access.

## Scope
- Add an instance log action to the catalog and enforce it in the service. Read bounded stdout and stderr through ComputeBackend using tail and since filters.
- Expose safe startup failure information even before a container exists. Include a request ID, stable code, recovery guidance and uncertain outcomes.

## Out of scope
- Exec remains in MC-010. No permanent log archive or streaming terminal.

## Dependencies and contracts
Requires MC-004 to be done. Covers C01-08 in the [customer requirements](../MiniCloud-customer-requirements-0.1-0.3.md). See the [release plan](../release-0.1.md).

## Acceptance criteria
- [ ] Test both streams, bounds, timestamps, a stopped process and an empty result against Docker.
- [ ] A describe-only principal and a different account receive no log content or backend details.
- [ ] A failed pull and immediate exit can be distinguished without host logs. Verify credentials and raw backend exceptions are absent from platform errors.
- [ ] Record commands, results, skipped checks and any API or schema compatibility changes.

## Assignment
Unassigned. Follow the [agent workflow](../AGENT_WORKFLOW.md) after scope approval.

## Blocker
None.

## Handoff
Pending.

## Integration and acceptance
Pending.

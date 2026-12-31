---
type: task
id: MC-012
status: approved
priority: P1
owner: unassigned
assigned_to: unassigned
ecosystem: unassigned
approval_record: "2026-12-31 Jack approved MC-012 as written for per-account resource quotas at 01:17:42 ET. Cloud only. No production deployment or acceptance."
depends_on: [MC-004, MC-008]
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
next_action: "MC-008 accepted. Record the compute quota assignment against merged main before dispatch."
verification_owner: coordinator
infrastructure_slot: coordinator
created: 2026-12-11
updated: 2026-12-31
---
# Enforce per-account resource quotas

## Objective
Accounts have limits on instance count, CPU and memory so one user cannot exhaust the host.

## Scope
- Quota model, defaults and storage.
- Check on create and start with a clear quota-exceeded error.
- Usage visible to the account.

## Out of scope
- Billing.
- Admin UI.

## Dependencies and contracts
Requires MC-004, MC-008 to be done.
Account identity from [the authorization design](../authz-design.md). Concurrent creates must not overshoot a limit.

## Acceptance criteria
- [ ] A create that would exceed any quota is rejected and creates nothing.
- [ ] Concurrent create test shows the limit holds.
- [ ] Deleting or stopping instances frees quota as documented.
- [ ] Verification requested/required by the assignment, with evidence reported.

## Assignment
Not assigned. Proposed from the prioritised feature list on 2026-12-11; the coordinator fills exclusive edit paths, worktree, branch and base commit after approval. See [the agent workflow](../AGENT_WORKFLOW.md).

## Blocker
None.

## Handoff
Pending.

## Integration and acceptance
Pending.

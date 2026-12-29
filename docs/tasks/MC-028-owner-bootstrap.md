---
type: task
id: MC-028
status: backlog
priority: P1
owner: unassigned
assigned_to: unassigned
ecosystem: unassigned
approval_record: ""
depends_on: [MC-027]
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
# Bootstrap and verify the first account

## Objective
Let the installing operator authenticate and manage the same account after a repeat install.

## Scope
- Reuse the existing account-creation and login paths. Track installation identity independently of account registration. Provide a safe retry path for partial setup.
- Document first login and a protected operation. Keep credentials out of command output, logs and persisted deployment specs.

## Out of scope
- Changing independent account registration, SSO and workload credentials.

## Dependencies and contracts
Requires MC-027 to be done. Covers C01-02 in the [customer requirements](../MiniCloud-customer-requirements-0.1-0.3.md). See the [release plan](../release-0.1.md).

## Acceptance criteria
- [ ] Create an owner, sign in and list instances. An anonymous request fails.
- [ ] Repeat setup after an interrupted response and after creating a resource. Preserve owner ID, account ID and resource access without creating another initial account.
- [ ] Concurrent bootstrap attempts converge or return a clear conflict. A separate user cannot replace the existing owner.
- [ ] Record commands, results, skipped checks and any API or schema compatibility changes.

## Assignment
Unassigned. Follow the [agent workflow](../AGENT_WORKFLOW.md) after scope approval.

## Blocker
None.

## Handoff
Pending.

## Integration and acceptance
Pending.

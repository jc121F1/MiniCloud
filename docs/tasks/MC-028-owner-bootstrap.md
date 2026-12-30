---
type: task
id: MC-028
status: done
priority: P1
owner: unassigned
assigned_to: unassigned
ecosystem: unassigned
approval_record: "2026-12-30 PR 74 records that Jack approved this scope."
depends_on: [MC-027]
files: []
branch: not_required
base_commit: not_required
worktree: not_required
handoff_commit: not_required
handoff_record: "2026-12-30 Evidence review of work already on main. No files were edited for this closeout except this card."
integration_commit: not_required
verification_record: "2026-12-30 PR 74 records the bootstrap, lost-response and conflict runs. 9 installer tests pass."
acceptance_record: "2026-12-30 Jack accepted this card in chat."
worktree_cleanup_record: not_required
blocker: ""
blocker_owner: ""
next_action: "Closed."
verification_owner: coordinator
infrastructure_slot: coordinator
created: 2026-12-29
updated: 2026-12-30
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
- [x] Create an owner, sign in and list instances. An anonymous request fails.
- [x] Repeat setup after an interrupted response and after creating a resource. Preserve owner ID, account ID and resource access without creating another initial account.
- [x] Concurrent bootstrap attempts converge or return a clear conflict. A separate user cannot replace the existing owner.
- [x] Record commands, results, skipped checks and any API or schema compatibility changes.

## Assignment
Unassigned. Follow the [agent workflow](../AGENT_WORKFLOW.md) after scope approval.

## Blocker
None.

## Handoff
See the merged pull requests below.

## Integration and acceptance
2026-12-30 Jack accepted this card in chat. The coordinator then checked each criterion against the evidence below. Merged in PR 74, branch `codex/mc027-028-install`, head `d405657`.

- **Owner, sign-in and list:** the installer performs all three. Anonymous requests returned 401 in PR 74 and in the MC-034 trial.
- **Repeat setup:** PR 74 dropped the registration response and reran setup, also after a restart. The owner, account and access to a created member stayed the same. The retained resource was a member, not an instance.
- **Conflicts:** another email, password or account was refused. `install/test_setup.py` covers a simultaneous run.

Java CI passed on main at `81f3e42` with real Docker and DynamoDB Local ([run](https://github.com/jc121F1/MiniCloud/actions/runs/52811427911)).

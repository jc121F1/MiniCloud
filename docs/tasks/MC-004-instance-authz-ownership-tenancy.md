---
type: task
id: MC-004
status: done
priority: P0
owner: unassigned
assigned_to: unassigned
ecosystem: unassigned
approval_record: "2026-12-11 Human approved the written objective, scope and acceptance criteria in chat (P0 batch)."
depends_on: []
files: []
branch: not_required
base_commit: not_required
worktree: not_required
handoff_commit: not_required
handoff_record: "2026-12-30 Evidence review of work already on main. No files were edited for this closeout except this card."
integration_commit: not_required
verification_record: "2026-12-30 Authorization lifecycle tests ran over real HTTP and DynamoDB Local with 0 skipped."
acceptance_record: "2026-12-30 Jack accepted this card in chat."
worktree_cleanup_record: not_required
blocker: ""
blocker_owner: ""
next_action: "Closed."
verification_owner: coordinator
infrastructure_slot: coordinator
created: 2026-12-11
updated: 2026-12-30
---
# Enforce per-instance authorization, ownership and tenancy

## Objective
Every instance and auth endpoint is checked against the policy engine, and a user sees only instances their account owns.

## Scope
- Authorization check on every instance and auth route.
- Owner/account attribute on instances, with a persistence change and migration note.
- List, describe and mutation filtered or denied by ownership and policy.
- Instance resource ARNs or references that carry the owning account.

## Out of scope
- New policy language features.
- Resource quotas (MC-012).

## Dependencies and contracts
No prerequisite cards.
Follow [the authorization design](../authz-design.md), including its instance integration decisions and implementation checkpoints. State any HTTP, schema or authorization-action change and affected tests.

## Acceptance criteria
- [x] A user without a policy is denied; a user with one can act only on permitted instances.
- [x] Cross-account access to describe, start, stop and delete is rejected with the contract error.
- [x] Authorization lifecycle E2E updated; `DynamoDbLocalAvailable=True` result reported.
- [x] Verification requested/required by the assignment, with evidence reported.

## Assignment
Not assigned. Proposed from the prioritised feature list on 2026-12-11; the coordinator fills exclusive edit paths, worktree, branch and base commit after approval. See [the agent workflow](../AGENT_WORKFLOW.md).

## Blocker
None.

## Handoff
See the merged pull requests below.

## Integration and acceptance
2026-12-30 Jack accepted this card in chat. The coordinator then checked each criterion against the evidence below.

The work merged in PR 50 before this card was written. `4f882c9` persists the owning account, `3ab1d45` enforces it in the service and `fd7d074` adds the lifecycle test.

- **Denied without a policy, limited with one:** `AuthorizationLifecycleEndToEndTest.complete_authorization_lifecycle` and `delegated_operator_can_only_inspect_and_restart_the_granted_instance`.
- **Cross-account access:** `instance_operations_are_isolated_between_accounts`, and the foreign account in the delegated operator test. Both get 403.
- **Migration:** the [authorization design](../authz-design.md) says rows without an account need an explicit migration. None is provided.

Java CI passed on main at `81f3e42` with real Docker and DynamoDB Local ([run](https://github.com/jc121F1/MiniCloud/actions/runs/52811427911)).

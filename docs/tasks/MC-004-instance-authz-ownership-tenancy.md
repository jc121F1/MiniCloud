---
type: task
id: MC-004
status: approved
priority: P0
owner: unassigned
assigned_to: unassigned
ecosystem: unassigned
approval_record: "2026-12-11 Human approved the written objective, scope and acceptance criteria in chat (P0 batch)."
depends_on: []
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
next_action: "Coordinator selects worker and fills assignment fields before in_progress."
verification_owner: coordinator
infrastructure_slot: coordinator
created: 2026-12-11
updated: 2026-12-11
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
- [ ] A user without a policy is denied; a user with one can act only on permitted instances.
- [ ] Cross-account access to describe, start, stop and delete is rejected with the contract error.
- [ ] Authorization lifecycle E2E updated; `DynamoDbLocalAvailable=True` result reported.
- [ ] Verification requested/required by the assignment, with evidence reported.

## Assignment
Not assigned. Proposed from the prioritised feature list on 2026-12-11; the coordinator fills exclusive edit paths, worktree, branch and base commit after approval. See [the agent workflow](../AGENT_WORKFLOW.md).

## Blocker
None.

## Handoff
Pending.

## Integration and acceptance
Pending.

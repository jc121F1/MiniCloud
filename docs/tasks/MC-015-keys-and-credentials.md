---
type: task
id: MC-015
status: backlog
priority: P2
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
created: 2026-12-11
updated: 2026-12-11
---
# Add access keys and key pairs

## Objective
Users can create API access keys and key pairs, and key pairs can be injected into instances.

## Scope
- Access key create, list and revoke tied to accounts and policies.
- Key pair resource and injection at instance create.
- Secrets stored hashed or encrypted and shown once.

## Out of scope
- Federated identity and MFA.

## Dependencies and contracts
Requires MC-004 to be done.
Extend the existing auth credentials and sessions; follow [the authorization design](../authz-design.md). Never log secrets.

## Acceptance criteria
- [ ] A revoked key is rejected immediately.
- [ ] Secret material is not retrievable after creation.
- [ ] Tests cover key lifecycle and authorization.
- [ ] Verification requested/required by the assignment, with evidence reported.

## Assignment
Not assigned. Proposed from the prioritised feature list on 2026-12-11; the coordinator fills exclusive edit paths, worktree, branch and base commit after approval. See [the agent workflow](../AGENT_WORKFLOW.md).

## Blocker
None.

## Handoff
Pending.

## Integration and acceptance
Pending.

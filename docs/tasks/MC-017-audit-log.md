---
type: task
id: MC-017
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
# Record an audit log

## Objective
Every mutating API call is recorded with principal, action, resource and outcome.

## Scope
- Append-only audit record store and query endpoint.
- Capture at the authorization decision point for allow and deny.
- Retention setting.

## Out of scope
- External SIEM export.

## Dependencies and contracts
Requires MC-004 to be done.
Use the principal, action and resource data produced by [the authorization design](../authz-design.md). Never record secrets or request bodies containing them.

## Acceptance criteria
- [ ] Allowed and denied calls both produce records.
- [ ] Audit records cannot be edited or deleted through the API.
- [ ] Query is limited by authorization and supports time filtering.
- [ ] Verification requested/required by the assignment, with evidence reported.

## Assignment
Not assigned. Proposed from the prioritised feature list on 2026-12-11; the coordinator fills exclusive edit paths, worktree, branch and base commit after approval. See [the agent workflow](../AGENT_WORKFLOW.md).

## Blocker
None.

## Handoff
Pending.

## Integration and acceptance
Pending.

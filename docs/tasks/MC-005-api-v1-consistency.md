---
type: task
id: MC-005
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
# Introduce API v1 consistency pass

## Objective
The HTTP API has a consistent, versioned shape with uniform errors, validation and pagination.

## Scope
- Resource-oriented routes under a `/v1` prefix (replacing verb-in-path routes such as `POST /instances/start`), with a documented compatibility or deprecation path.
- One error response shape across all handlers.
- Request validation with field-level messages.
- Pagination for list endpoints.
- Idempotency token support on `create`.

## Out of scope
- New resource types.
- Client generation (MC-018).

## Dependencies and contracts
No prerequisite cards.
State HTTP compatibility impact and any generated client changes. Preserve the validation boundary response contracts from recent commits.

## Acceptance criteria
- [ ] Old routes either still work with a deprecation note or the break is explicitly approved.
- [ ] Repeating `create` with the same token creates one instance.
- [ ] README route table and examples updated; handler and service tests pass.
- [ ] Verification requested/required by the assignment, with evidence reported.

## Assignment
Not assigned. Proposed from the prioritised feature list on 2026-12-11; the coordinator fills exclusive edit paths, worktree, branch and base commit after approval. See [the agent workflow](../AGENT_WORKFLOW.md).

## Blocker
None.

## Handoff
Pending.

## Integration and acceptance
Pending.

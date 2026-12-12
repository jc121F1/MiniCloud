---
type: task
id: MC-019
status: backlog
priority: P3
owner: unassigned
assigned_to: unassigned
ecosystem: unassigned
approval_record: ""
depends_on: [MC-002, MC-005]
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
# Add operation tracking and webhooks

## Objective
Long-running calls return an operation ID that can be polled, and clients can subscribe to events via webhooks.

## Scope
- Operation resource with state and result.
- Subscription management and signed webhook delivery with retries.
- Bridge from the internal event bus.

## Out of scope
- Streaming or websocket APIs.

## Dependencies and contracts
Requires MC-002, MC-005 to be done.
Builds on [the lifecycle reliability design](../lifecycle-reliability-design.md). Validate webhook targets to avoid server-side request forgery.

## Acceptance criteria
- [ ] Polling an operation shows pending, success and failure accurately.
- [ ] Webhook delivery retries and gives up per a documented policy.
- [ ] Private-address targets are rejected unless explicitly allowed.
- [ ] Verification requested/required by the assignment, with evidence reported.

## Assignment
Not assigned. Proposed from the prioritised feature list on 2026-12-11; the coordinator fills exclusive edit paths, worktree, branch and base commit after approval. See [the agent workflow](../AGENT_WORKFLOW.md).

## Blocker
None.

## Handoff
Pending.

## Integration and acceptance
Pending.

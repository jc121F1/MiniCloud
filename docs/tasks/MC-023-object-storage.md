---
type: task
id: MC-023
status: backlog
priority: P4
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
# Add S3-like object storage

## Objective
Users can store and retrieve objects in buckets through an authorized API.

## Scope
- Bucket and object resources, with a local filesystem or similar store.
- Put, get, list and delete with pre-signed access.
- Authorization actions and ownership.

## Out of scope
- Full S3 API compatibility.

## Dependencies and contracts
Requires MC-004 to be done.
[the authorization design](../authz-design.md). Decide storage layout and size limits in a design note first.

## Acceptance criteria
- [ ] Objects round-trip with integrity checks.
- [ ] Cross-account access is denied.
- [ ] A design note records scope and limits.
- [ ] Verification requested/required by the assignment, with evidence reported.

## Assignment
Not assigned. Proposed from the prioritised feature list on 2026-12-11; the coordinator fills exclusive edit paths, worktree, branch and base commit after approval. See [the agent workflow](../AGENT_WORKFLOW.md).

## Blocker
None.

## Handoff
Pending.

## Integration and acceptance
Pending.

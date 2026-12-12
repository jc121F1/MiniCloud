---
type: task
id: MC-018
status: backlog
priority: P3
owner: unassigned
assigned_to: unassigned
ecosystem: unassigned
approval_record: ""
depends_on: [MC-005]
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
# Publish an OpenAPI spec, CLI and web console

## Objective
Users can call MiniCloud through a documented spec, a command-line client and a small web console.

## Scope
- OpenAPI specification generated from source annotations.
- `minicloud` CLI covering instance lifecycle and auth.
- Minimal web console for listing and managing instances.

## Out of scope
- Mobile apps.

## Dependencies and contracts
Requires MC-005 to be done.
Edit API source annotations rather than generated files under `build/`. Needs the stable API from MC-005.

## Acceptance criteria
- [ ] Spec validates and matches the live routes.
- [ ] CLI can complete the create-to-delete workflow against a local service.
- [ ] Console works for the same workflow.
- [ ] Verification requested/required by the assignment, with evidence reported.

## Assignment
Not assigned. Proposed from the prioritised feature list on 2026-12-11; the coordinator fills exclusive edit paths, worktree, branch and base commit after approval. See [the agent workflow](../AGENT_WORKFLOW.md).

## Blocker
None.

## Handoff
Pending.

## Integration and acceptance
Pending.

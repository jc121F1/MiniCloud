---
type: task
id: MC-018
status: backlog
priority: P3
owner: unassigned
assigned_to: unassigned
ecosystem: unassigned
approval_record: ""
depends_on: [MC-034]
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
updated: 2026-12-29
---
# Publish the OpenAPI spec, full CLI and web console

## Objective
Publish the OpenAPI spec, full CLI and web console after the [0.1 scope](../release-0.1.md) in MC-034.

## Scope
- Generate the specification from source annotations and expand the release script into a supported CLI covering instance lifecycle and auth.
- Provide a minimal web console for listing and managing instances.

## Out of scope
- Mobile apps.

## Dependencies and contracts
Requires [MC-034](MC-034-scriptable-deployment.md) to be done. Preserve the existing API and authorization behaviour.

## Acceptance criteria
- [ ] Validate the generated specification against live routes.
- [ ] CLI and console each complete the authenticated create-to-delete journey.
- [ ] Record verification commands and results.

## Assignment
Not assigned. Proposed from the prioritised feature list on 2026-12-11; the coordinator fills exclusive edit paths, worktree, branch and base commit after approval. See [the agent workflow](../AGENT_WORKFLOW.md).

## Blocker
None.

## Handoff
Pending.

## Integration and acceptance
Pending.

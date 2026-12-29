---
type: task
id: MC-008
status: backlog
priority: P1
owner: unassigned
assigned_to: unassigned
ecosystem: unassigned
approval_record: ""
depends_on: [MC-029]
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
# Add tags and named instance types

## Objective
Add tags and named instance types after the [0.1 scope](../release-0.1.md) in MC-029.

## Scope
- Map named types to the existing CPU and memory limits. Preserve raw sizing and define conflict rules.
- Persist and expose tags and apply validated labels through the backend.

## Out of scope
- Quotas (MC-012).
- Secrets management.

## Dependencies and contracts
Requires [MC-029](MC-029-launch-configuration.md) to be done. Preserve the existing API and authorization behaviour.

## Acceptance criteria
- [ ] Unknown or conflicting types fail validation. Existing raw requests still work.
- [ ] Round-trip tags and verify effective labels and resource limits on Docker.
- [ ] Record verification commands and results.

## Assignment
Not assigned. Proposed from the prioritised feature list on 2026-12-11; the coordinator fills exclusive edit paths, worktree, branch and base commit after approval. See [the agent workflow](../AGENT_WORKFLOW.md).

## Blocker
None.

## Handoff
Pending.

## Integration and acceptance
Pending.

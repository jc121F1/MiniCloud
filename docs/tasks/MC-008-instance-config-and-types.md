---
type: task
id: MC-008
status: backlog
priority: P1
owner: unassigned
assigned_to: unassigned
ecosystem: unassigned
approval_record: ""
depends_on: [MC-007]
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
# Add instance configuration and instance types

## Objective
Instances accept environment variables, a command override and tags, and are sized by named instance types.

## Scope
- Environment variables, command override, labels and tags on create.
- Instance type catalogue (for example `mini.small`) mapping to CPU and memory.
- Validation limits and describe output for all new fields.

## Out of scope
- Quotas (MC-012).
- Secrets management.

## Dependencies and contracts
Requires MC-007 to be done.
State persistence and API compatibility; raw cpu and memory remain accepted or deprecated explicitly.

## Acceptance criteria
- [ ] Docker containers receive the configured environment, command and labels.
- [ ] Unknown instance types are rejected.
- [ ] Persistence round-trip tests cover the new fields.
- [ ] Verification requested/required by the assignment, with evidence reported.

## Assignment
Not assigned. Proposed from the prioritised feature list on 2026-12-11; the coordinator fills exclusive edit paths, worktree, branch and base commit after approval. See [the agent workflow](../AGENT_WORKFLOW.md).

## Blocker
None.

## Handoff
Pending.

## Integration and acceptance
Pending.

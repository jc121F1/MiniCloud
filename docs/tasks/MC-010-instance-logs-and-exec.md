---
type: task
id: MC-010
status: backlog
priority: P1
owner: unassigned
assigned_to: unassigned
ecosystem: unassigned
approval_record: ""
depends_on: [MC-031]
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
# Authorize and execute commands in instances

## Objective
Authorize and execute commands in instances after the [0.1 scope](../release-0.1.md) in MC-031.

## Scope
- Add an explicit exec action and a bounded command channel through the compute abstraction.
- Document input, output, timeout and exit handling.

## Out of scope
- Persistent log storage.
- Interactive web terminal UI.

## Dependencies and contracts
Requires [MC-031](MC-031-instance-diagnostics.md) to be done. Preserve the existing API and authorization behaviour.

## Acceptance criteria
- [ ] A log reader without exec permission cannot run a command.
- [ ] Docker E2E verifies permitted execution, exit code and timeout cleanup.
- [ ] Record verification commands and results.

## Assignment
Not assigned. Proposed from the prioritised feature list on 2026-12-11; the coordinator fills exclusive edit paths, worktree, branch and base commit after approval. See [the agent workflow](../AGENT_WORKFLOW.md).

## Blocker
None.

## Handoff
Pending.

## Integration and acceptance
Pending.

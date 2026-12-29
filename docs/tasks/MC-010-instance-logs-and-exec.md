---
type: task
id: MC-010
status: backlog
priority: P1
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
# Add instance logs and exec

## Objective
Callers can read an instance's logs and run a command or open a shell inside it, subject to authorization.

## Scope
- Logs endpoint with tail and since options, optionally streamed.
- Exec endpoint (command, stdin/stdout/stderr) or an attach channel.
- New authorization actions for both.

## Out of scope
- Persistent log storage.
- Interactive web terminal UI.

## Dependencies and contracts
Requires MC-004 to be done.
Add actions through the action registry per [the authorization design](../authz-design.md). Extend the compute abstraction rather than calling Docker from handlers.

## Acceptance criteria
- [ ] Logs of a running instance are returned; stopped instances return stored output or a clear error.
- [ ] Exec is denied without the new action.
- [ ] Docker E2E covers logs and a simple exec.
- [ ] Verification requested/required by the assignment, with evidence reported.

## Assignment
Not assigned. Proposed from the prioritised feature list on 2026-12-11; the coordinator fills exclusive edit paths, worktree, branch and base commit after approval. See [the agent workflow](../AGENT_WORKFLOW.md).

## Blocker
None.

## Handoff
Pending.

## Integration and acceptance
Pending.

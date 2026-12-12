---
type: task
id: MC-006
status: approved
priority: P0
owner: unassigned
assigned_to: unassigned
ecosystem: unassigned
approval_record: "2026-12-11 Human approved the written objective, scope and acceptance criteria in chat (P0 batch)."
depends_on: [MC-001]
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
# Commit the workflow files and add a licence

## Objective
Untracked project files are either committed or ignored on purpose, and the repository states its licence.

## Scope
- Commit the agent workflow files accepted under MC-001, scripts and docs.
- Decide and record `.gitignore` handling for `.obsidian/`, `.run/`, `test.env`, setup scripts and local database files.
- Add a LICENSE file once the human chooses a licence; update the README licence section.

## Out of scope
- Any application code change.

## Dependencies and contracts
Requires MC-001 to be done.
[the agent workflow](../AGENT_WORKFLOW.md). The human must choose the licence; do not pick one on their behalf.

## Acceptance criteria
- [ ] `git status` shows no unexplained untracked files.
- [ ] No secrets or local database files are committed.
- [ ] README licence section matches the LICENSE file.
- [ ] Verification requested/required by the assignment, with evidence reported.

## Assignment
Not assigned. Proposed from the prioritised feature list on 2026-12-11; the coordinator fills exclusive edit paths, worktree, branch and base commit after approval. See [the agent workflow](../AGENT_WORKFLOW.md).

## Blocker
None.

## Handoff
Pending.

## Integration and acceptance
Pending.

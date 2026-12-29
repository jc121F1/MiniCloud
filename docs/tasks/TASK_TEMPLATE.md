---
type: template
id: MC-NNN
status: backlog
priority: P2
owner: unassigned
assigned_to: unassigned
ecosystem: unassigned
approval_record: ""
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
next_action: ""
verification_owner: coordinator
infrastructure_slot: coordinator
created: YYYY-MM-DD
updated: YYYY-MM-DD
---
# Task title

Copy this file to `MC-NNN-short-name.md` and replace every prompt. Keep proposed work in `backlog`. The human approves the written objective, scope, and acceptance criteria; the coordinator records a dated `approval_record`, then selects the worker and fills the assignment fields before `in_progress`.

## Objective
One concrete outcome.

## Scope
- Exact files or subsystem included.

## Out of scope
- Adjacent changes that require a separate approval.

## Dependencies and contracts
- Required card IDs and contract documents.

## Acceptance criteria
- [ ] Observable result.
- [ ] Verification requested/required by the assignment, with evidence reported.

## Assignment
Coordinator records the worker/tool, exclusive edit paths, absolute worktree path, branch, base commit, relevant contracts, and infrastructure-slot limit before dispatch. For a non-editing human review, use `files: []` and `not_required` for worktree, branch, and base commit.

## Blocker
When blocked, record the concrete issue, responsible party, and next action here and in `blocker`, `blocker_owner`, and `next_action`.

## Handoff
Worker reports commit hash, changed files, interface changes, checks actually run and results, checks not run, deviations, limitations/blockers, and ownership returned. Put the commit in `handoff_commit` and a dated summary of check results in `handoff_record`; record details here. A non-editing reviewer reports observations and uses `handoff_commit: not_required` with a dated observation summary in `handoff_record`.

## Integration and acceptance
Coordinator records local integration in `integration_commit`, dated verification in `verification_record`, and dated human acceptance in `acceptance_record`, with details here. After acceptance, verify the worker worktree is clean and all intended commits are integrated; remove or archive it, then record the dated result and retained branch/recovery reference in `worktree_cleanup_record`. Keep the base, handoff, and integration commits on this card. A non-editing review uses `integration_commit: not_required` and `worktree_cleanup_record: not_required`. Run `python scripts/check_board.py --target MC-NNN:done` with this card's ID before moving it to `done`, then run the normal check.

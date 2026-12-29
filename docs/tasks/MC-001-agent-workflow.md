---
type: task
id: MC-001
status: review
priority: P2
owner: coordinator
assigned_to: coordinator
ecosystem: Codex
approval_record: "2026-10-23 Human requested checking Pocket Kaiju agent workflow and adapting it for MiniCloud."
depends_on: []
files: [AGENTS.md, CLAUDE.md, README.md, docs/README.md, docs/AGENT_WORKFLOW.md, docs/CURRENT_WORK.md, docs/tasks/**, scripts/check_board.py]
branch: "codex/issue-52-consolidate-auth-and-instance-http-handler-boilerplate"
base_commit: c0b6cfad1f547c4f9637df827ea9f63f204c5fd4
worktree: "C:/Users/jackc/IdeaProjects/MiniCloud"
handoff_commit: working_tree
handoff_record: "2026-10-23 Direct coordinator adaptation available as working-tree diff; board and documentation link checks passed. Java build not run for workflow-only changes."
integration_commit: ""
verification_record: ""
acceptance_record: ""
worktree_cleanup_record: ""
blocker: ""
blocker_owner: ""
next_action: "Human reviews and accepts the adapted workflow."
verification_owner: coordinator
infrastructure_slot: coordinator
created: 2026-10-23
updated: 2026-10-23
---
# Adapt the agent workflow for MiniCloud

## Objective
Provide a durable workflow for approved, scoped agent work with evidence and human acceptance.

## Scope
Root agent entry points, documentation index, task board/template, workflow, read-only board checker and README navigation. Adapt the current Pocket Kaiju contract and checker to MiniCloud's Java/Gradle, API, authorization, persistence and Docker/DynamoDB environment.

## Out of scope
Application code, build configuration changes, feature implementation, starting infrastructure and migrating historical work into accepted cards.

## Dependencies and contracts
No prerequisite cards. Follow [the agent workflow](../AGENT_WORKFLOW.md) and preserve existing design contracts in [the documentation index](../README.md).

## Acceptance criteria
- [x] Shared operating contract with explicit approval, ownership, assignment and human acceptance rules.
- [x] MiniCloud-specific verification and infrastructure coordination documented.
- [x] Task template, board, and adapted checker agree on MC identifiers and paths.
- [x] Board and local documentation links validate.
- [ ] Human accepts workflow; local commit/integration and closeout recorded before done.

## Assignment
Direct coordinator implementation in the primary checkout; branch and base recorded above. No workers dispatched. Shared infrastructure unused.

## Blocker
None. Human review pending.

## Handoff
Changed paths are listed in frontmatter. Adapted Pocket Kaiju's current AGENTS.md, AGENT_WORKFLOW.md, task template and board checker. Added direct uncommitted coordinator handoff support (`working_tree`); done still requires real commits. Board and local links verified; Java build and infrastructure tests not run because application/build behavior is unchanged. Existing untracked local setup and database files preserved. No public API changes.

## Integration and acceptance
Review the working-tree diff. Verification does not constitute human acceptance. No acceptance or commit references claimed; primary user checkout retained.

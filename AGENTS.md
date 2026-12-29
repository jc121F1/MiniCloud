# MiniCloud agent operating contract

## Find the work

Start with [the agent workflow](docs/AGENT_WORKFLOW.md), [current work](docs/CURRENT_WORK.md), and the assigned card in `docs/tasks/`. [The documentation index](docs/README.md) links MiniCloud contracts. Run `python scripts/check_board.py` before assignment and completion.

## Authority and scope

The human project owner approves each task's objective, scope and acceptance criteria. A direct request counts as approval: record it on the card and proceed without asking again. Backlog cards are proposals. Routine implementation choices within approved scope may proceed; material scope changes need renewed approval. Record follow-up proposals without starting them.

A single agent is coordinator and implementer by default. Dispatch other agents only when explicitly requested by the human or an applicable instruction. The coordinator records assignments, dependencies, exclusive paths, checkout, branch and base commit before implementation. Workers edit only assigned paths and report blockers; they do not claim adjacent work or edit board status.

## Ownership and integration

The coordinator owns build/root configuration, `config/**`, `.github/**`, `scripts/**`, project documentation, `src/main/java/jc121f1/dagger/**`, `src/main/java/jc121f1/runtime/**`, and `Main.java`. Feature workers may own scoped implementation and corresponding test paths. Shared interfaces require coordination with affected assignments.

Concurrent workers use separate Git worktrees and `codex/` task branches with disjoint scopes. Inspect local changes before branching; commit only needed dependencies into any baseline. Preserve unrelated edits and untracked files. Local scoped commits are allowed; pushes require an explicit human request. Review changed files and diffs before local integration. Close clean worker worktrees only after integration and acceptance; retain recovery references.

## Verification and completion

Use Java 25 and the Gradle wrapper; follow the workflow's focused test, full build, and infrastructure guidance. Coordinate shared Docker/DynamoDB/HTTP resources; never stop peer services or delete unrelated data. Preserve authorization, ownership, persistence and lifecycle contracts. Keep generated `build/` output out of source edits.

Handoffs record changed paths, commit or direct working-tree diff, interface changes, checks actually run and results, checks not run, deviations and limits. The coordinator records integration and verification, presents the result, and leaves the card in `review` until explicit human acceptance. `done` requires recorded verification, acceptance, real commit references and worktree closeout. Do not equate passing tests with human acceptance.

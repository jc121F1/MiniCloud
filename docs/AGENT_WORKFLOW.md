# MiniCloud agent workflow

The Markdown task card is the durable record shared by Codex, Claude Code, and other local coding agents. The human project owner approves task scope and accepts completed work. The coordinator assigns workers, maintains cards, integrates commits, and reports verification. Agents do not need access to one another's chat history.

## Card lifecycle

| Status | Entry condition | Card editor |
| --- | --- | --- |
| `backlog` | Proposal or work awaiting approval; no implementation is authorized. | Coordinator or human |
| `approved` | Human approved the written objective, scope, and acceptance criteria; `approval_record` is dated. A worker may still be unassigned. | Coordinator records approval, or human |
| `in_progress` | Dependencies checked; coordinator recorded `assigned_to`, `ecosystem`, exclusive `files`, `worktree`, `branch`, and `base_commit`. For a non-editing human review, record `files: []` and worktree/branch/base commit as `not_required`. | Coordinator |
| `review` | Worker handed off a commit and check results, or a non-editing reviewer handed off observations; coordinator is reviewing and integrating. | Coordinator |
| `blocked` | Card states the concrete blocker, responsible party, and next action. | Coordinator |
| `done` | Work is integrated, verification and human acceptance are recorded, and the worker worktree is closed out (or marked `not_required` for a non-editing review). | Coordinator records acceptance, or human |

The human may approve a task in chat or on its card. A direct request for specific work counts as approval; the coordinator records its date and approved scope before worker dispatch. Moving a card to `approved` without a completed `approval_record` does not authorize dispatch until the coordinator resolves that record. The coordinator chooses the worker and ecosystem after approval; changing either does not require renewed approval while the approved scope remains the same.

If the objective, scope, acceptance criteria, or linked contract materially changes, return the card to `backlog` and obtain a fresh approval record. A blocked card may resume its prior approved assignment when scope is unchanged. If a dependency or blocker requires new scope, seek approval first. Workers report blockers and proposed follow-up tasks to the coordinator; they do not edit cards or start adjacent work.

## Card fields and assignment

Keep one card per file in `tasks/` with a stable ID. `status` is the lifecycle field; `approval_record` stores the dated human authorization and its scope. `owner` identifies who is accountable for the result; `assigned_to` and `ecosystem` identify the selected worker. `files` lists its exclusive edit paths. `worktree`, `branch`, and `base_commit` identify the worker checkout. `depends_on` lists prerequisite card IDs. `verification_owner` and `infrastructure_slot` identify who performs checks and who schedules shared Docker/DynamoDB tests. A blocked card records `blocker`, `blocker_owner`, and `next_action`.

Run the read-only board checker with `python scripts/check_board.py` from the repository root. Before a status transition, use `python scripts/check_board.py --target MC-001:in_progress` or `--target MC-001:done` with the actual card ID to check the proposed state without editing the card. Run the normal check again after the transition. It checks card IDs and status, local links, missing or circular dependencies, active edit-scope overlap, coordinator-owned paths assigned to workers, approval and assignment fields, handoff fields, and completion records. It returns a nonzero exit code for errors; an approved card waiting on a dependency produces a warning. It cannot establish whether the human actually approved a scope or whether a written check result is truthful. The coordinator reviews that evidence. The checker accepts the template's flat frontmatter and inline `depends_on`/`files` lists; keep those fields in that format.

Before dispatch, the coordinator checks dependencies and current ownership, makes the card's scope and acceptance criteria concrete, and verifies that no active worker edits the same paths. The portable assignment sent to the worker contains the card ID, approved objective and scope, allowed paths, relevant document links, worktree and branch, base commit, and any infrastructure-slot restriction. A worker must not infer authorization from a Kanban column alone.

## Worktrees, commits, and integration

Use a separate worktree and task branch for each concurrent worker. Before branching, inspect the main checkout for uncommitted files the worker needs. Make a local baseline commit containing only those dependencies; leave unrelated changes untouched. Record that commit as `base_commit`. Do not push unless the human explicitly requests it.

The worker commits only assigned paths and returns the commit hash. Record it in `handoff_commit`, and summarize the dated handoff, including checks actually run and their results or checks not run, in `handoff_record`; keep details in the Handoff section. The coordinator checks the worker commit's changed-file list and diff against the card, then integrates it locally and records `integration_commit`. Resolve conflicts after the worker's handoff; do not allow two workers to edit an actively owned file concurrently. A non-editing human review records observations and uses `not_required` for its commit and worktree fields. The coordinator schedules shared Docker, DynamoDB Local, and HTTP test resources. Workers use shared infrastructure only when assigned that slot; isolated unit tests may run independently in separate worktrees.

### Worktree closeout

After integration, verification, and human acceptance, the coordinator checks the worktree's status and commits. Confirm that it has no uncommitted changes and that every worker commit intended for the task is represented in the integrated result. A merge can be checked by ancestry; for a cherry-pick or other integration method, review patch equivalence and record the mapping in the card. If a commit is missing, or a conflict remains unresolved, keep the worktree and card open until that work is resolved. Do not use forced removal to discard changes.

Remove a clean worker checkout with `git worktree remove <path>` (or archive a managed Codex worktree through its worktree tool). Record the date, removal outcome, and branch disposition in `worktree_cleanup_record` and the Integration and acceptance section. Keep the local task branch by default so `handoff_commit` remains reachable; delete it only after the integrated changes and a recovery reference have been verified. `git worktree list --porcelain` shows remaining checkouts. For non-editing reviews, use `worktree_cleanup_record: not_required`.

## Handoff and acceptance

The worker reports the commit hash, changed files, cross-agent interface changes, checks actually run with results, checks not run, deviations, limitations, blockers, and ownership returned. The coordinator records this report in the card's Handoff section and moves it to `review`. The coordinator integrates, verifies, documents evidence and remaining limits, and presents the outcome for human acceptance. Put dated summaries in `verification_record` and `acceptance_record`. Complete worktree closeout, then move the card to `done`. The card retains the base, handoff, and integration commit references after its worktree is removed.

The task card is a shared handoff record, not a messaging bus. Send assignments and receive reports through the worker's own tool. Do not assume that Codex, Claude Code, or another agent can read a peer's chat, uncommitted checkout, or branch without being given access.

## Direct coordinator work

A single agent acts as coordinator and implementer unless parallel work is explicitly requested. Do not spawn workers merely because this workflow describes them. Record the current checkout, branch and base commit for direct edits; a separate worktree is required for concurrent workers. Preserve unrelated changes, including local setup files and database files.

Direct coordinator work may enter `review` with `handoff_commit: working_tree` when the reviewable diff is uncommitted. Record the changed paths and evidence in the handoff. Before `done`, replace it with an actual local commit and record integration. Do not invent commit hashes or human acceptance. The primary user checkout remains open; record that in its dated cleanup record.

## MiniCloud contracts and verification

Read [the documentation index](README.md), then only the contracts relevant to the card. Changes to HTTP requests/responses, authorization actions, ownership, persistence schemas, asynchronous lifecycle behavior, Dagger wiring, or generated clients must identify compatibility and affected tests in the card. Edit API source annotations rather than generated files under `build/`.

Use Java 25 and the Gradle wrapper. On Windows:

```powershell
.\gradlew.bat test --tests 'jc121f1.service.instance.InstanceServiceTest'
.\gradlew.bat build
python scripts/check_board.py
```

On Linux/macOS use `./gradlew`. `build` runs tests, Checkstyle and SpotBugs, generates the OpenAPI client, coverage report and executable JAR. Report the actual command, result and skipped tests. A local build without infrastructure flags is not evidence that infrastructure tests passed.

`DynamoDbLocalAvailable=True` enables DynamoDB Local tests, including authorization lifecycle E2E. The Docker instance lifecycle E2E additionally needs `DockerE2EAvailable=True`. Prepare a dedicated DynamoDB Local on port 8000, a working Docker daemon and the MiniCloud image before enabling these flags. The workflow under `.github/workflows/` is authoritative for CI infrastructure setup. Never point tests at customer or production data. Coordinate ports, tables, container names and cleanup; separate worktrees alone do not isolate external services. Do not stop peer processes or remove unrelated containers, volumes or database files. Checkstyle/SpotBugs failures remain failures; do not disable gates to complete a card.

For documentation-only changes, run the board checker and validate local links; a Java build is unnecessary unless build behavior changed. For code changes, run focused relevant tests, then the full build before handoff when available; report missing prerequisites and checks not run. Human acceptance is distinct from automated verification.

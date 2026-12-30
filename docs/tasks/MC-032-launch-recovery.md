---
type: task
id: MC-032
status: done
priority: P1
owner: coordinator
assigned_to: coordinator
ecosystem: "Claude Code"
approval_record: "2026-12-30 Jack directly requested this work in the MiniCloud command-line handoff, covering MC-031 to MC-034 as written. No merge, deployment or MC-035 acceptance."
depends_on: [MC-002, MC-005, MC-009, MC-029]
files: [client/trial.py]
branch: claude/MC-034-client
base_commit: 1eed4530ba79fd4008bbceb8c6723156cd99bb6b
worktree: C:/Users/jackc/projects/MiniCloud
handoff_commit: 0f320849c8121a94dbf5d4f8f19f9e5daf91b8f3
handoff_record: "2026-12-30 Handed off in PR 87 with the checks listed below."
integration_commit: 81f3e4278c0a59bcc3a8be854cb334271babc333
verification_record: "2026-12-30 The live trial passed 29 of 29 checks, including the combined replay run. Accepted afterwards."
acceptance_record: "2026-12-30 Jack accepted this card in chat after PR 87 merged."
worktree_cleanup_record: "2026-12-30 Direct work in the primary clone, which stays open. The branch is retained."
blocker: ""
blocker_owner: ""
next_action: "Closed."
verification_owner: coordinator
infrastructure_slot: coordinator
created: 2026-12-29
updated: 2026-12-30
---
# Verify full launch replay and restart recovery

## Objective
Preserve the original launch intent across concurrent retries, lost responses and controller restarts.

## Scope
- Exercise InstanceServiceImpl, DynamoDbInstanceStore and Docker recovery together. Close integration gaps using existing revision guards and lifecycle reservations.
- Compare requested fields independently of allocated ports and resolved digests. Reuse startup recovery and coordinate overlapping edits with MC-003.

## Out of scope
- Periodic drift reconciliation belongs to MC-003. Multi-host fencing is deferred.

## Dependencies and contracts
Requires MC-002, MC-005, MC-009, MC-029 to be done. Covers C01-05, C01-09 in the [customer requirements](../MiniCloud-customer-requirements-0.1-0.3.md). See the [release plan](../release-0.1.md).

## Acceptance criteria
- [x] Race two identical requests and drop a create response. Retry after restart with a moved tag. Observe one record, one container, the original build and one endpoint.
- [x] Vary each requested field independently and expect conflict with no backend mutation. Verify account-scoped token separation.
- [x] Restart with running, deliberately stopped and deleting instances. Verify no duplicates, no unwanted start, completed cleanup and an untouched unrelated container. Run with real DynamoDB Local and Docker.
- [x] Record commands, results, skipped checks and any API or schema compatibility changes.

## Assignment
Built by the coordinator as direct work from the dated request above.

## Blocker
None.

## Handoff
2026-12-30 No product gap was found, so this card changes no server code. `client/trial.py` passed all 29 checks on a disposable Docker host, with MiniCloud installed by `install/setup.py`. `./gradlew build --continue` on Java 25 with real Docker and DynamoDB Local passed 677 tests, 0 skipped, with Checkstyle and SpotBugs main.

| Criterion | Evidence |
| --- | --- |
| Racing first creates, restart, moved tag and racing replays in one run | New in `client/trial.py`: eight concurrent first creates made one container. Their answers were ignored. After the tag moved and the control plane restarted, eight concurrent replays returned one ID, image digest and port, and the original build answered. |
| Create response dropped and still unresolved at a restart | New in `client/trial.py`: the client held no instance ID. Repeating the command after the restart recovered the one instance. |
| Each requested field conflicts | New in `client/trial.py`: nine fields each returned 409 and no container was added. |
| Tokens are scoped to the account | `InstanceIdempotentCreateTest.tokensAreScopedToTheCallingAccount`, with in-memory storage. |
| Running and stopped instances across a restart | New in `client/trial.py`: the running instance kept its ID and endpoint, and the stopped one stayed stopped. |
| Deleting instances across a restart | Not repeated here. PR 73 recorded a packaged run with real Docker and DynamoDB Local that resumed a reserved `DELETING` instance. |
| Unrelated container | `client/trial.py` found the same container ID and start time at the end. |

Earlier evidence is on [MC-002](MC-002-lifecycle-reliability-checkpoints.md) and [MC-003](MC-003-state-reconciliation.md), and in PRs 70, 73, 76, 78, 80 and 82. No API or schema change.

2026-12-30 An independent agent reviewed both pull requests. It found the first version of this evidence too strongly worded, so the trial now runs those cases.

## Integration and acceptance
2026-12-30 Merged in PR 87 at Jack's direction, after an independent agent review. Jack accepted this card in chat. The coordinator then checked each criterion against the evidence above.

Java CI passed on main at `81f3e42` with real Docker and DynamoDB Local ([run](https://github.com/jc121F1/MiniCloud/actions/runs/52811427911)).

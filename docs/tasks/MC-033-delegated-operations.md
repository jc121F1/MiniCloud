---
type: task
id: MC-033
status: done
priority: P1
owner: coordinator
assigned_to: coordinator
ecosystem: "Claude Code"
approval_record: "2026-12-30 Jack directly requested this work in the MiniCloud command-line handoff, covering MC-031 to MC-034 as written. No merge, deployment or MC-035 acceptance."
depends_on: [MC-004, MC-005, MC-031]
files: [src/test/java/jc121f1/e2e/AuthorizationLifecycleEndToEndTest.java]
branch: claude/MC-031-diagnostics
base_commit: 1eed4530ba79fd4008bbceb8c6723156cd99bb6b
worktree: C:/Users/jackc/projects/MiniCloud
handoff_commit: b75fc031ccbf50455db1eab5b823ceb2900d95eb
handoff_record: "2026-12-30 Handed off in PR 86 with the checks listed below."
integration_commit: 36797aed1bf82643daf882a6fc3cca48645243bd
verification_record: "2026-12-30 AuthorizationLifecycleEndToEndTest ran over real HTTP and DynamoDB Local with synthetic users, 0 skipped. Accepted afterwards."
acceptance_record: "2026-12-30 Jack accepted this card in chat after PR 86 merged."
worktree_cleanup_record: "2026-12-30 Direct work in the primary clone, which stays open. The branch is retained."
blocker: ""
blocker_owner: ""
next_action: "Closed."
verification_owner: coordinator
infrastructure_slot: coordinator
created: 2026-12-29
updated: 2026-12-30
---
# Verify scoped operator access end to end

## Objective
Demonstrate delegated lifecycle access with real policies and persisted users.

## Scope
- Extend existing authorization lifecycle coverage only where needed. Provide a repeatable example granting account list and selected instance describe, start and stop.
- Use two accounts and two instances in the first account. Verify direct access, filtered pages and grant revocation.

## Out of scope
- New policy syntax, roles and changes to the MC-004 ownership contract.

## Dependencies and contracts
Requires MC-004, MC-005, MC-031 to be done. Covers C01-10 in the [customer requirements](../MiniCloud-customer-requirements-0.1-0.3.md). See the [release plan](../release-0.1.md).

## Acceptance criteria
- [x] The restricted user sees only the allowed instance and can stop and start it. Delete and log access fail without effects.
- [x] A foreign account cannot use known IDs. Revoking the grant blocks the next request with the same session.
- [x] Record real HTTP and DynamoDB Local evidence and link existing passing tests for cases already covered.
- [x] Record commands, results, skipped checks and any API or schema compatibility changes.

## Assignment
Built by the coordinator as direct work from the dated request above.

## Blocker
None.

## Handoff
2026-12-30 `./gradlew build --continue` on Java 25 with real Docker and DynamoDB Local passed 677 tests, 0 skipped, with Checkstyle and SpotBugs main.

`AuthorizationLifecycleEndToEndTest.delegated_operator_can_only_inspect_and_restart_the_granted_instance` uses real HTTP, real policies and DynamoDB Local, with an in-memory compute backend. It uses two accounts, two instances in the first and one in the second.

- The operator lists only the granted instance, including on a one-row page, and can stop and start it.
- Delete, diagnostics, create and policy changes return 403 without effects. So does every call on the hidden and foreign instances.
- Detaching the policy blocks the next request in the same session, also while a stop is unfinished.

Existing coverage: the other tests in that class cover groups, credentials and policy revisions. `InstanceAuthzIntegrationTest` covers list filtering and changes without a restart. No API or schema change.

## Integration and acceptance
2026-12-30 Merged in PR 86 at Jack's direction, after an independent agent review. Jack accepted this card in chat. The coordinator then checked each criterion against the evidence above.

Java CI passed on main at `81f3e42` with real Docker and DynamoDB Local ([run](https://github.com/jc121F1/MiniCloud/actions/runs/52811427911)).

---
type: task
id: MC-033
status: approved
priority: P1
owner: unassigned
assigned_to: unassigned
ecosystem: unassigned
approval_record: "2026-12-30 Jack directly requested this work in the MiniCloud command-line handoff, covering MC-031 to MC-034 as written. No merge, deployment or MC-035 acceptance."
depends_on: [MC-004, MC-005, MC-031]
files: []
branch: ""
base_commit: ""
worktree: ""
handoff_commit: ""
handoff_record: ""
integration_commit: ""
verification_record: "2026-12-30 AuthorizationLifecycleEndToEndTest ran over real HTTP and DynamoDB Local with synthetic users, 0 skipped. Human acceptance pending."
acceptance_record: ""
worktree_cleanup_record: ""
blocker: ""
blocker_owner: ""
next_action: "Owner closes MC-004 and MC-005, then the coordinator assigns review with MC-031."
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
Owner unassigned. Built as direct work from the dated request above. The card stays `approved` because prerequisite cards are not `done`, although their code is on main.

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
Pending review, CI and human acceptance.

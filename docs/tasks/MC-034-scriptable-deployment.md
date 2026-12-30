---
type: task
id: MC-034
status: approved
priority: P1
owner: coordinator
assigned_to: coordinator
ecosystem: "Claude Code"
approval_record: "2026-12-30 Jack directly requested this work in the MiniCloud command-line handoff, covering MC-031 to MC-034 as written. No merge, deployment or MC-035 acceptance."
depends_on: [MC-005, MC-009, MC-028, MC-029, MC-030, MC-031]
files: [client/**, install/**]
branch: claude/MC-034-client
base_commit: 1eed4530ba79fd4008bbceb8c6723156cd99bb6b
worktree: C:/Users/jackc/projects/MiniCloud
handoff_commit: 0f320849c8121a94dbf5d4f8f19f9e5daf91b8f3
handoff_record: "2026-12-30 Handed off in PR 87 with the checks listed below."
integration_commit: 81f3e4278c0a59bcc3a8be854cb334271babc333
verification_record: "2026-12-30 The live trial passed 29 of 29 checks, and 15 client and 9 installer offline tests passed. Accepted afterwards."
acceptance_record: "2026-12-30 Jack accepted this card in chat after PR 87 merged."
worktree_cleanup_record: ""
blocker: ""
blocker_owner: ""
next_action: "Close after MC-027 and MC-028 are done. MC-034 itself is accepted."
verification_owner: coordinator
infrastructure_slot: coordinator
created: 2026-12-29
updated: 2026-12-30
---
# Deploy and clean up through a resumable client

## Objective
An operator can automate the application journey with a small client and documented native API calls.

## Scope
- Provide an executable script, example input and matching API documentation. Use v1 where available and document remaining lifecycle routes.
- Authenticate, create, wait with a deadline, describe, fetch logs, stop, start and delete. Preserve the token and resource ID across interruption without recording credentials.

## Out of scope
- Generated SDKs, full CLI and browser console remain separate from the release example.

## Dependencies and contracts
Requires MC-005, MC-009, MC-028, MC-029, MC-030, MC-031 to be done. Covers C01-11 in the [customer requirements](../MiniCloud-customer-requirements-0.1-0.3.md). See the [release plan](../release-0.1.md).

Compatibility: the client adds no server route. The installer gains `--allow-image` for digest-pinned images, because an installed MiniCloud could otherwise launch only `jc121f1/alpine`. Installations without it keep that default.

## Acceptance criteria
- [x] Produce machine-readable output and nonzero exits for denial, timeout and failed launch. Include request IDs and safe next steps.
- [x] Resume after losing the create response without duplicate resources. Repeating cleanup leaves unrelated workloads intact.
- [x] Run against a real deployment using only documented interfaces after installation.
- [x] Record commands, results, skipped checks and any API or schema compatibility changes.

## Assignment
Built by the coordinator as direct work from the dated request above.

## Blocker
None.

## Handoff
2026-12-30 `client/trial.py` passed all 29 checks on a disposable Docker host, with MiniCloud installed by `install/setup.py`. `./gradlew build --continue` on Java 25 with real Docker and DynamoDB Local passed 677 tests, 0 skipped, with Checkstyle and SpotBugs main. `client/test_minicloud.py` passed 15 tests and `install/test_setup.py` passed 9, both on Linux.

The trial uses only the [documented client](../../client/README.md) for customer steps. Host Docker commands inject faults and inspect results.

- It drops a create response, restarts the control plane while the outcome is unknown, and repeats the deploy without a second container.
- Denial exits 3, a failed launch 4, a timeout or unknown readiness 5, and a rejected image or busy port 7.
- A delegated operator can inspect and restart, but not read logs or delete. Revocation blocks the next request in the same session.
- Repeating delete succeeds and leaves an unrelated container untouched.
- Control plane logs held no password, session token, replay token or workload output.

Limits: Linux only, one workload per state file, loopback only for plain HTTP. A run against a private registry was not done. This is not the MC-035 trial. That card is unchanged.

2026-12-30 An independent agent reviewed both pull requests. Fixed as a result:

- State now records the account. Before, a retry under another account could mark a running instance as never created, and `delete` then reported success.
- Answers that do not come from the v1 API are named as such and never prove a refusal or deletion.
- Every fault prints one JSON report, requests respect the deadline, and a linked state file shares its lock.
- The install guide says that an earlier cached control.jar has no diagnostics route.

Image approvals cannot be withdrawn by command. The install guide says so.

## Integration and acceptance
2026-12-30 Merged in PR 87 at Jack's direction, after an independent agent review. Jack accepted this card in chat. The coordinator then checked each criterion against the evidence above.

Java CI passed on main at `81f3e42` with real Docker and DynamoDB Local ([run](https://github.com/jc121F1/MiniCloud/actions/runs/52811427911)).

The card stays `approved` because MC-028 is not `done`.

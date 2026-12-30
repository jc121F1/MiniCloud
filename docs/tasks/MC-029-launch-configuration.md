---
type: task
id: MC-029
status: done
priority: P1
owner: unassigned
assigned_to: unassigned
ecosystem: unassigned
approval_record: "2026-12-30 Jack accepted the completed card as written. No earlier scope approval was recorded here."
depends_on: [MC-007]
files: []
branch: not_required
base_commit: not_required
worktree: not_required
handoff_commit: not_required
handoff_record: "2026-12-30 Evidence review of work already on main. No files were edited for this closeout except this card."
integration_commit: not_required
verification_record: "2026-12-30 Launch configuration tests ran against real Docker with 0 skipped, including kernel limits on GitHub."
acceptance_record: "2026-12-30 Jack accepted this card in chat."
worktree_cleanup_record: not_required
blocker: ""
blocker_owner: ""
next_action: "Closed."
verification_owner: coordinator
infrastructure_slot: coordinator
created: 2026-12-29
updated: 2026-12-30
---
# Apply process configuration and resource limits

## Objective
Run the requested command with the same arguments, configuration and limits after recreation.

## Scope
- Extend CreateInstanceRequest, instance persistence, describe and DockerComputeBackend for command, ordered arguments and bounded non-secret environment values.
- Document CPU and memory units. Apply effective limits on Linux. Extend the shared replay comparison for these fields.

## Out of scope
- Named types, labels and tags remain in MC-008. Secrets and quota accounting are separate.

## Dependencies and contracts
Requires MC-007 to be done. Covers C01-04, C01-05 in the [customer requirements](../MiniCloud-customer-requirements-0.1-0.3.md). See the [release plan](../release-0.1.md).

## Acceptance criteria
- [x] Round-trip old and new rows. A Docker fixture reports the expected arguments and environment. Inspect effective CPU and memory limits on the host.
- [x] Invalid sizes, names and oversized input fail before backend work. Unspecified fields preserve image defaults.
- [x] Environment key order does not change replay. Changed argument order, environment value or resource limit conflicts with the original token.
- [x] Record commands, results, skipped checks and any API or schema compatibility changes.

## Assignment
Unassigned. Follow the [agent workflow](../AGENT_WORKFLOW.md) after scope approval.

## Blocker
None.

## Handoff
See the merged pull requests below.

## Integration and acceptance
2026-12-30 Jack accepted this card in chat. The coordinator then checked each criterion against the evidence below.

Merged in PR 78, branch `codex/mc029-launch`, head `b2dfec0`.

- **Arguments, environment and limits:** `InstanceServiceEndToEndTest.LaunchConfigurationBlock`. On GitHub it must read the CPU and memory limits from cgroup v2, so the passing run covers kernel enforcement.
- **Old and new rows:** `InstanceOwnershipTest.launchSettingsSurviveDynamoAndLegacyRowsKeepImageDefaults`.
- **Invalid input and replay:** `InstanceIdempotentCreateTest.invalidLaunchFailsBeforeResolutionWithoutEchoingValues` and `launchIntentUsesOrderedArgumentsAndUnorderedEnvironment`.

Java CI passed on main at `81f3e42` with real Docker and DynamoDB Local ([run](https://github.com/jc121F1/MiniCloud/actions/runs/52811427911)).

---
type: task
id: MC-029
status: backlog
priority: P1
owner: unassigned
assigned_to: unassigned
ecosystem: unassigned
approval_record: ""
depends_on: [MC-007]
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
next_action: "Human reviews and approves scope; coordinator records approval_record."
verification_owner: coordinator
infrastructure_slot: coordinator
created: 2026-12-29
updated: 2026-12-29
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
- [ ] Round-trip old and new rows. A Docker fixture reports the expected arguments and environment. Inspect effective CPU and memory limits on the host.
- [ ] Invalid sizes, names and oversized input fail before backend work. Unspecified fields preserve image defaults.
- [ ] Environment key order does not change replay. Changed argument order, environment value or resource limit conflicts with the original token.
- [ ] Record commands, results, skipped checks and any API or schema compatibility changes.

## Assignment
Unassigned. Follow the [agent workflow](../AGENT_WORKFLOW.md) after scope approval.

## Blocker
None.

## Handoff
Pending.

## Integration and acceptance
Pending.

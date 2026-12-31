---
type: task
id: MC-017
status: in_progress
priority: P2
owner: coordinator
assigned_to: coordinator
ecosystem: Codex
approval_record: "2026-12-31 Jack approved MC-017 as written for append-only authorization audit log at 01:17:42 ET. Cloud only. No production deployment or acceptance."
depends_on: [MC-004]
files: [src/main/java/jc121f1/services/authz/audit/**, src/test/java/jc121f1/mc017/**]
branch: codex/approved-lanes
base_commit: 35cd030ae31f5119285039c37bcd387265a86cd9
worktree: /workspace/mcb
handoff_commit: ""
handoff_record: ""
integration_commit: ""
verification_record: ""
acceptance_record: ""
worktree_cleanup_record: ""
blocker: ""
blocker_owner: ""
next_action: "Implement and return evidence for coordinator integration."
verification_owner: coordinator
infrastructure_slot: coordinator
created: 2026-12-11
updated: 2026-12-31
---
# Record an audit log

## Objective
Every mutating API call is recorded with principal, action, resource and outcome.

## Scope
- Append-only audit record store and query endpoint.
- Capture at the authorization decision point for allow and deny.
- Retention setting.

## Out of scope
- External SIEM export.

## Dependencies and contracts
Requires MC-004 to be done.
Use the principal, action and resource data produced by [the authorization design](../authz-design.md). Never record secrets or request bodies containing them.

## Acceptance criteria
- [ ] Allowed and denied calls both produce records.
- [ ] Audit records cannot be edited or deleted through the API.
- [ ] Query is limited by authorization and supports time filtering.
- [ ] Verification requested/required by the assignment, with evidence reported.

## Assignment
See the exclusive paths and checkout above. Coordinator stages shared wiring and infrastructure tests.

## Blocker
None.

## Handoff
Pending.

## Integration and acceptance
Pending.

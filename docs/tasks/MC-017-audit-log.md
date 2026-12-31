---
type: task
id: MC-017
status: done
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
handoff_commit: 267bdfca470228427b975c5839ceda5d2a8cd86f
handoff_record: "2026-12-31 DynamoDB Local stored both decisions at the same timestamp and filtered by time and account. Live HTTP owner query returned allow and deny events. Credential query was denied."
integration_commit: 8ae5682ca3830c086330d79a06831cb7e857edf5
verification_record: "2026-12-31 DynamoDB Local and HTTP verified account and time filters, allow and deny decisions and owner-only queries. Delivery is best effort and physical TTL deletion may lag."
acceptance_record: "2026-12-31 Jack accepted the verified scope and limits below only at 08:31 ET."
worktree_cleanup_record: "2026-12-31 Removed clean checkout and retained branch."
blocker: ""
blocker_owner: ""
next_action: ""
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

Checks apply only within the limits recorded under Integration and acceptance.

- [x] Allowed and denied calls both produce records.
- [x] Audit records cannot be edited or deleted through the API.
- [x] Query is limited by authorization and supports time filtering.
- [x] Verification requested/required by the assignment, with evidence reported.

## Assignment
See the exclusive paths and checkout above. Coordinator stages shared wiring and infrastructure tests.

## Blocker
None.

## Handoff
DynamoDB Local stored both decisions at the same timestamp and filtered by time and account. Live HTTP owner query returned allow and deny events. Credential query was denied. See [instance extensions](../instance-extensions.md) and the integrated branch codex/approved-lanes.

## Integration and acceptance
2026-12-31 · Jack accepted the verified scope and limits below only at 08:31 ET. Source integrated in #89. DynamoDB Local and HTTP verified account and time filters, allow and deny decisions and owner-only queries. Delivery is best effort and physical TTL deletion may lag.

Removed clean checkout and retained branch.

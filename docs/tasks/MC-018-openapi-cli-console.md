---
type: task
id: MC-018
status: in_progress
priority: P3
owner: coordinator
assigned_to: mc018
ecosystem: Codex
approval_record: "2026-12-31 Jack approved MC-018 as written for OpenAPI, CLI and web console at 01:17:42 ET. Cloud only. No production deployment or acceptance."
depends_on: [MC-034]
files: [client/**, console/**]
branch: codex/mc018
base_commit: 35cd030ae31f5119285039c37bcd387265a86cd9
worktree: /workspace/mc018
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
# Publish the OpenAPI spec, full CLI and web console

## Objective
Publish the OpenAPI spec, full CLI and web console after the [0.1 scope](../release-0.1.md) in MC-034.

## Scope
- Generate the specification from source annotations and expand the release script into a supported CLI covering instance lifecycle and auth.
- Provide a minimal web console for listing and managing instances.

## Out of scope
- Mobile apps.

## Dependencies and contracts
Requires [MC-034](MC-034-scriptable-deployment.md) to be done. Preserve the existing API and authorization behaviour.

## Acceptance criteria
- [ ] Validate the generated specification against live routes.
- [ ] CLI and console each complete the authenticated create-to-delete journey.
- [ ] Record verification commands and results.

## Assignment
See the exclusive paths and checkout above. Coordinator stages shared wiring and infrastructure tests.

## Blocker
None.

## Handoff
Pending.

## Integration and acceptance
Pending.

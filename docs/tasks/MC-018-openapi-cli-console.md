---
type: task
id: MC-018
status: done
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
handoff_commit: a0d31a6a2e9fd70330cda7af8af6b336eddf5863
handoff_record: "2026-12-31 19 CLI and 3 console tests passed. The CLI and Chromium console each completed the live create, inspect, stop, start and delete journey. Eight operations matched generated OpenAPI statuses."
integration_commit: 8ae5682ca3830c086330d79a06831cb7e857edf5
verification_record: "2026-12-31 19 CLI and three console tests passed. CLI and loopback Chromium exercised authenticated creation through deletion. Eight route/status combinations were compared with OpenAPI, without exhaustive parity testing."
acceptance_record: "2026-12-31 Jack accepted the verified scope and limits below only at 08:31 ET."
worktree_cleanup_record: "2026-12-31 Removed clean checkout and retained branch. git cherry confirmed 05b1e6c matches the recorded handoff patch."
blocker: ""
blocker_owner: ""
next_action: ""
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

Checks apply only within the limits recorded under Integration and acceptance.

- [x] Validate the generated specification against live routes.
- [x] CLI and console each complete the authenticated create-to-delete journey.
- [x] Record verification commands and results.

## Assignment
See the exclusive paths and checkout above. Coordinator stages shared wiring and infrastructure tests.

## Blocker
None.

## Handoff
19 CLI and 3 console tests passed. The CLI and Chromium console each completed the live create, inspect, stop, start and delete journey. Eight operations matched generated OpenAPI statuses. See [instance extensions](../instance-extensions.md) and the integrated branch codex/approved-lanes.

## Integration and acceptance
2026-12-31 · Jack accepted the verified scope and limits below only at 08:31 ET. Source integrated in #89. 19 CLI and three console tests passed. CLI and loopback Chromium exercised authenticated creation through deletion. Eight route/status combinations were compared with OpenAPI, without exhaustive parity testing.

Removed clean checkout and retained branch. git cherry confirmed 05b1e6c matches the recorded handoff patch.

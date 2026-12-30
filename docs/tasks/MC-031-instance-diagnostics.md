---
type: task
id: MC-031
status: approved
priority: P1
owner: unassigned
assigned_to: unassigned
ecosystem: unassigned
approval_record: "2026-12-30 Jack directly requested this work in the MiniCloud command-line handoff, covering MC-031 to MC-034 as written. No merge, deployment or MC-035 acceptance."
depends_on: [MC-004]
files: []
branch: ""
base_commit: ""
worktree: ""
handoff_commit: ""
handoff_record: ""
integration_commit: ""
verification_record: "2026-12-30 Full build with real Docker and DynamoDB Local passed 677 tests, 0 skipped. Human acceptance pending."
acceptance_record: ""
worktree_cleanup_record: ""
blocker: ""
blocker_owner: ""
next_action: "Owner closes MC-004, then the coordinator assigns review of the diagnostics pull request."
verification_owner: coordinator
infrastructure_slot: coordinator
created: 2026-12-29
updated: 2026-12-30
---
# Read bounded logs and startup errors

## Objective
Diagnose failed launches and exited applications without host access.

## Scope
- Add an instance log action to the catalog and enforce it in the service. Read bounded stdout and stderr through ComputeBackend using tail and since filters.
- Expose safe startup failure information even before a container exists. Include a request ID, stable code, recovery guidance and uncertain outcomes.

## Out of scope
- Exec remains in MC-010. No permanent log archive or streaming terminal.

## Dependencies and contracts
Requires MC-004 to be done. Covers C01-08 in the [customer requirements](../MiniCloud-customer-requirements-0.1-0.3.md). See the [release plan](../release-0.1.md).

Compatibility: adds `GET /v1/instances/{instanceId}/diagnostics` and the action `instance:ReadLogs`. No existing route or stored field changes. **Existing policies with `instance:*` on an instance now include log access**, as with any registered action. Deny statements include it too.

## Acceptance criteria
- [x] Test both streams, bounds, timestamps, a stopped process and an empty result against Docker.
- [x] A describe-only principal and a different account receive no log content or backend details.
- [x] A failed pull and immediate exit can be distinguished without host logs. Verify credentials and raw backend exceptions are absent from platform errors.
- [x] Record commands, results, skipped checks and any API or schema compatibility changes.

## Assignment
Owner unassigned. Built as direct work from the dated request above. The card stays `approved` because prerequisite cards are not `done`, although their code is on main.

## Blocker
None.

## Handoff
2026-12-30 `./gradlew build --continue` on Java 25 with real Docker and DynamoDB Local passed 677 tests, 0 skipped, with Checkstyle and SpotBugs main.

- `InstanceServiceEndToEndTest.DiagnosticsBlock` reads both streams, timestamps, `tail`, `since`, exit code 17, an empty result and a command that cannot start from real containers.
- `DockerComputeBackendTest` covers the 256 KiB limit, out-of-memory exits, image mismatch and withheld Docker errors with a mocked client. A real out-of-memory exit was not run.
- `InstanceAuthzIntegrationTest.v1DiagnosticsNeedTheirOwnGrantAndValidBounds` covers describe-only and foreign callers over HTTP.
- A failed pull is refused at create with field code `unavailable`, so there is no instance to diagnose. An immediate exit reports `EXITED` or `START_FAILED`.

Limits: output disappears with the container, and a logging driver that cannot be read reports `logsAvailable: false`. Only the default `json-file` driver was run.

## Integration and acceptance
Pending review, CI and human acceptance.

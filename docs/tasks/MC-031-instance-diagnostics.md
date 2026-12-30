---
type: task
id: MC-031
status: done
priority: P1
owner: coordinator
assigned_to: coordinator
ecosystem: "Claude Code"
approval_record: "2026-12-30 Jack directly requested this work in the MiniCloud command-line handoff, covering MC-031 to MC-034 as written. No merge, deployment or MC-035 acceptance."
depends_on: [MC-004]
files: [README.md, docs/authz-design.md, src/main/java/jc121f1/model/instance/InstanceDiagnostics.java, src/main/java/jc121f1/services/instance/**, src/main/java/jc121f1/wbs/handlers/instance/InstanceHandlers.java, src/main/java/jc121f1/wbs/services/InstanceWebService.java, src/test/java/jc121f1/e2e/InstanceServiceEndToEndTest.java, src/test/java/jc121f1/integration/InstanceAuthzIntegrationTest.java, src/test/java/jc121f1/service/authz/ActionRegistryTest.java, src/test/java/jc121f1/service/instance/compute/docker/DockerComputeBackendTest.java]
branch: claude/MC-031-diagnostics
base_commit: 1eed4530ba79fd4008bbceb8c6723156cd99bb6b
worktree: C:/Users/jackc/projects/MiniCloud
handoff_commit: b75fc031ccbf50455db1eab5b823ceb2900d95eb
handoff_record: "2026-12-30 Handed off in PR 86 with the checks listed below."
integration_commit: 36797aed1bf82643daf882a6fc3cca48645243bd
verification_record: "2026-12-30 Full build with real Docker and DynamoDB Local passed 677 tests, 0 skipped. Accepted afterwards."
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
Built by the coordinator as direct work from the dated request above.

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
2026-12-30 Merged in PR 86 at Jack's direction, after an independent agent review. Jack accepted this card in chat. The coordinator then checked each criterion against the evidence above.

Java CI passed on main at `81f3e42` with real Docker and DynamoDB Local ([run](https://github.com/jc121F1/MiniCloud/actions/runs/52811427911)).

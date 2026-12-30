---
type: task
id: MC-027
status: done
priority: P1
owner: unassigned
assigned_to: unassigned
ecosystem: unassigned
approval_record: "2026-12-30 PR 74 records that Jack approved this scope."
depends_on: []
files: []
branch: not_required
base_commit: not_required
worktree: not_required
handoff_commit: not_required
handoff_record: "2026-12-30 Evidence review of work already on main. No files were edited for this closeout except this card."
integration_commit: not_required
verification_record: "2026-12-30 PR 74 records the failure and resume runs. Follow-up runs covered an interrupted setup and a failing metadata service on disposable Docker hosts."
acceptance_record: "2026-12-30 Jack accepted this card in chat, provided the two missing installer tests passed. They did."
worktree_cleanup_record: not_required
blocker: ""
blocker_owner: ""
next_action: "Closed."
verification_owner: coordinator
infrastructure_slot: coordinator
created: 2026-12-29
updated: 2026-12-30
---
# Install MiniCloud on one Docker host

## Objective
Start a disposable development deployment from a clean Linux Docker host using one documented command.

## Scope
- Package the Java 25 runtime and control plane. Configure the metadata endpoint in ServiceModule and Docker connectivity through existing environment wiring.
- Provide a local development store, preflight checks, bounded startup and repeatable installation. Document prerequisites, owned resources and safe removal.

## Out of scope
- Production storage, application volumes and cluster installation.

## Dependencies and contracts
No prerequisite cards. Covers C01-01 in the [customer requirements](../MiniCloud-customer-requirements-0.1-0.3.md). See the [release plan](../release-0.1.md).

## Acceptance criteria
- [x] An empty host reaches authenticated-service availability without a host JDK or manual database setup. Document the development-only storage limits.
- [x] Unavailable Docker, occupied ports, unwritable storage and unavailable metadata each give actionable failures. Never report successful installation on a failed check.
- [x] Interrupt after provisioning metadata and rerun twice. Verify one deployment, preserved data and no changes to unrelated containers.
- [x] Record commands, results, skipped checks and any API or schema compatibility changes.

## Assignment
Unassigned. Follow the [agent workflow](../AGENT_WORKFLOW.md) after scope approval.

## Blocker
None.

## Handoff
See the merged pull requests below.

## Integration and acceptance
2026-12-30 Jack accepted this card in chat, provided two missing tests passed. Merged in PR 74, branch `codex/mc027-028-install`, head `d405657`.

- **Clean host:** `client/trial.py` installed once on a new Docker daemon with no images and no host JDK. PR 74 has more runs.
- **Failures:** PR 74 records checks of missing Docker, occupied ports, unwritable storage, competing container names and a missing database file. The 2026-12-30 runs below add a failing metadata service.
- **Interrupted setup and unrelated containers:** covered by the 2026-12-30 runs below.

### Follow-up runs, 2026-12-30

Ran `python3 install/setup.py` from this branch, whose installer matches main at `81f3e42`, on two disposable Docker 29.10.2 hosts with synthetic credentials. The control plane JAR was built once and reused. The fault scripts are not in the repository.

| Fault | Result |
| --- | --- |
| Ctrl+C once metadata was healthy and before the control plane started, then two reruns | Both reruns passed with the same owner and account. Same Compose project, metadata container and database file. One deployment. |
| Unrelated running container, stopped container, volume and network | Unchanged after the interruption, both reruns and later crashes, including container IDs, process ID and start times. |
| Metadata hung during the first startup | Failed after 62 seconds. No owner recorded. The same command then completed. |
| Metadata killed before the first owner was created | Failed. No owner recorded. The same command then completed. |
| Metadata killed or hung at sign-in on an existing installation | Failed after about 6 seconds. The same command then returned the same owner. |

Every failure exited nonzero and told the operator to check metadata.

The first run had one failed check. After `docker unpause`, Docker reports a container as unhealthy until its next probe, about 3 seconds later, so an immediate rerun failed. Rerunning after the probe passed. That failure also kept two crash checks from reaching the owner prompt, so they were rerun and are reported above.

Not run: killing metadata while the account-creation request is in flight. PR 74 covers a lost response to that request.

Java CI passed on main at `81f3e42` with real Docker and DynamoDB Local ([run](https://github.com/jc121F1/MiniCloud/actions/runs/52811427911)).

---
type: task
id: MC-027
status: approved
priority: P1
owner: unassigned
assigned_to: unassigned
ecosystem: unassigned
approval_record: "2026-12-30 PR 74 records that Jack approved this scope."
depends_on: []
files: []
branch: ""
base_commit: ""
worktree: ""
handoff_commit: ""
handoff_record: ""
integration_commit: ""
verification_record: "2026-12-30 PR 74 records the failure and resume runs. The MC-034 trial installed on a fresh Docker host. Human acceptance pending."
acceptance_record: ""
worktree_cleanup_record: ""
blocker: ""
blocker_owner: ""
next_action: "Jack accepts or rejects MC-027. It was not in the 2026-12-30 acceptance."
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
- [ ] An empty host reaches authenticated-service availability without a host JDK or manual database setup. Document the development-only storage limits.
- [ ] Unavailable Docker, occupied ports, unwritable storage and unavailable metadata each give actionable failures. Never report successful installation on a failed check.
- [ ] Interrupt after provisioning metadata and rerun twice. Verify one deployment, preserved data and no changes to unrelated containers.
- [ ] Record commands, results, skipped checks and any API or schema compatibility changes.

## Assignment
Unassigned. Follow the [agent workflow](../AGENT_WORKFLOW.md) after scope approval.

## Blocker
None.

## Handoff
See the merged pull requests below.

## Integration and acceptance
Merged in PR 74, branch `codex/mc027-028-install`, head `d405657`. **Not accepted yet.** The evidence supports every criterion except where noted:

- **Clean host:** `client/trial.py` installed once on a new Docker daemon with no images and no host JDK. PR 74 has more runs.
- **Failures:** PR 74 records checks of missing Docker, occupied ports, unwritable storage, competing container names and a missing database file. It does not record a metadata service that fails while running.
- **Interrupted setup:** PR 74 started only the metadata service, then ran setup three times. The owner and account IDs matched.
- **Unrelated containers:** the MC-034 trial left one untouched across install, restarts and cleanup. The interrupted-setup run did not record that check.

Java CI passed on main at `81f3e42` with real Docker and DynamoDB Local ([run](https://github.com/jc121F1/MiniCloud/actions/runs/52811427911)).

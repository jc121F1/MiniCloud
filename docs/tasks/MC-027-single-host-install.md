---
type: task
id: MC-027
status: backlog
priority: P1
owner: unassigned
assigned_to: unassigned
ecosystem: unassigned
approval_record: ""
depends_on: []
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
Pending.

## Integration and acceptance
Pending.

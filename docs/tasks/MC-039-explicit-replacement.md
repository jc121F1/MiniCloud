---
type: task
id: MC-039
status: in_progress
priority: P1
owner: coordinator
assigned_to: coordinator
ecosystem: Codex
approval_record: "2026-12-31 Jack selected Approve explicit replacement at 10:44:30 ET. Owner-approved handoff of existing private grants after readiness verification."
depends_on: [MC-014, MC-016]
files: [src/main/java/jc121f1/services/network/**, src/main/java/jc121f1/services/volume/AttachmentAction.java, src/main/java/jc121f1/services/authz/AuthorizationRules.java, src/main/java/jc121f1/wbs/services/ResourceHandlers.java, src/main/java/jc121f1/wbs/services/InstanceWebService.java, src/test/java/jc121f1/mc039/**, src/test/java/jc121f1/mc014/PrivateNetworksTest.java, src/test/java/jc121f1/service/authz/ActionRegistryTest.java, docs/instance-extensions.md, .github/workflows/replace-guest.yml]
branch: codex/replace
base_commit: 56b42e63abba023cebf52cd0b609e52f434d6f0e
worktree: /workspace/replace
handoff_commit: ""
handoff_record: ""
integration_commit: ""
verification_record: ""
acceptance_record: ""
worktree_cleanup_record: ""
blocker: ""
blocker_owner: ""
next_action: Implement and qualify explicit per-grant handoff.
verification_owner: coordinator
infrastructure_slot: coordinator
created: 2026-12-31
updated: 2026-12-31
---
# Preserve a private endpoint on explicit replacement

## Objective
Keep the private client address across an explicit, fail-closed replacement.

## Scope
Suspend an existing directed rule and transfer it to a ready instance in the same account and network after deletion of the old target. Verify exact endpoint continuity and retained data.

## Out of scope
General DNS, balancing, multi-host operation and 0.2 acceptance.

## Dependencies and contracts
MC-014 and MC-016. Follow the [authorization design](../authz-design.md).

## Acceptance criteria
- [ ] Only the owner can transfer an existing grant. Names alone confer no authority.
- [ ] No simultaneous old and new access. Reject unready targets and preserve revocation across replay.
- [ ] Verify private access, denial, restart, recovery, quotas and cleanup in an isolated guest.

## Assignment
Coordinator owns source, checks and the isolated test branch codex/replace-isolated at /workspace/replace-isolated.

## Blocker
None.

## Handoff
Pending.

## Integration and acceptance
Pending.

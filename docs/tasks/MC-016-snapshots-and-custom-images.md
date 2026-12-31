---
type: task
id: MC-016
status: in_progress
priority: P2
owner: coordinator
assigned_to: coordinator
ecosystem: Codex
approval_record: "2026-12-31 Jack approved MC-016 development at 09:45 ET for single-host snapshots, restore and custom images."
depends_on: [MC-007, MC-013]
files: [src/main/java/jc121f1/services/volume/**, src/main/java/jc121f1/services/instance/**, src/main/java/jc121f1/services/authz/AuthorizationRules.java, src/main/java/jc121f1/wbs/services/**, src/test/java/jc121f1/mc016/**, src/test/java/jc121f1/service/authz/ActionRegistryTest.java, docs/recovery.md]
branch: codex/mc016
base_commit: bba2f929fb43622a5dc59d739b69afc0b21c19d3
worktree: /workspace/mc016
handoff_commit: ""
handoff_record: ""
integration_commit: ""
verification_record: ""
acceptance_record: ""
worktree_cleanup_record: ""
blocker: ""
blocker_owner: ""
next_action: Implement and verify detached snapshots and stopped synthetic image recovery.
verification_owner: coordinator
infrastructure_slot: coordinator
created: 2026-12-11
updated: 2026-12-31
---
# Add snapshots and custom images

## Objective
A volume or instance can be captured and used to launch new instances.

## Scope
- Snapshot resource for volumes.
- Image creation from an instance (Docker commit or equivalent).
- Launch from a custom image or snapshot, with ownership and sharing rules.

## Out of scope
- Cross-host image distribution (MC-022).

## Dependencies and contracts
Requires MC-007, MC-013 to be done.
State persistence changes; follow [the authorization design](../authz-design.md) for new actions.

## Acceptance criteria
- [ ] A snapshot restores identical data into a new volume.
- [ ] A custom image launches an instance with the captured filesystem.
- [ ] Deleting a source does not break dependent snapshots or images.
- [ ] Verification requested/required by the assignment, with evidence reported.

## Assignment
Coordinator owns integration, metadata, API and disposable test infrastructure. Codex workers based on bba2f92 use codex/mc016-copy at /workspace/mc016-copy for DockerVolumes.java and VolumeBackend.java plus mc016/CopyTest.java, and codex/mc016-image at /workspace/mc016-image for services/volume/DockerImages.java and mc016/ImageTest.java. No shared service slots for workers.

## Blocker
None.

## Handoff
Pending.

## Integration and acceptance
Pending.

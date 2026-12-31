---
type: task
id: MC-008
status: done
priority: P1
owner: coordinator
assigned_to: mc008
ecosystem: Codex
approval_record: "2026-12-31 Jack approved MC-008 as written for named instance types and tags at 01:17:42 ET. Cloud only. No production deployment or acceptance."
depends_on: [MC-029]
files: [src/main/java/jc121f1/model/instance/**, src/main/java/jc121f1/services/instance/LaunchValidation.java, src/main/java/jc121f1/services/instance/InstanceServiceImpl.java, src/main/java/jc121f1/services/instance/compute/docker/DockerComputeBackend.java, src/main/java/jc121f1/services/instance/store/**, src/main/java/jc121f1/wbs/handlers/instance/InstanceV1.java, src/test/java/jc121f1/mc008/**]
branch: codex/mc008
base_commit: 35cd030ae31f5119285039c37bcd387265a86cd9
worktree: /workspace/mc008
handoff_commit: 3a29674862c62334ac7f8462ee23efc02a8b6df3
handoff_record: "2026-12-31 137 focused tests passed. Docker inspect confirmed the small preset of 1 CPU and 256 MiB and a namespaced role label. The cloud daemon has no cgroup driver, so runtime throttling remains unverified."
integration_commit: 8ae5682ca3830c086330d79a06831cb7e857edf5
verification_record: "2026-12-31 Docker inspect verified small (1 CPU, 256 MiB) and tags. Hosted cgroup checks cover kernel limits on a separate launch, not sustained throttling of every preset."
acceptance_record: "2026-12-31 Jack accepted the verified scope and limits below only at 08:31 ET."
worktree_cleanup_record: "2026-12-31 Removed clean checkout and retained branch. git cherry confirmed e323a33 matches the recorded handoff patch."
blocker: ""
blocker_owner: ""
next_action: ""
verification_owner: coordinator
infrastructure_slot: coordinator
created: 2026-12-11
updated: 2026-12-31
---
# Add tags and named instance types

## Objective
Add tags and named instance types after the [0.1 scope](../release-0.1.md) in MC-029.

## Scope
- Map named types to the existing CPU and memory limits. Preserve raw sizing and define conflict rules.
- Persist and expose tags and apply validated labels through the backend.

## Out of scope
- Quotas (MC-012).
- Secrets management.

## Dependencies and contracts
Requires [MC-029](MC-029-launch-configuration.md) to be done. Preserve the existing API and authorization behaviour.

## Acceptance criteria

Checks apply only within the limits recorded under Integration and acceptance.

- [x] Unknown or conflicting types fail validation. Existing raw requests still work.
- [x] Round-trip tags and verify effective labels and resource limits on Docker.
- [x] Record verification commands and results.

## Assignment
See the exclusive paths and checkout above. Coordinator stages shared wiring and infrastructure tests.

## Blocker
None.

## Handoff
137 focused tests passed. Docker inspect confirmed the small preset of 1 CPU and 256 MiB and a namespaced role label. The cloud daemon has no cgroup driver, so runtime throttling remains unverified. See [instance extensions](../instance-extensions.md) and the integrated branch codex/approved-lanes.

## Integration and acceptance
2026-12-31 · Jack accepted the verified scope and limits below only at 08:31 ET. Source integrated in #89. Docker inspect verified small (1 CPU, 256 MiB) and tags. Hosted cgroup checks cover kernel limits on a separate launch, not sustained throttling of every preset.

Removed clean checkout and retained branch. git cherry confirmed e323a33 matches the recorded handoff patch.

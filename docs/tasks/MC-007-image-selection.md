---
type: task
id: MC-007
status: done
priority: P1
owner: coordinator
assigned_to: coordinator
ecosystem: Codex
approval_record: "2026-12-29 Jack approved image selection and replay under the 0.1 compute scope and authorized the source merge."
depends_on: []
files: [src/main/java/jc121f1/dagger/instance/InstanceServiceModule.java, src/main/java/jc121f1/model/instance/ComputeStatus.java, src/main/java/jc121f1/model/instance/api/request/CreateInstanceRequest.java, src/main/java/jc121f1/model/instance/dao/DockerContainer.java, src/main/java/jc121f1/model/instance/dao/Instance.java, src/main/java/jc121f1/services/instance/ImagePolicy.java, src/main/java/jc121f1/services/instance/InstanceReconciler.java, src/main/java/jc121f1/services/instance/InstanceServiceImpl.java, src/main/java/jc121f1/services/instance/compute/ImageResolver.java, src/main/java/jc121f1/services/instance/compute/docker/DockerComputeBackend.java, src/main/java/jc121f1/services/instance/compute/docker/DockerInventory.java, src/main/java/jc121f1/services/instance/store/nosql/DynamoDbInstanceStore.java, src/main/java/jc121f1/wbs/handlers/instance/InstanceV1.java, src/test/java/jc121f1/dagger/instance/InstanceServiceModuleTest.java, src/test/java/jc121f1/integration/InstanceAuthzIntegrationTest.java, src/test/java/jc121f1/model/instance/InstanceOwnershipTest.java, src/test/java/jc121f1/service/instance/InstanceIdempotentCreateTest.java, src/test/java/jc121f1/service/instance/InstanceReconcilerTest.java, src/test/java/jc121f1/service/instance/InstanceStartupTest.java, src/test/java/jc121f1/service/instance/compute/docker/DockerBackendEventLifecycleTest.java, src/test/java/jc121f1/service/instance/compute/docker/DockerComputeBackendTest.java, src/test/java/jc121f1/services/instance/ImagePolicyTest.java]
branch: codex/mc007-image-pinning
base_commit: a2a672b7afea3fa084d0607ebb36f01f659de65b
worktree: /tmp/mc007
handoff_commit: 0c456f70f4b4f4ce971c4bee4ef558ab1014e6d4
handoff_record: "2026-12-29 Coordinator integrated the implementation and startup health guards. Two independent reviews passed."
integration_commit: 13766d08b005079bc120ef2a7629146c4e88753c
verification_record: "2026-12-29 133 focused tests and 611 full-build tests passed. Packaged Main verified two local images and recovery."
acceptance_record: "2026-12-29 Jack explicitly accepted MC-007 after #76 for measured local images. External registry success remains untested."
worktree_cleanup_record: "2026-12-29 Verified clean integrated history, retained branch and bundle, and switched the primary clone off the task branch. No linked worker checkout remains."
blocker: ""
blocker_owner: ""
next_action: "Closed."
verification_owner: coordinator
infrastructure_slot: coordinator
created: 2026-12-11
updated: 2026-12-29
---
# Allow choosing an instance image

## Objective
Callers pick an image from an allowlist instead of the hard-coded `jc121f1/alpine`.

## Scope
- Persist the requested image and resolved digest separately. Compare requested intent before resolving a tag on replay. Launch and recover by digest. See C01-03 and C01-05 in the [release plan](../release-0.1.md).
- Image field on create requests, persistence and describe output.
- Configurable allowlist and a default image.
- Image pull handling and clear errors for unknown or unavailable images.

## Out of scope
- Custom image creation (MC-016).
- Registry credentials.

## Dependencies and contracts
No prerequisite cards.
State API and persistence compatibility; existing instances keep the default image.

## Acceptance criteria
- [x] Two allowed images run through the API and describe reports both reference and digest.
- [x] A moved tag preserves the original build on replay. A changed reference conflicts for the same token.
- [x] A failed pull is distinguishable from policy rejection and leaves no orphan.
- [x] Create with an allowed image works; a disallowed image is rejected with the contract error.
- [x] Existing records without an image still load.
- [x] README and API examples updated.
- [x] Verification requested/required by the assignment, with evidence reported.

## Assignment
The coordinator owned the isolated clone and final integration. The image_source implementer handled the instance code and tests in the same checkout.

## Blocker
None.

## Handoff
2026-12-29 PR #76 added optional image selection, persisted the reference and local Docker image ID, and kept legacy records readable. New responses expose image and imageDigest. Startup and periodic recovery quarantine wrong-image replacements. The README includes the operator settings and an API example.

## Integration and acceptance
2026-12-29 Jack accepted the measured behavior after #76 merged. Java 25 and the Gradle wrapper passed 611 tests with DynamoDB Local and Docker enabled, none skipped. The packaged application ran two distinct local images. A dropped response, tag change and restart preserved the original pin. A changed image conflicted, and both denial and a failed loopback pull left no workload. Successful external registry downloads were not tested. Recovery requires the pinned image to remain cached. The coordinator retained the primary clone, clean task branch, bundle and reports.

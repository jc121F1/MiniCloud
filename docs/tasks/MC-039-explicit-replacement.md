---
type: task
id: MC-039
status: done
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
handoff_commit: dc6d7c495b00eadde908acd10f7bf9184100ffde
handoff_record: "2026-12-31 Focused Gradle 42 passed. Full offline build 632 passed, 91 skipped. Checkstyle and SpotBugs main passed."
integration_commit: 615d9886014a5f9d08a5b61dccb3423d70cd1af1
verification_record: "2026-12-31 Guest 52994259957 job 164084303354 verified same private relay, restored checksum, isolation, two daemon restarts, revocation and zero reservations."
acceptance_record: "2026-12-31 Jack accepted explicit per-grant replacement at 11:13 ET on Docker 29.1.3 classic overlay2 with XFS project quotas only."
worktree_cleanup_record: "2026-12-31 Prior session ended at a clean checkpoint. /workspace/replace is absent. Remote codex/replace retained at 4d0a942f, identical tree to main at 615d9886."
blocker: ""
blocker_owner: ""
next_action: ""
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
- [x] Only the owner can transfer an existing grant. Names alone confer no authority.
- [x] No simultaneous old and new access. Reject unready targets and preserve revocation across replay.
- [x] Verify private access, denial, restart, recovery, quotas and cleanup in an isolated guest.

## Assignment
Coordinator owns source, checks and the isolated test branch codex/replace-isolated at /workspace/replace-isolated.

## Blocker
None.

## Handoff
2026-12-31 · The coordinator added [owner-only suspension, cancellation and transfer](../instance-extensions.md#explicit-private-replacement) on the existing directed grant path. The new network:ReplaceEndpoint action is unavailable to delegated managers and workload credentials. Existing grants need no migration. The private relay and its Docker labels hold the stable identity. Keep stopped containers and use one controller. No metadata schema change. Source annotations generate the new client operations. The test workflow remains on the isolated branch.

Java 25 offline Gradle ran MC-014, MC-039, ActionRegistryTest, PolicyValidatorTest and matching AuthorizationServiceTest filters. All 42 passed including cancellation after interrupted commit, restart and ownership mismatch. Local full build passed 632 with 91 skips including infrastructure suites. Checkstyle and SpotBugs main passed.

## Integration and acceptance
[Guest job 164084303354](https://github.com/jc121F1/MiniCloud/actions/runs/52994259957/job/164084303354) ran [harness 1bd33832](https://github.com/jc121F1/MiniCloud/blob/1bd33832845ffc50db12aa2ae117c0bb7b9df4a9/.github/workflows/replace-guest.yml) on dc6d7c49 with Docker 29.1.3 classic overlay2 and XFS project quotas.

- The same client used `mc-rule-3035cdaa9edd12f6130537c03412760a1d3be977` before and after replacement. Write 1 matched SHA-256 `7f6a7270139a343a012a6929ab4cfcd83e0d59d483dad6e6da0dcd7ecc4f9979`. The 86.77 seconds from suspension through verification included offline metadata rollback and a detached snapshot restore.
- Unauthenticated, member, foreign, premature, ungranted and competing requests failed. A running same-name instance without a listener failed the TCP probe. Direct, peer and foreign traffic stayed denied. Deleted target access and replay after revocation failed.
- The pending handoff survived Docker restart. After transfer, a control and metadata restart preserved three workloads, one relay, three bridges and two volumes. A second daemon restart left the relay closed until the owner repeated the transfer. Reservations matched three CPUs, 192 MiB memory and 128 MiB storage. Cleanup left no matching resources or reservations.
- This is one directed rule at a time. Readiness covers Docker health when present and TCP at relay startup. No continuous application health guarantee. This synthetic same-host trial used Docker probes. Clean-host recovery and broader 0.2 qualification remain open.

Jack accepted this same-host, per-grant replacement on 2026-12-31 at 11:13 ET for Docker 29.1.3 classic overlay2 with XFS project quotas only. This does not qualify 0.2 or production use.

[PR #99](https://github.com/jc121F1/MiniCloud/pull/99) merged at 615d9886 with the same tree as 4d0a942f. The prior session ended at a clean checkpoint. On 2026-12-31 the worker checkout was absent and remote `codex/replace` remained at 4d0a942f.

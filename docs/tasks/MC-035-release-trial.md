---
type: task
id: MC-035
status: done
priority: P1
owner: coordinator
assigned_to: coordinator
ecosystem: Codex
approval_record: "2026-12-31 Jack approved the isolated trial and explicitly authorized fixture publication and execution at 07:54 ET."
depends_on: [MC-032, MC-033, MC-034]
files: [qualification/mc035/fixture/**]
branch: codex/mc035-http-fixture
base_commit: 4c1a583d831bc5545852af005a20dbe053a478f1
worktree: /workspace/mc035-fixture
handoff_commit: d2fee197e105a22646902312f45fa6367f7bec30
handoff_record: "2026-12-31 Fixture merged in #92. Trial scripts and offline checker remain separate evidence tools."
integration_commit: 3943b41b53870ee8d5a80e574dd21f1410c980fa
verification_record: "2026-12-31 Run 52969955270 job 164003188381 passed the timed path in 119.593 s including pulls. Eleven receipts combine guest, separate warm-host exercises and CI. Default store remains unqualified."
acceptance_record: "2026-12-31 Jack accepted Ubuntu 24.04.5 amd64 isolated KVM guest with Docker 29.1.3 classic overlay2 and Compose 2.40.3 only at 08:31 ET."
worktree_cleanup_record: "2026-12-31 Removed clean checkout and retained branch. Retained codex/mc035-isolated-run for evidence only."
blocker: ""
blocker_owner: ""
next_action: ""
verification_owner: coordinator
infrastructure_slot: coordinator
created: 2026-12-29
updated: 2026-12-31
---
# Run the cold-host Atlas release trial

## Objective
Provide reproducible evidence that a customer can deploy and diagnose a real HTTP fixture in under 15 minutes.

## Scope
- Provide a pinned stateless Atlas fixture or minimal test image with a build identifier, health probe and startup log. Supply a timed runbook and redacted evidence template.
- Exercise failure cases separately from the timed run. Use host tools only for fault injection and independent inspection.

## Out of scope
- Production deployment, public ingress and release publication.

## Dependencies and contracts
Requires MC-032, MC-033, MC-034 to be done. Covers C01-01 through C01-11 in the [customer requirements](../MiniCloud-customer-requirements-0.1-0.3.md). See the [release plan](../release-0.1.md).

## Acceptance criteria

Checks apply only within the limits recorded under Integration and acceptance.

- [x] Time installation through first-owner setup, launch, private HTTP response, log retrieval, deletion and port release on a cold host. Include pulls and record their duration separately. Total below 900 seconds.
- [x] Repeat after a dropped response and controller restart. Verify one endpoint and original build. Diagnose unavailable image, occupied port and immediate exit through MiniCloud.
- [x] Record host details, revision, digests, commands, timings, failure evidence and results for all eleven requirements. Any failed or skipped gate remains open.
- [x] Record commands, results, skipped checks and any API or schema compatibility changes.

## Assignment
Coordinator ran the disposable guest. The fixture checkout above was reused for isolated trial workflows.

## Blocker
None.

## Handoff
Fixture #92 and [anonymous pull](https://github.com/jc121F1/MiniCloud/actions/runs/52968539257) verified mc035-http-v1. Temporary ttl.sh manifest `sha256:01f2ec6a9233bcbd8d67f1f32dfbc7cc8aeb9bf470d70b93756f2ecb0eba271b` expires around 2027-01-01 12:55 UTC. Reverify availability before reuse.

[Cold guest](https://github.com/jc121F1/MiniCloud/actions/runs/52969955270/job/164003188381) tested 3943b41 with harness 337165f. Clock started before fetch. Estimated Java, database and fixture transfers took 7.160, 7.617 and 0.647 seconds respectively. Installation, owner setup, launch, HTTP, logs, deletion and port release preceded separate lost-response, restart, unavailable-image and exit tests. The private CHECKLIST.md and archive for run 52969955270 retain commands and C01-01 through C01-11 receipts. Occupied port and delegation used a separate warm project. Kernel limits used CI 52968119960. No API or schema change.

[First guest](https://github.com/jc121F1/MiniCloud/actions/runs/52968984428/job/164000055693) reached READY but failed the joint API/Docker/config comparison. Individual IDs were unavailable and the cause remains unresolved. Neither the separate checker draft #83 nor trial workflows are part of the product merge.

## Integration and acceptance
2026-12-31 · Jack accepted Ubuntu 24.04.5 amd64 isolated KVM guest with Docker 29.1.3 classic overlay2 and Compose 2.40.3 only at 08:31 ET. Run 52969955270 job 164003188381 passed the timed path in 119.593 s including pulls. Eleven receipts combine guest, separate warm-host exercises and CI. Default store remains unqualified.

Removed clean checkout and retained branch. Retained codex/mc035-isolated-run for evidence only.

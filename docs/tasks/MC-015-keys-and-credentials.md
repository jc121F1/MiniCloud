---
type: task
id: MC-015
status: done
priority: P2
owner: coordinator
assigned_to: mc015
ecosystem: Codex
approval_record: "2026-12-31 Jack approved MC-015 as written for restricted workload access keys and key pairs at 01:17:42 ET. Cloud only. No production deployment or acceptance."
depends_on: [MC-004]
files: [src/main/java/jc121f1/services/auth/**, src/main/java/jc121f1/model/auth/**, src/main/java/jc121f1/wbs/handlers/auth/**, src/test/java/jc121f1/mc015/**]
branch: codex/mc015
base_commit: 35cd030ae31f5119285039c37bcd387265a86cd9
worktree: /workspace/mc015
handoff_commit: 805f13bb7d2cde17660e198717885b64f0785023
handoff_record: "2026-12-31 Live synthetic users verified public-only listing, one-time creation, public key injection and immediate credential and session denial after revocation."
integration_commit: 8ae5682ca3830c086330d79a06831cb7e857edf5
verification_record: "2026-12-31 Synthetic HTTP tests covered public-only listing, one-time issuance, public key injection and denial of revoked sessions. Existing injected public keys remain on running instances."
acceptance_record: "2026-12-31 Jack accepted the verified scope and limits below only at 08:31 ET."
worktree_cleanup_record: "2026-12-31 Removed clean checkout and retained branch. git cherry confirmed 3446e6b matches the recorded handoff patch."
blocker: ""
blocker_owner: ""
next_action: ""
verification_owner: coordinator
infrastructure_slot: coordinator
created: 2026-12-11
updated: 2026-12-31
---
# Add access keys and key pairs

## Objective
Users can create API access keys and key pairs, and key pairs can be injected into instances.

## Scope
- Access key create, list and revoke tied to accounts and policies.
- Key pair resource and injection at instance create.
- Secrets stored hashed or encrypted and shown once.

## Out of scope
- Federated identity and MFA.

## Dependencies and contracts
Requires MC-004 to be done.
Extend the existing auth credentials and sessions; follow [the authorization design](../authz-design.md). Never log secrets.

## Acceptance criteria

Checks apply only within the limits recorded under Integration and acceptance.

- [x] A revoked key is rejected immediately.
- [x] Secret material is not retrievable after creation.
- [x] Tests cover key lifecycle and authorization.
- [x] Verification requested/required by the assignment, with evidence reported.

## Assignment
See the exclusive paths and checkout above. Coordinator stages shared wiring and infrastructure tests.

## Blocker
None.

## Handoff
Live synthetic users verified public-only listing, one-time creation, public key injection and immediate credential and session denial after revocation. See [instance extensions](../instance-extensions.md) and the integrated branch codex/approved-lanes.

## Integration and acceptance
2026-12-31 · Jack accepted the verified scope and limits below only at 08:31 ET. Source integrated in #89. Synthetic HTTP tests covered public-only listing, one-time issuance, public key injection and denial of revoked sessions. Existing injected public keys remain on running instances.

Removed clean checkout and retained branch. git cherry confirmed 3446e6b matches the recorded handoff patch.

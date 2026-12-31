---
type: task
id: MC-038
status: review
priority: P1
owner: coordinator
assigned_to: coordinator
ecosystem: Codex
approval_record: "2026-12-31 Jack selected Accept MC-016 and trial 0.2 at 10:20 ET. Scope includes minimal fixes for reproduced trial defects."
depends_on: [MC-014, MC-016]
files: [src/main/java/jc121f1/services/auth/store/nosql/DynamoDbUserStore.java, src/test/java/jc121f1/service/store/nosql/DynamoDbUserStoreTest.java, .github/workflows/private-guest.yml]
branch: codex/private-trial
base_commit: 83a8542db56c3657e245a604f247d285e822ad5c
worktree: /workspace/private-trial
handoff_commit: b84b74ee7d3ab4e2db664d0ddd64c784cccfb3d6
handoff_record: "2026-12-31 Missing-user regression failed before the fix. 41 focused tests passed, local build 627 passed and 91 skipped. Checkstyle and SpotBugs main passed."
integration_commit: ""
verification_record: "2026-12-31 Guest 52991283220 verified rollback login HTTP 401, isolation, matching data after manual regrant and restart inventory. Stable private name and rule continuity failed."
acceptance_record: ""
worktree_cleanup_record: ""
blocker: ""
blocker_owner: ""
next_action: Review the narrow store fix and agree an explicit authorized replacement contract before extending private grants.
verification_owner: coordinator
infrastructure_slot: coordinator
created: 2026-12-31
updated: 2026-12-31
---
# Exercise private application recovery

## Objective
Measure private access and single-host recovery against the [0.2 requirements](../MiniCloud-customer-requirements-0.1-0.3.md).

## Scope
Synthetic key–value fixture, separate offline metadata and detached application recovery, missing-user handling on rollback.

## Out of scope
Production deployments, new DNS or load balancing services, release acceptance.

## Dependencies and contracts
MC-014 and MC-016 as accepted. An absent user must follow the existing invalid login path.

## Acceptance criteria
- [ ] Report permitted and denied traffic, replacement name and checksum, recovery and cleanup.
- [ ] Reproduce the missing-user lookup and verify rollback denies login without a server error.

## Assignment
Coordinator owns source and the standalone disposable test branch codex/private-isolated in /workspace/private-isolated. No shared infrastructure.

## Blocker
None.

## Handoff
The [first isolated run](https://github.com/jc121F1/MiniCloud/actions/runs/52990113026/job/164070280716) on 83a8542d stopped on the rollback login assertion. The assertion did not record the HTTP status. An empty email index result reproduced a NoSuchElementException at DynamoDbUserStore.java line 63. Returning no user for a successful empty lookup lets Auth apply its existing invalid-credentials check. Failed reads still propagate. The change does not recreate identities or change grants.

Java 25 offline Gradle ran DynamoDbUserStoreTest, AuthServiceTest, AuthApiIntegrationTest and AuthServiceAuthorizationTest. All 41 passed. Full local build passed with 627 passes and 91 skips including infrastructure suites. The guest workflow lives only on the isolated branch.

## Integration and acceptance
Source integration and human acceptance pending. The 0.2 release gate remains open.

### Isolated diagnostic on 2026-12-31

[Guest job 164074228232](https://github.com/jc121F1/MiniCloud/actions/runs/52991283220/job/164074228232) used [harness a38cb905](https://github.com/jc121F1/MiniCloud/blob/a38cb9056fee441882a746f07fc8ff0ff8251f28/.github/workflows/private-guest.yml) with product b84b74ee on Ubuntu amd64, Docker 29.1.3 classic overlay2 and XFS project quotas. The diagnostic completed with a **failed continuity check**.

- A synthetic one-key HTTP store wrote to a bounded volume. The allowed client read write 1. Direct traffic, an ungranted peer and another account's workload were denied. Revocation and regrant worked.
- Deleted the store, stopped both clients, took a detached snapshot and deleted the original volume. With metadata and control stopped, copied the complete private installation directory. A synthetic member added after backup could log in before rollback. Restored the offline copy after moving the newer directory aside. **Rollback discards later changes.** After Docker restart and installer resume, the later member received 401. The original owner, member and other account retained their IDs and checked permissions. Both stopped instances stayed stopped. The retained snapshot still charged 64 MiB.
- Restored once to a new volume and replayed the request. The replacement kept the API name `database` and had a new ID. **The original client lost access.** Granting the new ID produced another relay name. The old DNS name still failed. The new endpoint recovered write 1 with SHA-256 `4ebd242cf18e6a1f78b05a47065d281de9c0bb3ce17c7067b1b5aeef26da46e1`. Deletion through verified reads and denial checks took 74.4 seconds including setup of the rollback test.
- After another control and metadata restart the same grant worked and denials held. API usage matched three instances, three CPUs, 192 MiB memory and 128 MiB storage. Docker inventory matched three workloads, one relay, three bridges and two volumes. Cleanup left zero reservations and no matching resources.

[MC-014](MC-014-virtual-networks.md) grants bind to instance IDs. Deletion removes the relay and its DNS name includes the target ID. Reusing a display name must never silently transfer access. A stable private endpoint needs an explicit owner-authorized, readiness-checked replacement operation with retained client rules.

This exercised same-guest recovery using development metadata and a local application snapshot. The harness used Docker for workload probes, service stops and inventory. No clean-host recovery, active host reboot, interrupted detach, credential rotation, faulty upgrade rollback or Docker-free operator trial was qualified.

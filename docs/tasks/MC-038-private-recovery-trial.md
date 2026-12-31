---
type: task
id: MC-038
status: in_progress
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
handoff_commit: ""
handoff_record: ""
integration_commit: ""
verification_record: ""
acceptance_record: ""
worktree_cleanup_record: ""
blocker: ""
blocker_owner: ""
next_action: Reproduce missing-account behavior after offline rollback and complete diagnostic trial.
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
Pending.

## Integration and acceptance
Pending.

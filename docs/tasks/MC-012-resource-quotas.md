---
type: task
id: MC-012
status: in_progress
priority: P1
owner: coordinator
assigned_to: coordinator
ecosystem: Codex
approval_record: "2026-12-31 Jack approved MC-012 as written for per-account resource quotas at 01:17:42 ET. Cloud only. No production deployment or acceptance."
depends_on: [MC-004, MC-008]
files: [docs/instance-extensions.md, src/main/java/jc121f1/model/instance/dao/Instance.java, src/main/java/jc121f1/services/instance/InstanceServiceImpl.java, src/main/java/jc121f1/services/instance/quota/AccountQuota.java, src/main/java/jc121f1/services/instance/quota/QuotaExceededException.java, src/main/java/jc121f1/services/instance/store/nosql/DynamoDbInstanceStore.java, src/main/java/jc121f1/wbs/exceptions/MiniCloudExceptionMapper.java, src/main/java/jc121f1/wbs/handlers/instance/InstanceV1Errors.java, src/main/java/jc121f1/wbs/services/InstanceWebService.java, src/main/java/jc121f1/wbs/services/ResourceHandlers.java, src/test/java/jc121f1/mc012/AccountQuotaTest.java, src/test/java/jc121f1/mc012/QuotaLifecycleTest.java]
branch: codex/mc012-compute
base_commit: a9fd5bcb5a26d82d728c05f19fd526dc1a417624
worktree: /workspace/mc012
handoff_commit: ""
handoff_record: ""
integration_commit: ""
verification_record: ""
acceptance_record: ""
worktree_cleanup_record: ""
blocker: ""
blocker_owner: ""
next_action: Revalidate admission and lifecycle accounting on accepted main.
verification_owner: coordinator
infrastructure_slot: coordinator
created: 2026-12-11
updated: 2026-12-31
---
# Enforce per-account resource quotas

## Objective
Accounts have limits on instance count, CPU and memory so one user cannot exhaust the host.

## Scope
- Quota model, defaults and storage.
- Check on create and start with a clear quota-exceeded error.
- Usage visible to the account.

## Out of scope
- Billing.
- Admin UI.

## Dependencies and contracts
Requires MC-004, MC-008 to be done.
Account identity from [the authorization design](../authz-design.md). Concurrent creates must not overshoot a limit.

## Acceptance criteria
- [ ] A create that would exceed any quota is rejected and creates nothing.
- [ ] Concurrent create test shows the limit holds.
- [ ] Deleting or stopping instances frees quota as documented.
- [ ] Verification requested/required by the assignment, with evidence reported.

## Assignment
Coordinator owns the paths above and a disposable loopback DynamoDB Local for tests. Compute only.

## Blocker
None.

## Handoff
Pending.

## Integration and acceptance
Pending.

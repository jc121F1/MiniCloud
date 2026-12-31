---
type: task
id: MC-012
status: done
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
handoff_commit: c168b089de598274eef6640a7810443d28be97fc
handoff_record: "2026-12-31 Reapplied 7820ea2 on accepted main. Java 25 focused tests passed 26/26 with DynamoDB Local including live loopback HTTP routes and mocked compute and auth."
integration_commit: cbfaba35ea36eb4697f8c6f4739987405c80edb3
verification_record: "2026-12-31 #94 head 5e6559032761d873ae512f599ecb7d1a9813e8b4 passed two independent reviews, 26 focused tests, 667 full-build tests with 31 skipped and six hosted jobs."
acceptance_record: "2026-12-31 Jack explicitly accepted MC-012 compute quotas at 08:56:58 ET. Storage excluded."
worktree_cleanup_record: "2026-12-31 Verified merged ancestry and removed clean worker checkout. Retained codex/mc012-compute."
blocker: ""
blocker_owner: ""
next_action: ""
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
- [x] A create that would exceed any quota is rejected and creates nothing.
- [x] Concurrent create test shows the limit holds.
- [x] Deleting or stopping instances frees quota as documented.
- [x] Verification requested/required by the assignment, with evidence reported.

## Assignment
Coordinator owns the paths above and a disposable loopback DynamoDB Local for tests. Compute only.

## Blocker
None.

## Handoff
2026-12-31 · Java 25, DynamoDbLocalAvailable=True, isolated metadata endpoint. Ran `bash gradlew --offline test --rerun --tests 'jc121f1.mc012.*' --tests 'jc121f1.mc013.AttachmentCatalogTest' --tests '*DynamoDbInstanceStoreIdempotencyTest' --tests '*DynamoDbInstanceStoreTest'` with 26 passes and no skips. Tested admission races, legacy inventory, replay, denied starts and creates, stop and deletion accounting and account usage authorization. HTTP tests mock authentication and compute. Full build results tracked with the draft.

[Compute quotas](../instance-extensions.md#account-quotas) adds GET /v1/quotas under instance:List and HTTP 409 for exhausted limits. The instance table gains reserved counter rows and an optional quotaIdle flag. Stop old writers before upgrading. Existing launch formats remain supported. Storage capacity including retained volumes remains separate.

## Integration and acceptance
2026-12-31 · Jack accepted the instance count, CPU and memory quotas from [#94](https://github.com/jc121F1/MiniCloud/pull/94) at 08:56:58 ET after two independent source reviews, 26 focused passes, 667 full-build passes (31 skipped) and six successful hosted jobs. Merged as cbfaba3. Removed the clean worker checkout after verifying ancestry and retained its branch. Storage limits remain separate.

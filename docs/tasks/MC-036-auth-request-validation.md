---
type: task
id: MC-036
status: done
priority: P2
owner: coordinator
assigned_to: automation-lab
ecosystem: Automation Lab
approval_record: "2026-12-29 Jack approved the scope by merging PR #75 and approved the Lab grant in the dashboard."
depends_on: []
files: [src/main/java/jc121f1/model/auth/AuthenticateRequest.java, src/main/java/jc121f1/model/auth/api/request/CreateUserRequest.java, src/main/java/jc121f1/model/auth/api/request/DeleteUserRequest.java, src/main/java/jc121f1/model/auth/api/request/ExchangeServiceCredentialRequest.java, src/main/java/jc121f1/model/auth/api/request/GenerateCredentialRequest.java, src/main/java/jc121f1/model/auth/api/request/GetUserRequest.java, src/main/java/jc121f1/model/auth/api/request/InvalidateCredentialRequest.java, src/main/java/jc121f1/model/auth/api/request/LoginRequest.java, src/main/java/jc121f1/model/auth/api/request/TransferOwnershipRequest.java, src/main/java/jc121f1/services/auth/AuthRequestValidator.java, src/main/java/jc121f1/services/auth/AuthServiceImpl.java, src/main/java/jc121f1/services/auth/exceptions/AuthValidationException.java, src/main/java/jc121f1/services/authz/audit/AuthorizationAudit.java, src/main/java/jc121f1/wbs/handlers/auth/AuthAuthorizationHandler.java, src/main/java/jc121f1/wbs/handlers/auth/AuthHandlers.java, src/main/java/jc121f1/wbs/handlers/auth/AuthRequestBody.java, src/test/java/jc121f1/integration/AuthApiIntegrationTest.java, src/test/java/jc121f1/service/auth/AuthRequestValidationTest.java, src/test/java/jc121f1/service/auth/AuthServiceBoundaryTest.java, src/test/java/jc121f1/service/auth/AuthServiceTest.java, src/test/java/jc121f1/service/auth/OwnershipTransferTest.java, src/test/java/jc121f1/service/authz/AuthorizationAuditValidationTest.java]
branch: lab/objective-1302e5acb79a47e88e1f8480ff3559ef
base_commit: 20793d240f01a6b0d65179b442885d8d4d12f6ab
worktree: C:/t/mc036
handoff_commit: a261a2a4085059cddf2d86751e2987f8fabf3bcb
handoff_record: "2026-12-29 The Lab integrated one task after a review with findings, a repair and a clean second review."
integration_commit: 6bb7bea76817e71545f98bf1c417a50404f3fd63
verification_record: "2026-12-30 The objective check passed on the handoff commit with the 16 pinned tests. A local build merged with main passed 683 tests, 71 skipped."
acceptance_record: "2026-12-30 Jack accepted MC-036 by directing the merge of PR #84."
worktree_cleanup_record: "2026-12-30 Removed clean C:/t/mc036, used for the set-up branch. The Lab built in its own workspace."
blocker: ""
blocker_owner: ""
next_action: "Closed."
verification_owner: coordinator
infrastructure_slot: coordinator
created: 2026-12-29
updated: 2026-12-30
---
# Return a clear 400 for a badly formed Auth request

## Objective
A badly formed login, user or credential request gets a 400 `ValidationError`, not a 500. Direct service callers and HTTP callers get the same shared exception. Authentication, authorization and ownership rules do not change.

This card is GitHub issue 54. Issues 55 (Instance) and 56 (Authz) stay separate.

## Scope
- **Service.** `AuthServiceImpl` reports every missing request and every missing or blank required field with `RequestValidationException` or a subclass that is not the Instance `ValidationException`. It no longer imports the Instance `ValidationException`.
- **Exact message.** `RequestValidationException` has no message constructor and `common/validation` is off limits, so the inactive-account message needs a subclass, such as `AuthValidationException`, that overrides `getMessage()`.
- **HTTP.** The eight Auth routes read their body so that a body with the wrong shape is a 400.
- **Audit.** `AuthorizationAudit` classifies the shared `RequestValidationException` as `INVALID_INPUT`. Today it records `INTERNAL_ERROR`.

## Out of scope
- Routes, OpenAPI operations, other status codes, lifecycle, storage and password rules.
- Changes to `common/validation`, `wbs/exceptions`, `wbs/services`, `lab/`, `.github/`, build files and `config/`.
- `ResourceNotFoundException` and `UnauthorizedException` stay where they are, in the Instance package.

## Dependencies and contracts
- No prerequisite cards. Issues 51 and 53 are closed and give the shared validator and the 400 mapping. `MiniCloudExceptionMapper` maps `RequestValidationException` and its subclasses already.
- Public constructors and method signatures of the Auth service, the Auth handlers and `AuthorizationAudit` stay.
- MC-004, MC-028 and issue 52 can touch the same Auth files. Do not run them at the same time as this card.
- **Decision D1**, accepted by the owner on 2026-12-22 for the Auth and Instance routes: an empty body, `null`, malformed JSON, JSON that is not an object, an object with an unknown field, and an object or array where a single value is expected return 400 `ValidationError`. Each of these returns 500 on main. D1 does not change other loose input: a number is still read as text where text is expected, and a request without a content type is still accepted.

## Acceptance criteria
The suites in `lab/evaluator/` judge the behaviour through public service methods and the real HTTP routes, with mocked storage.

- [x] Every Auth entry point rejects a missing request, or a missing or blank required field, with the shared exception and a field violation. `authenticate` with a null or blank token stays 401.
- [x] Adding a user to a non-active account keeps the message `Cannot add user to a non-active account` and returns 400, without the Instance exception.
- [x] D1 holds on all eight Auth routes. Missing and blank fields keep their present 400 field violations.
- [x] A protected route answers 401 before it reads the body. `/users/create` must read the body first, because `accountId` decides whether it is protected. A denied caller gets 403 before the other fields are checked. 401, 403, 404 and 413 outcomes do not change.
- [x] The audit records a shared validation failure with outcome `ERROR` and reason `INVALID_INPUT`. A rejected ownership transfer is still recorded that way. Other classifications do not change.
- [x] Passwords, secrets, tokens and password hashes never appear in responses, exception messages or console logs. A JSON parser message can quote the body, so it is not passed on or logged.
- [x] No existing test is removed, weakened or disabled. In `AuthServiceBoundaryTest`, `AuthServiceTest`, `OwnershipTransferTest` and `AuthApiIntegrationTest` an expected exception type may change from the Instance type to the shared type. The stub in `AuthApiIntegrationTest` that throws the Instance `ValidationException` can stay.
- [x] The change adds focused tests of its own.
- [x] `./gradlew build` passes in the objective check with the pinned tests installed.

## Assignment
Automation Lab built this as one task, `auth-request-validation`. Exclusive edit paths:

```text
src/main/java/jc121f1/model/auth/AuthenticateRequest.java
src/main/java/jc121f1/model/auth/api/request/CreateUserRequest.java
src/main/java/jc121f1/model/auth/api/request/DeleteUserRequest.java
src/main/java/jc121f1/model/auth/api/request/ExchangeServiceCredentialRequest.java
src/main/java/jc121f1/model/auth/api/request/GenerateCredentialRequest.java
src/main/java/jc121f1/model/auth/api/request/GetUserRequest.java
src/main/java/jc121f1/model/auth/api/request/InvalidateCredentialRequest.java
src/main/java/jc121f1/model/auth/api/request/LoginRequest.java
src/main/java/jc121f1/model/auth/api/request/TransferOwnershipRequest.java
src/main/java/jc121f1/services/auth/AuthRequestValidator.java  (new, optional)
src/main/java/jc121f1/services/auth/AuthServiceImpl.java
src/main/java/jc121f1/services/auth/exceptions/AuthValidationException.java  (new, optional)
src/main/java/jc121f1/services/authz/audit/AuthorizationAudit.java
src/main/java/jc121f1/wbs/handlers/auth/AuthAuthorizationHandler.java
src/main/java/jc121f1/wbs/handlers/auth/AuthHandlers.java
src/main/java/jc121f1/wbs/handlers/auth/AuthRequestBody.java  (new, optional)
src/test/java/jc121f1/integration/AuthApiIntegrationTest.java
src/test/java/jc121f1/service/auth/AuthRequestValidationTest.java  (new)
src/test/java/jc121f1/service/auth/AuthServiceBoundaryTest.java
src/test/java/jc121f1/service/auth/AuthServiceTest.java
src/test/java/jc121f1/service/auth/OwnershipTransferTest.java
src/test/java/jc121f1/service/authz/AuthorizationAuditValidationTest.java  (new)
```

### Judging
- `Ac1AuthTest` (4 tests) and `Ac1AuditTest` (1 test) hold the new behaviour. They fail on the base commit.
- `Ac1AuthGuardTest` (10 tests) and `Ac1AuditGuardTest` (1 test) hold behaviour that must not change. They pass on the base commit.
- The MC-005 suites move unchanged to `lab/evaluator/parked/mc-005/`. That work has shipped and this card cannot write its files, so the objective check does not run them for this card. The regular MC-005 tests in `src/test` still run in every build.
- `.github/workflows/objective-check.yml` and `lab/evaluator/check_structure.py` do not change.

## Blocker
None.

## Handoff
Lab setup after this card and the pinned tests are merged:

1. Set the repository variable `LAB_EVALUATOR_REVISION` to the full hash of the merge commit.
2. Use the same commit as the objective base and the grant's evaluator revision.

## Integration and acceptance
2026-12-30 PR #84 merged the Lab's work after the objective check passed on the exact commit. `check_structure.py` passed against the base. The local build ran without Docker and DynamoDB Local, so 71 tests were skipped there; the objective check ran with both.

An independent review then found that decimal numbers sent in text fields were rewritten, for example `1.50` as `1.5`. That broke the rule in D1 that a number is still read as text. The pull request that closes this card fixes it with a regression test.

Text after a complete JSON object is now refused as malformed. Main ignored it before.

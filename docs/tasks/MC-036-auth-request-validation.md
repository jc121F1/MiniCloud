---
type: task
id: MC-036
status: backlog
priority: P2
owner: unassigned
assigned_to: unassigned
ecosystem: unassigned
approval_record: ""
depends_on: []
files: [src/main/java/jc121f1/model/auth/AuthenticateRequest.java, src/main/java/jc121f1/model/auth/api/request/CreateUserRequest.java, src/main/java/jc121f1/model/auth/api/request/DeleteUserRequest.java, src/main/java/jc121f1/model/auth/api/request/ExchangeServiceCredentialRequest.java, src/main/java/jc121f1/model/auth/api/request/GenerateCredentialRequest.java, src/main/java/jc121f1/model/auth/api/request/GetUserRequest.java, src/main/java/jc121f1/model/auth/api/request/InvalidateCredentialRequest.java, src/main/java/jc121f1/model/auth/api/request/LoginRequest.java, src/main/java/jc121f1/model/auth/api/request/TransferOwnershipRequest.java, src/main/java/jc121f1/services/auth/AuthRequestValidator.java, src/main/java/jc121f1/services/auth/AuthServiceImpl.java, src/main/java/jc121f1/services/auth/exceptions/AuthValidationException.java, src/main/java/jc121f1/services/authz/audit/AuthorizationAudit.java, src/main/java/jc121f1/wbs/handlers/auth/AuthAuthorizationHandler.java, src/main/java/jc121f1/wbs/handlers/auth/AuthHandlers.java, src/main/java/jc121f1/wbs/handlers/auth/AuthRequestBody.java, src/test/java/jc121f1/integration/AuthApiIntegrationTest.java, src/test/java/jc121f1/service/auth/AuthRequestValidationTest.java, src/test/java/jc121f1/service/auth/AuthServiceBoundaryTest.java, src/test/java/jc121f1/service/auth/AuthServiceTest.java, src/test/java/jc121f1/service/auth/OwnershipTransferTest.java, src/test/java/jc121f1/service/authz/AuthorizationAuditValidationTest.java]
branch: ""
base_commit: ""
worktree: ""
handoff_commit: ""
handoff_record: ""
integration_commit: ""
verification_record: ""
acceptance_record: ""
worktree_cleanup_record: ""
blocker: ""
blocker_owner: ""
next_action: "Owner approves the scope and merges this card with the pinned tests. The Lab setup under Handoff follows."
verification_owner: coordinator
infrastructure_slot: coordinator
created: 2026-12-29
updated: 2026-12-29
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

- [ ] Every Auth entry point rejects a missing request, or a missing or blank required field, with the shared exception and a field violation. `authenticate` with a null or blank token stays 401.
- [ ] Adding a user to a non-active account keeps the message `Cannot add user to a non-active account` and returns 400, without the Instance exception.
- [ ] D1 holds on all eight Auth routes. Missing and blank fields keep their present 400 field violations.
- [ ] A protected route answers 401 before it reads the body. `/users/create` must read the body first, because `accountId` decides whether it is protected. A denied caller gets 403 before the other fields are checked. 401, 403, 404 and 413 outcomes do not change.
- [ ] The audit records a shared validation failure with outcome `ERROR` and reason `INVALID_INPUT`. A rejected ownership transfer is still recorded that way. Other classifications do not change.
- [ ] Passwords, secrets, tokens and password hashes never appear in responses, exception messages or console logs. A JSON parser message can quote the body, so it is not passed on or logged.
- [ ] No existing test is removed, weakened or disabled. In `AuthServiceBoundaryTest`, `AuthServiceTest`, `OwnershipTransferTest` and `AuthApiIntegrationTest` an expected exception type may change from the Instance type to the shared type. The stub in `AuthApiIntegrationTest` that throws the Instance `ValidationException` can stay.
- [ ] The change adds focused tests of its own.
- [ ] `./gradlew build` passes in the objective check with the pinned tests installed.

## Assignment
Not assigned. Proposed for Automation Lab as one task, `auth-request-validation`. Exclusive edit paths:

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
None. The card waits for owner approval.

## Handoff
Lab setup after this card and the pinned tests are merged:

1. Set the repository variable `LAB_EVALUATOR_REVISION` to the full hash of the merge commit.
2. Use the same commit as the objective base and the grant's evaluator revision.

## Integration and acceptance
Pending.

---
type: task
id: MC-005
status: in_progress
priority: P0
owner: coordinator
assigned_to: api
ecosystem: Codex
approval_record: "2026-12-11 Human approved the written objective, scope and acceptance criteria in chat (P0 batch). 2026-12-19 Human approved in chat assigning the idempotent instance create slice to Automation Lab, judged by pinned evaluator cases 1-17 in lab/evaluator. 2026-12-19 Human approved in chat that the slice also maps a duplicate-name create to 409 (case 15). 2026-12-29 Jack approved the recovery and API groundwork wave in chat."
depends_on: []
files: [src/main/java/jc121f1/wbs/handlers/instance/**, src/main/java/jc121f1/wbs/services/InstanceWebService.java, src/test/java/jc121f1/integration/Instance*Test.java]
branch: codex/mc005-v1
base_commit: 6b95837216640d1de04537c135e7d5d4d69a17dc
worktree: /tmp/mc005
handoff_commit: ""
handoff_record: ""
integration_commit: ""
verification_record: ""
acceptance_record: ""
worktree_cleanup_record: ""
blocker: ""
blocker_owner: ""
next_action: "Add compatible v1 instance routes and validation coverage. Preserve legacy routes and #69. Coordinator owns README updates. Lab receipt review_rejected remains independent and needs owner reconciliation."
verification_owner: coordinator
infrastructure_slot: coordinator
created: 2026-12-11
updated: 2026-12-29
---
# Introduce API v1 consistency pass

## Objective
The HTTP API has a consistent, versioned shape with uniform errors, validation and pagination.

## Scope
- Resource-oriented routes under a `/v1` prefix (replacing verb-in-path routes such as `POST /instances/start`), with a documented compatibility or deprecation path.
- One error response shape across all handlers.
- Request validation with field-level messages.
- Pagination for list endpoints.
- Idempotency token support on `create`.

## Out of scope
- New resource types.
- Client generation (MC-018).

## Dependencies and contracts
No prerequisite cards.
State HTTP compatibility impact and any generated client changes. Preserve the validation boundary response contracts from recent commits.

## Acceptance criteria
- [ ] Old routes either still work with a deprecation note or the break is explicitly approved.
- [ ] Repeating `create` with the same token creates one instance.
- [ ] README route table and examples updated; handler and service tests pass.
- [ ] Verification requested/required by the assignment, with evidence reported.

## Assignment
2026-12-29 Cloud coordinator assigned api. Add compatible v1 instance routes and validation coverage. Preserve legacy routes and #69. Coordinator owns README updates. Lab receipt review_rejected remains independent and needs owner reconciliation.

Proposed from the prioritised feature list on 2026-12-11. See [the agent workflow](../AGENT_WORKFLOW.md).

### Slice: idempotent instance create (Automation Lab, 2026-12-19)
Automation Lab owns only the idempotency-token part of this card ("Idempotency token support on `create`" and the acceptance criterion "Repeating `create` with the same token creates one instance"). Routes, error shape, pagination and the README remain with the coordinator and are not part of the slice.

- Worker: Automation Lab, through objective branches `lab/objective-*` and pull requests into them. The lab works on GitHub, so it has no local worktree; `branch`, `base_commit` and `worktree` are recorded when the objective branch is created from the setup merge commit.
- Exclusive edit paths: the historical MC-005 file list at b2e0fe2. Lab-owned and off limits to the candidate: `lab/**`, `.github/**`, `src/test/java/jc121f1/lab/**`, Gradle build files, wrapper and `config/**`.
- Judging: `.github/workflows/objective-check.yml` (job `ci-unit <tested sha> <evaluator revision>`) copies the pinned tests from `lab/evaluator` at repository variable `LAB_EVALUATOR_REVISION` into `src/test/java/jc121f1/lab/` and runs `./gradlew build` with `DynamoDbLocalAvailable=True` and `DockerE2EAvailable=True`. `lab/evaluator/check_structure.py` is the offline structure check. Gradle ignores `lab/`, so main's build is unchanged.
- Infrastructure: GitHub-hosted runner with its own DynamoDB Local; no shared local slot.

Behaviour pinned by the evaluator (`IdempotentCreateApiTest` cases 1-15, `IdempotentCreateDynamoDbLocalTest` cases 16-17):
- `CreateInstanceRequest` gains optional `clientToken` (JSON `clientToken`). Absent or null keeps today's behaviour.
- A valid token is 1-64 characters of `A-Z a-z 0-9 _ -`, compared exactly (case-sensitive, no trimming). Anything else (empty, whitespace, too long, other characters, a non-string JSON value) is a 400 `ValidationError` with field violation `clientToken` / `invalid_format` in the existing validation error shape.
- Tokens are scoped to the caller's account.
- Same account, token, name, cpu and memory as the instance holding the token: 200 with that instance (same id, current state); no new store record and no second backend create or start.
- Same account and token with a different name, cpu or memory: 409 `ConflictError`, message `clientToken was already used with different parameters`; nothing created.
- The token is reserved while its instance exists; after deletion, a create with it makes a new instance.
- A create whose name is already in use returns 409 `ConflictError` (case 15). Today the real store path returns 500 because `DynamoDbInstanceStore` does not translate create conflicts; the slice fixes that mapping.
- Concurrent creates with the same account, token and parameters make exactly one instance; all return 200 with its id.
- Store: `Instance` gains `clientToken`; `DynamoDbInstanceStore` reserves `accountId + "#" + clientToken` atomically, like the unique name; `DynamoDbStore` skips a unique constraint whose key is null. Existing tokenless rows still list, update and delete unchanged.

Compatibility: additive optional request field, no route change, no change to the generated client beyond the new optional property. Existing rows need no migration.

## Blocker
None.

## Handoff
Pending.

## Integration and acceptance
Pending.

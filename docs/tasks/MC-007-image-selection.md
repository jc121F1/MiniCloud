---
type: task
id: MC-007
status: backlog
priority: P1
owner: unassigned
assigned_to: unassigned
ecosystem: unassigned
approval_record: ""
depends_on: []
files: []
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
next_action: "Human reviews and approves scope; coordinator records approval_record."
verification_owner: coordinator
infrastructure_slot: coordinator
created: 2026-12-11
updated: 2026-12-29
---
# Allow choosing an instance image

## Objective
Callers pick an image from an allowlist instead of the hard-coded `jc121f1/alpine`.

## Scope
- Persist the requested image and resolved digest separately. Compare requested intent before resolving a tag on replay. Launch and recover by digest. See C01-03 and C01-05 in the [release plan](../release-0.1.md).
- Image field on create requests, persistence and describe output.
- Configurable allowlist and a default image.
- Image pull handling and clear errors for unknown or unavailable images.

## Out of scope
- Custom image creation (MC-016).
- Registry credentials.

## Dependencies and contracts
No prerequisite cards.
State API and persistence compatibility; existing instances keep the default image.

## Acceptance criteria
- [ ] Two allowed images run through the API and describe reports both reference and digest.
- [ ] A moved tag preserves the original build on replay. A changed reference conflicts for the same token.
- [ ] A failed pull is distinguishable from policy rejection and leaves no orphan.
- [ ] Create with an allowed image works; a disallowed image is rejected with the contract error.
- [ ] Existing records without an image still load.
- [ ] README and API examples updated.
- [ ] Verification requested/required by the assignment, with evidence reported.

## Assignment
Not assigned. Proposed from the prioritised feature list on 2026-12-11; the coordinator fills exclusive edit paths, worktree, branch and base commit after approval. See [the agent workflow](../AGENT_WORKFLOW.md).

## Blocker
None.

## Handoff
Pending.

## Integration and acceptance
Pending.

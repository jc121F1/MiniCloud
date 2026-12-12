---
type: task
id: MC-016
status: backlog
priority: P2
owner: unassigned
assigned_to: unassigned
ecosystem: unassigned
approval_record: ""
depends_on: [MC-007, MC-013]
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
updated: 2026-12-11
---
# Add snapshots and custom images

## Objective
A volume or instance can be captured and used to launch new instances.

## Scope
- Snapshot resource for volumes.
- Image creation from an instance (Docker commit or equivalent).
- Launch from a custom image or snapshot, with ownership and sharing rules.

## Out of scope
- Cross-host image distribution (MC-022).

## Dependencies and contracts
Requires MC-007, MC-013 to be done.
State persistence changes; follow [the authorization design](../authz-design.md) for new actions.

## Acceptance criteria
- [ ] A snapshot restores identical data into a new volume.
- [ ] A custom image launches an instance with the captured filesystem.
- [ ] Deleting a source does not break dependent snapshots or images.
- [ ] Verification requested/required by the assignment, with evidence reported.

## Assignment
Not assigned. Proposed from the prioritised feature list on 2026-12-11; the coordinator fills exclusive edit paths, worktree, branch and base commit after approval. See [the agent workflow](../AGENT_WORKFLOW.md).

## Blocker
None.

## Handoff
Pending.

## Integration and acceptance
Pending.

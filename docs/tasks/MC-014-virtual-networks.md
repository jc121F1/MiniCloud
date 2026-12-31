---
type: task
id: MC-014
status: in_progress
priority: P2
owner: coordinator
assigned_to: coordinator
ecosystem: Codex
approval_record: "2026-12-31 Jack approved MC-014 as written for private networks and enforced default-deny security groups at 01:17:42 ET. Cloud only. No production deployment or acceptance."
depends_on: [MC-009]
files: [src/main/java/jc121f1/services/network/**, src/test/java/jc121f1/mc014/**]
branch: codex/approved-lanes
base_commit: 35cd030ae31f5119285039c37bcd387265a86cd9
worktree: /workspace/mcb
handoff_commit: ""
handoff_record: ""
integration_commit: ""
verification_record: ""
acceptance_record: ""
worktree_cleanup_record: ""
blocker: ""
blocker_owner: ""
next_action: "Implement and return evidence for coordinator integration."
verification_owner: coordinator
infrastructure_slot: coordinator
created: 2026-12-11
updated: 2026-12-31
---
# Add virtual networks and security groups

## Objective
Users can define private networks, subnets and security groups that control instance connectivity.

## Scope
- Network and subnet resources mapped to Docker networks.
- Security group rules enforced where Docker allows, with documented limits.
- Public and private addressing.

## Out of scope
- Route tables and internet gateways beyond what Docker can represent; propose a follow-up if needed.

## Dependencies and contracts
Requires MC-009 to be done.
State authorization actions per [the authorization design](../authz-design.md) and be explicit about what is enforced versus advisory.

## Acceptance criteria
- [ ] Instances in one network can reach each other; instances in separate networks cannot.
- [ ] Deleting a network with attached instances is refused.
- [ ] Design notes list unsupported VPC concepts.
- [ ] Verification requested/required by the assignment, with evidence reported.

## Assignment
See the exclusive paths and checkout above. Coordinator stages shared wiring and infrastructure tests.

## Blocker
None.

## Handoff
Pending.

## Integration and acceptance
Pending.

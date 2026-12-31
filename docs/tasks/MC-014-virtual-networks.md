---
type: task
id: MC-014
status: review
priority: P2
owner: coordinator
assigned_to: mc014
ecosystem: Codex
approval_record: "2026-12-31 Jack approved MC-014 as written for private networks and enforced default-deny security groups at 01:17:42 ET. Cloud only. No production deployment or acceptance."
depends_on: [MC-009]
files: [src/main/java/jc121f1/services/network/**, src/test/java/jc121f1/mc014/**]
branch: codex/mc014
base_commit: 35cd030ae31f5119285039c37bcd387265a86cd9
worktree: /workspace/mc014
handoff_commit: 0989fecb5da0f43a6bda1fcbd79ffaf06512d6a5
handoff_record: "2026-12-31 Three backend tests and live Docker checks passed for direct denial, an explicit directed TCP grant, revocation, refused in-use deletion and bridge cleanup. No public ports."
integration_commit: ""
verification_record: ""
acceptance_record: ""
worktree_cleanup_record: ""
blocker: ""
blocker_owner: ""
next_action: "Review integrated source and verification limits before human acceptance."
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
Three backend tests and live Docker checks passed for direct denial, an explicit directed TCP grant, revocation, refused in-use deletion and bridge cleanup. No public ports. See [instance extensions](../instance-extensions.md) and the integrated branch codex/approved-lanes.

## Integration and acceptance
Pending.

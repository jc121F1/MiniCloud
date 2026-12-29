---
type: task
id: MC-035
status: backlog
priority: P1
owner: unassigned
assigned_to: unassigned
ecosystem: unassigned
approval_record: ""
depends_on: [MC-032, MC-033, MC-034]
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
created: 2026-12-29
updated: 2026-12-29
---
# Run the cold-host Atlas release trial

## Objective
Provide reproducible evidence that a customer can deploy and diagnose a real HTTP fixture in under 15 minutes.

## Scope
- Provide a pinned stateless Atlas fixture or minimal test image with a build identifier, health probe and startup log. Supply a timed runbook and redacted evidence template.
- Exercise failure cases separately from the timed run. Use host tools only for fault injection and independent inspection.

## Out of scope
- Production deployment, public ingress and release publication.

## Dependencies and contracts
Requires MC-032, MC-033, MC-034 to be done. Covers C01-01 through C01-11 in the [customer requirements](../MiniCloud-customer-requirements-0.1-0.3.md). See the [release plan](../release-0.1.md).

## Acceptance criteria
- [ ] Time installation through first-owner setup, launch, private HTTP response, log retrieval, deletion and port release on a cold host. Include pulls and record their duration separately. Total below 900 seconds.
- [ ] Repeat after a dropped response and controller restart. Verify one endpoint and original build. Diagnose unavailable image, occupied port and immediate exit through MiniCloud.
- [ ] Record host details, revision, digests, commands, timings, failure evidence and results for all eleven requirements. Any failed or skipped gate remains open.
- [ ] Record commands, results, skipped checks and any API or schema compatibility changes.

## Assignment
Unassigned. Follow the [agent workflow](../AGENT_WORKFLOW.md) after scope approval.

## Blocker
None.

## Handoff
Pending.

## Integration and acceptance
Pending.

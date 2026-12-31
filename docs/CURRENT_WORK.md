# Current work

Task cards are authoritative; this index is a navigation aid. Next available ID: `MC-040`.

| Card | Status | Priority | Assignment | Outcome |
| --- | --- | --- | --- | --- |
| [MC-001](tasks/MC-001-agent-workflow.md) | review | P2 | coordinator / Codex | Adapt Pocket Kaiju's agent workflow to MiniCloud |
| [MC-002](tasks/MC-002-lifecycle-reliability-checkpoints.md) | done | P0 | recovery / Codex | Implement lifecycle reliability checkpoints |
| [MC-003](tasks/MC-003-state-reconciliation.md) | done | P0 | coordinator / Codex | Add instance state reconciliation loop |
| [MC-004](tasks/MC-004-instance-authz-ownership-tenancy.md) | done | P0 | unassigned | Enforce per-instance authorization, ownership and tenancy |
| [MC-005](tasks/MC-005-api-v1-consistency.md) | done | P0 | api / Codex | Introduce API v1 consistency pass |
| [MC-006](tasks/MC-006-repo-hygiene-and-license.md) | approved | P0 | unassigned | Commit the workflow files and add a licence |
| [MC-007](tasks/MC-007-image-selection.md) | done | P1 | coordinator / Codex | Allow choosing an instance image |
| [MC-008](tasks/MC-008-instance-config-and-types.md) | done | P1 | mc008 / Codex | Add tags and named instance types |
| [MC-009](tasks/MC-009-port-publishing-and-networking.md) | done | P1 | unassigned | Publish ports and report instance addresses |
| [MC-010](tasks/MC-010-instance-logs-and-exec.md) | backlog | P1 | unassigned | Authorize and execute commands in instances |
| [MC-011](tasks/MC-011-metrics-and-health.md) | done | P1 | coordinator / Codex | Expose instance CPU and memory usage |
| [MC-012](tasks/MC-012-resource-quotas.md) | done | P1 | coordinator / Codex | Enforce per-account resource quotas |
| [MC-013](tasks/MC-013-persistent-volumes.md) | done | P2 | coordinator / Codex | Add persistent volumes |
| [MC-014](tasks/MC-014-virtual-networks.md) | done | P2 | mc014 / Codex | Add virtual networks and security groups |
| [MC-015](tasks/MC-015-keys-and-credentials.md) | done | P2 | mc015 / Codex | Add access keys and key pairs |
| [MC-016](tasks/MC-016-snapshots-and-custom-images.md) | done | P2 | coordinator / Codex | Add snapshots and custom images |
| [MC-017](tasks/MC-017-audit-log.md) | done | P2 | coordinator / Codex | Record an audit log |
| [MC-018](tasks/MC-018-openapi-cli-console.md) | done | P3 | mc018 / Codex | Publish the OpenAPI spec, full CLI and web console |
| [MC-019](tasks/MC-019-async-operations-and-webhooks.md) | backlog | P3 | unassigned | Add operation tracking and webhooks |
| [MC-020](tasks/MC-020-multiple-compute-backends.md) | backlog | P3 | unassigned | Add a second compute backend |
| [MC-021](tasks/MC-021-observability.md) | backlog | P3 | unassigned | Add observability |
| [MC-022](tasks/MC-022-multi-host-scheduling.md) | backlog | P3 | unassigned | Schedule instances across multiple hosts |
| [MC-023](tasks/MC-023-object-storage.md) | backlog | P4 | unassigned | Add S3-like object storage |
| [MC-024](tasks/MC-024-load-balancer-and-dns.md) | backlog | P4 | unassigned | Add load balancing and internal DNS |
| [MC-025](tasks/MC-025-autoscaling-groups.md) | backlog | P4 | unassigned | Add autoscaling groups |
| [MC-026](tasks/MC-026-high-availability-control-plane.md) | backlog | P4 | unassigned | Make the control plane highly available |
| [MC-027](tasks/MC-027-single-host-install.md) | done | P1 | unassigned | Install MiniCloud on one Docker host |
| [MC-028](tasks/MC-028-owner-bootstrap.md) | done | P1 | unassigned | Bootstrap and verify the first account |
| [MC-029](tasks/MC-029-launch-configuration.md) | done | P1 | unassigned | Apply process configuration and resource limits |
| [MC-030](tasks/MC-030-instance-readiness.md) | done | P1 | unassigned | Report application readiness separately from lifecycle |
| [MC-031](tasks/MC-031-instance-diagnostics.md) | done | P1 | coordinator / Claude Code | Read bounded logs and startup errors |
| [MC-032](tasks/MC-032-launch-recovery.md) | done | P1 | coordinator / Claude Code | Verify full launch replay and restart recovery |
| [MC-033](tasks/MC-033-delegated-operations.md) | done | P1 | coordinator / Claude Code | Verify scoped operator access end to end |
| [MC-034](tasks/MC-034-scriptable-deployment.md) | done | P1 | coordinator / Claude Code | Deploy and clean up through a resumable client |
| [MC-035](tasks/MC-035-release-trial.md) | done | P1 | coordinator / Codex | Run the cold-host Atlas release trial |
| [MC-036](tasks/MC-036-auth-request-validation.md) | done | P2 | coordinator | Return a clear 400 for a badly formed Auth request |
| [MC-037](tasks/MC-037-storage-quotas.md) | done | P1 | coordinator / Codex | Bound persistent storage per volume and account |
| [MC-038](tasks/MC-038-private-recovery-trial.md) | review | P1 | coordinator / Codex | Exercise private application recovery |
| [MC-039](tasks/MC-039-explicit-replacement.md) | done | P1 | coordinator / Codex | Preserve a private endpoint on explicit replacement (classic overlay2/XFS only) |

MC-002 to MC-006 (P0) were approved by the human on 2026-12-11. Jack accepted MC-002 and MC-003 on 2026-12-29. Jack accepted MC-007 on 2026-12-29. Jack accepted MC-004, MC-005, MC-009 and MC-027 to MC-034 on 2026-12-30. The MC-005 card tracks the historical Lab receipt. Jack accepted MC-008, MC-011, MC-013–015, MC-017, MC-018 and the scoped MC-035 trial on 2026-12-31. See each card for limits. Remaining proposals are tracked on their respective cards. They stay in `backlog` until the human approves each written scope and the coordinator records an `approval_record`. Before adding work, check cards and run `python scripts/check_board.py`. Keep this index aligned with card status.

See the [0.1 engineering plan](release-0.1.md) for the proposed split of existing backlog cards and MC-027 through MC-035.

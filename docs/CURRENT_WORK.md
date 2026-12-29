# Current work

Task cards are authoritative; this index is a navigation aid. Next available ID: `MC-027`.

| Card | Status | Priority | Assignment | Outcome |
| --- | --- | --- | --- | --- |
| [MC-001](tasks/MC-001-agent-workflow.md) | review | P2 | coordinator / Codex | Adapt Pocket Kaiju's agent workflow to MiniCloud |
| [MC-002](tasks/MC-002-lifecycle-reliability-checkpoints.md) | in_progress | P0 | recovery / Codex | Implement lifecycle reliability checkpoints |
| [MC-003](tasks/MC-003-state-reconciliation.md) | approved | P0 | unassigned | Add instance state reconciliation loop |
| [MC-004](tasks/MC-004-instance-authz-ownership-tenancy.md) | approved | P0 | unassigned | Enforce per-instance authorization, ownership and tenancy |
| [MC-005](tasks/MC-005-api-v1-consistency.md) | approved | P0 | Automation Lab (idempotent-create slice) / automation-lab; rest unassigned | Introduce API v1 consistency pass |
| [MC-006](tasks/MC-006-repo-hygiene-and-license.md) | approved | P0 | unassigned | Commit the workflow files and add a licence |
| [MC-007](tasks/MC-007-image-selection.md) | backlog | P1 | unassigned | Allow choosing an instance image |
| [MC-008](tasks/MC-008-instance-config-and-types.md) | backlog | P1 | unassigned | Add instance configuration and instance types |
| [MC-009](tasks/MC-009-port-publishing-and-networking.md) | backlog | P1 | unassigned | Publish ports and report instance addresses |
| [MC-010](tasks/MC-010-instance-logs-and-exec.md) | backlog | P1 | unassigned | Add instance logs and exec |
| [MC-011](tasks/MC-011-metrics-and-health.md) | backlog | P1 | unassigned | Report instance metrics and health |
| [MC-012](tasks/MC-012-resource-quotas.md) | backlog | P1 | unassigned | Enforce per-account resource quotas |
| [MC-013](tasks/MC-013-persistent-volumes.md) | backlog | P2 | unassigned | Add persistent volumes |
| [MC-014](tasks/MC-014-virtual-networks.md) | backlog | P2 | unassigned | Add virtual networks and security groups |
| [MC-015](tasks/MC-015-keys-and-credentials.md) | backlog | P2 | unassigned | Add access keys and key pairs |
| [MC-016](tasks/MC-016-snapshots-and-custom-images.md) | backlog | P2 | unassigned | Add snapshots and custom images |
| [MC-017](tasks/MC-017-audit-log.md) | backlog | P2 | unassigned | Record an audit log |
| [MC-018](tasks/MC-018-openapi-cli-console.md) | backlog | P3 | unassigned | Publish an OpenAPI spec, CLI and web console |
| [MC-019](tasks/MC-019-async-operations-and-webhooks.md) | backlog | P3 | unassigned | Add operation tracking and webhooks |
| [MC-020](tasks/MC-020-multiple-compute-backends.md) | backlog | P3 | unassigned | Add a second compute backend |
| [MC-021](tasks/MC-021-observability.md) | backlog | P3 | unassigned | Add observability |
| [MC-022](tasks/MC-022-multi-host-scheduling.md) | backlog | P3 | unassigned | Schedule instances across multiple hosts |
| [MC-023](tasks/MC-023-object-storage.md) | backlog | P4 | unassigned | Add S3-like object storage |
| [MC-024](tasks/MC-024-load-balancer-and-dns.md) | backlog | P4 | unassigned | Add load balancing and internal DNS |
| [MC-025](tasks/MC-025-autoscaling-groups.md) | backlog | P4 | unassigned | Add autoscaling groups |
| [MC-026](tasks/MC-026-high-availability-control-plane.md) | backlog | P4 | unassigned | Make the control plane highly available |

MC-002 to MC-006 (P0) were approved by the human on 2026-12-11 and await assignment. On 2026-12-19 the human assigned MC-005's idempotent instance create slice to Automation Lab; it moves to `in_progress` when the lab objective branch is created from the lab setup merge (see the card). MC-007 to MC-026 are proposals from the prioritised feature list (2026-12-11). They stay in `backlog` until the human approves each written scope and the coordinator records an `approval_record`. Before adding work, check cards and run `python scripts/check_board.py`. Keep this index aligned with card status.

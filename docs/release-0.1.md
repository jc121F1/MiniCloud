# 0.1 engineering plan · Run my code

[Roadmap](MiniCloud-roadmap.md) · [Customer requirements](MiniCloud-customer-requirements-0.1-0.3.md) · [Board](CURRENT_WORK.md)

Ship one repeatable journey on a clean Docker host. Install MiniCloud, create the owner, run a pinned Atlas HTTP fixture, verify its build on a private endpoint, read its startup log and delete it in under 15 minutes including downloads.

## Delivery order

1. Start with image selection (MC-007) and the installer (MC-027). Check existing evidence on MC-002, MC-004 and MC-005 before assigning dependent work. Keep the periodic repair work on MC-003 separate from startup recovery.
2. Build on the persisted launch intent for process options and port mappings. Sequence changes to the shared request, store and Docker adapter. Independently verify account setup, readiness and log access once their dependencies are met.
3. Prove recovery and delegation with real infrastructure. Assemble the customer script as soon as its interfaces are available.
4. Run MC-035 on a fresh host. Attach evidence for each row below and report unresolved failures before proposing release.

## Requirement coverage

The C01 identifiers below are engineering references for the [0.1 customer requirements](MiniCloud-customer-requirements-0.1-0.3.md). “Install and sign in” covers C01-01 and C01-02. “Choose what runs” covers C01-03, C01-04 and C01-06. “Operate safely” covers C01-06 through C01-09. “Delegate and automate” covers C01-05, C01-10 and C01-11. MC-035 checks the release gate across these groups.

| Requirement | Engineering cards | Evidence |
|---|---|---|
| C01-01 · Install | [MC-027](tasks/MC-027-single-host-install.md) | Cold install, preflight failure and safe retry |
| C01-02 · Ownership | [MC-028](tasks/MC-028-owner-bootstrap.md) | First login and preserved owner after reinstall |
| C01-03 · Image selection | [MC-007](tasks/MC-007-image-selection.md) | Two allowed images, failed pull and digest recovery |
| C01-04 · Configuration | [MC-029](tasks/MC-029-launch-configuration.md) | Effective limits, arguments and environment |
| C01-05 · Replay | [MC-007](tasks/MC-007-image-selection.md), [MC-009](tasks/MC-009-port-publishing-and-networking.md), [MC-029](tasks/MC-029-launch-configuration.md), [MC-032](tasks/MC-032-launch-recovery.md) | Concurrent retries, moved tag and changed intent |
| C01-06 · Connectivity | [MC-009](tasks/MC-009-port-publishing-and-networking.md) | Loopback binding, conflict handling and release |
| C01-07 · Readiness | [MC-030](tasks/MC-030-instance-readiness.md) | Running, unhealthy, unknown and stopped are distinguishable |
| C01-08 · Diagnostics | [MC-031](tasks/MC-031-instance-diagnostics.md) | Bounded output and safe failure reasons |
| C01-09 · Lifecycle | [MC-002](tasks/MC-002-lifecycle-reliability-checkpoints.md), [MC-032](tasks/MC-032-launch-recovery.md) | Restart preserves intent and unrelated workloads |
| C01-10 · Delegation | [MC-004](tasks/MC-004-instance-authz-ownership-tenancy.md), [MC-033](tasks/MC-033-delegated-operations.md) | Restricted operator, second account and revoked access |
| C01-11 · Automation | [MC-005](tasks/MC-005-api-v1-consistency.md), [MC-034](tasks/MC-034-scriptable-deployment.md) | Resumable script with structured errors |

The final [MC-035](tasks/MC-035-release-trial.md) trial covers every row. Task frontmatter defines prerequisites. Existing status and approval records are unchanged.

## Backlog split

- [MC-029](tasks/MC-029-launch-configuration.md) takes the 0.1 work from [MC-008](tasks/MC-008-instance-config-and-types.md). The latter retains tags and named types.
- [MC-031](tasks/MC-031-instance-diagnostics.md) takes the 0.1 work from [MC-010](tasks/MC-010-instance-logs-and-exec.md). The latter retains exec.
- [MC-030](tasks/MC-030-instance-readiness.md) takes the 0.1 work from [MC-011](tasks/MC-011-metrics-and-health.md). The latter retains usage statistics.
- [MC-034](tasks/MC-034-scriptable-deployment.md) takes the 0.1 work from [MC-018](tasks/MC-018-openapi-cli-console.md). The latter retains complete CLI, generated specification and console.

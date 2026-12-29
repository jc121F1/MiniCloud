# MiniCloud customer requirements · 0.1–0.3

29 December 2026 · Proposed release criteria · Companion to the MiniCloud roadmap

**Product promise.** Install MiniCloud on one Docker host, deploy an application through a native API, then build and operate a queue service with the same capabilities available to other application authors.

The first customer is Jack running personal projects. These releases assume trusted workloads and one operator. A second account tests isolation and repeatability. Independent installation by other self-hosters is the 0.4 milestone.

| Release | Question the customer should be able to answer | Proof |
|---|---|---|
| 0.1 | Can I run my own code and diagnose it without managing containers by hand? | Deploy a stateless Atlas test service from a clean host in under 15 minutes. |
| 0.2 | Can I replace the machine running my application without losing its data, address or access controls? | Upgrade, roll back and restore a stateful application on a fresh host. |
| 0.3 | Can another developer build a managed service on my cloud and use it for real work? | Install Queue twice and reconcile 1,000 Automation Lab jobs under failure. |

## How to use this document

Each numbered requirement is a proposed release blocker. Earlier requirements continue to apply. The IDs below identify customer outcomes, independently of repository task IDs. Each row can become one or more Context / Work / Acceptance Criteria cards. No card approvals or implementation status are implied.

| Customer | Responsibility | Day-to-day interface |
|---|---|---|
| Host operator | Install, configure limits, diagnose the platform and restore it | Installer and documented operator commands |
| Account owner | Grant access, manage resources and see consumption | MiniCloud CLI or native API |
| Application developer | Deploy, inspect and replace a workload | Repeatable script or deployment file |
| Service developer | Deliver Queue as an installable application | Same deployment interfaces plus a scoped authorization API |
| Application identity | Produce or consume jobs unattended | Scoped credentials and Queue API |

**Common acceptance rules**

- After bootstrap, normal deployment and recovery use documented interfaces. Direct Docker or database intervention during a customer journey is a failed step. Testers may use host tools to inject faults or independently verify results.
- Every resource has a stable identifier and an owning account. Test with an owner, a restricted principal and a second account. Check denied requests for both information disclosure and unintended side effects.
- Commands support automation through structured output and meaningful exit status. Failed operations identify the affected resource, a stable error code, a request ID and a suggested recovery action. Mark uncertain outcomes explicitly.
- Record the release version, host resources, image digests, configuration, timestamps, commands and observed results. Redact credentials. Report failed trials alongside successes.

## 0.1 · Run my code

**Customer story.** I have a container image for an HTTP application. I want to run it on my server, verify which build is serving traffic, inspect a bad rollout and clean up without opening a Docker shell.

### Requirements

| ID | Customer need | Acceptance criteria |
|---|---|---|
| C01-01 | Install on a clean host | Publish prerequisites and one documented install sequence. Check Docker connectivity, required ports and writable storage before declaring readiness. An interrupted install can be repeated without duplicating the deployment. |
| C01-02 | Take ownership | Bootstrap the first account, authenticate and run a protected command. A repeat install preserves the owner and existing resources. A second caller cannot reclaim ownership. |
| C01-03 | Bring my own image | An operator can allow a project image without rebuilding MiniCloud. Launch two different allowed images. Describe shows the requested reference and resolved digest. Distinguish a disallowed image from a failed pull. Preserve the documented default for existing clients. |
| C01-04 | Configure the process | Set a name, command, arguments, non-secret environment values, CPU and memory. Show units and effective limits. Reject invalid settings before starting a container. Verify the limits on the host. |
| C01-05 | Retry after a lost response | Repeating the same create request and token returns the same instance, including after a controller restart. A different image, command, configuration or port with that token returns a conflict. Test simultaneous retries and a moved image tag. |
| C01-06 | Reach the application | Request a host-local endpoint and discover its address and allocated port. No public listener appears by default. A conflicting port fails clearly without disrupting the existing listener. |
| C01-07 | Know whether it works | List and describe permitted instances. Distinguish starting, running, ready, stopped and failed outcomes. A process with a failing readiness check never appears ready. Report unknown health when no check exists. |
| C01-08 | Diagnose a failure | Read recent stdout and stderr with a bounded tail or time range. Expose startup errors even when the process never starts. A principal allowed only to describe the instance cannot read its logs. |
| C01-09 | Control the lifecycle | Stop, start and delete through supported interfaces. A stopped instance stays stopped across controller restart. A running instance remains unique. Deletion releases its endpoint and leaves unrelated containers untouched. |
| C01-10 | Delegate limited access | Grant a user list, describe and restart-related actions for the intended scope. Verify allowed start/stop, denied delete, filtered listings and rejection of direct access from another account. Revocation affects subsequent requests. |
| C01-11 | Automate the whole journey | Provide a versioned API example and a minimal client or script covering authentication, create, wait, describe, logs and cleanup. The example exits nonzero on failure and can resume after interruption. |

### Release demonstration

1. Start with a documented supported host, Docker running and access to the example registry. Use a cold image cache. Start the timer at the first installation command.
2. Install MiniCloud, create the owner and run a pinned stateless Atlas HTTP fixture that returns a build identifier. Discover its endpoint, verify the response and retrieve its startup log.
3. Delete the instance, confirm the port is free and stop the timer. **Target under 15 minutes**, including pulls. Record download time separately so a slow registry is visible.
4. Repeat with an interrupted create response and a controller restart. Confirm one instance, one endpoint and the same build. Separately try a missing image, an occupied port and a process that exits immediately. Diagnose all three using MiniCloud.

**Scope boundary.** Local disposable state is acceptable with an explicit warning. Persistent application data, public ingress, interactive exec, a web console and named instance types can wait. Do not ask users to put secrets into launch configuration.

## 0.2 · Keep my state

**Customer story.** I run a small service with a persistent data directory. I want to replace its instance and roll back a broken build while callers continue to use the same name. I accept a maintenance window. I need to know exactly what survives.

### Requirements

| ID | Customer need | Acceptance criteria |
|---|---|---|
| C02-01 | Own storage independently | Create, list and describe a volume with a size limit and owner. Mount it at an explicit path. Write a known dataset, delete the instance and attach the retained volume to a replacement. Verify the dataset by checksum. |
| C02-02 | Protect the only copy | Refuse a concurrent second writer, deletion while attached and access by another account. After an interrupted detach, show uncertain status and block reassignment until the previous writer is confirmed stopped and detached. |
| C02-03 | Give clients one private address | Register an account-private service name. A permitted peer resolves it and connects. During replacement, withdraw the old target and publish the new one only after readiness passes. Clients reconnect without changing configuration. A second account cannot reach the service through the default network. |
| C02-04 | Run unattended | Bind a dedicated workload identity with limited actions. Start the application without a personal interactive session. Credentials never appear in the launch document, describe output or platform logs. An unrelated instance cannot obtain the binding. |
| C02-05 | Rotate and remove access | Rotate credentials without rebuilding an image. After revocation, an old credential and its existing session fail the next protected operation. Test a replacement identity and loss of the creator’s permission. Document any dependency on the creator. |
| C02-06 | Bound consumption | Show account usage and limits for instance count, CPU, memory and storage. Concurrent requests for the last available capacity cannot both succeed. A rejected request leaves no orphan allocation. Retained volumes continue to count. |
| C02-07 | Recover from drift | Restart an always-on workload after confirmed unexpected loss. Preserve a deliberate stop and a completed one-shot job. After Docker or metadata outages, show degraded status and converge without duplicate writers or repairs to unrelated containers. |
| C02-08 | Keep platform state | The supported self-hosted deployment retains accounts, policies, resource records and bindings across a host reboot. Document the metadata backend, upgrade path and recovery procedure. A configured development-only store is clearly identified. |
| C02-09 | Back up and restore | Produce a consistent offline backup of platform metadata and application volumes. Show its timestamp and contents. Restore to a clean host with the original offline. Verify checksums, ownership, endpoint bindings and denied access. Reissue workload credentials before reopening access. |
| C02-10 | Undo a failed release | Record the prior image, configuration and data recovery point. Deploy an unhealthy image, observe why promotion failed and restore the previous working version. For incompatible data changes, require an explicit snapshot restore decision and warn about discarded writes. |
| C02-11 | Understand what changed | For a failed or successful deployment, trace the actor, resource, action, time and outcome. Correlate platform events with application logs. Show the last repair attempt and the next operator action without exposing secrets. |

### Release demonstration

1. Deploy a small key–value test application and a separate client. Give the application a retained volume, workload identity and stable private endpoint. Save a dataset and its checksum.
2. Replace build A with build B. Measure unavailable time from the client. Verify the original address, data and permissions. Attempt access using A’s obsolete credential and a second account.
3. Deploy build C with a deliberately failing readiness check. Roll back to B. Interrupt one detach and prove that a second writer cannot start. Verify that an operator can diagnose the block.
4. Stop writes and back up the platform and data. Write a marker after the backup, retire the original host and restore onto a clean host. Confirm that the original checksum is present and the later marker is absent. Record the actual recovery duration and recovery point.

**Scope boundary.** One host, one writer and planned downtime are acceptable. Automatic host failover, online snapshots, zero-downtime upgrades and general-purpose virtual networking are deferred.

## 0.3 · Delegate background work

**Customer story.** Automation Lab needs to submit an artifact summarisation job and disconnect. A worker should pick it up later, retry after a crash and let me investigate a job that repeatedly fails. As a service developer, I should be able to deliver Queue to a second account using only MiniCloud interfaces.

### Service installation and access

| ID | Customer need | Acceptance criteria |
|---|---|---|
| C03-01 | Install Queue as a normal application | After the operator enables the approved service actions, an account owner installs a versioned recipe using compute, volume, private endpoint and identity APIs. Rerunning it returns the same deployment. No host access, platform database credentials or per-install controller code changes are needed. |
| C03-02 | Run independent installations | Install the same recipe in a second account. Both owners can create a queue with the same name. Messages, endpoints, credentials, metrics and listings remain isolated. Removing one installation leaves the other working. |
| C03-03 | Use platform permissions | Queue can request an authorization decision for its own namespace using a verified service identity and caller proof. A client-supplied account or principal field never establishes identity. A revoked permission takes effect on the next protected action. |
| C03-04 | Manage logical queues | Create, list, describe, configure and delete queues through an API. Show the effective delivery and storage limits. Refuse ordinary deletion of a nonempty queue. Require explicit confirmation for destructive removal. |

### Delivery and operations

| ID | Customer need | Acceptance criteria |
|---|---|---|
| C03-05 | Submit durable work | Return a message ID only after durable storage succeeds. An accepted message survives an immediate process restart. Reject oversized messages and exhausted capacity with actionable errors. Document that a lost response can lead to duplicate submission. |
| C03-06 | Claim work exclusively for a bounded time | Two simultaneous consumers competing for one visible message receive at most one active lease. Receive returns a fresh receipt, delivery count and expiry. A worker can extend a live lease. An unacknowledged message becomes available again after timeout. |
| C03-07 | Finish work safely | Acknowledge with the current receipt. Reject expired, previous-delivery and wrong-queue receipts without removing the current delivery. An acknowledged message stays absent after restart. |
| C03-08 | Isolate repeated failures | Configure a maximum delivery count and dead-letter destination. A repeatedly failing message moves once to that destination, survives restart and remains inspectable by an authorized operator. Healthy jobs continue. Provide a documented replay procedure preserving the job ID. |
| C03-09 | Diagnose backlog | Expose visible, in-flight and dead-letter counts, oldest waiting age, redeliveries and failed requests. A stopped consumer produces a visible backlog. Restarting the consumer drains it. Ordinary metrics and logs exclude payloads. |
| C03-10 | Understand outages | With Authz unavailable, a protected operation requiring a decision returns a retryable unavailable result before any mutation. Distinguish this from denied access. On disk exhaustion, previously accepted messages remain intact and new sends cannot falsely succeed. |
| C03-11 | Upgrade and remove the service | Stop the writer, back up, replace the Queue image and verify delivery through the original endpoint. On failure, follow the documented rollback path. Uninstall retains data unless the operator explicitly requests its deletion. |
| C03-12 | Avoid duplicate business effects | The Automation Lab worker persists its result under a stable job ID before acknowledging. Interrupt it between those steps. A second delivery finds the existing result and completes without publishing a second result. |

### Permission tests

Use separate credentials for each role. Test the denied operation against a known resource ID as well as through listing.

| Principal | Must succeed | Must fail |
|---|---|---|
| Producer | Send to the assigned queue | Receive, acknowledge, change configuration or send elsewhere |
| Worker | Receive, extend and acknowledge on its queue | Publish new work, administer queues or acknowledge another queue’s delivery |
| Queue administrator with management-only policy | Configure queues and inspect aggregate health | Read message content without a separate grant |
| Queue process | Request decisions for its own account and namespace | Act as another service or edit platform policies |
| Other account | Operate its own installation | Discover or use the first account’s resources |

### Release demonstration

1. Use a non-production Automation Lab workflow with synthetic artifact references. Assign 1,000 unique job IDs. Designate 10 deterministic failures, set a three-delivery limit and keep retention longer than the trial.
2. Submit all jobs and retain the producer ledger. Interrupt one worker after saving a result but before acknowledgement. Restart Queue with leases outstanding. Stop all consumers briefly, observe backlog, then resume them.
3. Before replaying failures, reconcile the producer ledger against completed results, outstanding work and dead letters. Count distinct job IDs separately from send attempts, message IDs and deliveries.
4. **Pass at drain** when 990 unique results exist, the 10 expected jobs are dead-lettered, no jobs remain pending or in flight, no IDs are missing or unexpected and no business effect was committed twice. Confirm the forced redelivery occurred. A stalled queue fails the gate even if every ID is accounted for.
5. Fix the deterministic failure and replay those 10 jobs. Require 1,000 unique results and an empty dead-letter queue. Repeat access-denial checks in both accounts. Record throughput, latency, peak disk usage and time to drain for later sizing.

**Scope boundary.** Delivery is unordered and at least once. Consumers own idempotent effects. The test demonstrates process recovery on intact storage. Restoring an older backup can replay work or lose newer writes. FIFO, transparent host failover, AWS SDK compatibility and exactly-once delivery are deferred.

## Product decisions to validate during the trials

| Decision | Proposed starting point | Evidence that would change it |
|---|---|---|
| First deployment surface | Versioned API plus a small scriptable client | Repeated manual recovery or cleanup steps justify a higher-level deployment command. |
| Initial networking | Host-local access in 0.1, stable account-private names in 0.2 | A real workload requires public ingress before Queue. |
| Queue isolation and cost | One service deployment per participating account, many logical queues per deployment | Measure idle memory and storage per account before considering a shared service. |
| Performance objectives | Publish timings on the actual host, including startup and recovery | Set latency and throughput commitments after measuring the Automation Lab workload. |

## Repository planning crosswalk

| Customer outcome | Existing work to inspect or split | Additional scope to capture |
|---|---|---|
| 0.1 · Install and deploy | MC-002–005, MC-007–011, client portion of MC-018 | Installer, owner bootstrap journey, image-aware replay, recovery of pinned configuration and a runnable example |
| 0.2 · Retain and recover | MC-003, MC-012–015, relevant parts of MC-017/021/024 | Workload identity delivery, stable endpoint replacement, supported metadata deployment, coordinated backup and rollback |
| 0.3 · Operate Queue | Reuse policy evaluation, audit, credentials and 0.2 primitives | Scoped remote decisions, installation recipe, queue data plane, failure trial and Automation Lab integration |

**First customer-facing increment.** Launch a chosen image, discover its private endpoint and retrieve its startup logs with one repeatable script. Run that journey before broadening instance types or building a console. It reveals whether the compute API is actually useful to an application developer.
